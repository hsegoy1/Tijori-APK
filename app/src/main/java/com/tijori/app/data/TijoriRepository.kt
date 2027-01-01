package com.tijori.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Telephony
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.google.gson.Gson
import com.tijori.app.widget.WidgetUpdater
import com.tijori.app.worker.ReceiptScanWorker
import com.tijori.app.worker.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.max
import kotlin.math.round

class TijoriRepository(private val appContext: Context) {
    val db = LocalDb(appContext)
    val security = SecurityManager(db)
    private val gson = Gson()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightClassifyIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val inFlightMerchantKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    private val _rentLedger = MutableStateFlow(RentLedger())
    val rentLedger: StateFlow<RentLedger> = _rentLedger.asStateFlow()

    private val _receipts = MutableStateFlow<List<QueuedReceipt>>(emptyList())
    val receipts: StateFlow<List<QueuedReceipt>> = _receipts.asStateFlow()

    private val _pendingSyncCount = MutableStateFlow(0)
    val pendingSyncCount: StateFlow<Int> = _pendingSyncCount.asStateFlow()

    private val _insights = MutableStateFlow<Map<String, AiInsightDoc>>(emptyMap())
    val insights: StateFlow<Map<String, AiInsightDoc>> = _insights.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _phraseRules = MutableStateFlow<Map<String, PhraseRule>>(emptyMap())
    val phraseRules: StateFlow<Map<String, PhraseRule>> = _phraseRules.asStateFlow()

    private val _analystV2Docs = MutableStateFlow<Map<String, AnalystV2Doc>>(emptyMap())
    val analystV2Docs: StateFlow<Map<String, AnalystV2Doc>> = _analystV2Docs.asStateFlow()

    private val _smsAlerts = MutableStateFlow<List<ParsedSmsAlert>>(emptyList())
    val smsAlerts: StateFlow<List<ParsedSmsAlert>> = _smsAlerts.asStateFlow()

    private val _hygieneItems = MutableStateFlow<List<AiCleanupItem>>(emptyList())
    val hygieneItems: StateFlow<List<AiCleanupItem>> = _hygieneItems.asStateFlow()

    private val _recurringBills = MutableStateFlow<List<RecurringBill>>(RecurringBillsEngine.defaultBills())
    val recurringBills: StateFlow<List<RecurringBill>> = _recurringBills.asStateFlow()

    private val _monthlySavingsGoal = MutableStateFlow(0.0)
    val monthlySavingsGoal: StateFlow<Double> = _monthlySavingsGoal.asStateFlow()

    private val _caReports = MutableStateFlow<Map<String, CaReportDoc>>(emptyMap())
    val caReports: StateFlow<Map<String, CaReportDoc>> = _caReports.asStateFlow()

    private val _savedStatementBatch = MutableStateFlow<SavedStatementBatch?>(null)
    val savedStatementBatch: StateFlow<SavedStatementBatch?> = _savedStatementBatch.asStateFlow()

    private val _smsAiProposals = MutableStateFlow<List<AiDetectiveProposal>>(emptyList())
    val smsAiProposals: StateFlow<List<AiDetectiveProposal>> = _smsAiProposals.asStateFlow()

    private val _caArchive = MutableStateFlow<List<CaReportDoc>>(emptyList())
    val caArchive: StateFlow<List<CaReportDoc>> = _caArchive.asStateFlow()

    private val _merchantAliases = MutableStateFlow<Map<String, MerchantAlias>>(emptyMap())
    val merchantAliases: StateFlow<Map<String, MerchantAlias>> = _merchantAliases.asStateFlow()

    private val _watermarks = MutableStateFlow<Map<String, AccountWatermark>>(emptyMap())
    val watermarks: StateFlow<Map<String, AccountWatermark>> = _watermarks.asStateFlow()

    private val _apiKeys = MutableStateFlow<List<ApiKeyEntry>>(emptyList())
    val apiKeys: StateFlow<List<ApiKeyEntry>> = _apiKeys.asStateFlow()

    private val routerPrefs by lazy {
        appContext.getSharedPreferences("tijori_ai_router", Context.MODE_PRIVATE)
    }

    init {
        try {
            routerPrefs.getString("router_state_v1", null)?.let { saved ->
                AiModelRouter.importPersistentStateJson(saved)
            }
            AiModelRouter.attachPersistenceListener { json ->
                try { routerPrefs.edit().putString("router_state_v1", json).apply() } catch (ignored: Exception) {}
            }
        } catch (ignored: Exception) {}
        loadAndApplyApiKeys()
        reloadFromLocal()
    }

    fun getApiKeysLocal(): List<ApiKeyEntry> {
        val raw = db.getKv("ai_api_keys_v2")
        if (!raw.isNullOrBlank()) {
            try {
                val arr = com.google.gson.JsonParser.parseString(raw).asJsonArray
                val list = arr.mapNotNull { el ->
                    if (!el.isJsonObject) return@mapNotNull null
                    val o = el.asJsonObject
                    val apiKey = o.get("apiKey")?.asString?.trim().orEmpty()
                    if (apiKey.isBlank()) return@mapNotNull null
                    ApiKeyEntry(
                        id = o.get("id")?.asString?.takeIf { it.isNotBlank() } ?: "key_${apiKey.hashCode()}",
                        label = o.get("label")?.asString?.takeIf { it.isNotBlank() } ?: "API Key",
                        provider = ApiProvider.fromRaw(o.get("provider")?.asString),
                        apiKey = apiKey,
                        enabled = try { o.get("enabled")?.asBoolean != false } catch (ignored: Exception) { true }
                    )
                }
                if (list.isNotEmpty()) return list
            } catch (ignored: Exception) {}
        }
        // Seamless one-time migration from legacy fixed key slots
        val rawGemini = db.getKv("user_gemini_keys").orEmpty().lines().map { it.trim() }.filter { it.isNotBlank() }
        val orKey = db.getKv("user_openrouter_key").orEmpty()
        val kGemini = db.getKv("kitchen_gemini_keys").orEmpty().lines().map { it.trim() }.filter { it.isNotBlank() }
        val kOr = db.getKv("kitchen_openrouter_key").orEmpty()
        val migrated = AiModelRouter.migrateLegacyKeysToEntries(rawGemini, orKey, kGemini, kOr)
        if (migrated.isNotEmpty()) {
            db.putKv("ai_api_keys_v2", gson.toJson(migrated))
        }
        return migrated
    }

    fun loadAndApplyApiKeys() {
        val list = getApiKeysLocal()
        _apiKeys.value = list
        AiClient.configureApiKeys(list)
    }

    fun saveApiKeysToFirebase(entries: List<ApiKeyEntry>) {
        val clean = entries
            .map { e ->
                e.copy(
                    id = e.id.ifBlank { "key_${System.currentTimeMillis()}_${e.apiKey.hashCode()}" },
                    label = e.label.trim().ifBlank { "${e.provider.displayName} Key" },
                    apiKey = e.apiKey.trim()
                )
            }
            .filter { it.apiKey.isNotBlank() }
        val nowIso = Instant.now().toString()
        db.putKv("ai_api_keys_v2", gson.toJson(clean))
        // Keep legacy kv mirrors synced for compatibility
        val gemKeys = AiModelRouter.poolEnabledKeysByProvider(clean, ApiProvider.GEMINI)
        val orKey = AiModelRouter.poolEnabledKeysByProvider(clean, ApiProvider.OPENROUTER).firstOrNull().orEmpty()
        db.putKv("user_gemini_keys", gemKeys.joinToString("\n"))
        db.putKv("user_openrouter_key", orKey)
        db.putKv("ai_keys_updated_at", nowIso)
        _apiKeys.value = clean
        AiClient.configureApiKeys(clean)

        val vault = FirestoreRestClient.RemoteAiKeyVault(
            apiKeys = clean,
            googleKeys = gemKeys,
            openRouterKey = orKey,
            updatedAt = nowIso
        )
        db.enqueueSyncOp("SAVE_AI_KEYS", "ai_keys", gson.toJson(vault))
        reloadFromLocal()
        scheduleBackgroundSync()
    }

    fun addOrUpdateApiKey(entry: ApiKeyEntry) {
        val cur = getApiKeysLocal().toMutableList()
        val id = entry.id.ifBlank { "key_${System.currentTimeMillis()}" }
        val normalized = entry.copy(id = id, apiKey = entry.apiKey.trim(), label = entry.label.trim().ifBlank { "${entry.provider.displayName} Key" })
        val idx = cur.indexOfFirst { it.id == id }
        if (idx >= 0) cur[idx] = normalized else cur.add(normalized)
        saveApiKeysToFirebase(cur)
    }

    fun deleteApiKey(id: String) {
        val next = getApiKeysLocal().filterNot { it.id == id }
        saveApiKeysToFirebase(next)
    }

    fun toggleApiKeyEnabled(id: String) {
        val next = getApiKeysLocal().map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        saveApiKeysToFirebase(next)
    }

    fun getUserGeminiKeysRaw(): String = db.getKv("user_gemini_keys").orEmpty()
    fun getUserOpenRouterKey(): String = db.getKv("user_openrouter_key").orEmpty()

    fun saveApiKeys(geminiMultiline: String, openRouterKey: String) {
        val migrated = AiModelRouter.migrateLegacyKeysToEntries(
            geminiMultiline.lines().map { it.trim() }.filter { it.isNotBlank() },
            openRouterKey.trim()
        )
        saveApiKeysToFirebase(migrated)
    }

    fun getNoSpendDates(): Set<String> {
        val raw = db.getKv("no_spend_dates").orEmpty()
        return raw.split(",").map { it.trim() }.filter { it.length == 10 }.toSet()
    }

    fun markNoSpendToday() {
        val today = todayIso()
        val updated = (getNoSpendDates() + today).sorted().takeLast(60)
        db.putKv("no_spend_dates", updated.joinToString(","))
        reloadFromLocal()
    }

    fun getWidgetCycleIndex(): Int = db.getKv("widget_cycle_idx")?.toIntOrNull() ?: 0

    fun bumpWidgetCycleIndex() {
        val next = (getWidgetCycleIndex() + 1) % 5
        db.putKv("widget_cycle_idx", next.toString())
        reloadFromLocal()
    }

    fun reloadFromLocal() {
        val list = db.getAllEntries()
        _entries.value = list
        _rentLedger.value = db.loadRentLedger() ?: seedLocalRentLedger(list)
        _receipts.value = db.getAllReceipts()
        _pendingSyncCount.value = db.getPendingSyncOps().size
        val insMap = mutableMapOf<String, AiInsightDoc>()
        for (p in listOf("daily", "weekly", "monthly")) {
            db.loadInsight(p)?.let { insMap[p] = it }
        }
        _insights.value = insMap
        _phraseRules.value = db.getAllPhraseRules()
        val v2Map = mutableMapOf<String, AnalystV2Doc>()
        for (p in listOf("daily", "weekly", "monthly")) {
            loadAnalystV2Local(p)?.let { v2Map[p] = it }
        }
        _analystV2Docs.value = v2Map
        _smsAlerts.value = loadSmsAlertsLocal()
        _hygieneItems.value = loadHygieneItemsLocal()
        _recurringBills.value = loadRecurringBillsLocal()
        _monthlySavingsGoal.value = getMonthlySavingsGoal()
        val caMap = mutableMapOf<String, CaReportDoc>()
        for (p in listOf("daily", "weekly", "monthly")) {
            loadCaReportLocal(p)?.let { caMap[p] = it }
        }
        _caReports.value = caMap
        _savedStatementBatch.value = loadSavedStatementBatchLocal()
        _smsAiProposals.value = loadSmsAiProposalsLocal()
        _caArchive.value = loadCaArchiveLocal()
        _merchantAliases.value = loadMerchantAliasesLocal()
        _watermarks.value = loadWatermarksLocal()
        WidgetUpdater.updateAll(appContext, list, _rentLedger.value, _pendingSyncCount.value, _receipts.value, insMap)
    }

    private fun reloadEntriesAndAlertsOnly(updateWidgets: Boolean = true) {
        val list = db.getAllEntries()
        _entries.value = list
        _rentLedger.value = db.loadRentLedger() ?: _rentLedger.value
        _receipts.value = db.getAllReceipts()
        _pendingSyncCount.value = db.getPendingSyncOps().size
        _smsAlerts.value = loadSmsAlertsLocal()
        if (updateWidgets) {
            WidgetUpdater.updateAll(appContext, list, _rentLedger.value, _pendingSyncCount.value, _receipts.value, _insights.value)
        }
    }

    private fun reloadHygieneOnly() {
        _hygieneItems.value = loadHygieneItemsLocal()
    }

    private fun reloadBillsOnly() {
        _recurringBills.value = loadRecurringBillsLocal()
        _monthlySavingsGoal.value = getMonthlySavingsGoal()
    }

    private fun seedLocalRentLedger(list: List<Entry>): RentLedger {
        val re = Regex("rent[^—\\n]*—\\s*([A-Za-z]+)\\s+(\\d{4})", RegexOption.IGNORE_CASE)
        val months = mutableMapOf<String, Double>()
        var earliest: Int? = null
        for (e in list) {
            val m = re.find(e.note) ?: continue
            val mi = NepaliCalendar.MONTHS.indexOfFirst { it.equals(m.groupValues[1], ignoreCase = true) }
            if (mi < 0) continue
            val yr = m.groupValues[2].toIntOrNull() ?: continue
            val a = NepaliCalendar.absKey(yr, mi)
            months[a.toString()] = (months[a.toString()] ?: 0.0) + e.amount
            if (earliest == null || a < earliest) earliest = a
        }
        return RentLedger(
            monthlyRent = 0.0,
            startKey = earliest ?: NepaliCalendar.billableAbs(),
            months = months,
            rentHistory = emptyList(),
            updatedAt = Instant.now().toString()
        )
    }

