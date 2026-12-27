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
import com.tijori.app.worker.MealSnapScanWorker
import com.tijori.app.worker.ReceiptScanWorker
import com.tijori.app.worker.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    private val _kitchen = MutableStateFlow(KitchenStateBlob(zones = KitchenDefaults.defaultZones()))
    val kitchen: StateFlow<KitchenStateBlob> = _kitchen.asStateFlow()

    private val _phraseRules = MutableStateFlow<Map<String, PhraseRule>>(emptyMap())
    val phraseRules: StateFlow<Map<String, PhraseRule>> = _phraseRules.asStateFlow()

    private val _analystV2Docs = MutableStateFlow<Map<String, AnalystV2Doc>>(emptyMap())
    val analystV2Docs: StateFlow<Map<String, AnalystV2Doc>> = _analystV2Docs.asStateFlow()

    private val _smsAlerts = MutableStateFlow<List<ParsedSmsAlert>>(emptyList())
    val smsAlerts: StateFlow<List<ParsedSmsAlert>> = _smsAlerts.asStateFlow()

    private val _plateDrafts = MutableStateFlow<List<PlateDraft>>(emptyList())
    val plateDrafts: StateFlow<List<PlateDraft>> = _plateDrafts.asStateFlow()

    private val _groceryDrafts = MutableStateFlow<List<GroceryRestockDraft>>(emptyList())
    val groceryDrafts: StateFlow<List<GroceryRestockDraft>> = _groceryDrafts.asStateFlow()

    private val _hygieneItems = MutableStateFlow<List<AiCleanupItem>>(emptyList())
    val hygieneItems: StateFlow<List<AiCleanupItem>> = _hygieneItems.asStateFlow()

    private val _recurringBills = MutableStateFlow<List<RecurringBill>>(RecurringBillsEngine.defaultBills())
    val recurringBills: StateFlow<List<RecurringBill>> = _recurringBills.asStateFlow()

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

    private val _queuedMealSnaps = MutableStateFlow<List<QueuedMealSnap>>(emptyList())
    val queuedMealSnaps: StateFlow<List<QueuedMealSnap>> = _queuedMealSnaps.asStateFlow()

    private val _cookTimers = MutableStateFlow<Map<String, CookTimerState>>(emptyMap())
    val cookTimers: StateFlow<Map<String, CookTimerState>> = _cookTimers.asStateFlow()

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
        _queuedMealSnaps.value = getQueuedMealSnaps()
        _cookTimers.value = loadCookTimersLocal()
        Thread {
            try { cleanupOrphanedKitchenImages() } catch (ignored: Exception) {}
        }.start()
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
        db.putKv("kitchen_gemini_keys", gemKeys.joinToString("\n"))
        db.putKv("kitchen_openrouter_key", orKey)
        db.putKv("ai_keys_updated_at", nowIso)
        _apiKeys.value = clean
        AiClient.configureApiKeys(clean)

        val vault = FirestoreRestClient.RemoteAiKeyVault(
            apiKeys = clean,
            googleKeys = gemKeys,
            openRouterKey = orKey,
            kitchenGeminiKeys = gemKeys,
            kitchenOpenRouterKey = orKey,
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
    fun getKitchenGeminiKeysRaw(): String = db.getKv("kitchen_gemini_keys").orEmpty()
    fun getKitchenOpenRouterKey(): String = db.getKv("kitchen_openrouter_key").orEmpty()
    fun getLastKitchenDiagnostic(): String = db.getKv("last_kitchen_diag").orEmpty().ifBlank { AiClient.lastKitchenDiagnostic }

    fun saveApiKeys(geminiMultiline: String, openRouterKey: String) {
        val migrated = AiModelRouter.migrateLegacyKeysToEntries(
            geminiMultiline.lines().map { it.trim() }.filter { it.isNotBlank() },
            openRouterKey.trim()
        )
        saveApiKeysToFirebase(migrated)
    }

    fun saveKitchenApiKeys(geminiMultiline: String, openRouterKey: String) {
        val extra = AiModelRouter.migrateLegacyKeysToEntries(
            googleKeys = geminiMultiline.lines().map { it.trim() }.filter { it.isNotBlank() },
            openRouterKey = openRouterKey.trim()
        )
        val merged = getApiKeysLocal().toMutableList()
        for (e in extra) {
            if (merged.none { it.provider == e.provider && it.apiKey == e.apiKey }) merged.add(e)
        }
        saveApiKeysToFirebase(merged)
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
        _kitchen.value = loadKitchenBlobLocal()
        val v2Map = mutableMapOf<String, AnalystV2Doc>()
        for (p in listOf("daily", "weekly", "monthly")) {
            loadAnalystV2Local(p)?.let { v2Map[p] = it }
        }
        _analystV2Docs.value = v2Map
        _smsAlerts.value = loadSmsAlertsLocal()
        _plateDrafts.value = loadPlateDraftsLocal()
        _groceryDrafts.value = loadGroceryDraftsLocal()
        _hygieneItems.value = loadHygieneItemsLocal()
        _recurringBills.value = loadRecurringBillsLocal()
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
        WidgetUpdater.updateAll(appContext, list, _rentLedger.value, _pendingSyncCount.value, _receipts.value, insMap, _kitchen.value)
    }

    private fun reloadEntriesAndAlertsOnly(updateWidgets: Boolean = true) {
        val list = db.getAllEntries()
        _entries.value = list
        _rentLedger.value = db.loadRentLedger() ?: _rentLedger.value
        _receipts.value = db.getAllReceipts()
        _pendingSyncCount.value = db.getPendingSyncOps().size
        _smsAlerts.value = loadSmsAlertsLocal()
        _plateDrafts.value = loadPlateDraftsLocal()
        _groceryDrafts.value = loadGroceryDraftsLocal()
        if (updateWidgets) {
            WidgetUpdater.updateAll(appContext, list, _rentLedger.value, _pendingSyncCount.value, _receipts.value, _insights.value, _kitchen.value)
        }
    }

    private fun reloadKitchenOnly(updateWidgets: Boolean = true) {
        val k = loadKitchenBlobLocal()
        _kitchen.value = k
        _pendingSyncCount.value = db.getPendingSyncOps().size
        if (updateWidgets) {
            WidgetUpdater.updateAll(appContext, _entries.value, _rentLedger.value, _pendingSyncCount.value, _receipts.value, _insights.value, k)
            com.tijori.app.worker.InsightScheduler.scheduleNextKitchenWidgetRefresh(appContext)
        }
    }

    private fun reloadHygieneOnly() {
        _hygieneItems.value = loadHygieneItemsLocal()
    }

    private fun reloadBillsOnly() {
        _recurringBills.value = loadRecurringBillsLocal()
    }

    private fun reloadDraftsOnly() {
        _plateDrafts.value = loadPlateDraftsLocal()
        _groceryDrafts.value = loadGroceryDraftsLocal()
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
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION
            )
        }
        if (entry.type != "expense" && entry.type != "split") return entry

        // Description-driven ATM cash spend: standalone word "cash" routes to ATM Cash envelope (no Bank double-deduct!)
        val isCashSpend = AtmCashEngine.isStandaloneCashDescription(entry.note)
        val effectiveAccount = if (isCashSpend) AtmCashEngine.ACCOUNT_ATM_CASH else entry.account
        val noteForCat = if (isCashSpend) AtmCashEngine.stripCashWordForClassification(entry.note) else entry.note
        val entryWithAcc = entry.copy(account = effectiveAccount)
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
            return entryWithAcc.copy(
                category = def.group,
                subcategory = def.sub,
                categoryId = def.id,
                catSource = if (def.id == "unsorted") CatSource.PENDING_LLM.name else CatSource.USER.name,
                catSure = def.id != "unsorted",
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION
            )
        }
        val norm = CategoryEngine.normalizePhrase(noteForCat)
        val rules = db.getAllPhraseRules()
        val ftsIds = db.searchFtsCandidateIds(norm.tokens)
        val allEntries = _entries.value
        val candidates = if (ftsIds.isNotEmpty()) allEntries.filter { it.id in ftsIds } else allEntries
        val result = CategoryEngine.classifyOffline(noteForCat, rules, candidates)
        result.matchedRuleKey?.let { db.incrementPhraseRuleHit(it) }
        return entryWithAcc.copy(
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
    }

    fun addEntryOfflineFirst(entry: Entry) {
        val prepared = classifyEntryOffline(entry)
        val pending = prepared.copy(syncStatus = "PENDING")
        db.upsertEntry(pending)
        db.enqueueSyncOp("UPSERT_ENTRY", pending.id, gson.toJson(pending))
        if (CatSource.fromString(pending.catSource) == CatSource.USER && !CategoryBatchClassifier.isUnsortedEntry(pending)) {
            markEntryAiFinalized(pending.id, pending.note)
        }
        maybeCreatePlateDraftForEntry(pending)
        maybeCreateGroceryDraftForEntry(pending)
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
            if (CatSource.fromString(pending.catSource) == CatSource.USER && !CategoryBatchClassifier.isUnsortedEntry(pending)) {
                markEntryAiFinalized(pending.id, pending.note)
            }
            preparedList.add(pending)
        }
        for (p in FinanceEngine.dedupeSplitGroups(preparedList)) {
            maybeCreatePlateDraftForEntry(p)
            maybeCreateGroceryDraftForEntry(p)
            autoMatchSmsAlertsWithEntry(p)
        }
        reloadEntriesAndAlertsOnly()
        scheduleBackgroundSync()
    }

    fun updateEntryOfflineFirst(entry: Entry) {
        val prev = _entries.value.find { it.id == entry.id }
        val isExp = entry.type == "expense" || entry.type == "split"
        val noteChanged = prev != null && prev.note.trim() != entry.note.trim()
        val isUnsorted = CategoryBatchClassifier.isUnsortedEntry(entry)
        val prepared = when {
            isExp && noteChanged && (isUnsorted || CatSource.fromString(entry.catSource) != CatSource.USER) ->
                classifyEntryOffline(entry.copy(catSource = null, catSure = false))
            isExp && isUnsorted ->
                classifyEntryOffline(entry.copy(catSource = null, catSure = false))
            else -> entry
        }
        val pending = prepared.copy(syncStatus = "PENDING")
        db.upsertEntry(pending)
        db.enqueueSyncOp("UPSERT_ENTRY", pending.id, gson.toJson(pending))
        if (isExp && CatSource.fromString(pending.catSource) == CatSource.USER && !CategoryBatchClassifier.isUnsortedEntry(pending)) {
            markEntryAiFinalized(pending.id, pending.note)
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
                        "SAVE_KITCHEN" -> {
                            FirestoreRestClient.saveKitchenStateJson(op.payloadJson)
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

            try {
                val remoteKitchenRaw = FirestoreRestClient.fetchKitchenStateJson()
                if (!remoteKitchenRaw.isNullOrBlank()) {
                    val remoteK = gson.fromJson(remoteKitchenRaw, KitchenStateBlob::class.java)
                    val localK = loadKitchenBlobLocal()
                    if (remoteK != null && remoteK.updatedAt > localK.updatedAt) {
                        db.putKv("kitchen_state_blob", remoteKitchenRaw)
                    }
                }
            } catch (ignored: Exception) {}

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
                Result.failure(RuntimeException("Heavy models busy — queued for off-peak retry (${AiClient.lastAnalysisDiagnostic})"))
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
    // KITCHEN INVENTORY, 4-DAY CHEF PLAN, MEAL TRACKING & SHOP
    // ═══════════════════════════════════════════════════════════════

    private fun loadKitchenBlobLocal(): KitchenStateBlob {
        val raw = db.getKv("kitchen_state_blob")
        if (!raw.isNullOrBlank()) {
            try {
                val parsed = gson.fromJson(raw, KitchenStateBlob::class.java)
                if (parsed != null) {
                    return KitchenEngine.sanitizeLegacyBlob(parsed)
                }
            } catch (ignored: Exception) {}
        }
        return KitchenStateBlob(zones = KitchenDefaults.defaultZones())
    }

    fun updateKitchenState(transform: (KitchenStateBlob) -> KitchenStateBlob) {
        val cur = loadKitchenBlobLocal()
        val updated = transform(cur).copy(updatedAt = Instant.now().toString())
        val json = gson.toJson(updated)
        db.putKv("kitchen_state_blob", json)
        db.enqueueSyncOp("SAVE_KITCHEN", "current", json)
        _kitchen.value = updated
        reloadKitchenOnly(updateWidgets = true)
        scheduleBackgroundSync()
    }

    fun getActiveSpace(): String = db.getKv("active_space") ?: "FINANCE"
    fun setActiveSpace(space: String) { db.putKv("active_space", space) }

    fun getChefWidgetSwapOffset(): Int = db.getKv("chef_widget_swap")?.toIntOrNull() ?: 0
    fun bumpChefWidgetSwapOffset() {
        val next = (getChefWidgetSwapOffset() + 1) % 12
        db.putKv("chef_widget_swap", next.toString())
        reloadKitchenOnly(updateWidgets = true)
    }

    fun toggleShopItemChecked(itemId: String) {
        updateKitchenState { k ->
            k.copy(shopItems = k.shopItems.map { if (it.id == itemId) it.copy(checked = !it.checked) else it })
        }
    }

    fun addShopItem(
        name: String,
        category: String = "Produce",
        quantityHint: String = "1 pack",
        reason: String = "Manual",
        targetZoneId: String = "",
        estPriceRs: Double = 0.0
    ) {
        val clean = name.trim()
        if (clean.isBlank()) return
        updateKitchenState { k ->
            if (k.shopItems.any { it.name.equals(clean, ignoreCase = true) && !it.checked }) k
            else {
                val est = if (estPriceRs > 0.0) estPriceRs
                else FoodEconomyEngine.matchPriceStat(clean, k.priceHistory)?.lastPriceRs ?: KitchenEngine.defaultEstPriceRs(clean)
                k.copy(
                    shopItems = listOf(
                        ShopItem(
                            id = "shop_${System.currentTimeMillis()}_${clean.hashCode()}",
                            name = clean,
                            category = category,
                            quantityHint = quantityHint,
                            estPriceRs = est,
                            reason = reason,
                            checked = false,
                            targetZoneId = targetZoneId
                        )
                    ) + k.shopItems
                )
            }
        }
    }

    fun deleteShopItem(itemId: String) {
        updateKitchenState { k -> k.copy(shopItems = k.shopItems.filterNot { it.id == itemId }) }
    }

    /**
     * Done Shopping: moves ticked Buy List items into Pantry using sensible default zones
     * (including FREEZER), real quantity units, and safe freshness durations, then clears them.
     */
    fun restockCheckedShopItems(): Int {
        val cur = loadKitchenBlobLocal()
        val bought = cur.shopItems.filter { it.checked }
        if (bought.isEmpty()) return 0
        val itemsMut = cur.items.toMutableList()
        val today = todayIso()

        for ((iIdx, s) in bought.withIndex()) {
            val key = KitchenEngine.normalizeBaseItemKey(s.name)
            val idx = itemsMut.indexOfFirst {
                it.name.equals(s.name, ignoreCase = true) || (key.length >= 3 && KitchenEngine.normalizeBaseItemKey(it.name) == key)
            }
            val zoneForNew = s.targetZoneId.ifBlank { KitchenEngine.pickDefaultZoneId(s.name, s.category, cur.zones) }
            val zKind = cur.zones.firstOrNull { it.id == zoneForNew }?.kind ?: "FRIDGE"
            val (qty, unit) = KitchenEngine.parseReceiptQuantityAndUnit("${s.name} ${s.quantityHint}", s.category, zKind)
            val fresh = KitchenEngine.safeFreshnessDays(s.name, s.category, zKind)
            if (idx >= 0) {
                val ex = itemsMut[idx]
                val exKind = cur.zones.firstOrNull { it.id == ex.zoneId }?.kind ?: zKind
                itemsMut[idx] = ex.copy(
                    fillLevel = "FULL",
                    estimatedPortions = max(qty, ex.estimatedPortions),
                    portionUnit = ex.portionUnit.ifBlank { unit },
                    addedDate = today,
                    freshDays = KitchenEngine.safeFreshnessDays(ex.name, ex.category, exKind)
                )
            } else {
                itemsMut.add(
                    0,
                    PantryItem(
                        id = "pi_${System.currentTimeMillis()}_${iIdx}_${s.name.hashCode()}",
                        zoneId = zoneForNew,
                        name = s.name,
                        category = s.category,
                        fillLevel = "FULL",
                        estimatedPortions = qty,
                        portionUnit = unit,
                        isPerishable = s.category in listOf("Produce", "Meat & Eggs", "Dairy & Other") || zKind == "FREEZER",
                        addedDate = today,
                        freshDays = fresh
                    )
                )
            }
        }
        updateKitchenState { k ->
            k.copy(
                items = itemsMut,
                shopItems = k.shopItems.filterNot { it.checked }
            )
        }
        return bought.size
    }

    /**
     * Finance -> Kitchen bridge: restocks grocery line items from a scanned receipt straight into Pantry.
     */
    fun restockFromGroceryNames(names: List<String>): Int {
        return restockFromGroceryItems(
            items = names.map { it to 0.0 },
            source = "receipt"
        )
    }

    /**
     * Finance -> Kitchen bridge: restocks grocery line items with real parsed qty/units,
     * safe FREEZER/FRIDGE freshness days, clears matched Buy List rows, and records learned prices.
     */
    fun restockFromGroceryItems(
        items: List<Pair<String, Double>>,
        source: String = "receipt",
        date: String = todayIso()
    ): Int {
        val clean = items
            .map { (nm, px) -> nm.trim() to px }
            .filter { it.first.isNotBlank() }
            .distinctBy { it.first.lowercase() }
        if (clean.isEmpty()) return 0

        val newPriceRecords = mutableListOf<GroceryPriceRecord>()
        updateKitchenState { k ->
            val itemsMut = k.items.toMutableList()
            val shopMut = k.shopItems.toMutableList()
            for ((idxCounter, pair) in clean.withIndex()) {
                val (nm, px) = pair
                val guessedCat = FoodEconomyEngine.guessKitchenCategory(nm)
                val targetKey = FoodEconomyEngine.normalizeItemKey(nm)
                val zoneForNew = KitchenEngine.pickDefaultZoneId(nm, guessedCat, k.zones)
                val zKind = k.zones.firstOrNull { it.id == zoneForNew }?.kind ?: "DRY"
                val (parsedQty, parsedUnit) = KitchenEngine.parseReceiptQuantityAndUnit(nm, guessedCat, zKind)
                val freshDays = KitchenEngine.safeFreshnessDays(nm, guessedCat, zKind)

                val idx = itemsMut.indexOfFirst {
                    it.name.equals(nm, ignoreCase = true) ||
                        nm.contains(it.name, ignoreCase = true) ||
                        (targetKey.length >= 3 && FoodEconomyEngine.normalizeItemKey(it.name) == targetKey)
                }
                if (idx >= 0) {
                    val ex = itemsMut[idx]
                    val exKind = k.zones.firstOrNull { it.id == ex.zoneId }?.kind ?: zKind
                    itemsMut[idx] = ex.copy(
                        fillLevel = "FULL",
                        estimatedPortions = max(parsedQty, ex.estimatedPortions),
                        portionUnit = if (ex.portionUnit.isBlank() || ex.portionUnit == "servings") parsedUnit else ex.portionUnit,
                        addedDate = date,
                        freshDays = KitchenEngine.safeFreshnessDays(ex.name, ex.category, exKind)
                    )
                } else {
                    itemsMut.add(
                        0,
                        PantryItem(
                            id = "pi_${System.currentTimeMillis()}_${idxCounter}_${nm.hashCode()}",
                            zoneId = zoneForNew,
                            name = nm,
                            category = guessedCat,
                            fillLevel = "FULL",
                            estimatedPortions = parsedQty,
                            portionUnit = parsedUnit,
                            isPerishable = guessedCat in listOf("Produce", "Meat & Eggs", "Dairy & Other") || zKind == "FREEZER",
                            addedDate = date,
                            freshDays = freshDays
                        )
                    )
                }
                shopMut.removeAll {
                    it.name.equals(nm, ignoreCase = true) ||
                        (targetKey.length >= 3 && FoodEconomyEngine.normalizeItemKey(it.name) == targetKey)
                }
                if (px > 0.0) {
                    newPriceRecords.add(
                        GroceryPriceRecord(
                            id = "gp_${System.currentTimeMillis()}_${idxCounter}_${nm.hashCode()}",
                            itemName = nm,
                            normalizedKey = targetKey,
                            priceRs = px,
                            source = source,
                            date = date,
                            category = guessedCat
                        )
                    )
                }
            }
            val nextHistory = FoodEconomyEngine.appendPriceRecords(k.priceHistory, newPriceRecords)
            k.copy(items = itemsMut, shopItems = shopMut, priceHistory = nextHistory)
        }
        return clean.size
    }

    fun recordShopItemPrice(
        itemName: String,
        priceRs: Double,
        category: String = FoodEconomyEngine.guessKitchenCategory(itemName),
        source: String = "manual",
        date: String = todayIso()
    ) {
        val clean = itemName.trim()
        if (clean.isBlank() || priceRs <= 0.0) return
        val rec = GroceryPriceRecord(
            id = "gp_${System.currentTimeMillis()}_${clean.hashCode()}",
            itemName = clean,
            normalizedKey = FoodEconomyEngine.normalizeItemKey(clean),
            priceRs = priceRs,
            source = source,
            date = date,
            category = category
        )
        updateKitchenState { k ->
            k.copy(priceHistory = FoodEconomyEngine.appendPriceRecords(k.priceHistory, listOf(rec)))
        }
    }

    /**
     * Updates a PantryItem fill level; if moved to EMPTY, automatically registers an Empty Dabba (if container)
     * and pushes to Buy List ONLY for non-staple items without a stocked backup pair.
     */
    fun setPantryItemFill(itemId: String, nextFill: String) {
        updateKitchenState { k ->
            val target = k.items.find { it.id == itemId } ?: return@updateKitchenState k
            val zoneKind = k.zones.firstOrNull { it.id == target.zoneId }?.kind ?: "DRY"
            val nextItems = k.items.map {
                if (it.id == itemId) {
                    val cap = KitchenEngine.effectiveCapacity(it, zoneKind)
                    val nextPortions = KitchenEngine.portionsForFillBand(nextFill, cap)
                    it.copy(fillLevel = nextFill, estimatedPortions = nextPortions, capacity = cap)
                } else it
            }
            val nextEmpty = k.emptyDabbas.toMutableList()
            val nextShop = k.shopItems.toMutableList()
            val hasBackup = KitchenEngine.detectBackupMatch(target, nextItems, k.zones) != null
            val isStaple = KitchenEngine.isStapleItem(target)
            if (nextFill == "EMPTY" && target.fillLevel != "EMPTY") {
                if (target.dabbaSize != "Packet") {
                    nextEmpty.add(
                        0,
                        EmptyDabba(
                            id = "ed_${System.currentTimeMillis()}",
                            zoneId = target.zoneId,
                            size = target.dabbaSize.ifBlank { "Medium" },
                            label = "Was ${target.name}",
                            lastHeld = target.name
                        )
                    )
                }
                if (!hasBackup && !isStaple && nextShop.none { it.name.equals(target.name, ignoreCase = true) }) {
                    nextShop.add(
                        0,
                        ShopItem(
                            id = "shop_${System.currentTimeMillis()}",
                            name = target.name,
                            category = target.category,
                            quantityHint = "Refill",
                            reason = if (target.dabbaSize != "Packet") "Empty dabba" else "Out of stock",
                            targetZoneId = target.zoneId
                        )
                    )
                }
            } else if (nextFill == "LOW" && !hasBackup && !isStaple && nextShop.none { it.name.equals(target.name, ignoreCase = true) }) {
                nextShop.add(
                    0,
                    ShopItem(
                        id = "shop_${System.currentTimeMillis()}",
                        name = target.name,
                        category = target.category,
                        quantityHint = "Restock",
                        reason = "Low",
                        targetZoneId = target.zoneId
                    )
                )
            }
            k.copy(items = nextItems, emptyDabbas = nextEmpty, shopItems = nextShop)
        }
    }

    fun refillFromBackup(primaryItemId: String, backupItemId: String) {
        val today = todayIso()
        updateKitchenState { k ->
            val primary = k.items.find { it.id == primaryItemId } ?: return@updateKitchenState k
            val backup = k.items.find { it.id == backupItemId } ?: return@updateKitchenState k
            val pKind = k.zones.firstOrNull { it.id == primary.zoneId }?.kind ?: "DRY"
            val bKind = k.zones.firstOrNull { it.id == backup.zoneId }?.kind ?: "DRY"
            val pCap = KitchenEngine.effectiveCapacity(primary, pKind)
            val bCap = KitchenEngine.effectiveCapacity(backup, bKind)
            val nextBackupFill = if (backup.fillLevel == "FULL") "HALF" else "EMPTY"
            val nextBackupPortions = KitchenEngine.portionsForFillBand(nextBackupFill, bCap)
            val nextItems = k.items.map {
                when (it.id) {
                    primary.id -> it.copy(fillLevel = "FULL", estimatedPortions = pCap, capacity = pCap, addedDate = today)
                    backup.id -> it.copy(fillLevel = nextBackupFill, estimatedPortions = nextBackupPortions, capacity = bCap)
                    else -> it
                }
            }
            val key = KitchenEngine.normalizeBaseItemKey(primary.name)
            val nextShop = k.shopItems.filterNot { KitchenEngine.normalizeBaseItemKey(it.name) == key }
            k.copy(items = nextItems, shopItems = nextShop)
        }
    }

    fun updatePantryItem(updated: PantryItem) {
        updateKitchenState { k ->
            val zKind = k.zones.firstOrNull { it.id == updated.zoneId }?.kind ?: "DRY"
            val cap = max(updated.capacity, updated.estimatedPortions).takeIf { it > 0 }
                ?: KitchenEngine.effectiveCapacity(updated, zKind)
            val syncedFill = KitchenEngine.deriveFillBand(updated.estimatedPortions, cap)
            val clean = updated.copy(capacity = cap, fillLevel = syncedFill)
            k.copy(items = k.items.map { if (it.id == updated.id) clean else it })
        }
    }

    private fun retainAndArchiveMeals(existing: List<MealLog>, newMeal: MealLog): List<MealLog> {
        val combined = listOf(newMeal) + existing
        if (combined.size > 120) {
            val overflow = combined.drop(120)
            appendMealArchive(overflow)
            return combined.take(120)
        }
        return combined
    }

    fun logMealAndApplyDeductions(meal: MealLog, deductions: List<PantryDeductionProposal>) {
        val effectiveDate = meal.date.takeIf { it.length == 10 && it != todayIso() } ?: KitchenEngine.effectiveMealDateIso()
        updateKitchenState { k ->
            val selectedIds = deductions.filter { it.selected }.associateBy { it.pantryItemId }
            val nextEmpty = k.emptyDabbas.toMutableList()
            val nextShop = k.shopItems.toMutableList()
            val appliedNames = mutableListOf<String>()

            val nextItems = k.items.map { item ->
                val prop = selectedIds[item.id]
                // 2-tier anti-drift: never auto-deduct Staples (spices/oils/salt/sugar/tea)
                if (prop != null && !meal.ateOutside && !KitchenEngine.isStapleItem(item)) {
                    appliedNames.add(item.name)
                    val zKind = k.zones.firstOrNull { it.id == item.zoneId }?.kind ?: "DRY"
                    val cap = KitchenEngine.effectiveCapacity(item, zKind)
                    val remPortions = max(0, item.estimatedPortions - prop.portionsUsed)
                    // Single source of truth: numeric remPortions drives fillLevel whenever numeric stock existed
                    val nf = if (item.estimatedPortions > 0 || remPortions == 0) {
                        KitchenEngine.deriveFillBand(remPortions, cap)
                    } else prop.nextFill
                    val hasBackup = KitchenEngine.detectBackupMatch(item, k.items, k.zones) != null
                    if (nf == "EMPTY" && item.fillLevel != "EMPTY") {
                        if (item.dabbaSize != "Packet") {
                            nextEmpty.add(
                                0,
                                EmptyDabba(
                                    id = "ed_${System.currentTimeMillis()}_${item.id.hashCode()}",
                                    zoneId = item.zoneId,
                                    size = item.dabbaSize.ifBlank { "Medium" },
                                    label = "Was ${item.name}",
                                    lastHeld = item.name
                                )
                            )
                        }
                        if (!hasBackup && nextShop.none { it.name.equals(item.name, ignoreCase = true) }) {
                            nextShop.add(
                                0,
                                ShopItem(
                                    id = "shop_${System.currentTimeMillis()}_${item.id.hashCode()}",
                                    name = item.name,
                                    category = item.category,
                                    quantityHint = "Refill",
                                    reason = if (item.dabbaSize != "Packet") "Empty dabba" else "Finished",
                                    targetZoneId = item.zoneId
                                )
                            )
                        }
                    } else if (nf == "LOW" && !hasBackup && nextShop.none { it.name.equals(item.name, ignoreCase = true) }) {
                        nextShop.add(
                            0,
                            ShopItem(
                                id = "shop_${System.currentTimeMillis()}_${item.id.hashCode()}",
                                name = item.name,
                                category = item.category,
                                quantityHint = "Restock",
                                reason = "Low",
                                targetZoneId = item.zoneId
                            )
                        )
                    }
                    item.copy(fillLevel = nf, estimatedPortions = remPortions, capacity = cap)
                } else item
            }
            val finalMeal = meal.copy(date = effectiveDate, deductedItems = appliedNames)
            k.copy(
                items = nextItems,
                emptyDabbas = nextEmpty,
                shopItems = nextShop,
                mealLogs = retainAndArchiveMeals(k.mealLogs, finalMeal)
            )
        }
    }

    fun deleteMealLog(mealId: String) {
        updateKitchenState { k -> k.copy(mealLogs = k.mealLogs.filterNot { it.id == mealId }) }
    }

    @Volatile private var lastKitchenUndoSnapshot: KitchenStateBlob? = null

    fun snapshotKitchenForUndo() {
        lastKitchenUndoSnapshot = loadKitchenBlobLocal()
    }

    fun undoLastKitchenChange(): Boolean {
        val snap = lastKitchenUndoSnapshot ?: return false
        lastKitchenUndoSnapshot = null
        updateKitchenState { snap }
        return true
    }

    fun quickLogUsualMeal(usual: UsualMeal): List<String> {
        snapshotKitchenForUndo()
        val nowMs = System.currentTimeMillis()
        val effectiveDate = KitchenEngine.effectiveMealDateIso()
        val deductedNames = mutableListOf<String>()
        updateKitchenState { k ->
            val (afterDeduct, applied) = if (!usual.ateOutside && usual.usesPantryNames.isNotEmpty()) {
                val props = KitchenEngine.computeAutoDeductions(k, usual.label, usual.usesPantryNames)
                KitchenEngine.applyDeductionsToBlob(k, props, nowMs)
            } else {
                k to emptyList()
            }
            deductedNames.addAll(applied)
            val meal = MealLog(
                id = "meal_$nowMs",
                date = effectiveDate,
                slot = KitchenEngine.normalizeSlot(usual.slot),
                title = usual.label,
                kcal = usual.kcal,
                proteinG = usual.proteinG,
                carbsG = usual.carbsG,
                fatG = usual.fatG,
                fiberG = usual.fiberG,
                ateOutside = usual.ateOutside,
                feedback = if (applied.isNotEmpty()) "Quick-logged · deducted ${applied.joinToString(", ")}" else "Quick-logged from My Usuals",
                deductedItems = applied
            )
            afterDeduct.copy(mealLogs = retainAndArchiveMeals(afterDeduct.mealLogs, meal))
        }
        return deductedNames
    }

    fun addUsualMeal(usual: UsualMeal) {
        updateKitchenState { k ->
            val id = usual.id.ifBlank { "u_${System.currentTimeMillis()}" }
            k.copy(usualMeals = k.usualMeals + usual.copy(id = id))
        }
    }

    fun removeUsualMeal(usualId: String) {
        updateKitchenState { k -> k.copy(usualMeals = k.usualMeals.filterNot { it.id == usualId }) }
    }

    fun confirmQuickFridgeCheck(stillHaveIds: List<String>, goneIds: List<String>) {
        val today = todayIso()
        snapshotKitchenForUndo()
        updateKitchenState { k ->
            val goneSet = goneIds.toSet()
            val nextEmpty = k.emptyDabbas.toMutableList()
            val nextShop = k.shopItems.toMutableList()
            val nextItems = k.items.map { item ->
                when (item.id) {
                    in goneSet -> {
                        if (item.dabbaSize != "Packet" && item.fillLevel != "EMPTY") {
                            nextEmpty.add(0, EmptyDabba(id = "ed_${System.currentTimeMillis()}_${item.id.hashCode()}", zoneId = item.zoneId, size = item.dabbaSize.ifBlank { "Medium" }, label = "Was ${item.name}", lastHeld = item.name))
                        }
                        if (!KitchenEngine.isStapleItem(item) && KitchenEngine.detectBackupMatch(item, k.items, k.zones) == null && nextShop.none { it.name.equals(item.name, ignoreCase = true) }) {
                            nextShop.add(0, ShopItem(id = "shop_${System.currentTimeMillis()}_${item.id.hashCode()}", name = item.name, category = item.category, quantityHint = "Refill", reason = "Empty", targetZoneId = item.zoneId))
                        }
                        item.copy(fillLevel = "EMPTY", estimatedPortions = 0)
                    }
                    // Presence confirmation ("Still have") must NOT reset addedDate — keeps real expiry alerts intact!
                    else -> item
                }
            }
            k.copy(items = nextItems, emptyDabbas = nextEmpty, shopItems = nextShop, lastFridgeCheckDate = today, dismissedFridgeCheckDate = "")
        }
    }

    fun dismissQuickFridgeCheck() {
        val today = todayIso()
        updateKitchenState { k -> k.copy(dismissedFridgeCheckDate = today) }
    }

    fun applyKitchenChatAction(messageId: String, action: KitchenChatAction) {
        snapshotKitchenForUndo()
        updateKitchenState { k ->
            val reduced = KitchenEngine.applyChatAction(k, action, todayIso = KitchenEngine.effectiveMealDateIso())
            val nextHistory = reduced.chatHistory.map { msg ->
                if (msg.id == messageId && action.id !in msg.appliedActionIds) {
                    msg.copy(appliedActionIds = msg.appliedActionIds + action.id)
                } else msg
            }
            reduced.copy(chatHistory = nextHistory)
        }
    }

    fun clearKitchenChat() {
        updateKitchenState { k -> k.copy(chatHistory = emptyList()) }
    }

    suspend fun sendKitchenChatMessage(
        userText: String,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4",
        imagePath: String? = null,
        imagePaths: List<String> = emptyList()
    ): Result<KitchenChatMessage> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val allPaths = (imagePaths + listOfNotNull(imagePath)).filter { it.isNotBlank() }.distinct().take(6)
        val displayLabel = when {
            userText.isNotBlank() -> userText.trim()
            audioB64 != null && allPaths.isNotEmpty() -> "Voice note + ${allPaths.size} photo${if (allPaths.size == 1) "" else "s"}"
            audioB64 != null -> "Voice note"
            allPaths.size > 1 -> "${allPaths.size} photos"
            allPaths.size == 1 -> "Photo"
            else -> ""
        }
        if (displayLabel.isBlank()) return@withContext Result.failure(IllegalArgumentException("Empty message"))
        val userMsg = KitchenChatMessage(
            id = "ku_$now",
            role = "user",
            text = displayLabel,
            timestampMs = now,
            hasAudio = audioB64 != null,
            imagePath = allPaths.firstOrNull().orEmpty(),
            imagePaths = allPaths
        )
        val before = loadKitchenBlobLocal()
        updateKitchenState { k -> k.copy(chatHistory = (k.chatHistory + userMsg).takeLast(40)) }
        try {
            val reply = KitchenAiClient.sendKitchenChat(
                blob = before,
                userText = userText.trim(),
                audioB64 = audioB64,
                audioMimeType = audioMimeType,
                imagePaths = allPaths,
                recentTurns = before.chatHistory
            )
            updateKitchenState { k -> k.copy(chatHistory = (k.chatHistory + reply).takeLast(40)) }
            Result.success(reply)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val errMsg = KitchenChatMessage(
                id = "ke_${System.currentTimeMillis()}",
                role = "assistant",
                text = e.message ?: "Offline — check internet and retry.",
                timestampMs = System.currentTimeMillis()
            )
            updateKitchenState { k -> k.copy(chatHistory = (k.chatHistory + errMsg).takeLast(40)) }
            Result.failure(e)
        }
    }

    suspend fun adjustPlannedMealNow(
        targetDate: String,
        targetSlot: String,
        reason: String,
        targetKcal: Int,
        targetProteinG: Int
    ): Result<MealSlotPlan> = withContext(Dispatchers.IO) {
        try {
            val cur = loadKitchenBlobLocal()
            val slotKey = KitchenEngine.normalizeSlot(targetSlot)
            val replacement = KitchenAiClient.adjustSingleMeal(cur, slotKey, reason, targetKcal, targetProteinG)
            snapshotKitchenForUndo()
            updateKitchenState { k ->
                val plan = k.mealPlan
                if (plan == null || plan.days.isEmpty()) {
                    val d = DayMealPlan(date = targetDate, dayLabel = "Today", meals = listOf(replacement))
                    k.copy(mealPlan = MealPlanBundle(generatedAt = Instant.now().toString(), startDate = targetDate, model = "Priority AI", days = listOf(d)))
                } else {
                    val nextDays = plan.days.map { d ->
                        if (d.date == targetDate) {
                            val had = d.meals.any { KitchenEngine.normalizeSlot(it.slot) == slotKey }
                            val nm = if (had) d.meals.map { if (KitchenEngine.normalizeSlot(it.slot) == slotKey) replacement else it } else d.meals + replacement
                            d.copy(meals = nm)
                        } else d
                    }
                    k.copy(mealPlan = plan.copy(days = nextDays))
                }
            }
            Result.success(replacement)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun askCookModeChefNow(
        meal: MealSlotPlan,
        question: String,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4"
    ): String = withContext(Dispatchers.IO) {
        KitchenAiClient.askChefVoiceQuestion(meal, question, audioB64, audioMimeType)
    }

    /**
     * Logs a meal (Tonight card / Saved dish / Cook Mode) AND automatically deducts matching Active ingredients.
     * Returns the list of deducted pantry item names.
     */
    fun logTonightMealAndDeduct(meal: MealSlotPlan, ateOutside: Boolean = false): List<String> {
        snapshotKitchenForUndo()
        val deductedNames = mutableListOf<String>()
        val nowMs = System.currentTimeMillis()
        val effectiveDate = KitchenEngine.effectiveMealDateIso()
        updateKitchenState { k ->
            val props = if (ateOutside) emptyList() else {
                KitchenEngine.computeAutoDeductions(k, meal.title, meal.usesPantryNames, meal.ingredients)
            }
            val (afterDeduct, applied) = KitchenEngine.applyDeductionsToBlob(k, props, nowMs)
            deductedNames.addAll(applied)
            val log = MealLog(
                id = "meal_$nowMs",
                date = effectiveDate,
                slot = KitchenEngine.normalizeSlot(meal.slot),
                title = meal.title.ifBlank { "Home Meal" },
                kcal = meal.kcal,
                proteinG = meal.proteinG,
                ateOutside = ateOutside,
                feedback = if (applied.isNotEmpty()) "Auto-deducted: ${applied.joinToString(", ")}" else "Logged",
                deductedItems = applied
            )
            afterDeduct.copy(mealLogs = retainAndArchiveMeals(afterDeduct.mealLogs, log))
        }
        return deductedNames
    }

    // ─── Standing Preference Rules / Memory ────────────────────────────
    fun addPreferenceRule(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val today = todayIso()
        updateKitchenState { k ->
            val exists = k.profile.preferenceRules.any { it.text.equals(clean, ignoreCase = true) }
            if (exists) k else {
                val rule = PreferenceRule(
                    id = "pr_${System.currentTimeMillis()}",
                    text = clean,
                    updatedAt = today
                )
                k.copy(profile = k.profile.copy(preferenceRules = k.profile.preferenceRules + rule))
            }
        }
    }

    fun updatePreferenceRule(updated: PreferenceRule) {
        val clean = updated.text.trim()
        if (clean.isBlank()) return
        val today = todayIso()
        updateKitchenState { k ->
            val next = k.profile.preferenceRules.map {
                if (it.id == updated.id) it.copy(text = clean, updatedAt = today) else it
            }
            k.copy(profile = k.profile.copy(preferenceRules = next))
        }
    }

    fun deletePreferenceRule(ruleId: String) {
        updateKitchenState { k ->
            val next = k.profile.preferenceRules.filterNot { it.id == ruleId }
            k.copy(profile = k.profile.copy(preferenceRules = next))
        }
    }

    // ─── Offline Meal Snap Queue (mirrors ReceiptScanWorker) ───────────
    fun getQueuedMealSnaps(): List<QueuedMealSnap> {
        val raw = db.getKv("queued_meal_snaps_v1") ?: return emptyList()
        return try {
            val type = object : com.google.gson.reflect.TypeToken<List<QueuedMealSnap>>() {}.type
            gson.fromJson<List<QueuedMealSnap>>(raw, type).orEmpty()
        } catch (ignored: Exception) {
            emptyList()
        }
    }

    private fun saveQueuedMealSnaps(list: List<QueuedMealSnap>) {
        db.putKv("queued_meal_snaps_v1", gson.toJson(list))
        _queuedMealSnaps.value = list
    }

    fun enqueueOfflineMealSnap(imagePath: String, hint: String, ateOutside: Boolean): QueuedMealSnap {
        val snap = QueuedMealSnap(
            id = "msnap_${System.currentTimeMillis()}",
            imagePath = imagePath,
            hint = hint.trim(),
            ateOutside = ateOutside,
            date = KitchenEngine.effectiveMealDateIso(),
            status = "PENDING",
            errorMsg = "",
            createdAtMs = System.currentTimeMillis()
        )
        saveQueuedMealSnaps(listOf(snap) + getQueuedMealSnaps())
        scheduleMealSnapScanner()
        return snap
    }

    fun updateQueuedMealSnap(updated: QueuedMealSnap) {
        val next = getQueuedMealSnaps().map { if (it.id == updated.id) updated else it }
        saveQueuedMealSnaps(next)
    }

    fun removeQueuedMealSnap(id: String) {
        val next = getQueuedMealSnaps().filterNot { it.id == id }
        saveQueuedMealSnaps(next)
    }

    fun retryQueuedMealSnap(id: String) {
        val next = getQueuedMealSnaps().map {
            if (it.id == id) it.copy(status = "PENDING", errorMsg = "") else it
        }
        saveQueuedMealSnaps(next)
        scheduleMealSnapScanner()
    }

    fun scheduleMealSnapScanner() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = OneTimeWorkRequestBuilder<MealSnapScanWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(appContext)
            .enqueueUniqueWork("tijori_meal_snap_scan", ExistingWorkPolicy.REPLACE, req)
    }

    // ─── Process-Death-Resilient Cook Mode Timer Storage ───────────────
    fun loadCookTimersLocal(): Map<String, CookTimerState> {
        val raw = db.getKv("active_cook_timers_v1") ?: return emptyMap()
        return try {
            val type = object : com.google.gson.reflect.TypeToken<Map<String, CookTimerState>>() {}.type
            gson.fromJson<Map<String, CookTimerState>>(raw, type).orEmpty()
        } catch (ignored: Exception) {
            emptyMap()
        }
    }

    fun saveCookTimers(timers: Map<String, CookTimerState>) {
        db.putKv("active_cook_timers_v1", gson.toJson(timers))
        _cookTimers.value = timers
    }

    // ─── Meal Log Archive & Conservative Orphaned Image Cleanup ────────
    private fun mealArchiveFile(): File = File(appContext.filesDir, "kitchen_meals_archive.json")

    fun loadArchivedMeals(): List<MealLog> {
        val f = mealArchiveFile()
        if (!f.exists()) return emptyList()
        return try {
            val type = object : com.google.gson.reflect.TypeToken<List<MealLog>>() {}.type
            gson.fromJson<List<MealLog>>(f.readText(), type).orEmpty()
        } catch (ignored: Exception) {
            emptyList()
        }
    }

    private fun appendMealArchive(overflow: List<MealLog>) {
        if (overflow.isEmpty()) return
        try {
            val merged = (overflow + loadArchivedMeals())
                .distinctBy { it.id }
                .take(1500)
            mealArchiveFile().writeText(gson.toJson(merged))
        } catch (ignored: Exception) {}
    }

    fun cleanupOrphanedKitchenImages(): Int {
        val cutoffMs = System.currentTimeMillis() - 86_400_000L // keep anything newer than 24h unconditionally
        val k = loadKitchenBlobLocal()
        val referenced = HashSet<String>()
        fun track(path: String?) {
            if (path.isNullOrBlank()) return
            referenced.add(path)
            referenced.add(File(path).name)
        }
        k.mealLogs.forEach { track(it.photoPath) }
        loadArchivedMeals().forEach { track(it.photoPath) }
        k.chatHistory.forEach { msg -> msg.allImagePaths().forEach { track(it) } }
        k.items.forEach { track(it.photoPath) }
        k.zones.forEach { track(it.photoPath) }
        getQueuedMealSnaps().forEach { track(it.imagePath) }
        db.getAllReceipts().forEach { track(it.imagePath) }

        var deleted = 0
        val dirs = listOf("meals", "kitchen", "chat").map { File(appContext.filesDir, it) }
        for (dir in dirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            dir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val nm = file.name
                val isManaged = nm.startsWith("meal_") || nm.startsWith("img_")
                if (isManaged && file.lastModified() < cutoffMs &&
                    file.absolutePath !in referenced && nm !in referenced
                ) {
                    if (runCatching { file.delete() }.getOrDefault(false)) deleted++
                }
            }
        }
        return deleted
    }

    /**
     * Offline [Cooked] handler for the Tonight home-screen widget.
     */
    fun logTonightWidgetCookedOffline(): Pair<String, List<String>> {
        val cur = loadKitchenBlobLocal()
        val tw = KitchenEngine.mapTonightWidgetState(cur, KitchenEngine.effectiveMealDateIso())
        val meal = MealSlotPlan(
            slot = tw.slot,
            title = tw.dishTitle,
            cookMinutes = tw.cookMinutes,
            gearBadge = tw.gearBadges,
            kcal = tw.kcal,
            proteinG = tw.proteinG,
            ingredients = tw.ingredients,
            usesPantryNames = tw.usesPantryNames
        )
        val deducted = logTonightMealAndDeduct(meal, ateOutside = false)
        return tw.dishTitle to deducted
    }

    /**
     * Offline [Another] rotation handler for the Tonight home-screen widget (zero API calls).
     */
    fun bumpWidgetDishIndex() {
        updateKitchenState { k ->
            val next = k.widgetDishIndex + 1
            k.copy(widgetDishIndex = next)
        }
    }

    /**
     * Splits bulk chicken/meat into N solo Freezer packs (~200g/pack) in the real FREEZER zone (60-day freshness).
     */
    fun splitIntoFreezerPacks(itemId: String, packCount: Int, gramsPerPack: Int = 200) {
        val count = packCount.coerceIn(1, 20)
        val grams = gramsPerPack.coerceIn(80, 1000)
        snapshotKitchenForUndo()
        updateKitchenState { k ->
            var nextZones = k.zones
            var freezerZone = nextZones.firstOrNull { it.kind == "FREEZER" }
            if (freezerZone == null) {
                freezerZone = KitchenZone(id = "z_freezer", name = "Freezer", kind = "FREEZER")
                nextZones = listOf(freezerZone) + nextZones
            }
            val nextItems = k.items.map { item ->
                if (item.id == itemId) {
                    val freshDays = KitchenEngine.safeFreshnessDays(item.name, item.category, "FREEZER")
                    item.copy(
                        zoneId = freezerZone.id,
                        fillLevel = "FULL",
                        estimatedPortions = count,
                        portionUnit = "packs",
                        isPerishable = true,
                        addedDate = todayIso(),
                        freshDays = freshDays,
                        note = "$count packs × ~${grams}g each (thaw 1 at 9 PM)"
                    )
                } else item
            }
            k.copy(zones = nextZones, items = nextItems)
        }
    }

    fun saveOrUpdateDish(dish: SavedDish) {
        updateKitchenState { k ->
            val id = dish.id.ifBlank { "sd_${System.currentTimeMillis()}" }
            val clean = dish.copy(
                id = id,
                rating = dish.rating.coerceIn(1, 5),
                gearBadge = KitchenEngine.sanitizeGearBadge(dish.gearBadge)
            )
            val idx = k.savedDishes.indexOfFirst { it.id == id }
            val next = if (idx >= 0) k.savedDishes.toMutableList().apply { this[idx] = clean } else listOf(clean) + k.savedDishes
            k.copy(savedDishes = next)
        }
    }

    fun rateSavedDish(dishId: String, stars: Int) {
        updateKitchenState { k ->
            k.copy(savedDishes = k.savedDishes.map { if (it.id == dishId) it.copy(rating = stars.coerceIn(1, 5)) else it })
        }
    }

    fun deleteSavedDish(dishId: String) {
        updateKitchenState { k -> k.copy(savedDishes = k.savedDishes.filterNot { it.id == dishId }) }
    }

    suspend fun refreshTonightOptionsNow(reason: String): Result<List<MealSlotPlan>> = withContext(Dispatchers.IO) {
        try {
            val cur = loadKitchenBlobLocal()
            val fresh = KitchenAiClient.generateTonightOptions(cur, reason)
            snapshotKitchenForUndo()
            updateKitchenState { k ->
                k.copy(tonightOptions = fresh.take(3), tonightOptionsDate = todayIso(), widgetDishIndex = 0)
            }
            Result.success(fresh.take(3))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun planWeeklyShopNow(monthFoodSpendRs: Double): Result<Pair<String, List<ShopItem>>> = withContext(Dispatchers.IO) {
        try {
            val cur = loadKitchenBlobLocal()
            Result.success(KitchenAiClient.planWeeklyShoppingRun(cur, monthFoodSpendRs))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun scanPantryPhotoNow(imagePath: String, zoneName: String): Result<List<ScannedPantryItem>> = withContext(Dispatchers.IO) {
        try {
            Result.success(KitchenAiClient.scanPantryPhoto(imagePath, zoneName))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun analyzeMealPlateNow(imagePath: String?, hint: String, ateOutside: Boolean): Result<MealPhotoAnalysis> = withContext(Dispatchers.IO) {
        try {
            val k = loadKitchenBlobLocal()
            Result.success(KitchenAiClient.analyzeMealPlate(imagePath, hint, ateOutside, k.items))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun addOrUpdateUtensil(utensil: KitchenUtensil) {
        updateKitchenState { k ->
            val id = utensil.id.ifBlank { "ut_${System.currentTimeMillis()}" }
            val clean = utensil.copy(id = id, count = utensil.count.coerceAtLeast(1))
            val idx = k.utensils.indexOfFirst { it.id == id }
            val next = if (idx >= 0) {
                k.utensils.toMutableList().apply { this[idx] = clean }
            } else {
                k.utensils + clean
            }
            k.copy(utensils = next)
        }
    }

    fun removeUtensil(utensilId: String) {
        updateKitchenState { k -> k.copy(utensils = k.utensils.filterNot { it.id == utensilId }) }
    }

    fun importKitchenInventory(
        rawJson: String,
        mode: KitchenInventoryCodec.ImportMode
    ): Result<KitchenInventoryCodec.ParsedKitchenImport> {
        val current = loadKitchenBlobLocal()
        val parsedRes = KitchenInventoryCodec.parse(rawJson, existingZones = current.zones)
        val parsed = parsedRes.getOrElse { return Result.failure(it) }
        updateKitchenState { cur -> KitchenInventoryCodec.mergeInto(cur, parsed, mode) }
        return Result.success(parsed)
    }

    fun exportKitchenInventoryJson(): String = KitchenInventoryCodec.exportPrettyJson(loadKitchenBlobLocal())

    suspend fun generateFourDayPlanNow(): Result<MealPlanBundle> = withContext(Dispatchers.IO) {
        try {
            val k = loadKitchenBlobLocal()
            val plan = KitchenAiClient.generateFourDayMealPlan(
                profile = k.profile,
                zones = k.zones,
                items = k.items,
                emptyDabbas = k.emptyDabbas,
                recentMeals = k.mealLogs,
                utensils = k.utensils
            )
            if (AiClient.lastKitchenDiagnostic.isNotBlank()) {
                db.putKv("last_kitchen_diag", AiClient.lastKitchenDiagnostic)
            }
            updateKitchenState { cur -> cur.copy(mealPlan = plan) }
            Result.success(plan)
        } catch (e: Exception) {
            if (AiClient.lastKitchenDiagnostic.isNotBlank()) {
                db.putKv("last_kitchen_diag", AiClient.lastKitchenDiagnostic)
            }
            Result.failure(e)
        }
    }

    /**
     * Auto-refreshes the 4-day rolling backup meal plan if mapping is complete and <= 1 future day remains cached.
     */
    suspend fun refreshKitchenPlanIfLowBackup(): Boolean = withContext(Dispatchers.IO) {
        val k = loadKitchenBlobLocal()
        if (!k.profile.mappingCompleted) return@withContext false
        val todayStr = todayIso()
        val remainingDays = k.mealPlan?.days?.count { it.date >= todayStr } ?: 0
        if (remainingDays <= 1) {
            val res = generateFourDayPlanNow()
            return@withContext res.isSuccess
        }
        false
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
        val updated = target.copy(
            category = def.group,
            subcategory = def.sub,
            categoryId = def.id,
            catSource = CatSource.USER.name,
            catSure = true,
            legacyCategory = target.legacyCategory ?: "${target.category} / ${target.subcategory}",
            taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
            syncStatus = "PENDING"
        )
        db.upsertEntry(updated)
        db.enqueueSyncOp("UPSERT_ENTRY", updated.id, gson.toJson(updated))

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
            if (CatSource.fromString(e.catSource) == CatSource.USER) continue
            val upd = e.copy(
                category = def.group,
                subcategory = def.sub,
                categoryId = def.id,
                catSource = CatSource.USER_RULE.name,
                catSure = true,
                legacyCategory = e.legacyCategory ?: "${e.category} / ${e.subcategory}",
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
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
            // Hard guard: never touch USER or USER_RULE entries; never alter amount, date, or note!
            val origSrc = CatSource.fromString(orig.catSource)
            if (origSrc == CatSource.USER || origSrc == CatSource.USER_RULE) continue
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
            kitchen = _kitchen.value,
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
                    syncStatus = "PENDING"
                )
                db.upsertEntry(upd)
                db.enqueueSyncOp("UPSERT_ENTRY", upd.id, gson.toJson(upd))
                // Stamp finalized for this exact note so daily AI never re-analyzes it unless edited
                finalized[e.id] = normKey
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
    // STAGE 8: KITCHEN PLATE DRAFT LINK (Eating-out entry -> 1-tap meal draft)
    // ═══════════════════════════════════════════════════════════════

    private fun loadPlateDraftsLocal(): List<PlateDraft> {
        val raw = db.getKv("kitchen_plate_drafts") ?: return emptyList()
        val t = object : com.google.gson.reflect.TypeToken<List<PlateDraft>>() {}.type
        return try { gson.fromJson(raw, t) ?: emptyList() } catch (ignored: Exception) { emptyList() }
    }

    private fun savePlateDraftsLocal(list: List<PlateDraft>) {
        db.putKv("kitchen_plate_drafts", gson.toJson(list.take(12)))
    }

    private fun maybeCreatePlateDraftForEntry(entry: Entry) {
        if (entry.type != "expense" && entry.type != "split") return
        if (!CategoryEngine.isEatingOut(entry)) return
        if (entry.note.isBlank()) return
        val cur = loadPlateDraftsLocal()
        if (cur.any { it.entryId == entry.id }) return
        val draft = PlateDraft(
            id = "pd_${entry.id}",
            entryId = entry.id,
            date = entry.date,
            title = entry.note.trim(),
            amountRs = entry.amount
        )
        savePlateDraftsLocal(listOf(draft) + cur)
    }

    fun dismissPlateDraft(draftId: String) {
        val next = loadPlateDraftsLocal().filterNot { it.id == draftId }
        savePlateDraftsLocal(next)
        reloadDraftsOnly()
    }

    // ═══════════════════════════════════════════════════════════════
    // STAGE 11: FINANCE -> KITCHEN GROCERY RESTOCK & PRICE BRIDGE
    // ═══════════════════════════════════════════════════════════════

    private fun loadGroceryDraftsLocal(): List<GroceryRestockDraft> {
        val raw = db.getKv("kitchen_grocery_drafts") ?: return emptyList()
        val t = object : com.google.gson.reflect.TypeToken<List<GroceryRestockDraft>>() {}.type
        return try { gson.fromJson(raw, t) ?: emptyList() } catch (ignored: Exception) { emptyList() }
    }

    private fun saveGroceryDraftsLocal(list: List<GroceryRestockDraft>) {
        db.putKv("kitchen_grocery_drafts", gson.toJson(list.take(12)))
    }

    private fun maybeCreateGroceryDraftForEntry(entry: Entry) {
        if (entry.type != "expense" && entry.type != "split") return
        if (!CategoryEngine.isHomeFood(entry)) return
        if (entry.note.isBlank() || entry.amount <= 0.0) return
        val cur = loadGroceryDraftsLocal()
        if (cur.any { it.entryId == entry.id }) return
        val k = loadKitchenBlobLocal()
        val candidates = FoodEconomyEngine.extractCandidateGroceryItems(
            note = entry.note,
            knownPantryNames = k.items.map { it.name },
            openShopNames = k.shopItems.filterNot { it.checked }.map { it.name }
        )
        if (candidates.isEmpty()) return
        val draft = GroceryRestockDraft(
            id = "gd_${entry.id}",
            entryId = entry.id,
            date = entry.date,
            note = entry.note.trim(),
            amountRs = entry.amount,
            candidateItems = candidates
        )
        saveGroceryDraftsLocal(listOf(draft) + cur)
    }

    fun confirmGroceryDraft(draftId: String): Int {
        val cur = loadGroceryDraftsLocal()
        val draft = cur.find { it.id == draftId } ?: return 0
        val next = cur.filterNot { it.id == draftId }
        saveGroceryDraftsLocal(next)
        _groceryDrafts.value = next
        val perItemPairs = if (draft.candidateItems.size == 1 && draft.amountRs > 0.0) {
            listOf(draft.candidateItems.first() to draft.amountRs)
        } else {
            draft.candidateItems.map { it to 0.0 }
        }
        return restockFromGroceryItems(perItemPairs, source = "expense", date = draft.date)
    }

    fun dismissGroceryDraft(draftId: String) {
        val next = loadGroceryDraftsLocal().filterNot { it.id == draftId }
        saveGroceryDraftsLocal(next)
        reloadDraftsOnly()
    }

    // ═══════════════════════════════════════════════════════════════
    // SMS RADAR & WEEKLY MULTI-FILE STATEMENT TALLY
    // ═══════════════════════════════════════════════════════════════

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

    fun ingestIncomingSms(sender: String, body: String, timestampMs: Long) {
        val rawParsed = SmsBankParser.parseSms(sender, body, timestampMs, getOwnPhoneSet()) ?: return
        val decodedName = MerchantAliasEngine.decodeDescription(rawParsed.merchant, rawParsed.recipientPhone, _merchantAliases.value)
        val parsed = rawParsed.copy(merchant = decodedName)
        val existing = loadSmsAlertsLocal()
        if (existing.any { it.id == parsed.id }) return
        val matched = matchSmsAgainstEntries(parsed, _entries.value)
        saveSmsAlertsLocal(listOf(matched) + existing)
        reloadFromLocal()
    }

    fun scanSmsInboxDays(days: Int = 14): Int {
        val cutoffMs = System.currentTimeMillis() - (days.toLong() * 86_400_000L)
        val ownPhones = getOwnPhoneSet()
        val existing = loadSmsAlertsLocal().associateBy { it.id }.toMutableMap()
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
                    val parsed = rawP.copy(merchant = MerchantAliasEngine.decodeDescription(rawP.merchant, rawP.recipientPhone, _merchantAliases.value))
                    if (parsed.id !in existing) {
                        existing[parsed.id] = matchSmsAgainstEntries(parsed, _entries.value)
                        added++
                    }
                }
            }
        } catch (ignored: SecurityException) {
            return -1
        } catch (ignored: Exception) {}

        // Re-check unmatched SMS against latest entries
        val refreshed = existing.values.map { a ->
            if (a.status == "UNMATCHED") matchSmsAgainstEntries(a, _entries.value) else a
        }
        saveSmsAlertsLocal(refreshed)
        reloadFromLocal()
        return added
    }

    private fun matchSmsAgainstEntries(alert: ParsedSmsAlert, entries: List<Entry>): ParsedSmsAlert {
        if (alert.isSelfWalletLoad) return alert.copy(status = "SELF_TRANSFER")
        val deduped = FinanceEngine.dedupeSplitGroups(entries)
        val hit = deduped.firstOrNull { e ->
            if (e.account != alert.account) return@firstOrNull false
            val eAmt = if (e.type == "split") (e.totalAmount ?: e.amount) else e.amount
            val eDir = if (e.type == "income" || e.type == "collect") "CREDIT" else "DEBIT"
            eDir == alert.direction && kotlin.math.abs(eAmt - alert.amount) < 0.01 &&
                try {
                    kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(e.date), LocalDate.parse(alert.date))) <= 2L
                } catch (ignored: Exception) { false }
        }
        return if (hit != null) alert.copy(status = "MATCHED", linkedEntryId = hit.id) else alert
    }

    private fun autoMatchSmsAlertsWithEntry(entry: Entry) {
        val cur = loadSmsAlertsLocal()
        if (cur.none { it.status == "UNMATCHED" }) return
        val updated = cur.map { a ->
            if (a.status == "UNMATCHED") matchSmsAgainstEntries(a, listOf(entry)) else a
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

    private fun resolveFileName(uri: Uri): String {
        try {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0) ?: "statement.pdf"
            }
        } catch (ignored: Exception) {}
        return uri.lastPathSegment?.substringAfterLast("/") ?: "statement.pdf"
    }

    fun runWeeklyTally(
        statements: List<ParsedStatement>,
        days: Int = 7,
        partialMode: Boolean = false
    ): TallySessionResult {
        val rows = statements.filter { !it.isCreditCardStatement }.flatMap { it.rows }
        val today = LocalDate.now().toString()
        val start = rows.minOfOrNull { it.date } ?: today
        val end = rows.maxOfOrNull { it.date } ?: today
        return TallyEngine.reconcileWeekly(
            statements = statements,
            tijoriEntries = _entries.value,
            smsAlerts = _smsAlerts.value,
            ownPhones = getOwnPhoneSet(),
            learnedAliases = _merchantAliases.value,
            watermarks = _watermarks.value,
            windowStart = start,
            windowEnd = end,
            partialMode = partialMode,
            savedLinks = db.getAllTallyLinks()
        )
    }

    suspend fun runTallyAiDetectiveNow(session: TallySessionResult): Result<List<AiDetectiveProposal>> = withContext(Dispatchers.IO) {
        try {
            val props = AiClient.runTallyDetective(session)
            if (props != null) Result.success(props)
            else Result.failure(RuntimeException("Heavy AI unavailable — queued for off-peak retry"))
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
    // v2.3: 4-KEY FIREBASE VAULT, CA REPORTS, PERSISTENT TALLY & AUTO SMS
    // ═══════════════════════════════════════════════════════════════

    fun getGoogleKeySlots(): List<String> {
        val list = getUserGeminiKeysRaw().lines().map { it.trim() }.filter { it.isNotBlank() }
        return List(4) { idx -> list.getOrNull(idx).orEmpty() }
    }

    fun saveFourKeyVaultToFirebase(slots: List<String>, openRouterKey: String) {
        val migrated = AiModelRouter.migrateLegacyKeysToEntries(
            googleKeys = slots,
            openRouterKey = openRouterKey,
            kitchenGeminiKeys = getKitchenGeminiKeysRaw().lines().map { it.trim() }.filter { it.isNotBlank() },
            kitchenOpenRouterKey = getKitchenOpenRouterKey()
        )
        saveApiKeysToFirebase(migrated)
    }

    fun saveKitchenKeysWithFirebase(geminiMultiline: String, openRouterKey: String) {
        saveKitchenApiKeys(geminiMultiline, openRouterKey)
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

        val session = runWeeklyTally(batch.statements, batch.days, batch.partialMode)
        if (session.missingInTijori.isEmpty() && session.missingOnStatement.isEmpty()) {
            saveStatementBatchLocal(batch.copy(aiStatus = "DONE", aiProposals = emptyList(), aiModelUsed = "kotlin-exact"))
            return@withContext true
        }
        val props = AiClient.runTallyDetective(session)
        if (props != null) {
            saveStatementBatchLocal(
                batch.copy(
                    aiStatus = "DONE",
                    aiModelUsed = AiClient.lastAnalysisDiagnostic.substringBefore(" ").ifBlank { "gemini-helium" },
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
        val batchPending = loadSavedStatementBatchLocal()?.aiStatus == "PENDING_AI"
        val smsPending = db.getKv("sms_audit_pending") == "1"
        val caPending = listOf("daily", "weekly", "monthly").any { db.getKv("ca_pending_$it") == "1" }
        return batchPending || smsPending || caPending
    }

    fun shouldSendSaturdayStatementReminderToday(): Boolean {
        val today = LocalDate.now()
        if (today.dayOfWeek != DayOfWeek.SATURDAY) return false
        return db.getKv("last_sat_tally_reminder_day").orEmpty() != today.toString()
    }

    fun markSaturdayStatementReminderSent() {
        db.putKv("last_sat_tally_reminder_day", LocalDate.now().toString())
    }


    // ═══════════════════════════════════════════════════════════════
    // v2.4: CA ARCHIVE, MERCHANT ALIASES, WATERMARKS, ATM ENVELOPE & CC REMINDERS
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
                // Also hydrate latest per-period slot if newer than local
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

    fun learnMerchantAlias(rawDesc: String, cleanLabel: String, phone: String = "") {
        val alias = MerchantAliasEngine.buildLearnedAlias(rawDesc, cleanLabel, phone) ?: return
        val cur = loadMerchantAliasesLocal().toMutableMap()
        val prev = cur[alias.rawKey]
        cur[alias.rawKey] = alias.copy(hits = (prev?.hits ?: 0) + 1, updatedAt = System.currentTimeMillis())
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
     * Finish Week Purge: updates Continuity Watermarks per account (and syncs to Firestore),
     * then wipes raw imported statement rows from local SQLite so nothing sensitive lingers!
     */
    fun finishWeeklyTallyAndPurge(): Int {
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
        val json = gson.toJson(curWm)
        db.putKv("tally_watermarks_json", json)
        db.putKv("tally_watermarks_updated_at", Instant.now().toString())
        db.enqueueSyncOp("SAVE_WATERMARKS", "tally_watermarks", json)
        // Purge raw statement batch from SQLite!
        saveStatementBatchLocal(null)
        scheduleBackgroundSync()
        return updated
    }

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
            asOfDate = todayIso()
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
