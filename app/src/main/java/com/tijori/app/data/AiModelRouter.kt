package com.tijori.app.data

import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

data class KeyModelCandidate(
    val provider: String,   // "gemini" | "openrouter"
    val model: String,
    val keyIndex: Int,      // 0..3 for Google keys, -1 for OpenRouter
    val apiKey: String
)

/**
 * Pure-Kotlin model routing & least-used load balancer (zero android.* imports).
 *
 * - Zero artificial app-side caps! Uses Google's full Free Tier across up to 4 Google AI Studio keys.
 * - Tracks daily call counts per (keyIndex, model) so requests spread evenly across whichever key+model
 *   is least used today, and applies only a brief cooldown when a server returns HTTP 429/503.
 * - Heavy Analysis & Statement/SMS Tally strictly use:
 *     1) gemini-helium (HIGH thinking)
 *     2) gemini-4-hydrogen (HIGH thinking)
 *     3) nvidia/nemotron-3-ultra-550b-a55b:free (OpenRouter)
 *   Never silently downgrades financial audits to flash-lite!
 */
object AiModelRouter {
    const val PRIMARY_ANALYST_MODEL = "gemini-helium"
    const val KITCHEN_AI_PRIORITY_ENABLED = true

    val HEAVY_GEMINI_MODELS: List<String> = listOf(
        "gemini-helium",
        "gemini-4-hydrogen"
    )

    val HEAVY_OPENROUTER_MODELS: List<String> = listOf(
        "nvidia/nemotron-3-ultra-550b-a55b:free"
    )