    fun classifyEntryOffline(entry: Entry): Entry {
        // Description-driven ATM withdrawal detection (e.g. "ATM", "ATM withdrawal 5000")
        if (entry.type == "expense" && AtmCashEngine.isAtmWithdrawalDescription(entry.note)) {
            return entry.copy(
                type = AtmCashEngine.TYPE_ATM_WITHDRAWAL,
                account = "Bank",
                category = "Home and bills",
                subcategory = "Household",
                categoryId = "home_bills.household",
                catSource = CatSource.WORDLIST.name,
                catSure = true,
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                aiState = AiState.NONE,
                aiFingerprint = ""
            )
        }
        if (entry.type != "expense" && entry.type != "split") return entry

        // Description-driven ATM cash spend: standalone word "cash" routes to ATM Cash envelope (no Bank double-deduct!)
        val isCashSpend = AtmCashEngine.isStandaloneCashDescription(entry.note)
        val effectiveAccount = if (isCashSpend) AtmCashEngine.ACCOUNT_ATM_CASH else entry.account
        val noteForCat = if (isCashSpend) AtmCashEngine.stripCashWordForClassification(entry.note) else entry.note
        val entryWithAcc = entry.copy(account = effectiveAccount)

        // Preserve caller-verified AI_FINAL / USER_LOCKED entries (e.g. multi-expense dump, screenshot confirm, bank fees)
        if (entryWithAcc.isAiFinalizedForCurrentContent()) {
            return entryWithAcc
        }

        val curSrc = CatSource.fromString(entryWithAcc.catSource)
        if (curSrc == CatSource.USER) {
            val cid = entryWithAcc.categoryId ?: CategoryEngine.findIdByDisplay(entryWithAcc.category, entryWithAcc.subcategory)
            val def = CategoryEngine.defById(cid)
            val norm = CategoryEngine.normalizePhrase(noteForCat)
            if (norm.key.isNotBlank() && def.id != "unsorted") {
                val rule = PhraseRule(
                    phraseKey = norm.key,
                    categoryId = def.id,
                    tags = entryWithAcc.tags,
                    source = CatSource.USER_RULE.name,
                    hits = 1,
                    updatedAt = System.currentTimeMillis()
                )
                db.upsertPhraseRule(rule)
                db.enqueueSyncOp("UPSERT_PHRASE_RULE", rule.phraseKey, gson.toJson(rule))
            }
            val finalized = entryWithAcc.copy(
                category = def.group,
                subcategory = def.sub,
                categoryId = def.id,
                catSource = if (def.id == "unsorted") CatSource.PENDING_LLM.name else CatSource.USER.name,
                catSure = def.id != "unsorted",
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION
            )
            return if (def.id != "unsorted") {
                finalized.copy(aiState = AiState.USER_LOCKED, aiFingerprint = finalized.currentAiFingerprint())
            } else {
                finalized.copy(aiState = AiState.PENDING, aiFingerprint = "")
            }
        }
        val norm = CategoryEngine.normalizePhrase(noteForCat)
        val rules = db.getAllPhraseRules()
        val ftsIds = db.searchFtsCandidateIds(norm.tokens)
        val allEntries = _entries.value
        val candidates = if (ftsIds.isNotEmpty()) allEntries.filter { it.id in ftsIds } else allEntries
        val result = CategoryEngine.classifyOffline(noteForCat, rules, candidates)
        result.matchedRuleKey?.let { db.incrementPhraseRuleHit(it) }

        val mapped = entryWithAcc.copy(
            category = result.group,
            subcategory = result.sub,
            categoryId = result.categoryId,
            catSource = result.source.name,
            catSure = result.sure,
            tags = result.tags,
            legacyCategory = entryWithAcc.legacyCategory ?: "${entryWithAcc.category} / ${entryWithAcc.subcategory}",
            taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
            isMixed = result.isMixed
        )
        // Only a USER_RULE match immediately settles offline as AI_FINAL (0 API calls);
        // otherwise save as PENDING and trigger instant background gemini-3.5-flash-lite call!
        return if (result.source == CatSource.USER_RULE && result.categoryId != "unsorted") {
            mapped.copy(aiState = AiState.AI_FINAL, aiFingerprint = mapped.currentAiFingerprint())
        } else {
            mapped.copy(aiState = AiState.PENDING, aiFingerprint = "")
        }
    }

    private fun triggerInstantClassifyAsync(entry: Entry) {
        if (entry.type != "expense" && entry.type != "split") return
        if (entry.note.isBlank()) return
        if (entry.aiState == AiState.USER_LOCKED || entry.isAiFinalizedForCurrentContent()) return
        if (!AiClient.hasAnyApiKey()) return
        if (!inFlightClassifyIds.add(entry.id)) return
        bgScope.launch {
            try {
                val res = AiClient.classifySingleEntry(
                    entryId = entry.id,
                    note = entry.note,
                    amount = if (entry.type == "split") (entry.totalAmount ?: entry.amount) else entry.amount,
                    account = entry.account,
                    date = entry.date
                ) ?: return@launch
                // Re-read latest entry to guarantee we NEVER overwrite a user lock or newer edit!
                val latest = db.getAllEntries().find { it.id == entry.id } ?: return@launch
                if (latest.aiState == AiState.USER_LOCKED || latest.isAiFinalizedForCurrentContent()) return@launch
                if (latest.currentAiFingerprint() != entry.currentAiFingerprint()) return@launch
                if (CatSource.fromString(latest.catSource) == CatSource.USER) return@launch

                val def = CategoryEngine.defById(res.categoryId)
                val confident = res.sure && def.id != "unsorted"
                val mergedTags = (latest.tags + res.tags).filter { it in CategoryEngine.ALLOWED_CLASSIFIER_TAGS }.distinct()
                val updated = latest.copy(
                    category = def.group,
                    subcategory = def.sub,
                    categoryId = def.id,
                    catSource = CatSource.LLM.name,
                    catSure = confident,
                    tags = mergedTags,
                    taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                    aiState = if (confident) AiState.AI_FINAL else AiState.PENDING,
                    aiFingerprint = if (confident) latest.currentAiFingerprint() else "",
                    syncStatus = "PENDING"
                )
                db.upsertEntry(updated)
                db.enqueueSyncOp("UPSERT_ENTRY", updated.id, gson.toJson(updated))
                if (confident) {
                    markEntryAiFinalized(updated.id, updated.note)
                    val normKey = CategoryEngine.normalizePhrase(updated.note).key
                    if (normKey.isNotBlank()) {
                        val rule = PhraseRule(
                            phraseKey = normKey,
                            categoryId = def.id,
                            tags = mergedTags,
                            source = CatSource.LLM.name,
                            hits = 1,
                            updatedAt = System.currentTimeMillis()
                        )
                        db.upsertPhraseRule(rule)
                        db.enqueueSyncOp("UPSERT_PHRASE_RULE", rule.phraseKey, gson.toJson(rule))
                    }
                }
                reloadEntriesAndAlertsOnly(updateWidgets = false)
                scheduleBackgroundSync()
            } catch (ignored: Exception) {
            } finally {
                inFlightClassifyIds.remove(entry.id)
            }
        }
    }

    fun addEntryOfflineFirst(entry: Entry) {
        val prepared = classifyEntryOffline(entry)
        val pending = prepared.copy(syncStatus = "PENDING")
        db.upsertEntry(pending)
        db.enqueueSyncOp("UPSERT_ENTRY", pending.id, gson.toJson(pending))
        if (pending.isAiFinalizedForCurrentContent()) {
            markEntryAiFinalized(pending.id, pending.note)
        } else if (pending.aiState == AiState.PENDING) {
            triggerInstantClassifyAsync(pending)
        }
        autoMatchSmsAlertsWithEntry(pending)
        reloadEntriesAndAlertsOnly()
        scheduleBackgroundSync()
    }

    fun addEntriesOfflineFirst(list: List<Entry>) {
        val preparedList = mutableListOf<Entry>()
        for (e in list) {
            val prepared = classifyEntryOffline(e)
            val pending = prepared.copy(syncStatus = "PENDING")
            db.upsertEntry(pending)
            db.enqueueSyncOp("UPSERT_ENTRY", pending.id, gson.toJson(pending))
            if (pending.isAiFinalizedForCurrentContent()) {
                markEntryAiFinalized(pending.id, pending.note)
            } else if (pending.aiState == AiState.PENDING) {
                triggerInstantClassifyAsync(pending)
            }
            preparedList.add(pending)
        }
        for (p in FinanceEngine.dedupeSplitGroups(preparedList)) {
            autoMatchSmsAlertsWithEntry(p)
        }
        reloadEntriesAndAlertsOnly()
        scheduleBackgroundSync()
    }

    fun updateEntryOfflineFirst(entry: Entry) {
        val prev = _entries.value.find { it.id == entry.id }
        val isExp = entry.type == "expense" || entry.type == "split"
        val prevLocked = prev != null && (AiState.normalize(prev.aiState) == AiState.USER_LOCKED || CatSource.fromString(prev.catSource) == CatSource.USER)
        val manualPickNow = CatSource.fromString(entry.catSource) == CatSource.USER && !CategoryBatchClassifier.isUnsortedEntry(entry)
        val contentChanged = prev != null && prev.currentAiFingerprint() != entry.currentAiFingerprint()
        val isUnsorted = CategoryBatchClassifier.isUnsortedEntry(entry)

        val prepared = when {
            !isExp -> entry
            manualPickNow -> {
                val cid = entry.categoryId ?: CategoryEngine.findIdByDisplay(entry.category, entry.subcategory)
                val def = CategoryEngine.defById(cid)
                val norm = CategoryEngine.normalizePhrase(entry.note)
                if (norm.key.isNotBlank() && def.id != "unsorted") {
                    val rule = PhraseRule(
                        phraseKey = norm.key,
                        categoryId = def.id,
                        tags = entry.tags,
                        source = CatSource.USER_RULE.name,
                        hits = (db.getAllPhraseRules()[norm.key]?.hits ?: 0) + 1,
                        updatedAt = System.currentTimeMillis()
                    )
                    db.upsertPhraseRule(rule)
                    db.enqueueSyncOp("UPSERT_PHRASE_RULE", rule.phraseKey, gson.toJson(rule))
                }
                entry.copy(
                    category = def.group,
                    subcategory = def.sub,
                    categoryId = def.id,
                    catSource = CatSource.USER.name,
                    catSure = true,
                    taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                    aiState = AiState.USER_LOCKED,
                    aiFingerprint = entry.currentAiFingerprint()
                )
            }
            prevLocked -> {
                // Never auto-unlock USER_LOCKED entries even if note or amount changes!
                entry.copy(
                    aiState = AiState.USER_LOCKED,
                    aiFingerprint = prev!!.aiFingerprint.ifBlank { entry.currentAiFingerprint() }
                )
            }
            prev != null && AiState.normalize(prev.aiState) == AiState.AI_FINAL && contentChanged -> {
                // Editing note or amount on an AI_FINAL entry unlocks it for one fresh re-evaluation
                classifyEntryOffline(entry.copy(catSource = null, catSure = false, aiState = AiState.PENDING, aiFingerprint = ""))
            }
            isUnsorted -> {
                classifyEntryOffline(entry.copy(catSource = null, catSure = false, aiState = AiState.PENDING, aiFingerprint = ""))
            }
            else -> entry
        }
        val pending = prepared.copy(syncStatus = "PENDING")
        db.upsertEntry(pending)
        db.enqueueSyncOp("UPSERT_ENTRY", pending.id, gson.toJson(pending))
        if (isExp && pending.isAiFinalizedForCurrentContent()) {
            markEntryAiFinalized(pending.id, pending.note)
        } else if (isExp && pending.aiState == AiState.PENDING) {
            triggerInstantClassifyAsync(pending)
        }
        reloadEntriesAndAlertsOnly()
        scheduleBackgroundSync()
    }

    fun deleteEntryOfflineFirst(id: String): Entry? {
        val existing = _entries.value.find { it.id == id }
        db.deleteEntryById(id)
        db.enqueueSyncOp("DELETE_ENTRY", id, "{}")

        if (existing != null && existing.type == "expense" && !existing.rentAllocation.isNullOrEmpty()) {
            val cur = db.loadRentLedger() ?: _rentLedger.value
            val nextMonths = cur.months.toMutableMap()
            for (p in existing.rentAllocation) {
                val k = p.a.toString()
                val left = max(0.0, (nextMonths[k] ?: 0.0) - p.put)
                if (left > 0.5) nextMonths[k] = left else nextMonths.remove(k)
            }
            val updated = cur.copy(months = nextMonths, updatedAt = Instant.now().toString())
            db.saveRentLedger(updated)
            db.enqueueSyncOp("SAVE_RENT", "current", gson.toJson(updated))
        }
        reloadEntriesAndAlertsOnly()
        scheduleBackgroundSync()
        return existing
    }

    fun restoreEntryOfflineFirst(entry: Entry) {
        val restored = entry.copy(syncStatus = "PENDING")
        db.upsertEntry(restored)
        db.enqueueSyncOp("UPSERT_ENTRY", restored.id, gson.toJson(restored))
        if (restored.type == "expense" && !restored.rentAllocation.isNullOrEmpty()) {
            val cur = db.loadRentLedger() ?: _rentLedger.value
            val next = NepaliCalendar.applyRentPlan(cur, restored.rentAllocation)
            db.saveRentLedger(next)
            db.enqueueSyncOp("SAVE_RENT", "current", gson.toJson(next))
        }
        reloadEntriesAndAlertsOnly()
        scheduleBackgroundSync()
    }

    fun saveRentLedgerOfflineFirst(ledger: RentLedger) {
        val updated = ledger.copy(updatedAt = Instant.now().toString())
        db.saveRentLedger(updated)
        db.enqueueSyncOp("SAVE_RENT", "current", gson.toJson(updated))
        reloadFromLocal()
        scheduleBackgroundSync()
    }

