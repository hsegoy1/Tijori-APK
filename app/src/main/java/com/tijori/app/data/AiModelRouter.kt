package com.tijori.app.data

import java.net.URLEncoder

/**
 * Pure Kotlin model routing, endpoint selection, and fallback trace formatting.
 * Kept free of android.* imports so JVM unit tests verify routing deterministically.
 */
object AiModelRouter {
    const val PRIMARY_ANALYST_MODEL = "gemini-4-hydrogen"

    // Reserved strictly for deep Daily / Weekly / Monthly financial analysis
    val DEEP_ANALYSIS_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-4-hydrogen",
        "gemini" to "gemini-3.8-flash",
        "openrouter" to "nvidia/nemotron-3-ultra-550b-a55b:free",
        "openrouter" to "google/gemma-4-31b-it:free"
    )

    // Fast high-quota models for receipt OCR & kitchen vision (preserves Hydrogen for analysis)
    val FAST_VISION_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-3.5-flash-lite",
        "gemini" to "gemini-3.1-flash-lite",
        "openrouter" to "google/gemma-4-31b-it:free",
        "openrouter" to "qwen/qwen2.5-vl-72b-instruct:free"
    )

    // Fast high-quota models for quick AI spending logging & chat
    val FAST_ENTRY_CHAIN: List<Pair<String, String>> = listOf(
        "gemini" to "gemini-3.5-flash-lite",
        "gemini" to "gemini-3.1-flash-lite",
        "openrouter" to "google/gemma-4-31b-it:free"
    )

    fun isDeprecatedGeminiModel(model: String): Boolean {
        val m = model.trim().lowercase()
        return m.startsWith("gemini-2.5") || m.startsWith("gemini-2.0") || m.startsWith("gemini-1.5")
    }

    /**
     * Resolves ordered generateContent endpoints for a Gemini API key.
     * - Standard AIza... keys bind only to generativelanguage.googleapis.com.
     * - AQ.... Auth Keys can bind to Gemini Developer API (AI Studio) OR Agent Platform Express;
     *   try Gemini Developer API first and only fall over to aiplatform.googleapis.com on 401/403 gateway mismatch.
     */
    fun endpointsForGeminiKey(apiKey: String, model: String): List<String> {
        val enc = URLEncoder.encode(model, "UTF-8")
        val devApi = "https://generativelanguage.googleapis.com/v1beta/models/$enc:generateContent"
        val cleanKey = apiKey.trim()
        return if (cleanKey.startsWith("AQ.")) {
            listOf(
                devApi,
                "https://aiplatform.googleapis.com/v1/publishers/google/models/$enc:generateContent"
            )
        } else {
            listOf(devApi)
        }
    }

    fun shouldRetryWithoutThinkingConfig(httpCode: Int, thinkingLevel: String?): Boolean {
        return httpCode == 400 && !thinkingLevel.isNullOrBlank()
    }

    /**
     * Preserves primary model failure trace even when a fallback model succeeds,
     * so debug diagnostics always show why gemini-4-hydrogen was skipped.
     */
    fun formatDiagnostic(
        usedModel: String,
        primaryModel: String,
        thinkLevel: String?,
        failedTraces: List<String>
    ): String {
        val cleanUsed = usedModel.substringAfterLast("/").removeSuffix(":free")
        val thinkSuffix = if (!thinkLevel.isNullOrBlank()) " ($thinkLevel)" else ""
        return if (failedTraces.isEmpty() && cleanUsed == primaryModel) {
            "$cleanUsed$thinkSuffix · OK"
        } else if (failedTraces.isEmpty()) {
            "$cleanUsed · OK"
        } else {
            "$cleanUsed (fallback) · skipped: ${failedTraces.joinToString(" | ")}".take(320)
        }
    }
}