    /**
     * Strict Kitchen Multimodal Chain (image or audio attached):
     * ALWAYS uses natively multimodal Gemini models ONLY — never falls back to text-only OpenRouter/xAI.
     */
    val KITCHEN_MULTIMODAL_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-helium",
        "gemini" to "gemini-4-hydrogen",
        "gemini" to "gemini-4-neon"
    )

    /**
     * Kitchen-First Flagship Chain (text-only): highest-reasoning models reserved for
     * Meal Planning, Kitchen Chat, Weekly Shop Planning, and Recipe Adaptation.
     */
    val KITCHEN_FLAGSHIP_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-helium",
        "gemini" to "gemini-4-hydrogen",
        "gemini" to "gemini-4-neon",
        "openrouter" to "nvidia/nemotron-3-ultra-550b-a55b:free",
        "openrouter" to "google/gemma-4-31b-it:free",
        "xai" to "grok-3-mini"
    )

    /**
     * Kitchen Vision Chain: strictly aliases KITCHEN_MULTIMODAL_CHAIN so image/audio requests
     * NEVER route to non-Gemini / text-only providers.
     */
    val KITCHEN_VISION_CHAIN: List<Pair<String, String>> = KITCHEN_MULTIMODAL_CHAIN

    /**
     * Fast interactive Kitchen Chat Multimodal Chain (image(s) or audio attached):
     * Strictly Gemini-only free-tier capable models (no paid-only gemini-4-neon).
     */
    val KITCHEN_CHAT_MULTIMODAL_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-4-hydrogen",
        "gemini" to "gemini-helium",
        "gemini" to "gemini-3.5-flash-lite",
        "gemini" to "gemini-3.1-flash-lite"
    )

    /**
     * Fast interactive Kitchen Chat Text Chain: free-tier capable models only (no paid-only gemini-4-neon).
     */
    val KITCHEN_CHAT_TEXT_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-4-hydrogen",
        "gemini" to "gemini-helium",
        "gemini" to "gemini-3.5-flash-lite",
        "gemini" to "gemini-3.1-flash-lite",
        "openrouter" to "google/gemma-4-31b-it:free",
        "xai" to "grok-3-mini"
    )

    val DEEP_ANALYSIS_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-helium",
        "gemini" to "gemini-4-hydrogen",
        "openrouter" to "nvidia/nemotron-3-ultra-550b-a55b:free"
    )

    val FAST_VISION_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-3.5-flash-lite",
        "gemini" to "gemini-3.1-flash-lite",
        "openrouter" to "google/gemma-4-31b-it:free",
        "openrouter" to "qwen/qwen2.5-vl-72b-instruct:free"
    )

    val FAST_ENTRY_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-3.5-flash-lite",
        "gemini" to "gemini-3.1-flash-lite",
        "openrouter" to "google/gemma-4-31b-it:free"
    )

    private val dailyUsageCounts = ConcurrentHashMap<String, Int>()
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val workingGatewayByKey = ConcurrentHashMap<String, String>()
    @Volatile private var lastWorkingText: Triple<String, String, String>? = null       // (provider, keyId, model)
    @Volatile private var lastWorkingMultimodal: Triple<String, String, String>? = null // (provider, keyId, model)
    @Volatile private var onPersistState: ((String) -> Unit)? = null

    fun attachPersistenceListener(listener: (String) -> Unit) {
        onPersistState = listener
    }

    fun keyIdFor(apiKey: String): String {
        val clean = apiKey.trim()
        return if (clean.length <= 8) clean.hashCode().toString() else clean.takeLast(8)
    }

    fun recordLastWorking(isMultimodal: Boolean, provider: String, apiKey: String, model: String) {
        if (provider.isBlank() || apiKey.isBlank() || model.isBlank()) return
        val entry = Triple(provider, keyIdFor(apiKey), model)
        if (isMultimodal) lastWorkingMultimodal = entry else lastWorkingText = entry
        persistNow()
    }

    fun getLastWorking(isMultimodal: Boolean): Triple<String, String, String>? =
        if (isMultimodal) lastWorkingMultimodal else lastWorkingText

    fun exportPersistentStateJson(nowMs: Long = System.currentTimeMillis()): String {
        val root = com.google.gson.JsonObject()
        val cds = com.google.gson.JsonObject()
        cooldownUntilMs.forEach { (k, until) ->
            if (until > nowMs) cds.addProperty(k, until)
        }
        root.add("cooldowns", cds)
        val gws = com.google.gson.JsonObject()
        workingGatewayByKey.forEach { (k, v) -> gws.addProperty(k, v) }
        root.add("gateways", gws)
        lastWorkingText?.let { (p, k, m) ->
            root.add("lastText", com.google.gson.JsonObject().apply {
                addProperty("p", p); addProperty("k", k); addProperty("m", m)
            })
        }
        lastWorkingMultimodal?.let { (p, k, m) ->
            root.add("lastMedia", com.google.gson.JsonObject().apply {
                addProperty("p", p); addProperty("k", k); addProperty("m", m)
            })
        }
        return root.toString()
    }

    fun importPersistentStateJson(raw: String, nowMs: Long = System.currentTimeMillis()) {
        if (raw.isBlank()) return
        try {
            val root = com.google.gson.JsonParser.parseString(raw).asJsonObject
            root.getAsJsonObject("cooldowns")?.entrySet()?.forEach { (k, v) ->
                val until = try { v.asLong } catch (ignored: Exception) { 0L }
                if (until > nowMs) cooldownUntilMs[k] = until
            }
            root.getAsJsonObject("gateways")?.entrySet()?.forEach { (k, v) ->
                val host = try { v.asString } catch (ignored: Exception) { "" }
                if (host.isNotBlank()) workingGatewayByKey[k] = host
            }
            root.getAsJsonObject("lastText")?.let { o ->
                val p = o.get("p")?.asString.orEmpty()
                val k = o.get("k")?.asString.orEmpty()
                val m = o.get("m")?.asString.orEmpty()
                if (p.isNotBlank() && k.isNotBlank() && m.isNotBlank()) lastWorkingText = Triple(p, k, m)
            }
            root.getAsJsonObject("lastMedia")?.let { o ->
                val p = o.get("p")?.asString.orEmpty()
                val k = o.get("k")?.asString.orEmpty()
                val m = o.get("m")?.asString.orEmpty()
                if (p.isNotBlank() && k.isNotBlank() && m.isNotBlank()) lastWorkingMultimodal = Triple(p, k, m)
            }
        } catch (ignored: Exception) {}
    }

    private fun persistNow() {
        try { onPersistState?.invoke(exportPersistentStateJson()) } catch (ignored: Exception) {}
    }

    fun resetBalancerForTest() {
        dailyUsageCounts.clear()
        cooldownUntilMs.clear()
        workingGatewayByKey.clear()
        lastWorkingText = null
        lastWorkingMultimodal = null
        onPersistState = null
    }

    private fun usageBucketKey(keyIndex: Int, model: String, dayIso: String): String = "$dayIso|$keyIndex|$model"
    private fun cooldownBucketKey(keyIndex: Int, model: String): String = "$keyIndex|$model"

    fun recordCallSuccess(keyIndex: Int, model: String, dayIso: String = LocalDate.now().toString()) {
        val k = usageBucketKey(keyIndex, model, dayIso)
        dailyUsageCounts[k] = (dailyUsageCounts[k] ?: 0) + 1
    }

    fun recordServerRateLimit(
        keyIndex: Int,
        model: String,
        httpCode: Int,
        nowMs: Long = System.currentTimeMillis(),
        dayIso: String = LocalDate.now().toString()
    ) {
        val cooldownDurationMs = when (httpCode) {
            429 -> 15L * 60_000L
            404, 401, 403 -> 10L * 60_000L
            503 -> 3L * 60_000L
            0 -> 2L * 60_000L // timeout / connection stall
            else -> 60_000L
        }
        cooldownUntilMs[cooldownBucketKey(keyIndex, model)] = nowMs + cooldownDurationMs
        val uk = usageBucketKey(keyIndex, model, dayIso)
        dailyUsageCounts[uk] = (dailyUsageCounts[uk] ?: 0) + 1
        persistNow()
    }

    fun rememberWorkingGateway(apiKey: String, gatewayUrl: String) {
        val clean = apiKey.trim()
        if (clean.isBlank()) return
        val host = if (gatewayUrl.contains("aiplatform.googleapis.com")) "aiplatform" else "devapi"
        workingGatewayByKey[clean.takeLast(12)] = host
        persistNow()
    }

    /**
     * Migrates pre-unlimited fixed key slots into deduplicated ApiKeyEntry objects.
     */
    fun migrateLegacyKeysToEntries(
        googleKeys: List<String>,
        openRouterKey: String,
        kitchenGeminiKeys: List<String> = emptyList(),
        kitchenOpenRouterKey: String = ""
    ): List<ApiKeyEntry> {
        val seen = HashSet<String>()
        val out = mutableListOf<ApiKeyEntry>()
        var gemCount = 0
        var orCount = 0

        fun push(provider: ApiProvider, rawKey: String, labelPrefix: String) {
            val k = rawKey.trim()
            if (k.isBlank()) return
            val sig = "${provider.name}|$k"
            if (!seen.add(sig)) return
            when (provider) {
                ApiProvider.GEMINI -> {
                    gemCount++
                    out.add(ApiKeyEntry(id = "key_gem_$gemCount", label = "$labelPrefix $gemCount", provider = provider, apiKey = k, enabled = true))
                }
                ApiProvider.OPENROUTER -> {
                    orCount++
                    out.add(ApiKeyEntry(id = "key_or_$orCount", label = "$labelPrefix $orCount", provider = provider, apiKey = k, enabled = true))
                }
                ApiProvider.XAI -> {
                    out.add(ApiKeyEntry(id = "key_xai_${out.size + 1}", label = "$labelPrefix ${out.size + 1}", provider = provider, apiKey = k, enabled = true))
                }
            }
        }

        kitchenGeminiKeys.forEach { push(ApiProvider.GEMINI, it, "Gemini Key") }
        googleKeys.forEach { push(ApiProvider.GEMINI, it, "Gemini Key") }
        push(ApiProvider.OPENROUTER, kitchenOpenRouterKey, "OpenRouter Key")
        push(ApiProvider.OPENROUTER, openRouterKey, "OpenRouter Key")
        return out
    }

    fun poolEnabledKeysByProvider(
        entries: List<ApiKeyEntry>,
        provider: ApiProvider,
        fallbackKey: String = ""
    ): List<String> {
        val pooled = entries
            .filter { it.enabled && it.provider == provider && it.apiKey.isNotBlank() }
            .map { it.apiKey.trim() }
            .distinct()
        return if (pooled.isNotEmpty()) pooled else listOfNotNull(fallbackKey.trim().takeIf { it.isNotBlank() })
    }

    fun buildHeavyPlan(
        geminiKeys: List<String>,
        openRouterKey: String,
        nowMs: Long = System.currentTimeMillis(),
        dayIso: String = LocalDate.now().toString()
    ): List<KeyModelCandidate> {
        val cleanKeys = geminiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val googleCandidates = mutableListOf<KeyModelCandidate>()
        for ((kIdx, key) in cleanKeys.withIndex()) {
            for (model in HEAVY_GEMINI_MODELS) {
                googleCandidates.add(KeyModelCandidate("gemini", model, kIdx, key))
            }
        }

        val orderedGoogle = googleCandidates.sortedWith(
            compareBy<KeyModelCandidate>(
                { c ->
                    val cd = cooldownUntilMs[cooldownBucketKey(c.keyIndex, c.model)] ?: 0L
                    if (cd > nowMs) 1 else 0
                },
                { c -> dailyUsageCounts[usageBucketKey(c.keyIndex, c.model, dayIso)] ?: 0 },
                { c -> if (c.model == "gemini-helium") 0 else 1 },
                { c -> c.keyIndex }
            )
        )

        val out = mutableListOf<KeyModelCandidate>()
        out.addAll(orderedGoogle)
        if (openRouterKey.isNotBlank()) {
            for (m in HEAVY_OPENROUTER_MODELS) {
                out.add(KeyModelCandidate("openrouter", m, -1, openRouterKey.trim()))
            }
        }
        return out
    }

    /**
     * Pools ALL configured Gemini API keys (Kitchen + Finance, deduplicated)
     * so Kitchen can draw from the full key pool with zero artificial bottleneck.
     */
    fun buildUnifiedGeminiPool(
        kitchenKeys: List<String>,
        financeKeys: List<String>,
        defaultKey: String = ""
    ): List<String> {
        val pooled = (kitchenKeys + financeKeys)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        return if (pooled.isNotEmpty()) pooled else listOfNotNull(defaultKey.trim().takeIf { it.isNotBlank() })
    }

    /**
     * Pools ALL configured OpenRouter API keys (Kitchen + Finance, deduplicated).
     */
    fun buildUnifiedOpenRouterPool(
        kitchenKey: String,
        financeKey: String,
        defaultKey: String = ""
    ): List<String> {
        val pooled = listOf(kitchenKey, financeKey)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        return if (pooled.isNotEmpty()) pooled else listOfNotNull(defaultKey.trim().takeIf { it.isNotBlank() })
    }

    /**
     * Builds a Kitchen-First priority execution plan across the FULL unified key pool.
     * STRICT MULTIMODAL RULE:
     *   When hasMedia=true (image or audio attached), ONLY natively multimodal Gemini models
     *   (KITCHEN_MULTIMODAL_CHAIN) are allowed — NEVER OpenRouter or xAI text-only fallbacks!
     */
    fun buildKitchenPriorityPlan(
        geminiPool: List<String>,
        openRouterPool: List<String>,
        chain: List<Pair<String, String>> = KITCHEN_FLAGSHIP_CHAIN,
        xaiPool: List<String> = emptyList(),
        hasMedia: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
        dayIso: String = LocalDate.now().toString()
    ): List<KeyModelCandidate> {
        val cleanGem = geminiPool.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val cleanOr = if (hasMedia) emptyList() else openRouterPool.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val cleanXai = if (hasMedia) emptyList() else xaiPool.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val effectiveChain = if (hasMedia) {
            val gemOnly = chain.filter { it.first == "gemini" }
            if (gemOnly.isNotEmpty()) gemOnly else KITCHEN_MULTIMODAL_CHAIN
        } else {
            chain
        }

        val candidates = mutableListOf<Pair<Int, KeyModelCandidate>>()

        effectiveChain.forEachIndexed { tierIdx, (provider, model) ->
            when (provider) {
                "gemini" -> cleanGem.forEachIndexed { kIdx, key ->
                    candidates.add(tierIdx to KeyModelCandidate("gemini", model, kIdx, key))
                }
                "openrouter" -> cleanOr.forEachIndexed { oIdx, key ->
                    candidates.add(tierIdx to KeyModelCandidate("openrouter", model, -100 - oIdx, key))
                }
                "xai" -> cleanXai.forEachIndexed { xIdx, key ->
                    candidates.add(tierIdx to KeyModelCandidate("xai", model, -200 - xIdx, key))
                }
            }
        }

        val lastWin = getLastWorking(hasMedia)
        return candidates.sortedWith(
            compareBy<Pair<Int, KeyModelCandidate>>(
                { (_, c) ->
                    val cd = cooldownUntilMs[cooldownBucketKey(c.keyIndex, c.model)] ?: 0L
                    if (cd > nowMs) 1 else 0
                },
                { (_, c) ->
                    if (lastWin != null && c.provider == lastWin.first && keyIdFor(c.apiKey) == lastWin.second && c.model == lastWin.third) 0 else 1
                },
                { (tierIdx, _) -> tierIdx },
                { (_, c) -> dailyUsageCounts[usageBucketKey(c.keyIndex, c.model, dayIso)] ?: 0 },
                { (_, c) -> c.keyIndex }
            )
        ).map { it.second }
    }

    fun orderKeysLeastUsed(
        geminiKeys: List<String>,
        model: String,
        nowMs: Long = System.currentTimeMillis(),
        dayIso: String = LocalDate.now().toString()
    ): List<Pair<Int, String>> {
        val clean = geminiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        return clean.mapIndexed { idx, key -> idx to key }.sortedWith(
            compareBy<Pair<Int, String>>(
                { (idx, _) ->
                    val cd = cooldownUntilMs[cooldownBucketKey(idx, model)] ?: 0L
                    if (cd > nowMs) 1 else 0
                },
                { (idx, _) -> dailyUsageCounts[usageBucketKey(idx, model, dayIso)] ?: 0 },
                { (idx, _) -> idx }
            )
        )
    }

    fun supportsThinkingConfig(model: String): Boolean {
        val m = model.trim().lowercase()
        return m.startsWith("gemini-4") || m.startsWith("gemini-helium")
    }

    fun isSamplingParamsAllowed(model: String): Boolean {
        val m = model.trim().lowercase()
        if (m.startsWith("gemini-helium")) return false
        return !supportsThinkingConfig(model)
    }

    fun isDeprecatedGeminiModel(model: String): Boolean {
        val m = model.trim().lowercase()
        return m.startsWith("gemini-2.5") || m.startsWith("gemini-2.0") || m.startsWith("gemini-1.5")
    }

    fun endpointsForGeminiKey(apiKey: String, model: String): List<String> {
        val enc = URLEncoder.encode(model, "UTF-8")
        val devApi = "https://generativelanguage.googleapis.com/v1beta/models/$enc:generateContent"
        val cleanKey = apiKey.trim()
        if (!cleanKey.startsWith("AQ.")) return listOf(devApi)
        val aiPlatform = "https://aiplatform.googleapis.com/v1/publishers/google/models/$enc:generateContent"
        return if (workingGatewayByKey[cleanKey.takeLast(12)] == "aiplatform") {
            listOf(aiPlatform, devApi)
        } else {
            listOf(devApi, aiPlatform)
        }
    }

    fun shouldRetryWithoutThinkingConfig(httpCode: Int, thinkingLevel: String?): Boolean {
        return httpCode == 400 && !thinkingLevel.isNullOrBlank()
    }

    fun formatDiagnostic(
        usedModel: String,
        primaryModel: String,
        thinkLevel: String?,
        failedTraces: List<String>,
        keySlot: Int = -1
    ): String {
        val cleanUsed = usedModel.substringAfterLast("/").removeSuffix(":free")
        val slotTag = if (keySlot >= 0) " [Key #${keySlot + 1}]" else ""
        val thinkSuffix = if (!thinkLevel.isNullOrBlank()) " ($thinkLevel)" else ""
        return if (failedTraces.isEmpty()) {
            "$cleanUsed$thinkSuffix$slotTag · OK"
        } else {
            "$cleanUsed$slotTag (fallback) · skipped: ${failedTraces.joinToString(" | ")}".take(320)
        }
    }
}