    fun payRentOfflineFirst(anchorAbs: Int, amount: Double, account: String): Int {
        val ledger = _rentLedger.value
        val alloc = NepaliCalendar.allocateRentPayment(ledger, anchorAbs, amount, _entries.value)
        if (alloc.plan.isEmpty()) return 0
        val nextLedger = NepaliCalendar.applyRentPlan(ledger, alloc.plan)
        db.saveRentLedger(nextLedger)
        db.enqueueSyncOp("SAVE_RENT", "current", gson.toJson(nextLedger))

        val labels = alloc.plan.joinToString(" + ") { NepaliCalendar.absToLabel(it.a) }
        val suffix = if (alloc.plan.size > 1) " (incl. advance)" else ""
        val entry = Entry(
            id = System.currentTimeMillis().toString(),
            date = todayIso(),
            type = "expense",
            amount = amount,
            category = "Housing & Utilities",
            subcategory = "Rent",
            account = account,
            note = "Rent — $labels$suffix",
            rentAllocation = alloc.plan,
            syncStatus = "PENDING"
        )
        db.upsertEntry(entry)
        db.enqueueSyncOp("UPSERT_ENTRY", entry.id, gson.toJson(entry))
        reloadFromLocal()
        scheduleBackgroundSync()
        return alloc.plan.size
    }

    fun enqueueOfflineReceipt(imagePath: String): QueuedReceipt {
        val r = QueuedReceipt(
            id = "rcpt_${System.currentTimeMillis()}",
            imagePath = imagePath,
            status = "PENDING",
            createdAt = System.currentTimeMillis(),
            date = todayIso()
        )
        db.upsertReceipt(r)
        reloadFromLocal()
        scheduleReceiptScanner()
        return r
    }

    fun retryFailedReceipt(id: String) {
        val cur = _receipts.value.find { it.id == id } ?: return
        db.upsertReceipt(cur.copy(status = "PENDING", errorMsg = ""))
        reloadFromLocal()
        scheduleReceiptScanner()
    }

    fun discardReceipt(id: String) {
        val cur = _receipts.value.find { it.id == id }
        if (cur != null) {
            try { File(cur.imagePath).delete() } catch (ignored: Exception) {}
        }
        db.deleteReceipt(id)
        reloadFromLocal()
    }

    fun commitReviewedReceipt(
        receiptId: String,
        items: List<QueuedReceiptItem>,
        account: String,
        extraNote: String,
        splitPerson: String?,
        yourShare: Double?,
        targetMainEntryId: String? = null
    ) {
        val valid = ReceiptMath.reconcileFinalItemPrices(items, 0.0)
            .filter { it.amount > 0.0 && it.note.isNotBlank() }
        if (valid.isEmpty()) return
        val baseId = System.currentTimeMillis()
        val lineItems = valid.mapIndexed { idx, it ->
            EntryLineItem(
                id = "${baseId}_b$idx",
                note = it.note.trim(),
                amount = it.amount,
                category = it.category,
                subcategory = it.subcategory,
                categoryId = CategoryEngine.findIdByDisplay(it.category, it.subcategory)
            )
        }

        val existingMain = targetMainEntryId?.let { id -> _entries.value.find { it.id == id } }
        if (existingMain != null) {
            val merged = ReceiptMath.mergeBranchesIntoMain(existingMain, lineItems, newAccount = account)
            updateEntryOfflineFirst(merged)
            discardReceipt(receiptId)
            return
        }

        val total = round(lineItems.sumOf { it.amount } * 100.0) / 100.0
        val primary = lineItems.maxByOrNull { it.amount } ?: lineItems.first()
        val distinctCats = lineItems.map { it.category }.distinct()
        val mainTitle = extraNote.trim().ifBlank {
            if (lineItems.size == 1) lineItems.first().note
            else "${lineItems.first().note} + ${lineItems.size - 1} more"
        }

        val entry = if (!splitPerson.isNullOrBlank()) {
            val myShare = (yourShare ?: (total / 2.0)).coerceIn(0.0, total)
            val theirShare = max(0.0, total - myShare)
            Entry(
                id = baseId.toString(),
                date = valid.first().date,
                type = "split",
                amount = myShare,
                totalAmount = total,
                category = primary.category,
                subcategory = primary.subcategory,
                categoryId = primary.categoryId,
                catSource = CatSource.USER.name,
                catSure = true,
                account = account,
                person = splitPerson.trim(),
                personShare = theirShare,
                splitGroupId = "sg$baseId",
                note = mainTitle,
                isMixed = distinctCats.size > 1,
                lineItems = lineItems.takeIf { it.size > 1 || extraNote.isNotBlank() },
                syncStatus = "PENDING"
            )
        } else {
            Entry(
                id = baseId.toString(),
                date = valid.first().date,
                type = "expense",
                amount = total,
                category = primary.category,
                subcategory = primary.subcategory,
                categoryId = primary.categoryId,
                catSource = CatSource.USER.name,
                catSure = true,
                account = account,
                note = mainTitle,
                isMixed = distinctCats.size > 1,
                lineItems = lineItems,
                syncStatus = "PENDING"
            )
        }
        addEntryOfflineFirst(entry)
        discardReceipt(receiptId)
    }

    fun scheduleBackgroundSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(appContext)
            .enqueueUniqueWork("tijori_sync_now", ExistingWorkPolicy.REPLACE, req)
    }

    fun scheduleReceiptScanner() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = OneTimeWorkRequestBuilder<ReceiptScanWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(appContext)
            .enqueueUniqueWork("tijori_receipt_scan", ExistingWorkPolicy.REPLACE, req)
    }

    suspend fun syncWithFirestoreNow(): Result<Int> = withContext(Dispatchers.IO) {
        _isSyncing.value = true
        try {
            val ops = db.getPendingSyncOps()
            val blockedKeys = HashSet<String>()
            for (op in ops) {
                val recordKey = when (op.opType) {
                    "UPSERT_ENTRY", "DELETE_ENTRY" -> "entry:${op.docId}"
                    else -> "${op.opType}:${op.docId}"
                }
                if (recordKey in blockedKeys) continue
                try {
                    when (op.opType) {
                        "UPSERT_ENTRY" -> {
                            val e = gson.fromJson(op.payloadJson, Entry::class.java)
                            FirestoreRestClient.upsertEntry(e)
                            db.markEntrySynced(e.id)
                        }
                        "DELETE_ENTRY" -> {
                            FirestoreRestClient.deleteEntry(op.docId)
                        }
                        "SAVE_RENT" -> {
                            val l = gson.fromJson(op.payloadJson, RentLedger::class.java)
                            FirestoreRestClient.saveRentLedger(l)
                        }
                        "UPSERT_PHRASE_RULE" -> {
                            val pr = gson.fromJson(op.payloadJson, PhraseRule::class.java)
                            FirestoreRestClient.upsertPhraseRule(pr)
                        }
                        "SAVE_AI_KEYS" -> {
                            val v = gson.fromJson(op.payloadJson, FirestoreRestClient.RemoteAiKeyVault::class.java)
                            FirestoreRestClient.saveAiKeyVault(v)
                        }
                        "SAVE_CA_ARCHIVE" -> {
                            FirestoreRestClient.saveCaReportArchive(op.docId, op.payloadJson)
                        }
                        "SAVE_MERCHANT_ALIASES" -> {
                            FirestoreRestClient.saveConfigBlob("merchant_aliases", op.payloadJson)
                        }
                        "SAVE_WATERMARKS" -> {
                            FirestoreRestClient.saveConfigBlob("tally_watermarks", op.payloadJson)
                        }
                    }
                    db.deleteSyncOp(op.opId)
                } catch (ignored: Exception) {
                    blockedKeys.add(recordKey)
                }
            }

            // One-time backfill: re-upload existing local entries so Firestore receives v2 category metadata
            if (db.getKv("v2_8_meta_reuploaded") != "1" && blockedKeys.isEmpty()) {
                try {
                    val locals = db.getAllEntries()
                    var allOk = true
                    for (loc in locals) {
                        try {
                            FirestoreRestClient.upsertEntry(loc.copy(syncStatus = "SYNCED"))
                        } catch (ignored: Exception) {
                            allOk = false
                            break
                        }
                    }
                    if (allOk) db.putKv("v2_8_meta_reuploaded", "1")
                } catch (ignored: Exception) {}
            }

            val remoteEntries = FirestoreRestClient.fetchEntries()
            db.mergeRemoteEntries(remoteEntries)

            try {
                val remoteRules = FirestoreRestClient.fetchPhraseRules()
                if (remoteRules.isNotEmpty()) db.mergeRemotePhraseRules(remoteRules)
            } catch (ignored: Exception) {}

            try {
                val remoteVault = FirestoreRestClient.fetchAiKeyVault()
                if (remoteVault != null) {
                    val localUpdated = db.getKv("ai_keys_updated_at").orEmpty()
                    val localEmpty = getApiKeysLocal().isEmpty()
                    if (localEmpty || remoteVault.updatedAt > localUpdated) {
                        val mergedList = remoteVault.apiKeys.ifEmpty {
                            AiModelRouter.migrateLegacyKeysToEntries(
                                remoteVault.googleKeys,
                                remoteVault.openRouterKey,
                                remoteVault.kitchenGeminiKeys,
                                remoteVault.kitchenOpenRouterKey
                            )
                        }
                        if (mergedList.isNotEmpty()) {
                            db.putKv("ai_api_keys_v2", gson.toJson(mergedList))
                        }
                        if (remoteVault.googleKeys.isNotEmpty()) {
                            db.putKv("user_gemini_keys", remoteVault.googleKeys.joinToString("\n"))
                        }
                        if (remoteVault.openRouterKey.isNotBlank()) {
                            db.putKv("user_openrouter_key", remoteVault.openRouterKey)
                        }
                        if (remoteVault.kitchenGeminiKeys.isNotEmpty()) {
                            db.putKv("kitchen_gemini_keys", remoteVault.kitchenGeminiKeys.joinToString("\n"))
                        }
                        if (remoteVault.kitchenOpenRouterKey.isNotBlank()) {
                            db.putKv("kitchen_openrouter_key", remoteVault.kitchenOpenRouterKey)
                        }
                        if (remoteVault.updatedAt.isNotBlank()) {
                            db.putKv("ai_keys_updated_at", remoteVault.updatedAt)
                        }
                        loadAndApplyApiKeys()
                    }
                }
            } catch (ignored: Exception) {}

            try {
                val remoteArchive = FirestoreRestClient.fetchCaReportArchive()
                if (remoteArchive.isNotEmpty()) mergeRemoteCaArchive(remoteArchive)
            } catch (ignored: Exception) {}

            try {
                val remoteAliases = FirestoreRestClient.fetchConfigBlob("merchant_aliases")
                if (remoteAliases != null && remoteAliases.second > db.getKv("merchant_aliases_updated_at").orEmpty()) {
                    db.putKv("merchant_aliases_json", remoteAliases.first)
                    db.putKv("merchant_aliases_updated_at", remoteAliases.second)
                }
            } catch (ignored: Exception) {}

            try {
                val remoteWm = FirestoreRestClient.fetchConfigBlob("tally_watermarks")
                if (remoteWm != null && remoteWm.second > db.getKv("tally_watermarks_updated_at").orEmpty()) {
                    db.putKv("tally_watermarks_json", remoteWm.first)
                    db.putKv("tally_watermarks_updated_at", remoteWm.second)
                }
            } catch (ignored: Exception) {}

            val remoteRent = FirestoreRestClient.fetchRentLedger()
            if (remoteRent != null) {
                db.saveRentLedger(remoteRent)
            }

            for (p in listOf("daily", "weekly", "monthly")) {
                try {
                    val localDoc = db.loadInsight(p)
                    val remoteDoc = FirestoreRestClient.fetchLatestInsight(p)
                    if (remoteDoc != null && (localDoc == null || remoteDoc.generatedAt > localDoc.generatedAt)) {
                        db.saveInsight(p, remoteDoc)
                    }
                } catch (ignored: Exception) {}
            }

            val summary = FinanceEngine.computeSummary(db.getAllEntries())
            FirestoreRestClient.updateWidgetSummary(summary)
            db.putKv("last_sync_ms", System.currentTimeMillis().toString())
            reloadFromLocal()
            Result.success(remoteEntries.size)
        } catch (e: Exception) {
            reloadFromLocal()
            Result.failure(e)
        } finally {
            _isSyncing.value = false
        }
    }

    suspend fun regenerateInsightNow(periodType: String): Result<CaReportDoc> = withContext(Dispatchers.IO) {
        try {
            try { runPendingCategoryBatchNow() } catch (ignored: Exception) {}
            val bundle = buildFactsForPeriod(periodType)
            val unmatchedSms = _smsAlerts.value.count { it.status == "UNMATCHED" }
            val bankFees = _savedStatementBatch.value?.statements
                ?.flatMap { it.rows }
                ?.filter { it.isBankFee }
                ?.sumOf { it.amount } ?: 0.0

            val priorArchive = loadCaArchiveLocal().filter { it.periodType == periodType || it.periodType == "monthly" }.take(3)
            val radar = getUpcoming14DayRadar()
            val doc = AiClient.generateCaReport(bundle, _entries.value, unmatchedSms, bankFees, priorArchive, radar.summaryLine)
            if (AiClient.lastAnalysisDiagnostic.isNotBlank()) {
                db.putKv("last_ai_diag", AiClient.lastAnalysisDiagnostic)
            }
            if (doc != null) {
                saveCaReportLocal(periodType, doc)
                archiveCaReportAndSync(doc)
                db.putKv("last_auto_${periodType}_key", currentPeriodCycleKey(periodType))
                db.putKv("last_auto_insight_at", Instant.now().toString())
                db.putKv("ca_pending_$periodType", "0")
                reloadFromLocal()
                Result.success(doc)
            } else {
                db.putKv("ca_pending_$periodType", "1")
                reloadFromLocal()
                Result.failure(RuntimeException(if (!AiClient.hasAnyApiKey()) AiClient.NO_KEYS_MSG else "AI busy — queued for off-peak retry (${AiClient.lastAnalysisDiagnostic})"))
            }
        } catch (e: Exception) {
            db.putKv("ca_pending_$periodType", "1")
            Result.failure(e)
        }
    }

    suspend fun runScheduledInsightsIfDue(): List<String> = withContext(Dispatchers.IO) {
        if (_entries.value.isEmpty()) return@withContext emptyList()
        val nowDate = LocalDate.now()
        val nowTime = LocalTime.now()
        val ran = mutableListOf<String>()

        val dailyKey = currentPeriodCycleKey("daily")
        val lastDaily = db.getKv("last_auto_daily_key")
        val existingDailyDay = loadCaReportLocal("daily")?.takeIf { !it.isOfflineFallback }?.asOfDate.orEmpty()
        val dailyDue = (nowTime.isAfter(LocalTime.of(20, 29)) && lastDaily != dailyKey && existingDailyDay != nowDate.toString()) ||
            (existingDailyDay.isBlank() || existingDailyDay < nowDate.minusDays(1).toString())
        if (dailyDue) {
            val res = regenerateInsightNow("daily")
            if (res.isSuccess) ran.add("daily")
        }

        val weeklyKey = currentPeriodCycleKey("weekly")
        val lastWeekly = db.getKv("last_auto_weekly_key")
        val existingWeekly = loadCaReportLocal("weekly")?.takeIf { !it.isOfflineFallback }
        val weeklyStale = existingWeekly == null || existingWeekly.asOfDate < nowDate.minusDays(7).toString()
        val weeklyDue = ((nowDate.dayOfWeek == DayOfWeek.SUNDAY && nowTime.isAfter(LocalTime.of(17, 59))) || weeklyStale) &&
            lastWeekly != weeklyKey
        if (weeklyDue) {
            val res = regenerateInsightNow("weekly")
            if (res.isSuccess) ran.add("weekly")
        }

        val monthlyKey = currentPeriodCycleKey("monthly")
        val lastMonthly = db.getKv("last_auto_monthly_key")
        val existingMonthly = loadCaReportLocal("monthly")?.takeIf { !it.isOfflineFallback }
        val monthlyMissing = existingMonthly == null || !existingMonthly.asOfDate.startsWith(nowDate.toString().take(7))
        val monthlyDue = ((nowDate.dayOfMonth == 1 || nowDate.dayOfMonth == 15) || monthlyMissing) &&
            lastMonthly != monthlyKey
        if (monthlyDue) {
            val res = regenerateInsightNow("monthly")
            if (res.isSuccess) ran.add("monthly")
        }

        ran
    }

    private fun currentPeriodCycleKey(periodType: String): String {
        val d = LocalDate.now()
        return when (periodType) {
            "weekly" -> {
                val wf = WeekFields.of(Locale.US)
                "${d.year}-W${d.get(wf.weekOfWeekBasedYear())}"
            }
            "monthly" -> {
                val half = if (d.dayOfMonth >= 15) "H2" else "H1"
                "${d.year}-${d.monthValue}-$half"
            }
            else -> d.toString()
        }
    }

    fun getLastAutoInsightTimestamp(): String = db.getKv("last_auto_insight_at").orEmpty()
    fun getLastAiDiagnostic(): String = db.getKv("last_ai_diag").orEmpty().ifBlank { AiClient.lastAnalysisDiagnostic }

    suspend fun runAiCommand(text: String): Result<AiChatActionResult> = withContext(Dispatchers.IO) {
        try {
            if (AiTakeoverEngine.shouldUseMultiExpenseAi(text) && !text.trim().endsWith("?")) {
                val multi = AiClient.parseMultiExpenseText(text, todayIso())
                if (!multi.isNullOrEmpty()) {
                    return@withContext Result.success(
                        AiChatActionResult(
                            type = if (multi.size == 1) "complete" else "multi",
                            message = if (multi.size == 1) "Ready to log" else "Found ${multi.size} items to check",
                            data = multi.singleOrNull(),
                            entries = if (multi.size > 1) multi else emptyList(),
                            model = "gemini-3.5-flash-lite"
                        )
                    )
                }
            }
            Result.success(AiClient.handleAiCommand(text, _entries.value, _rentLedger.value))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearAiChat() = AiClient.clearChatHistory()

    fun getPrivacyHidden(): Boolean = db.getKv("privacy_hidden") == "1"
    fun setPrivacyHidden(hidden: Boolean) {
        db.putKv("privacy_hidden", if (hidden) "1" else "0")
        reloadFromLocal()
    }

    fun exportCsvString(): String {
        val sb = StringBuilder("id,date,type,amount,totalAmount,category,subcategory,account,person,personShare,note\n")
        for (e in _entries.value) {
            fun esc(v: String): String {
                val q = '"'
                return if (v.contains(',') || v.contains(q) || v.contains('\n')) {
                    "$q${v.replace("\"", "\"\"")}$q"
                } else v
            }
            sb.append(
                listOf(
                    e.id, e.date, e.type, e.amount.toString(), e.totalAmount?.toString() ?: "",
                    esc(e.category), esc(e.subcategory), esc(e.account), esc(e.person),
                    e.personShare?.toString() ?: "", esc(e.note)
                ).joinToString(",")
            ).append('\n')
        }
        return sb.toString()
    }

    fun exportJsonString(): String {
        return gson.toJson(
            mapOf(
                "exportedAt" to Instant.now().toString(),
                "rentLedger" to _rentLedger.value,
                "entries" to _entries.value
            )
        )
    }


    // ═══════════════════════════════════════════════════════════════
    // STAGE 3: OFFLINE CATEGORIZATION, CORRECTION CHIP & RE-SORT
    // ═══════════════════════════════════════════════════════════════

    fun previewOfflineClassification(description: String): OfflineClassification {
        val norm = CategoryEngine.normalizePhrase(description)
        val rules = _phraseRules.value
        val ftsIds = db.searchFtsCandidateIds(norm.tokens)
        val all = _entries.value
        val candidates = if (ftsIds.isNotEmpty()) all.filter { it.id in ftsIds } else all
        return CategoryEngine.classifyOffline(description, rules, candidates)
    }

    /**
     * Corrects an entry's category (sets USER precedence), saves a USER_RULE for its normalized phrase,
     * and returns eligible similar past entries so the UI can ask "Apply to N similar past entries?".
     */
    fun correctEntryCategory(entryId: String, newCategoryId: String): List<Entry> {
        val target = _entries.value.find { it.id == entryId } ?: return emptyList()
        val def = CategoryEngine.defById(newCategoryId)
        val base = target.copy(
            category = def.group,
            subcategory = def.sub,
            categoryId = def.id,
            catSource = CatSource.USER.name,
            catSure = true,
            legacyCategory = target.legacyCategory ?: "${target.category} / ${target.subcategory}",
            taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
            syncStatus = "PENDING"
        )
        val updated = base.copy(aiState = AiState.USER_LOCKED, aiFingerprint = base.currentAiFingerprint())
        db.upsertEntry(updated)
        db.enqueueSyncOp("UPSERT_ENTRY", updated.id, gson.toJson(updated))
        markEntryAiFinalized(updated.id, updated.note)

        val norm = CategoryEngine.normalizePhrase(target.note)
        if (norm.key.isNotBlank()) {
            val rule = PhraseRule(
                phraseKey = norm.key,
                categoryId = def.id,
                tags = updated.tags,
                source = CatSource.USER_RULE.name,
                hits = (db.getAllPhraseRules()[norm.key]?.hits ?: 0) + 1,
                updatedAt = System.currentTimeMillis()
            )
            db.upsertPhraseRule(rule)
            db.enqueueSyncOp("UPSERT_PHRASE_RULE", rule.phraseKey, gson.toJson(rule))
        }

        val similar = CategoryEngine.findSimilarPastEntries(updated, _entries.value, def.id)
        reloadFromLocal()
        scheduleBackgroundSync()
        return similar
    }

    /**
     * Explicit user-requested re-classification (even on USER_LOCKED entries).
     */
    suspend fun reclassifyEntryNow(entryId: String): Result<Entry> = withContext(Dispatchers.IO) {
        val cur = db.getAllEntries().find { it.id == entryId }
            ?: return@withContext Result.failure(IllegalArgumentException("Entry not found"))
        if (!AiClient.hasAnyApiKey()) {
            return@withContext Result.failure(IllegalStateException(AiClient.NO_KEYS_MSG))
        }
        val amt = if (cur.type == "split") (cur.totalAmount ?: cur.amount) else cur.amount
        val res = AiClient.classifySingleEntry(cur.id, cur.note, amt, cur.account, cur.date)
            ?: return@withContext Result.failure(IllegalStateException("AI could not classify right now"))
        val def = CategoryEngine.defById(res.categoryId)
        val confident = res.sure && def.id != "unsorted"
        val updated = cur.copy(
            category = def.group,
            subcategory = def.sub,
            categoryId = def.id,
            catSource = CatSource.LLM.name,
            catSure = confident,
            tags = (cur.tags + res.tags).filter { it in CategoryEngine.ALLOWED_CLASSIFIER_TAGS }.distinct(),
            taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
            aiState = if (confident) AiState.AI_FINAL else AiState.PENDING,
            aiFingerprint = if (confident) cur.currentAiFingerprint() else "",
            syncStatus = "PENDING"
        )
        db.upsertEntry(updated)
        db.enqueueSyncOp("UPSERT_ENTRY", updated.id, gson.toJson(updated))
        if (confident) markEntryAiFinalized(updated.id, updated.note)
        reloadEntriesAndAlertsOnly(updateWidgets = false)
        scheduleBackgroundSync()
        Result.success(updated)
    }

    /**
     * 1-tap confirmation on an unsure (dotted) chip: promotes to USER + saves USER_RULE.
     */
    fun confirmEntryCategory(entryId: String) {
        val target = _entries.value.find { it.id == entryId } ?: return
        val cid = target.categoryId?.takeIf { it.isNotBlank() && it != "unsorted" }
            ?: CategoryEngine.findIdByDisplay(target.category, target.subcategory)
        correctEntryCategory(entryId, cid)
    }

    fun applyCategoryToSimilarEntries(entryIds: List<String>, newCategoryId: String): Int {
        if (entryIds.isEmpty()) return 0
        val def = CategoryEngine.defById(newCategoryId)
        val idSet = entryIds.toSet()
        var count = 0
        for (e in _entries.value) {
            if (e.id !in idSet) continue
            // Never overwrite an individually USER-locked entry!
            if (CatSource.fromString(e.catSource) == CatSource.USER || AiState.normalize(e.aiState) == AiState.USER_LOCKED) continue
            val upd = e.copy(
                category = def.group,
                subcategory = def.sub,
                categoryId = def.id,
                catSource = CatSource.USER_RULE.name,
                catSure = true,
                legacyCategory = e.legacyCategory ?: "${e.category} / ${e.subcategory}",
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                aiState = AiState.USER_LOCKED,
                aiFingerprint = e.currentAiFingerprint(),
                syncStatus = "PENDING"
            )
            db.upsertEntry(upd)
            db.enqueueSyncOp("UPSERT_ENTRY", upd.id, gson.toJson(upd))
            count++
        }
        if (count > 0) {
            reloadFromLocal()
            scheduleBackgroundSync()
        }
        return count
    }

    fun previewHistoryResort(): List<ResortPreviewItem> {
        return CategoryEngine.planHistoryResort(_entries.value, db.getAllPhraseRules())
    }

    fun applyHistoryResort(preview: List<ResortPreviewItem>): Int {
        if (preview.isEmpty()) return 0
        val byId = _entries.value.associateBy { it.id }
        val undoSnapshots = mutableListOf<Entry>()
        var count = 0
        for (item in preview) {
            val orig = byId[item.entryId] ?: continue
            // Hard guard: never touch USER, USER_RULE, or USER_LOCKED entries; never alter amount, date, or note!
            val origSrc = CatSource.fromString(orig.catSource)
            if (origSrc == CatSource.USER || origSrc == CatSource.USER_RULE || AiState.normalize(orig.aiState) == AiState.USER_LOCKED) continue
            undoSnapshots.add(orig)
            val upd = orig.copy(
                category = item.newGroup,
                subcategory = item.newSub,
                categoryId = item.newCategoryId,
                catSource = item.newSource.name,
                catSure = item.newSure,
                tags = item.newTags,
                legacyCategory = orig.legacyCategory ?: "${orig.category} / ${orig.subcategory}",
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                isMixed = item.isMixed,
                aiState = if (item.newSure && item.newCategoryId != "unsorted") AiState.AI_FINAL else AiState.PENDING,
                aiFingerprint = if (item.newSure && item.newCategoryId != "unsorted") orig.currentAiFingerprint() else "",
                syncStatus = "PENDING"
            )
            db.upsertEntry(upd)
            db.enqueueSyncOp("UPSERT_ENTRY", upd.id, gson.toJson(upd))
            count++
        }
        if (count > 0) {
            db.putKv("last_resort_undo", gson.toJson(undoSnapshots))
            reloadFromLocal()
            scheduleBackgroundSync()
        }
        return count
    }

    fun hasResortUndo(): Boolean = !db.getKv("last_resort_undo").isNullOrBlank()

    fun undoLastHistoryResort(): Int {
        val raw = db.getKv("last_resort_undo") ?: return 0
        val type = object : com.google.gson.reflect.TypeToken<List<Entry>>() {}.type
        val snapshots: List<Entry> = try { gson.fromJson(raw, type) ?: emptyList() } catch (ignored: Exception) { emptyList() }
        if (snapshots.isEmpty()) return 0
        for (orig in snapshots) {
            val restored = orig.copy(syncStatus = "PENDING")
            db.upsertEntry(restored)
            db.enqueueSyncOp("UPSERT_ENTRY", restored.id, gson.toJson(restored))
        }
        db.putKv("last_resort_undo", "")
        reloadFromLocal()
        scheduleBackgroundSync()
        return snapshots.size
    }


    // ═══════════════════════════════════════════════════════════════
    // STAGE 4 & 5: BATCHED LLM CLASSIFIER, FACTS & ANALYST V2
    // ═══════════════════════════════════════════════════════════════

    private fun saveAnalystV2Local(periodType: String, doc: AnalystV2Doc) {
        db.putKv("analyst_v2_$periodType", gson.toJson(doc))
    }

    fun loadAnalystV2Local(periodType: String): AnalystV2Doc? {
        val raw = db.getKv("analyst_v2_$periodType") ?: return null
        return try { gson.fromJson(raw, AnalystV2Doc::class.java) } catch (ignored: Exception) { null }
    }

    fun getDismissedFactIds(): Set<String> =
        db.getKv("dismissed_fact_ids").orEmpty().split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()

    fun getDismissedFactKinds(): Set<FactKind> =
        db.getKv("dismissed_fact_kinds").orEmpty().split(",").mapNotNull { raw ->
            FactKind.values().firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
        }.toSet()

    fun dismissFactId(factId: String) {
        val next = (getDismissedFactIds() + factId).toList().takeLast(120)
        db.putKv("dismissed_fact_ids", next.joinToString(","))
        reloadFromLocal()
    }

    fun dismissFactKind(kind: FactKind) {
        val next = (getDismissedFactKinds() + kind).map { it.name }
        db.putKv("dismissed_fact_kinds", next.joinToString(","))
        reloadFromLocal()
    }

    fun resetDismissedInsights() {
        db.putKv("dismissed_fact_ids", "")
        db.putKv("dismissed_fact_kinds", "")
        reloadFromLocal()
    }

    fun buildFactsForPeriod(periodType: String): FactsBundle {
        return FactsEngine.buildFacts(
            periodType = periodType,
            entries = _entries.value,
            rentLedger = _rentLedger.value,
            confirmedNoSpendDates = getNoSpendDates(),
            dismissedFactIds = getDismissedFactIds(),
            dismissedKinds = getDismissedFactKinds()
        )
    }

    /**
     * Stage 4: Batched gemini-3.5-flash-lite classifier for unknown PENDING_LLM descriptions.
     * Caches each result as an LLM PhraseRule (never overwrites USER / USER_RULE).
     */
    private fun loadAiFinalizedMap(): MutableMap<String, String> {
        val raw = db.getKv("ai_finalized_map") ?: return LinkedHashMap()
        val t = object : com.google.gson.reflect.TypeToken<MutableMap<String, String>>() {}.type
        return try { gson.fromJson(raw, t) ?: LinkedHashMap() } catch (ignored: Exception) { LinkedHashMap() }
    }

    private fun saveAiFinalizedMap(map: Map<String, String>) {
        // Keep bounded to the most recent 600 finalized markers
        val trimmed = if (map.size > 600) {
            map.entries.toList().takeLast(600).associate { it.key to it.value }
        } else map
        db.putKv("ai_finalized_map", gson.toJson(trimmed))
    }

    private fun markEntryAiFinalized(entryId: String, note: String) {
        val normKey = CategoryEngine.normalizePhrase(note).key
        if (normKey.isBlank()) return
        val map = loadAiFinalizedMap()
        map[entryId] = normKey
        saveAiFinalizedMap(map)
    }

    /**
     * Daily batched AI categorizer (past 14 days only, skips already-finalized entry+note pairs):
     * 1. Applies cached non-unsorted PhraseRules locally with zero API calls.
     * 2. Calls Gemini/OpenRouter only for unfinalized unknown phrases in the last 2 weeks.
     * 3. Stamps every checked entry in ai_finalized_map so it is never re-analyzed unless edited.
     * 4. Logs reversible AUTO_POLISH / UNSORTED items in Needs Attention.
     */
    suspend fun runPendingCategoryBatchNow(): Int = withContext(Dispatchers.IO) {
        val today = todayIso()
        val cutoffIso = LocalDate.parse(today).minusDays(CategoryBatchClassifier.DEFAULT_LOOKBACK_DAYS.toLong()).toString()
        val entriesNow = db.getAllEntries()
        val rules = db.getAllPhraseRules()
        val finalized = loadAiFinalizedMap()
        val curHygiene = loadHygieneItemsLocal().toMutableList()
        val existingHygIds = curHygiene.map { it.id }.toMutableSet()

        var updatedCount = 0
        var newHygieneCount = 0

        // Pass 1: apply already-cached non-unsorted rules locally (zero LLM call!)
        val remainingEntries = mutableListOf<Entry>()
        for (e in entriesNow) {
            if (!CategoryBatchClassifier.isEntryEligibleForAi(e, finalized, cutoffIso)) continue
            val normKey = CategoryEngine.normalizePhrase(e.note).key
            val cachedRule = rules[normKey]
            if (cachedRule != null && cachedRule.categoryId != "unsorted") {
                val def = CategoryEngine.defById(cachedRule.categoryId)
                val upd = e.copy(
                    category = def.group,
                    subcategory = def.sub,
                    categoryId = def.id,
                    catSource = cachedRule.source,
                    catSure = true,
                    tags = (e.tags + cachedRule.tags).filter { it in CategoryEngine.ALLOWED_CLASSIFIER_TAGS }.distinct(),
                    taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                    aiState = AiState.AI_FINAL,
                    aiFingerprint = e.currentAiFingerprint(),
                    syncStatus = "PENDING"
                )
                db.upsertEntry(upd)
                db.enqueueSyncOp("UPSERT_ENTRY", upd.id, gson.toJson(upd))
                finalized[e.id] = normKey
                updatedCount++
                val pid = "hyg_pol_${e.id}"
                if (pid !in existingHygIds) {
                    existingHygIds.add(pid)
                    curHygiene.add(0, AiCleanupItem(
                        id = pid, kind = "AUTO_POLISH", entryId = e.id,
                        title = "Sorted '${e.note.take(28)}'",
                        detail = "${e.category} → ${def.group} · ${def.sub} (${fmtRs(e.amount)})",
                        originalNote = e.note, newNote = e.note,
                        originalCategory = e.category, originalSubcategory = e.subcategory, originalCategoryId = e.categoryId,
                        newCategory = def.group, newSubcategory = def.sub, newCategoryId = def.id,
                        date = e.date
                    ))
                    newHygieneCount++
                }
            } else {
                remainingEntries.add(e)
            }
        }

        // Pass 2: call LLM only for truly unknown, unfinalized entries from the last 14 days
        val batch = CategoryBatchClassifier.collectPendingBatch(
            entries = remainingEntries,
            existingRules = rules,
            finalizedByEntry = finalized,
            asOfDate = today,
            lookbackDays = CategoryBatchClassifier.DEFAULT_LOOKBACK_DAYS
        )
        if (batch.isNotEmpty()) {
            val outcomes = AiClient.classifyPendingPhrasesBatch(batch)
            val byKey = outcomes.associateBy { it.phraseKey }
            for (o in outcomes) {
                if (o.categoryId != "unsorted") {
                    val rule = PhraseRule(
                        phraseKey = o.phraseKey,
                        categoryId = o.categoryId,
                        tags = o.tags,
                        source = CatSource.LLM.name,
                        hits = 1,
                        updatedAt = System.currentTimeMillis()
                    )
                    db.upsertPhraseRule(rule)
                    db.enqueueSyncOp("UPSERT_PHRASE_RULE", rule.phraseKey, gson.toJson(rule))
                }
            }
            for (e in remainingEntries) {
                if (!CategoryBatchClassifier.isEntryEligibleForAi(e, finalized, cutoffIso)) continue
                val normKey = CategoryEngine.normalizePhrase(e.note).key
                val out = byKey[normKey] ?: continue
                val def = CategoryEngine.defById(out.categoryId)
                val confident = out.categoryId != "unsorted" && out.sure
                val upd = e.copy(
                    category = def.group,
                    subcategory = def.sub,
                    categoryId = def.id,
                    catSource = CatSource.LLM.name,
                    catSure = confident,
                    tags = (e.tags + out.tags).filter { it in CategoryEngine.ALLOWED_CLASSIFIER_TAGS }.distinct(),
                    taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                    aiState = if (confident) AiState.AI_FINAL else AiState.PENDING,
                    aiFingerprint = if (confident) e.currentAiFingerprint() else "",
                    syncStatus = "PENDING"
                )
                db.upsertEntry(upd)
                db.enqueueSyncOp("UPSERT_ENTRY", upd.id, gson.toJson(upd))
                // Stamp finalized for this exact content so daily AI never re-analyzes it unless edited
                if (confident) finalized[e.id] = normKey
                if (confident) {
                    updatedCount++
                    val pid = "hyg_ai_${e.id}"
                    if (pid !in existingHygIds) {
                        existingHygIds.add(pid)
                        curHygiene.add(0, AiCleanupItem(
                            id = pid, kind = "AUTO_POLISH", entryId = e.id,
                            title = "AI sorted '${e.note.take(28)}'",
                            detail = "${e.category} → ${def.group} · ${def.sub} (${fmtRs(e.amount)})",
                            originalNote = e.note, newNote = e.note,
                            originalCategory = e.category, originalSubcategory = e.subcategory, originalCategoryId = e.categoryId,
                            newCategory = def.group, newSubcategory = def.sub, newCategoryId = def.id,
                            date = e.date
                        ))
                        newHygieneCount++
                    }
                } else {
                    val cid = "hyg_chk_${e.id}"
                    if (cid !in existingHygIds) {
                        existingHygIds.add(cid)
                        curHygiene.add(0, AiCleanupItem(
                            id = cid, kind = "UNSORTED", entryId = e.id,
                            title = "Needs attention: '${e.note.take(28)}'",
                            detail = "${fmtRs(e.amount)} on ${e.date} — AI wasn't sure, tap to pick category",
                            originalNote = e.note,
                            originalCategory = e.category, originalSubcategory = e.subcategory, originalCategoryId = e.categoryId,
                            date = e.date
                        ))
                        newHygieneCount++
                    }
                }
            }
        }

        if (updatedCount > 0 || newHygieneCount > 0) {
            saveAiFinalizedMap(finalized)
            saveHygieneItemsLocal(curHygiene)
            reloadFromLocal()
            scheduleBackgroundSync()
        } else {
            saveAiFinalizedMap(finalized)
        }
        updatedCount
    }

    // ═══════════════════════════════════════════════════════════════
    // SMS RADAR & MONTHLY MULTI-FILE STATEMENT TALLY
    // ═══════════════════════════════════════════════════════════════

    fun getMonthlySavingsGoal(): Double = db.getKv("monthly_savings_goal")?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    fun setMonthlySavingsGoal(goalRs: Double) {
        val clean = goalRs.coerceAtLeast(0.0)
        db.putKv("monthly_savings_goal", clean.toString())
        _monthlySavingsGoal.value = clean
        reloadFromLocal()
    }

    fun isSmsRadarEnabled(): Boolean = db.getKv("sms_radar_enabled") == "1"
    fun setSmsRadarEnabled(enabled: Boolean) { db.putKv("sms_radar_enabled", if (enabled) "1" else "0") }

    fun getOwnPhoneNumbersRaw(): String = db.getKv("own_phone_numbers").orEmpty().ifBlank { DEFAULT_OWN_PHONE }
    fun getOwnPhoneSet(): Set<String> =
        getOwnPhoneNumbersRaw().split(",", "\n", " ").map { it.filter { c -> c.isDigit() }.takeLast(10) }
            .filter { it.length == 10 }.toSet()

    fun saveOwnPhoneNumbers(raw: String) {
        val clean = raw.split(",", "\n", " ").map { it.filter { c -> c.isDigit() }.takeLast(10) }
            .filter { it.length == 10 }.distinct().joinToString(", ")
        db.putKv("own_phone_numbers", clean)
    }

    private fun loadSmsAlertsLocal(): List<ParsedSmsAlert> {
        val raw = db.getKv("parsed_sms_alerts") ?: return emptyList()
        val t = object : com.google.gson.reflect.TypeToken<List<ParsedSmsAlert>>() {}.type
        return try { gson.fromJson(raw, t) ?: emptyList() } catch (ignored: Exception) { emptyList() }
    }

    private fun saveSmsAlertsLocal(list: List<ParsedSmsAlert>) {
        val sorted = list.sortedByDescending { it.timestampMs }.take(250)
        db.putKv("parsed_sms_alerts", gson.toJson(sorted))
    }

    private fun decodeMerchantAsync(alertId: String, rawMerchant: String, phone: String, snippet: String) {
        if (!AiClient.hasAnyApiKey()) return
        val aliasKey = MerchantAliasEngine.extractKeyFromDescription(rawMerchant, phone)
        if (aliasKey.length < 3) return
        if (MerchantAliasEngine.isKnownAlias(rawMerchant, phone, _merchantAliases.value)) return
        if (!inFlightMerchantKeys.add(aliasKey)) return
        bgScope.launch {
            try {
                val decoded = AiClient.decodeMerchantCode(rawMerchant, snippet) ?: return@launch
                learnMerchantAlias(rawMerchant, decoded.displayName, phone, decoded.categoryId)
                // Also persist category phrase rule if decoded cleanly (never overrides USER_RULE)
                val normKey = CategoryEngine.normalizePhrase(decoded.displayName).key
                if (normKey.isNotBlank() && decoded.categoryId != "unsorted") {
                    val rule = PhraseRule(
                        phraseKey = normKey,
                        categoryId = decoded.categoryId,
                        source = CatSource.LLM.name,
                        hits = 1,
                        updatedAt = System.currentTimeMillis()
                    )
                    db.upsertPhraseRule(rule)
                    db.enqueueSyncOp("UPSERT_PHRASE_RULE", rule.phraseKey, gson.toJson(rule))
                }
                val cur = loadSmsAlertsLocal()
                val updated = cur.map { a ->
                    if (a.id == alertId || MerchantAliasEngine.extractKeyFromDescription(a.merchant, a.recipientPhone) == aliasKey) {
                        a.copy(merchant = decoded.displayName)
                    } else a
                }
                saveSmsAlertsLocal(updated)
                reloadEntriesAndAlertsOnly(updateWidgets = false)
            } catch (ignored: Exception) {
            } finally {
                inFlightMerchantKeys.remove(aliasKey)
            }
        }
    }

    fun ingestIncomingSms(sender: String, body: String, timestampMs: Long) {
        val ownPhones = getOwnPhoneSet()
        val rawParsed = SmsBankParser.parseSms(sender, body, timestampMs, ownPhones) ?: return
        val knownAlias = MerchantAliasEngine.findAlias(rawParsed.merchant, rawParsed.recipientPhone, _merchantAliases.value)
        val decodedName = knownAlias?.displayName ?: MerchantAliasEngine.decodeDescription(rawParsed.merchant, rawParsed.recipientPhone, _merchantAliases.value)
        val parsed = rawParsed.copy(merchant = decodedName)
        val existing = loadSmsAlertsLocal()
        if (existing.any { it.id == parsed.id }) return
        val matched = matchSmsAgainstEntries(parsed, _entries.value, ownPhones, existing)
        saveSmsAlertsLocal(listOf(matched) + existing)
        reloadEntriesAndAlertsOnly(updateWidgets = false)
        if (matched.status == "UNMATCHED" && knownAlias == null && !MerchantAliasEngine.isKnownAlias(rawParsed.merchant, rawParsed.recipientPhone, _merchantAliases.value)) {
            decodeMerchantAsync(matched.id, rawParsed.merchant, rawParsed.recipientPhone, body)
        }
    }

    fun scanSmsInboxDays(days: Int = 14): Int {
        val cutoffMs = System.currentTimeMillis() - (days.toLong() * 86_400_000L)
        val ownPhones = getOwnPhoneSet()
        val existing = loadSmsAlertsLocal().associateBy { it.id }.toMutableMap()
        val newlyUnknown = mutableListOf<Triple<String, String, String>>()
        var added = 0
        try {
            val uri = Telephony.Sms.Inbox.CONTENT_URI
            val cols = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
            appContext.contentResolver.query(
                uri,
                cols,
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(cutoffMs.toString()),
                "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val sender = c.getString(0).orEmpty()
                    val body = c.getString(1).orEmpty()
                    val ts = c.getLong(2)
                    val rawP = SmsBankParser.parseSms(sender, body, ts, ownPhones) ?: continue
                    val decoded = MerchantAliasEngine.decodeDescription(rawP.merchant, rawP.recipientPhone, _merchantAliases.value)
                    val parsed = rawP.copy(merchant = decoded)
                    if (parsed.id !in existing) {
                        val m = matchSmsAgainstEntries(parsed, _entries.value, ownPhones, existing.values.toList())
                        existing[parsed.id] = m
                        if (m.status == "UNMATCHED" && !MerchantAliasEngine.isKnownAlias(rawP.merchant, rawP.recipientPhone, _merchantAliases.value)) {
                            newlyUnknown.add(Triple(m.id, rawP.merchant, body))
                        }
                        added++
                    }
                }
            }
        } catch (ignored: SecurityException) {
            return -1
        } catch (ignored: Exception) {}

        // Re-check unmatched SMS against latest entries & self-transfer pairs
        val allList = existing.values.toList()
        val refreshed = allList.map { a ->
            if (a.status == "UNMATCHED") matchSmsAgainstEntries(a, _entries.value, ownPhones, allList) else a
        }
        saveSmsAlertsLocal(refreshed)
        reloadEntriesAndAlertsOnly(updateWidgets = false)
        // Silently decode up to 5 unknown merchants in background
        newlyUnknown.take(5).forEach { (id, rawM, snip) ->
            val phone = existing[id]?.recipientPhone.orEmpty()
            decodeMerchantAsync(id, rawM, phone, snip)
        }
        return added
    }

    private fun matchSmsAgainstEntries(
        alert: ParsedSmsAlert,
        entries: List<Entry>,
        ownPhones: Set<String> = getOwnPhoneSet(),
        recentAlerts: List<ParsedSmsAlert> = emptyList()
    ): ParsedSmsAlert {
        if (AiTakeoverEngine.isSelfTransferAlert(alert, ownPhones, recentAlerts)) {
            return alert.copy(status = "SELF_TRANSFER")
        }
        val hit = AiTakeoverEngine.matchIncomingSmsToExisting(alert, entries)
        return if (hit != null) alert.copy(status = "MATCHED", linkedEntryId = hit.id) else alert
    }

    private fun autoMatchSmsAlertsWithEntry(entry: Entry) {
        val cur = loadSmsAlertsLocal()
        if (cur.none { it.status == "UNMATCHED" }) return
        val ownPhones = getOwnPhoneSet()
        val updated = cur.map { a ->
            if (a.status == "UNMATCHED") matchSmsAgainstEntries(a, listOf(entry), ownPhones, cur) else a
        }
        saveSmsAlertsLocal(updated)
    }

    fun logSmsAlertAsEntry(alertId: String) {
        val cur = loadSmsAlertsLocal()
        val alert = cur.find { it.id == alertId } ?: return
        val entryType = when {
            alert.isAtmWithdrawal -> AtmCashEngine.TYPE_ATM_WITHDRAWAL
            alert.direction == "CREDIT" -> "income"
            else -> "expense"
        }
        val entry = Entry(
            id = System.currentTimeMillis().toString(),
            date = alert.date,
            type = entryType,
            amount = alert.amount,
            account = alert.account,
            note = alert.merchant,
            syncStatus = "PENDING"
        )
        addEntryOfflineFirst(entry)
        val next = loadSmsAlertsLocal().map { if (it.id == alertId) it.copy(status = "MATCHED", linkedEntryId = entry.id) else it }
        saveSmsAlertsLocal(next)
        reloadFromLocal()
    }

    fun ignoreSmsAlert(alertId: String) {
        val next = loadSmsAlertsLocal().map { if (it.id == alertId) it.copy(status = "IGNORED") else it }
        saveSmsAlertsLocal(next)
        reloadFromLocal()
    }

    fun isAutoDeleteStatementsEnabled(): Boolean = db.getKv("tally_auto_delete") != "0"
    fun setAutoDeleteStatementsEnabled(enabled: Boolean) { db.putKv("tally_auto_delete", if (enabled) "1" else "0") }

    suspend fun parseStatementUris(
        uris: List<Uri>,
        allowDeleteOriginals: Boolean = true
    ): Result<Pair<List<ParsedStatement>, Int>> = withContext(Dispatchers.IO) {
        try {
            val out = mutableListOf<ParsedStatement>()
            var deletedCount = 0
            val shouldDelete = allowDeleteOriginals && isAutoDeleteStatementsEnabled()

            for (uri in uris) {
                val name = resolveFileName(uri)
                val mime = try { appContext.contentResolver.getType(uri).orEmpty() } catch (ignored: Exception) { "" }
                val lower = name.lowercase(Locale.US)
                val isImage = mime.startsWith("image/") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")
                val isXlsx = lower.endsWith(".xlsx") || mime.contains("spreadsheetml")

                val parsed = when {
                    isXlsx -> appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        StatementParser.parseXlsxStatement(stream, name)
                    }
                    isImage -> {
                        val tmpDir = File(appContext.cacheDir, "cc_imports").apply { mkdirs() }
                        val tmpFile = File(tmpDir, "cc_${System.currentTimeMillis()}.jpg")
                        appContext.contentResolver.openInputStream(uri)?.use { inp -> tmpFile.outputStream().use { inp.copyTo(it) } }
                        val ccParsed = if (tmpFile.exists() && tmpFile.length() > 0L) AiClient.parseNabilCcImage(tmpFile.absolutePath, name) else null
                        tmpFile.delete()
                        ccParsed
                    }
                    else -> {
                        val txt = PdfTextExtractor.extractTextFromUri(appContext, uri)
                        StatementParser.parseBankPdfText(txt, name)
                    }
                }

                if (parsed != null) {
                    if (parsed.detectedOwnerPhone.length == 10 && parsed.detectedOwnerPhone !in getOwnPhoneSet()) {
                        val existing = getOwnPhoneNumbersRaw()
                        saveOwnPhoneNumbers(if (existing.isBlank()) parsed.detectedOwnerPhone else "$existing, ${parsed.detectedOwnerPhone}")
                    }
                    if (parsed.isCreditCardStatement && parsed.ccDueDate.length == 10) {
                        db.putKv("nabil_cc_due_date", parsed.ccDueDate)
                        db.putKv("nabil_cc_due_amount", parsed.ccTotalOutstanding.toString())
                    }
                    out.add(parsed)

                    // Delete original statement file from Downloads ONLY after confirmed successful parse!
                    if (shouldDelete) {
                        try {
                            if (DocumentsContract.deleteDocument(appContext.contentResolver, uri)) {
                                deletedCount++
                            }
                        } catch (ignored: Exception) {}
                    }
                }
            }
            Result.success(out to deletedCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun isStatementUri(uri: Uri, mimeHint: String = ""): Boolean {
        val name = resolveFileName(uri)
        val mime = mimeHint.ifBlank {
            try { appContext.contentResolver.getType(uri).orEmpty() } catch (ignored: Exception) { "" }
        }
        return AiTakeoverEngine.isLikelyStatementFile(name, mime)
    }

    private fun resolveFileName(uri: Uri): String {
        try {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0) ?: "statement.pdf"
            }
        } catch (ignored: Exception) {}
        return uri.lastPathSegment?.substringAfterLast("/") ?: "statement.pdf"
    }

    fun runMonthlyTally(
        statements: List<ParsedStatement>,
        windowStart: String = TallyEngine.defaultMonthlyWindow().first,
        windowEnd: String = TallyEngine.defaultMonthlyWindow().second,
        partialMode: Boolean = true
    ): TallySessionResult {
        return TallyEngine.reconcileMonthly(
            statements = statements,
            tijoriEntries = _entries.value,
            smsAlerts = _smsAlerts.value,
            ownPhones = getOwnPhoneSet(),
            learnedAliases = _merchantAliases.value,
            watermarks = _watermarks.value,
            windowStart = windowStart,
            windowEnd = windowEnd,
            partialMode = partialMode,
            savedLinks = db.getAllTallyLinks()
        )
    }

    fun runWeeklyTally(
        statements: List<ParsedStatement>,
        days: Int = 30,
        partialMode: Boolean = true
    ): TallySessionResult {
        val rows = statements.filter { !it.isCreditCardStatement }.flatMap { it.rows }
        val (defStart, defEnd) = TallyEngine.defaultMonthlyWindow()
        val start = rows.minOfOrNull { it.date } ?: defStart
        val end = rows.maxOfOrNull { it.date } ?: defEnd
        return runMonthlyTally(statements, start, end, partialMode)
    }

    suspend fun runTallyAiDetectiveNow(session: TallySessionResult): Result<List<AiDetectiveProposal>> = withContext(Dispatchers.IO) {
        try {
            val props = AiClient.runTallyDetective(session)
            if (props != null) Result.success(props)
            else Result.failure(RuntimeException(if (!AiClient.hasAnyApiKey()) AiClient.NO_KEYS_MSG else "AI busy — queued for off-peak retry"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun logStatementRowAsEntry(row: StatementRow) {
        val entry = Entry(
            id = System.currentTimeMillis().toString(),
            date = row.date,
            type = if (row.direction == "CREDIT") "income" else "expense",
            amount = row.amount,
            account = "Bank",
            note = row.description,
            syncStatus = "PENDING"
        )
        addEntryOfflineFirst(entry)
        db.replaceTallyLinks(TallyEngine.fingerprint(row), listOf(entry.id))
    }

    fun logAllInterestAndTds(rows: List<StatementRow>): Int {
        if (rows.isEmpty()) return 0
        val baseId = System.currentTimeMillis()
        val entriesToAdd = rows.mapIndexed { idx, row ->
            val isCredit = row.direction == "CREDIT"
            Entry(
                id = (baseId + idx).toString(),
                date = row.date,
                type = if (isCredit) "income" else "expense",
                amount = row.amount,
                category = if (isCredit) "Other Income" else "Admin and learning",
                subcategory = if (isCredit) "Other Income" else "Fees and documents",
                categoryId = if (isCredit) "income.other" else "admin_learning.fees_docs",
                catSource = CatSource.USER.name,
                catSure = true,
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                account = "Bank",
                note = "${row.sourceName} ${if (isCredit) "interest" else "TDS"}: ${row.description.take(36)}",
                syncStatus = "PENDING"
            )
        }
        addEntriesOfflineFirst(entriesToAdd)
        rows.zip(entriesToAdd).forEach { (row, entry) ->
            db.replaceTallyLinks(TallyEngine.fingerprint(row), listOf(entry.id))
        }
        return entriesToAdd.size
    }

    fun ignoreStatementRow(row: StatementRow) {
        db.replaceTallyLinks(TallyEngine.fingerprint(row), listOf(TallyEngine.IGNORED_ENTRY_ID))
    }

    fun confirmSubsetSuggestion(row: StatementRow, entryIds: List<String>) {
        if (entryIds.isEmpty()) return
        db.replaceTallyLinks(TallyEngine.fingerprint(row), entryIds)
    }

    fun adjustEntryAmount(entryId: String, newAmount: Double) {
        val cur = _entries.value.find { it.id == entryId } ?: return
        val upd = if (cur.type == "split") {
            val delta = newAmount - (cur.totalAmount ?: cur.amount)
            cur.copy(totalAmount = newAmount, amount = (cur.amount + delta).coerceAtLeast(0.0))
        } else {
            cur.copy(amount = newAmount)
        }
        updateEntryOfflineFirst(upd)
    }

    fun moveEntryToAccount(entryId: String, targetAccount: String) {
        val cur = _entries.value.find { it.id == entryId } ?: return
        updateEntryOfflineFirst(cur.copy(account = targetAccount))
    }


    // ═══════════════════════════════════════════════════════════════
    // API KEY VAULT, MONEY BRIEF STORAGE, PERSISTENT TALLY & AUTO SMS
    // ═══════════════════════════════════════════════════════════════

    fun getGoogleKeySlots(): List<String> {
        val list = getUserGeminiKeysRaw().lines().map { it.trim() }.filter { it.isNotBlank() }
        return List(4) { idx -> list.getOrNull(idx).orEmpty() }
    }

    fun saveFourKeyVaultToFirebase(slots: List<String>, openRouterKey: String) {
        val migrated = AiModelRouter.migrateLegacyKeysToEntries(
            googleKeys = slots,
            openRouterKey = openRouterKey
        )
        saveApiKeysToFirebase(migrated)
    }

    private fun saveCaReportLocal(periodType: String, doc: CaReportDoc) {
        db.putKv("ca_report_$periodType", gson.toJson(doc))
    }

    fun loadCaReportLocal(periodType: String): CaReportDoc? {
        val raw = db.getKv("ca_report_$periodType") ?: return null
        return try {
            gson.fromJson(raw, CaReportDoc::class.java)?.let { CaAnalystEngine.sanitizeReport(it) }
        } catch (ignored: Exception) { null }
    }

    fun loadSavedStatementBatchLocal(): SavedStatementBatch? {
        val raw = db.getKv("saved_statement_batch") ?: return null
        return try { gson.fromJson(raw, SavedStatementBatch::class.java) } catch (ignored: Exception) { null }
    }

    fun saveStatementBatchLocal(batch: SavedStatementBatch?) {
        if (batch == null) db.putKv("saved_statement_batch", "")
        else db.putKv("saved_statement_batch", gson.toJson(batch))
        reloadFromLocal()
    }

    fun loadSmsAiProposalsLocal(): List<AiDetectiveProposal> {
        val raw = db.getKv("sms_ai_proposals") ?: return emptyList()
        val t = object : com.google.gson.reflect.TypeToken<List<AiDetectiveProposal>>() {}.type
        return try { gson.fromJson(raw, t) ?: emptyList() } catch (ignored: Exception) { emptyList() }
    }

    private fun saveSmsAiProposalsLocal(list: List<AiDetectiveProposal>) {
        db.putKv("sms_ai_proposals", gson.toJson(list.take(20)))
    }

    fun dismissSmsAiProposal(index: Int) {
        val cur = loadSmsAiProposalsLocal().toMutableList()
        if (index in cur.indices) {
            cur.removeAt(index)
            saveSmsAiProposalsLocal(cur)
            reloadFromLocal()
        }
    }

    suspend fun runAutonomousDailySmsAuditNow(): Pair<Int, Boolean> = withContext(Dispatchers.IO) {
        try { scanSmsInboxDays(3) } catch (ignored: Exception) {}
        val unmatched = _smsAlerts.value.filter { it.status == "UNMATCHED" }
        if (unmatched.isEmpty()) {
            saveSmsAiProposalsLocal(emptyList())
            db.putKv("sms_audit_pending", "0")
            reloadFromLocal()
            return@withContext 0 to true
        }
        val proposals = AiClient.runDailySmsDetective(unmatched, _entries.value)
        if (proposals != null) {
            saveSmsAiProposalsLocal(proposals)
            db.putKv("sms_audit_pending", "0")
            reloadFromLocal()
            return@withContext unmatched.size to true
        } else {
            db.putKv("sms_audit_pending", "1")
            return@withContext unmatched.size to false
        }
    }

    suspend fun runPendingStatementBatchAuditNow(): Boolean = withContext(Dispatchers.IO) {
        val batch = loadSavedStatementBatchLocal() ?: return@withContext true
        if (batch.statements.isEmpty() || batch.aiStatus == "DONE") return@withContext true

        val (defStart, defEnd) = TallyEngine.defaultMonthlyWindow()
        val wStart = batch.windowStart.ifBlank { defStart }
        val wEnd = batch.windowEnd.ifBlank { defEnd }
        val session = runMonthlyTally(batch.statements, wStart, wEnd, batch.partialMode)
        if (session.missingInTijori.isEmpty() && session.missingOnStatement.isEmpty() && session.amountMismatches.isEmpty()) {
            saveStatementBatchLocal(batch.copy(aiStatus = "DONE", aiProposals = emptyList(), aiModelUsed = "kotlin-exact"))
            return@withContext true
        }
        val props = AiClient.runTallyDetective(session)
        if (props != null) {
            saveStatementBatchLocal(
                batch.copy(
                    aiStatus = "DONE",
                    aiModelUsed = AiClient.lastAnalysisDiagnostic.substringBefore(" ").ifBlank { "gemini-4-hydrogen" },
                    aiProposals = props
                )
            )
            return@withContext true
        } else {
            saveStatementBatchLocal(batch.copy(aiStatus = "PENDING_AI"))
            return@withContext false
        }
    }

    fun hasAnyPendingOffPeakAiWork(): Boolean {
        if (!AiClient.hasAnyApiKey()) return false
        val batchPending = loadSavedStatementBatchLocal()?.aiStatus == "PENDING_AI"
        val smsPending = db.getKv("sms_audit_pending") == "1"
        val caPending = listOf("daily", "weekly", "monthly").any { db.getKv("ca_pending_$it") == "1" }
        return batchPending || smsPending || caPending
    }

    fun shouldSendMonthlyTallyReminderToday(): Boolean {
        val today = LocalDate.now()
        if (today.dayOfMonth != 1) return false
        if (isLastMonthTallied(today)) return false
        return db.getKv("last_monthly_tally_reminder_ym").orEmpty() != today.toString().take(7)
    }

    fun markMonthlyTallyReminderSent() {
        db.putKv("last_monthly_tally_reminder_ym", LocalDate.now().toString().take(7))
    }

    fun lastMonthKey(today: LocalDate = LocalDate.now()): String =
        java.time.YearMonth.from(today).minusMonths(1).toString()

    fun isLastMonthTallied(today: LocalDate = LocalDate.now()): Boolean =
        db.getKv("last_tallied_ym").orEmpty() >= lastMonthKey(today)

    fun markMonthTallied(yearMonthStr: String) {
        if (yearMonthStr.isNotBlank()) db.putKv("last_tallied_ym", yearMonthStr)
    }

    fun isTallyBannerDismissedForLastMonth(today: LocalDate = LocalDate.now()): Boolean =
        db.getKv("tally_banner_dismissed_ym").orEmpty() == lastMonthKey(today)

    fun dismissTallyBannerForLastMonth(today: LocalDate = LocalDate.now()) {
        db.putKv("tally_banner_dismissed_ym", lastMonthKey(today))
    }


    // ═══════════════════════════════════════════════════════════════
    // ARCHIVE, MERCHANT ALIASES, WATERMARKS, ATM ENVELOPE & CC REMINDERS
    // ═══════════════════════════════════════════════════════════════

    private fun caArchiveKeyFor(doc: CaReportDoc): String {
        val d = try { LocalDate.parse(doc.asOfDate) } catch (ignored: Exception) { LocalDate.now() }
        return when (doc.periodType) {
            "monthly" -> "monthly_${d.toString().take(7)}"
            "weekly" -> {
                val wf = WeekFields.ISO
                "weekly_${d.get(wf.weekBasedYear())}-W${d.get(wf.weekOfWeekBasedYear()).toString().padStart(2, '0')}"
            }
            else -> "daily_${d}"
        }
    }

    fun loadCaArchiveLocal(): List<CaReportDoc> {
        val raw = db.getKv("ca_report_archive_map") ?: return emptyList()
        val t = object : com.google.gson.reflect.TypeToken<Map<String, CaReportDoc>>() {}.type
        val map: Map<String, CaReportDoc> = try { gson.fromJson(raw, t) ?: emptyMap() } catch (ignored: Exception) { emptyMap() }
        return map.values.map { CaAnalystEngine.sanitizeReport(it) }.sortedByDescending { it.generatedAt.ifBlank { it.asOfDate } }
    }

    private fun archiveCaReportAndSync(doc: CaReportDoc) {
        val key = caArchiveKeyFor(doc)
        val raw = db.getKv("ca_report_archive_map")
        val t = object : com.google.gson.reflect.TypeToken<MutableMap<String, CaReportDoc>>() {}.type
        val map: MutableMap<String, CaReportDoc> = try { gson.fromJson(raw, t) ?: LinkedHashMap() } catch (ignored: Exception) { LinkedHashMap() }
        map[key] = doc
        // Keep up to 60 archived periods locally
        val trimmed = map.entries.sortedByDescending { it.value.generatedAt.ifBlank { it.value.asOfDate } }
            .take(60).associate { it.key to it.value }
        db.putKv("ca_report_archive_map", gson.toJson(trimmed))
        db.enqueueSyncOp("SAVE_CA_ARCHIVE", key, gson.toJson(doc))
        scheduleBackgroundSync()
    }

    private fun mergeRemoteCaArchive(remote: List<Pair<String, String>>) {
        val raw = db.getKv("ca_report_archive_map")
        val t = object : com.google.gson.reflect.TypeToken<MutableMap<String, CaReportDoc>>() {}.type
        val map: MutableMap<String, CaReportDoc> = try { gson.fromJson(raw, t) ?: LinkedHashMap() } catch (ignored: Exception) { LinkedHashMap() }
        for ((key, blob) in remote) {
            val parsed = try { gson.fromJson(blob, CaReportDoc::class.java) } catch (ignored: Exception) { null } ?: continue
            val existing = map[key]
            if (existing == null || parsed.generatedAt > existing.generatedAt) {
                map[key] = parsed
                val curSlot = loadCaReportLocal(parsed.periodType)
                if (curSlot == null || parsed.generatedAt > curSlot.generatedAt) {
                    saveCaReportLocal(parsed.periodType, parsed)
                }
            }
        }
        db.putKv("ca_report_archive_map", gson.toJson(map))
    }

    fun loadMerchantAliasesLocal(): Map<String, MerchantAlias> {
        val raw = db.getKv("merchant_aliases_json") ?: return emptyMap()
        val t = object : com.google.gson.reflect.TypeToken<Map<String, MerchantAlias>>() {}.type
        return try { gson.fromJson(raw, t) ?: emptyMap() } catch (ignored: Exception) { emptyMap() }
    }

    fun learnMerchantAlias(rawDesc: String, cleanLabel: String, phone: String = "", categoryId: String? = null) {
        val alias = MerchantAliasEngine.buildLearnedAlias(rawDesc, cleanLabel, phone, categoryId) ?: return
        val cur = loadMerchantAliasesLocal().toMutableMap()
        val prev = cur[alias.rawKey]
        cur[alias.rawKey] = alias.copy(
            hits = (prev?.hits ?: 0) + 1,
            updatedAt = System.currentTimeMillis(),
            categoryId = alias.categoryId ?: prev?.categoryId
        )
        val json = gson.toJson(cur)
        db.putKv("merchant_aliases_json", json)
        db.putKv("merchant_aliases_updated_at", Instant.now().toString())
        db.enqueueSyncOp("SAVE_MERCHANT_ALIASES", "merchant_aliases", json)
        reloadFromLocal()
        scheduleBackgroundSync()
    }

    fun loadWatermarksLocal(): Map<String, AccountWatermark> {
        val raw = db.getKv("tally_watermarks_json") ?: return emptyMap()
        val t = object : com.google.gson.reflect.TypeToken<Map<String, AccountWatermark>>() {}.type
        return try { gson.fromJson(raw, t) ?: emptyMap() } catch (ignored: Exception) { emptyMap() }
    }

    /**
     * Finish Month Purge: marks the reconciled month complete, updates Continuity Watermarks
     * per account (and syncs to Firestore), then wipes raw imported statement rows from local SQLite.
     */
    fun finishMonthlyTallyAndPurge(): Int {
        val batch = loadSavedStatementBatchLocal() ?: return 0
        val curWm = loadWatermarksLocal().toMutableMap()
        var updated = 0
        for (st in batch.statements) {
            if (st.isCreditCardStatement) continue
            val closeBal = TallyEngine.latestRowBalance(st) ?: continue
            val lastDate = st.rows.maxOfOrNull { it.date } ?: todayIso()
            curWm[st.sourceName] = AccountWatermark(st.sourceName, lastDate, closeBal)
            updated++
        }
        val reconciledYm = batch.windowEnd.take(7).ifBlank { lastMonthKey() }
        markMonthTallied(reconciledYm)
        val json = gson.toJson(curWm)
        db.putKv("tally_watermarks_json", json)
        db.putKv("tally_watermarks_updated_at", Instant.now().toString())
        db.enqueueSyncOp("SAVE_WATERMARKS", "tally_watermarks", json)
        saveStatementBatchLocal(null)
        scheduleBackgroundSync()
        return updated
    }

    fun finishWeeklyTallyAndPurge(): Int = finishMonthlyTallyAndPurge()

    fun logAllUnloggedBankFees(fees: List<StatementRow>): Int {
        if (fees.isEmpty()) return 0
        val baseId = System.currentTimeMillis()
        val entriesToAdd = fees.mapIndexed { idx, row ->
            Entry(
                id = (baseId + idx).toString(),
                date = row.date,
                type = "expense",
                amount = row.amount,
                category = "Admin and learning",
                subcategory = "Fees and documents",
                categoryId = "admin_learning.fees_docs",
                catSource = CatSource.USER.name,
                catSure = true,
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                account = "Bank",
                note = "${row.sourceName} fee: ${row.description.take(40)}",
                syncStatus = "PENDING"
            )
        }
        addEntriesOfflineFirst(entriesToAdd)
        fees.zip(entriesToAdd).forEach { (row, entry) ->
            db.replaceTallyLinks(TallyEngine.fingerprint(row), listOf(entry.id))
        }
        return entriesToAdd.size
    }

    fun logCcStatementSwipe(row: StatementRow) {
        val refund = row.direction == "CREDIT" && row.isCashbackOrRefund
        val entry = Entry(
            id = System.currentTimeMillis().toString(),
            date = row.date,
            type = when {
                row.direction == "DEBIT" -> "expense"
                refund -> "income"
                else -> "cc_payment"
            },
            amount = row.amount,
            account = if (row.direction == "CREDIT" && !refund) "Bank" else "Credit Card",
            note = row.description,
            syncStatus = "PENDING"
        )
        addEntryOfflineFirst(entry)
        db.replaceTallyLinks(TallyEngine.fingerprint(row), listOf(entry.id))
    }

    fun closeAtmCashEnvelope(): Double {
        val status = AtmCashEngine.computeEnvelopeStatus(_entries.value)
        if (status.remainingCash <= 0.5) return 0.0
        addEntryOfflineFirst(
            Entry(
                id = System.currentTimeMillis().toString(),
                date = todayIso(),
                type = "expense",
                amount = status.remainingCash,
                category = "Unsorted",
                subcategory = "Unsorted",
                categoryId = "unsorted",
                catSource = CatSource.USER.name,
                catSure = true,
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                account = AtmCashEngine.ACCOUNT_ATM_CASH,
                note = "Pocket cash remainder (envelope closed)",
                syncStatus = "PENDING"
            )
        )
        return status.remainingCash
    }

    fun getUpcoming14DayRadar(): FinanceEngine.Upcoming14DayRadar {
        val ccDueDate = db.getKv("nabil_cc_due_date")
        val ccDueAmt = db.getKv("nabil_cc_due_amount")?.toDoubleOrNull()
        return FinanceEngine.computeUpcoming14DayRadar(_entries.value, _rentLedger.value, ccDueDate, ccDueAmt)
    }

    fun shouldSendMonthlyCcReminderToday(): Boolean {
        val today = LocalDate.now()
        if (today.dayOfMonth != 27) return false
        return db.getKv("last_monthly_cc_reminder").orEmpty() != today.toString().take(7)
    }

    fun markMonthlyCcReminderSent() {
        db.putKv("last_monthly_cc_reminder", LocalDate.now().toString().take(7))
    }

    fun checkUpcomingCcDueReminder(): String? {
        val dueIso = db.getKv("nabil_cc_due_date") ?: return null
        val ccDue = FinanceEngine.computeSummary(_entries.value, _rentLedger.value).ccDue
        if (ccDue <= 0.5) return null
        val today = LocalDate.now()
        val lastSent = db.getKv("last_cc_predue_day").orEmpty()
        if (lastSent == today.toString()) return null
        return try {
            val dueDate = LocalDate.parse(dueIso)
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, dueDate)
            if (days in 0..3) {
                db.putKv("last_cc_predue_day", today.toString())
                "Nabil Credit Card due on $dueIso (${if (days == 0L) "today" else "in $days days"}) · current balance ${fmtRs(ccDue)}."
            } else null
        } catch (ignored: Exception) { null }
    }

    // ═══════════════════════════════════════════════════════════════
    // STAGE 12 (v2.6.0): WALLET CHECK, DAILY HYGIENE & RECURRING BILLS
    // ═══════════════════════════════════════════════════════════════

    fun reconcileWalletCash(actualRemainingRs: Double): Double {
        val status = AtmCashEngine.computeEnvelopeStatus(_entries.value)
        val diff = kotlin.math.round((status.remainingCash - actualRemainingRs) * 100.0) / 100.0
        if (diff > 0.5) {
            addEntryOfflineFirst(
                Entry(
                    id = System.currentTimeMillis().toString(),
                    date = todayIso(),
                    type = "expense",
                    amount = diff,
                    category = "Unsorted",
                    subcategory = "Unsorted",
                    categoryId = "unsorted",
                    catSource = CatSource.USER.name,
                    catSure = false,
                    taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                    account = AtmCashEngine.ACCOUNT_ATM_CASH,
                    note = "Pocket cash adjustment (left ${fmtRs(actualRemainingRs)})",
                    syncStatus = "PENDING"
                )
            )
            return diff
        } else if (diff < -0.5) {
            addEntryOfflineFirst(
                Entry(
                    id = System.currentTimeMillis().toString(),
                    date = todayIso(),
                    type = AtmCashEngine.TYPE_ATM_WITHDRAWAL,
                    amount = kotlin.math.abs(diff),
                    account = "Bank",
                    note = "Wallet cash found / adjustment",
                    syncStatus = "PENDING"
                )
            )
            return diff
        }
        return 0.0
    }

    private fun loadHygieneItemsLocal(): List<AiCleanupItem> {
        val raw = db.getKv("ai_hygiene_items") ?: return emptyList()
        val t = object : com.google.gson.reflect.TypeToken<List<AiCleanupItem>>() {}.type
        return try { gson.fromJson(raw, t) ?: emptyList() } catch (ignored: Exception) { emptyList() }
    }

    private fun saveHygieneItemsLocal(list: List<AiCleanupItem>) {
        db.putKv("ai_hygiene_items", gson.toJson(list.take(30)))
    }

    fun runDailyHygienePassNow(): Int {
        val curItems = loadHygieneItemsLocal()
        val atmStatus = AtmCashEngine.computeEnvelopeStatus(_entries.value)
        val res = HygieneEngine.buildHygienePass(
            entries = _entries.value,
            smsAlerts = loadSmsAlertsLocal(),
            atmStatus = atmStatus,
            existingItems = curItems,
            phraseRules = db.getAllPhraseRules(),
            asOfDate = todayIso(),
            recurringBills = loadRecurringBillsLocal()
        )
        for (u in res.autoUpdates) {
            db.upsertEntry(u)
            db.enqueueSyncOp("UPSERT_ENTRY", u.id, gson.toJson(u))
        }
        if (res.items.isNotEmpty() || res.autoUpdates.isNotEmpty()) {
            saveHygieneItemsLocal(res.items + curItems)
            reloadFromLocal()
            if (res.autoUpdates.isNotEmpty()) scheduleBackgroundSync()
        }
        return res.items.size
    }

    fun deleteDuplicateHygieneItem(itemId: String, entryId: String): Entry? {
        val deleted = deleteEntryOfflineFirst(entryId)
        dismissHygieneItem(itemId)
        return deleted
    }

    suspend fun parseMultiExpenseSmart(rawText: String): Result<List<AiParsedEntry>> = withContext(Dispatchers.IO) {
        try {
            if (!AiClient.hasAnyApiKey()) return@withContext Result.failure(IllegalStateException(AiClient.NO_KEYS_MSG))
            val parsed = AiClient.parseMultiExpenseText(rawText, todayIso())
            if (parsed.isNullOrEmpty()) Result.failure(IllegalStateException("Could not split items — try again"))
            else Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun saveMultiEntriesAsAiFinal(items: List<AiParsedEntry>): Int {
        val valid = items.filter { it.amount > 0.0 }
        if (valid.isEmpty()) return 0
        val baseId = System.currentTimeMillis()
        val mapped = valid.mapIndexed { idx, p ->
            AiTakeoverEngine.toAiFinalEntry(p, id = (baseId + idx).toString(), splitGroupId = "sg${baseId + idx}")
        }
        addEntriesOfflineFirst(mapped)
        return mapped.size
    }

    suspend fun decodeSharedScreenshots(uris: List<Uri>): Result<List<Pair<String, ParsedPaymentScreenshot>>> = withContext(Dispatchers.IO) {
        try {
            if (!AiClient.hasAnyApiKey() || AiClient.getEffectiveGeminiKeys().isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Add a Gemini API key in Settings to scan screenshots"))
            }
            val tmpDir = File(appContext.cacheDir, "shared_shots").apply { mkdirs() }
            val out = mutableListOf<Pair<String, ParsedPaymentScreenshot>>()
            for ((idx, uri) in uris.take(8).withIndex()) {
                val tmp = File(tmpDir, "shot_${System.currentTimeMillis()}_$idx.jpg")
                try {
                    appContext.contentResolver.openInputStream(uri)?.use { inp ->
                        tmp.outputStream().use { inp.copyTo(it) }
                    }
                    if (!tmp.exists() || tmp.length() == 0L) continue
                    val parsed = AiClient.parsePaymentScreenshot(tmp.absolutePath, todayIso()) ?: continue
                    out.add(tmp.absolutePath to parsed)
                } catch (ignored: Exception) {
                    tmp.delete()
                }
            }
            if (out.isEmpty()) Result.failure(IllegalStateException("Could not read payment details from image(s)"))
            else Result.success(out)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun saveParsedScreenshot(shot: ParsedPaymentScreenshot, accountOverride: String? = null): Entry {
        val acc = accountOverride?.takeIf { it == "Bank" || it == "Credit Card" } ?: shot.account
        val baseId = System.currentTimeMillis().toString()
        val distinctCats = shot.lineItems.map { it.categoryId ?: it.category }.distinct()
        val base = Entry(
            id = baseId,
            date = shot.date.takeIf { it.length == 10 } ?: todayIso(),
            type = "expense",
            amount = shot.amount,
            category = shot.category,
            subcategory = shot.subcategory,
            account = acc,
            note = shot.vendor.ifBlank { shot.subcategory },
            syncStatus = "PENDING",
            categoryId = shot.categoryId,
            catSource = CatSource.LLM.name,
            catSure = shot.categoryId != "unsorted",
            taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
            isMixed = distinctCats.size > 1,
            lineItems = shot.lineItems.takeIf { it.isNotEmpty() }
        )
        val stamped = if (shot.categoryId != "unsorted") {
            base.copy(aiState = AiState.AI_FINAL, aiFingerprint = base.currentAiFingerprint())
        } else {
            base.copy(aiState = AiState.PENDING, aiFingerprint = "")
        }
        addEntryOfflineFirst(stamped)
        return stamped
    }

    suspend fun askMyMoney(question: String, hidden: Boolean): Result<String> = withContext(Dispatchers.IO) {
        val ctx = AiTakeoverEngine.buildAskMyMoneyContext(
            question = question,
            entries = _entries.value,
            rentLedger = _rentLedger.value,
            recurringBills = _recurringBills.value,
            monthlySavingsGoal = _monthlySavingsGoal.value,
            hidden = hidden,
            today = LocalDate.now()
        )
        AiClient.askMyMoney(ctx, question)
    }

    fun loadChartAiCached(timeframe: ChartTimeframe): ChartAiAnnotations? {
        val raw = db.getKv("chart_ai_${timeframe.key}") ?: return null
        return try { gson.fromJson(raw, ChartAiAnnotations::class.java) } catch (ignored: Exception) { null }
    }

    private fun saveChartAiCached(timeframe: ChartTimeframe, ann: ChartAiAnnotations) {
        db.putKv("chart_ai_${timeframe.key}", gson.toJson(ann))
    }

    suspend fun refreshChartAiAnnotations(
        data: ChartsDashboardData,
        forceRefresh: Boolean = false
    ): ChartAiAnnotations = withContext(Dispatchers.IO) {
        val cached = loadChartAiCached(data.timeframe)
        if (!forceRefresh && cached != null && cached.dataHash == data.dataHash && !cached.isOfflineFallback) {
            return@withContext cached
        }
        val live = AiClient.generateChartAnnotations(data)
        if (live != null) {
            saveChartAiCached(data.timeframe, live)
            return@withContext live
        }
        FinanceChartsEngine.buildOfflineChartCaptions(data)
    }

    fun undoHygieneItem(itemId: String): Boolean {
        val cur = loadHygieneItemsLocal()
        val item = cur.find { it.id == itemId } ?: return false
        val entryId = item.entryId ?: return false
        val entry = _entries.value.find { it.id == entryId } ?: return false
        val reverted = entry.copy(
            note = item.originalNote.ifBlank { entry.note },
            category = item.originalCategory.ifBlank { entry.category },
            subcategory = item.originalSubcategory.ifBlank { entry.subcategory },
            categoryId = item.originalCategoryId,
            catSource = CatSource.USER.name,
            catSure = true,
            aiState = AiState.USER_LOCKED,
            aiFingerprint = entry.currentAiFingerprint(),
            syncStatus = "PENDING"
        )
        db.upsertEntry(reverted)
        db.enqueueSyncOp("UPSERT_ENTRY", reverted.id, gson.toJson(reverted))
        saveHygieneItemsLocal(cur.map { if (it.id == itemId) it.copy(undone = true, dismissed = true) else it })
        reloadFromLocal()
        scheduleBackgroundSync()
        return true
    }

    fun dismissHygieneItem(itemId: String) {
        val cur = loadHygieneItemsLocal()
        saveHygieneItemsLocal(cur.map { if (it.id == itemId) it.copy(dismissed = true) else it })
        reloadHygieneOnly()
    }

    private fun loadRecurringBillsLocal(): List<RecurringBill> {
        val raw = db.getKv("recurring_bills_list") ?: return RecurringBillsEngine.defaultBills()
        val t = object : com.google.gson.reflect.TypeToken<List<RecurringBill>>() {}.type
        return try {
            val parsed: List<RecurringBill>? = gson.fromJson(raw, t)
            if (parsed.isNullOrEmpty()) RecurringBillsEngine.defaultBills() else parsed
        } catch (ignored: Exception) {
            RecurringBillsEngine.defaultBills()
        }
    }

    fun saveRecurringBill(bill: RecurringBill) {
        val cur = loadRecurringBillsLocal().toMutableList()
        val idx = cur.indexOfFirst { it.id == bill.id }
        if (idx >= 0) cur[idx] = bill else cur.add(bill)
        db.putKv("recurring_bills_list", gson.toJson(cur))
        reloadBillsOnly()
    }

    fun deleteRecurringBill(billId: String) {
        val cur = loadRecurringBillsLocal().filterNot { it.id == billId }
        db.putKv("recurring_bills_list", gson.toJson(cur))
        reloadBillsOnly()
    }

    companion object {
        const val DEFAULT_OWN_PHONE = "9848032374"
        const val DEFAULT_ESEWA_NAME = "Yogesh Paudel"

        @Volatile private var INSTANCE: TijoriRepository? = null
        fun get(context: Context): TijoriRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TijoriRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
