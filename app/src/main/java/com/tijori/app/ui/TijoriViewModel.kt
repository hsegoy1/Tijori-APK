package com.tijori.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tijori.app.data.AiChatActionResult
import com.tijori.app.data.AiClient
import com.tijori.app.data.AiInsightDoc
import com.tijori.app.data.AiParsedEntry
import com.tijori.app.data.ApiKeyEntry
import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.QueuedReceipt
import com.tijori.app.data.QueuedReceiptItem
import com.tijori.app.data.RentHistoryPoint
import com.tijori.app.data.RentLedger
import com.tijori.app.data.TijoriRepository
import com.tijori.app.data.EmptyDabba
import com.tijori.app.data.KitchenChatAction
import com.tijori.app.data.KitchenChatMessage
import com.tijori.app.data.KitchenEngine
import com.tijori.app.data.KitchenStateBlob
import com.tijori.app.data.KitchenZone
import com.tijori.app.data.MealLog
import com.tijori.app.data.MealPhotoAnalysis
import com.tijori.app.data.MealSlotPlan
import com.tijori.app.data.PantryDeductionProposal
import com.tijori.app.data.PantryItem
import com.tijori.app.data.SavedDish
import com.tijori.app.data.ScannedPantryItem
import com.tijori.app.data.ShopItem
import com.tijori.app.data.UsualMeal
import com.tijori.app.data.WeightEntry
import com.tijori.app.data.CategoryEngine
import com.tijori.app.data.OfflineClassification
import com.tijori.app.data.PhraseRule
import com.tijori.app.data.ResortPreviewItem
import com.tijori.app.data.AiDetectiveProposal
import com.tijori.app.data.AnalystV2Doc
import com.tijori.app.data.AccountWatermark
import com.tijori.app.data.CaReportDoc
import com.tijori.app.data.MerchantAlias
import com.tijori.app.data.SavedStatementBatch
import com.tijori.app.worker.InsightScheduler
import com.tijori.app.data.FactKind
import com.tijori.app.data.FactsBundle
import com.tijori.app.data.ParsedSmsAlert
import com.tijori.app.data.ParsedStatement
import com.tijori.app.data.AiCleanupItem
import com.tijori.app.data.CookTimerState
import com.tijori.app.data.GroceryRestockDraft
import com.tijori.app.data.PlateDraft
import com.tijori.app.data.PreferenceRule
import com.tijori.app.data.QueuedMealSnap
import com.tijori.app.data.RecurringBill
import com.tijori.app.data.StatementRow
import com.tijori.app.data.TallySessionResult
import com.tijori.app.data.todayIso
import com.tijori.app.worker.CookTimerScheduler
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppSpace { Finance, Kitchen }
enum class AppTab { Home, Ledger, RentPeople, Insights }
enum class KitchenTab { Tonight, Chat, Saved, Pantry }

class TijoriViewModel(app: Application) : AndroidViewModel(app) {
    val repo = TijoriRepository.get(app)
    private val writes = Dispatchers.IO.limitedParallelism(1)

    val entries: StateFlow<List<Entry>> = repo.entries
    val rentLedger: StateFlow<RentLedger> = repo.rentLedger
    val receipts: StateFlow<List<QueuedReceipt>> = repo.receipts
    val pendingSyncCount: StateFlow<Int> = repo.pendingSyncCount
    val insights: StateFlow<Map<String, AiInsightDoc>> = repo.insights
    val isSyncing: StateFlow<Boolean> = repo.isSyncing
    val kitchen: StateFlow<KitchenStateBlob> = repo.kitchen
    val phraseRules: StateFlow<Map<String, PhraseRule>> = repo.phraseRules
    val analystV2Docs: StateFlow<Map<String, AnalystV2Doc>> = repo.analystV2Docs
    val caReports: StateFlow<Map<String, CaReportDoc>> = repo.caReports
    val caArchive: StateFlow<List<CaReportDoc>> = repo.caArchive
    val merchantAliases: StateFlow<Map<String, MerchantAlias>> = repo.merchantAliases
    val watermarks: StateFlow<Map<String, AccountWatermark>> = repo.watermarks
    val apiKeys: StateFlow<List<ApiKeyEntry>> = repo.apiKeys

    private val _autoDeleteStatements = MutableStateFlow(repo.isAutoDeleteStatementsEnabled())
    val autoDeleteStatements: StateFlow<Boolean> = _autoDeleteStatements.asStateFlow()
    val savedStatementBatch: StateFlow<SavedStatementBatch?> = repo.savedStatementBatch
    val smsAlerts: StateFlow<List<ParsedSmsAlert>> = repo.smsAlerts
    val smsAiProposals: StateFlow<List<AiDetectiveProposal>> = repo.smsAiProposals
    val plateDrafts: StateFlow<List<PlateDraft>> = repo.plateDrafts
    val groceryDrafts: StateFlow<List<GroceryRestockDraft>> = repo.groceryDrafts
    val hygieneItems: StateFlow<List<AiCleanupItem>> = repo.hygieneItems
    val recurringBills: StateFlow<List<RecurringBill>> = repo.recurringBills

    private val _showTallyScreen = MutableStateFlow(false)
    val showTallyScreen: StateFlow<Boolean> = _showTallyScreen.asStateFlow()

    private val _uploadedStatements = MutableStateFlow<List<ParsedStatement>>(repo.savedStatementBatch.value?.statements.orEmpty())
    val uploadedStatements: StateFlow<List<ParsedStatement>> = _uploadedStatements.asStateFlow()

    private val _tallyDays = MutableStateFlow(repo.savedStatementBatch.value?.days ?: 7)
    val tallyDays: StateFlow<Int> = _tallyDays.asStateFlow()

    private val _tallyPartialMode = MutableStateFlow(repo.savedStatementBatch.value?.partialMode ?: false)
    val tallyPartialMode: StateFlow<Boolean> = _tallyPartialMode.asStateFlow()

    private val _tallySession = MutableStateFlow<TallySessionResult?>(null)
    val tallySession: StateFlow<TallySessionResult?> = _tallySession.asStateFlow()

    private val _isRunningTallyAi = MutableStateFlow(false)
    val isRunningTallyAi: StateFlow<Boolean> = _isRunningTallyAi.asStateFlow()

    // Triple(newCategoryId, similarEntryIds, displayLabel)
    private val _similarBulkPrompt = MutableStateFlow<Triple<String, List<String>, String>?>(null)
    val similarBulkPrompt: StateFlow<Triple<String, List<String>, String>?> = _similarBulkPrompt.asStateFlow()

    private val _resortPreview = MutableStateFlow<List<ResortPreviewItem>?>(null)
    val resortPreview: StateFlow<List<ResortPreviewItem>?> = _resortPreview.asStateFlow()

    private val _canUndoResort = MutableStateFlow(repo.hasResortUndo())
    val canUndoResort: StateFlow<Boolean> = _canUndoResort.asStateFlow()

    private val _activeSpace = MutableStateFlow(if (repo.getActiveSpace() == "KITCHEN") AppSpace.Kitchen else AppSpace.Finance)
    val activeSpace: StateFlow<AppSpace> = _activeSpace.asStateFlow()

    private val _kitchenTab = MutableStateFlow(KitchenTab.Tonight)
    val kitchenTab: StateFlow<KitchenTab> = _kitchenTab.asStateFlow()

    private val _pantrySubTab = MutableStateFlow(0) // 0=Active, 1=Buy List, 2=Staples & Gear
    val pantrySubTab: StateFlow<Int> = _pantrySubTab.asStateFlow()

    private val _isRefreshingTonight = MutableStateFlow(false)
    val isRefreshingTonight: StateFlow<Boolean> = _isRefreshingTonight.asStateFlow()

    private val _isPlanningWeeklyShop = MutableStateFlow(false)
    val isPlanningWeeklyShop: StateFlow<Boolean> = _isPlanningWeeklyShop.asStateFlow()

    private val _weeklyShopPlan = MutableStateFlow<Pair<String, List<ShopItem>>?>(null)
    val weeklyShopPlan: StateFlow<Pair<String, List<ShopItem>>?> = _weeklyShopPlan.asStateFlow()

    private val _activeCookMeal = MutableStateFlow<MealSlotPlan?>(null)
    val activeCookMeal: StateFlow<MealSlotPlan?> = _activeCookMeal.asStateFlow()

    private val _isKitchenChatSending = MutableStateFlow(false)
    val isKitchenChatSending: StateFlow<Boolean> = _isKitchenChatSending.asStateFlow()
    private var activeKitchenChatJob: Job? = null

    val queuedMealSnaps: StateFlow<List<QueuedMealSnap>> = repo.queuedMealSnaps
    val cookTimers: StateFlow<Map<String, CookTimerState>> = repo.cookTimers

    private val _kitchenChatAutoVoice = MutableStateFlow(false)
    val kitchenChatAutoVoice: StateFlow<Boolean> = _kitchenChatAutoVoice.asStateFlow()

    private val _pendingChatPhotos = MutableStateFlow<List<String>>(emptyList())
    val pendingChatPhotos: StateFlow<List<String>> = _pendingChatPhotos.asStateFlow()

    private val _isAdjustingMeal = MutableStateFlow(false)
    val isAdjustingMeal: StateFlow<Boolean> = _isAdjustingMeal.asStateFlow()

    private val _showFridgeCheckSheet = MutableStateFlow(false)
    val showFridgeCheckSheet: StateFlow<Boolean> = _showFridgeCheckSheet.asStateFlow()

    private val _canUndoKitchen = MutableStateFlow(false)
    val canUndoKitchen: StateFlow<Boolean> = _canUndoKitchen.asStateFlow()

    private val _isScanningPantry = MutableStateFlow(false)
    val isScanningPantry: StateFlow<Boolean> = _isScanningPantry.asStateFlow()

    private val _pendingPantryScan = MutableStateFlow<Triple<String, List<ScannedPantryItem>, String>?>(null)
    val pendingPantryScan: StateFlow<Triple<String, List<ScannedPantryItem>, String>?> = _pendingPantryScan.asStateFlow()

    private val _manualPantrySheet = MutableStateFlow<Pair<String, String?>?>(null)
    val manualPantrySheet: StateFlow<Pair<String, String?>?> = _manualPantrySheet.asStateFlow()

    private val _isGeneratingMealPlan = MutableStateFlow(false)
    val isGeneratingMealPlan: StateFlow<Boolean> = _isGeneratingMealPlan.asStateFlow()

    private val _mealSnapSheet = MutableStateFlow<Pair<String?, String>?>(null)
    val mealSnapSheet: StateFlow<Pair<String?, String>?> = _mealSnapSheet.asStateFlow()

    private val _isAnalyzingMeal = MutableStateFlow(false)
    val isAnalyzingMeal: StateFlow<Boolean> = _isAnalyzingMeal.asStateFlow()

    private val _mealPhotoAnalysis = MutableStateFlow<MealPhotoAnalysis?>(null)
    val mealPhotoAnalysis: StateFlow<MealPhotoAnalysis?> = _mealPhotoAnalysis.asStateFlow()

    private val _selectedTab = MutableStateFlow(AppTab.Home)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _privacyHidden = MutableStateFlow(repo.getPrivacyHidden())
    val privacyHidden: StateFlow<Boolean> = _privacyHidden.asStateFlow()

    private val _showQuickLogSheet = MutableStateFlow(false)
    val showQuickLogSheet: StateFlow<Boolean> = _showQuickLogSheet.asStateFlow()

    private val _editingEntry = MutableStateFlow<Entry?>(null)
    val editingEntry: StateFlow<Entry?> = _editingEntry.asStateFlow()

    private val _prefillEntry = MutableStateFlow<Entry?>(null)
    val prefillEntry: StateFlow<Entry?> = _prefillEntry.asStateFlow()

    private val _showPayCcSheet = MutableStateFlow(false)
    val showPayCcSheet: StateFlow<Boolean> = _showPayCcSheet.asStateFlow()

    private val _showReconcileSheet = MutableStateFlow(false)
    val showReconcileSheet: StateFlow<Boolean> = _showReconcileSheet.asStateFlow()

    private val _showAiChatSheet = MutableStateFlow(false)
    val showAiChatSheet: StateFlow<Boolean> = _showAiChatSheet.asStateFlow()

    private val _showSettingsSheet = MutableStateFlow(false)
    val showSettingsSheet: StateFlow<Boolean> = _showSettingsSheet.asStateFlow()

    private val _reviewingReceipt = MutableStateFlow<QueuedReceipt?>(null)
    val reviewingReceipt: StateFlow<QueuedReceipt?> = _reviewingReceipt.asStateFlow()

    private val _showSpendDetail = MutableStateFlow(false)
    val showSpendDetail: StateFlow<Boolean> = _showSpendDetail.asStateFlow()

    private val _rentPeopleSubTab = MutableStateFlow(0)
    val rentPeopleSubTab: StateFlow<Int> = _rentPeopleSubTab.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _lastDeletedEntry = MutableStateFlow<Entry?>(null)
    val lastDeletedEntry: StateFlow<Entry?> = _lastDeletedEntry.asStateFlow()

    private val _isRegeneratingInsight = MutableStateFlow(false)
    val isRegeneratingInsight: StateFlow<Boolean> = _isRegeneratingInsight.asStateFlow()

    private val _aiChatResult = MutableStateFlow<AiChatActionResult?>(null)
    val aiChatResult: StateFlow<AiChatActionResult?> = _aiChatResult.asStateFlow()

    private val _aiChatLoading = MutableStateFlow(false)
    val aiChatLoading: StateFlow<Boolean> = _aiChatLoading.asStateFlow()

    init {
        viewModelScope.launch {
            repo.syncWithFirestoreNow()
            try { repo.runScheduledInsightsIfDue() } catch (ignored: Exception) {}
        }
    }

    fun selectTab(tab: AppTab) {
        _showSpendDetail.value = false
        _showTallyScreen.value = false
        _selectedTab.value = tab
    }

    fun openTallyScreen() {
        _showSpendDetail.value = false
        _showTallyScreen.value = true
    }

    fun closeTallyScreen() { _showTallyScreen.value = false }

    fun openRentTab() {
        _showSpendDetail.value = false
        _rentPeopleSubTab.value = 0
        _selectedTab.value = AppTab.RentPeople
    }

    fun openPeopleTab() {
        _showSpendDetail.value = false
        _rentPeopleSubTab.value = 1
        _selectedTab.value = AppTab.RentPeople
    }

    fun openInsightsTab() {
        _showSpendDetail.value = false
        _selectedTab.value = AppTab.Insights
    }

    fun setRentPeopleSubTab(idx: Int) { _rentPeopleSubTab.value = idx }

    fun togglePrivacy() {
        val next = !_privacyHidden.value
        _privacyHidden.value = next
        repo.setPrivacyHidden(next)
    }

    fun openQuickLog(edit: Entry? = null) {
        _prefillEntry.value = null
        _editingEntry.value = edit
        _showQuickLogSheet.value = true
    }

    fun openQuickLogFromAi(parsed: AiParsedEntry) {
        _showAiChatSheet.value = false
        _editingEntry.value = null
        _prefillEntry.value = Entry(
            id = "",
            date = parsed.date,
            type = parsed.type,
            amount = parsed.amount,
            category = parsed.category,
            subcategory = parsed.subcategory,
            account = parsed.account,
            person = parsed.person,
            note = parsed.note
        )
        _showQuickLogSheet.value = true
    }

    fun closeQuickLog() {
        _showQuickLogSheet.value = false
        _editingEntry.value = null
        _prefillEntry.value = null
    }

    fun openPayCc() { _showPayCcSheet.value = true }
    fun closePayCc() { _showPayCcSheet.value = false }

    fun openReconcile() { _showReconcileSheet.value = true }
    fun closeReconcile() { _showReconcileSheet.value = false }

    fun openAiChat() { _showAiChatSheet.value = true }
    fun closeAiChat() { _showAiChatSheet.value = false }

    fun openSettings() { _showSettingsSheet.value = true }
    fun closeSettings() { _showSettingsSheet.value = false }

    fun openSpendDetail() { _showSpendDetail.value = true }
    fun closeSpendDetail() { _showSpendDetail.value = false }

    fun openReceiptReview(r: QueuedReceipt) { _reviewingReceipt.value = r }
    fun openReceiptReviewById(id: String?) {
        val list = receipts.value
        val target = if (id != null) list.find { it.id == id } else list.firstOrNull { it.status == "READY" }
        if (target != null) _reviewingReceipt.value = target
    }
    fun closeReceiptReview() { _reviewingReceipt.value = null }

    fun clearToast() { _toastMessage.value = null }
    fun clearUndoBuffer() {
        _lastDeletedEntry.value = null
        _canUndoKitchen.value = false
    }

    fun showMessage(msg: String) {
        _lastDeletedEntry.value = null
        _canUndoKitchen.value = false
        _toastMessage.value = msg
    }

    fun showKitchenUndoMessage(msg: String) {
        _lastDeletedEntry.value = null
        _canUndoKitchen.value = true
        _toastMessage.value = msg
    }

    fun syncNow(silent: Boolean = false) {
        viewModelScope.launch {
            val res = repo.syncWithFirestoreNow()
            if (!silent) {
                res.onSuccess { n -> showMessage("Synced $n entries") }
                res.onFailure { showMessage("Offline — saved locally") }
            }
        }
    }

    fun saveEntry(entry: Entry, isEdit: Boolean) {
        closeQuickLog()
        viewModelScope.launch {
            withContext(writes) {
                if (isEdit) repo.updateEntryOfflineFirst(entry) else repo.addEntryOfflineFirst(entry)
            }
            showMessage(if (isEdit) "Updated" else "Saved")
        }
    }

    fun saveSplitEntries(entriesList: List<Entry>) {
        closeQuickLog()
        viewModelScope.launch {
            withContext(writes) {
                repo.addEntriesOfflineFirst(entriesList)
            }
            showMessage("Split saved (${entriesList.size} ${if (entriesList.size == 1) "person" else "people"})")
        }
    }

    fun deleteEntry(id: String) {
        viewModelScope.launch {
            val deleted = withContext(writes) { repo.deleteEntryOfflineFirst(id) }
            _canUndoKitchen.value = false
            _lastDeletedEntry.value = deleted
            _toastMessage.value = "Entry deleted"
        }
    }

    fun undoDelete() {
        val item = _lastDeletedEntry.value
        if (item != null) {
            _lastDeletedEntry.value = null
            viewModelScope.launch {
                withContext(writes) { repo.restoreEntryOfflineFirst(item) }
                showMessage("Restored entry")
            }
            return
        }
        if (_canUndoKitchen.value) {
            _canUndoKitchen.value = false
            if (repo.undoLastKitchenChange()) showMessage("Undone")
        }
    }

    fun payCreditCard(amount: Double, note: String) {
        val entry = Entry(
            id = System.currentTimeMillis().toString(),
            date = todayIso(),
            type = "cc_payment",
            amount = amount,
            account = "Bank",
            category = "Finance & Fees",
            subcategory = "Card Annual Fees",
            note = note.ifBlank { "Credit card bill payment" },
            syncStatus = "PENDING"
        )
        closePayCc()
        viewModelScope.launch {
            withContext(writes) { repo.addEntryOfflineFirst(entry) }
            showMessage("CC bill settled from Bank")
        }
    }

    fun reconcileBalance(account: String, diff: Double, note: String) {
        val entry = Entry(
            id = System.currentTimeMillis().toString(),
            date = todayIso(),
            type = "adjustment",
            amount = diff,
            account = account,
            category = "Miscellaneous",
            subcategory = "Uncategorized",
            note = note,
            syncStatus = "PENDING"
        )
        viewModelScope.launch {
            withContext(writes) { repo.addEntryOfflineFirst(entry) }
            closeReconcile()
            showMessage("$account reconciled")
        }
    }

    fun collectFromPerson(person: String, amount: Double, note: String) {
        val entry = Entry(
            id = System.currentTimeMillis().toString(),
            date = todayIso(),
            type = "collect",
            amount = amount,
            account = "Bank",
            person = person,
            note = note.ifBlank { "Payment from $person" },
            syncStatus = "PENDING"
        )
        repo.addEntryOfflineFirst(entry)
        showMessage("Collected from $person")
    }

    fun updateMonthlyRent(newRent: Double, fromYear: Int, fromMonthIdx: Int) {
        val cur = rentLedger.value
        val fromKey = NepaliCalendar.absKey(fromYear, fromMonthIdx)
        val nextHist = cur.rentHistory.filterNot { it.fromKey == fromKey } + RentHistoryPoint(fromKey, newRent)
        repo.saveRentLedgerOfflineFirst(
            cur.copy(
                monthlyRent = newRent,
                rentHistory = nextHist.sortedBy { it.fromKey }
            )
        )
        showMessage("Rent updated from ${NepaliCalendar.absToLabel(fromKey)}")
    }

    fun payRent(anchorAbs: Int, amount: Double, account: String) {
        val covered = repo.payRentOfflineFirst(anchorAbs, amount, account)
        if (covered > 0) showMessage("Rent logged — covers $covered month${if (covered > 1) "s" else ""}")
        else showMessage("Set monthly rent first")
    }

    fun onReceiptCaptured(imagePath: String) {
        repo.enqueueOfflineReceipt(imagePath)
        showMessage("Receipt saved — scanning automatically when online")
    }

    fun retryReceipt(id: String) {
        repo.retryFailedReceipt(id)
        showMessage("Retrying scan…")
    }

    fun discardReceipt(id: String) {
        repo.discardReceipt(id)
        closeReceiptReview()
        showMessage("Receipt discarded")
    }

    fun commitReceipt(
        receiptId: String,
        items: List<QueuedReceiptItem>,
        account: String,
        extraNote: String,
        splitPerson: String?,
        yourShare: Double?,
        targetMainEntryId: String? = null
    ) {
        closeReceiptReview()
        viewModelScope.launch {
            withContext(writes) {
                repo.commitReviewedReceipt(receiptId, items, account, extraNote, splitPerson, yourShare, targetMainEntryId)
            }
            showMessage(if (targetMainEntryId != null) "Added branches to Main purchase ✓" else "Receipt logged ✓")
        }
    }

    fun regenerateInsight(periodType: String) {
        if (_isRegeneratingInsight.value) return
        viewModelScope.launch {
            _isRegeneratingInsight.value = true
            val res = repo.regenerateInsightNow(periodType)
            _isRegeneratingInsight.value = false
            res.onSuccess { showMessage("AI analysis updated (${it.model})") }
            res.onFailure { e -> showMessage(e.message ?: "Offline — try when online") }
        }
    }

    fun runAutoInsightCheckNow() {
        if (_isRegeneratingInsight.value) return
        viewModelScope.launch {
            _isRegeneratingInsight.value = true
            val ran = try { repo.runScheduledInsightsIfDue() } catch (ignored: Exception) { emptyList() }
            _isRegeneratingInsight.value = false
            showMessage(if (ran.isNotEmpty()) "Generated ${ran.joinToString(", ")} report${if (ran.size > 1) "s" else ""}" else "All scheduled reports up to date")
        }
    }

    private val _categoryAiReports = MutableStateFlow<Map<String, AiClient.CategoryAiSummary>>(emptyMap())
    val categoryAiReports: StateFlow<Map<String, AiClient.CategoryAiSummary>> = _categoryAiReports.asStateFlow()

    private val _categoryAiLoadingKey = MutableStateFlow<String?>(null)
    val categoryAiLoadingKey: StateFlow<String?> = _categoryAiLoadingKey.asStateFlow()

    private val _categoryAiErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val categoryAiErrors: StateFlow<Map<String, String>> = _categoryAiErrors.asStateFlow()

    fun analyzeCategory(
        category: String,
        range: String,
        rangeLabel: String,
        items: List<FinanceEngine.CategorySpendItem>,
        totalAmount: Double
    ) {
        val key = "$range|$category"
        if (_categoryAiLoadingKey.value == key) return
        viewModelScope.launch {
            _categoryAiLoadingKey.value = key
            _categoryAiErrors.value = _categoryAiErrors.value - key
            val res = withContext(Dispatchers.IO) {
                AiClient.analyzeCategorySpend(category, rangeLabel, totalAmount, items)
            }
            if (_categoryAiLoadingKey.value == key) _categoryAiLoadingKey.value = null
            res.onSuccess { report ->
                _categoryAiReports.value = _categoryAiReports.value + (key to report)
            }
            res.onFailure { err ->
                _categoryAiErrors.value = _categoryAiErrors.value + (key to (err.message ?: "Unable to run analysis right now"))
            }
        }
    }

    fun saveApiKeys(geminiMultiline: String, openRouterKey: String) {
        repo.saveApiKeys(geminiMultiline, openRouterKey)
        showMessage("AI keys saved")
    }

    fun clearAiResult() {
        _aiChatResult.value = null
    }

    fun sendAiCommand(text: String) {
        if (text.isBlank() || _aiChatLoading.value) return
        viewModelScope.launch {
            _aiChatLoading.value = true
            val res = repo.runAiCommand(text.trim())
            _aiChatLoading.value = false
            res.onSuccess { _aiChatResult.value = it }
            res.onFailure { err ->
                _aiChatResult.value = AiChatActionResult(
                    type = "chat",
                    message = err.message ?: "Offline — AI needs internet"
                )
            }
        }
    }

    fun logAiParsedEntries(list: List<AiParsedEntry>, accountOverride: String) {
        val valid = list.filter { it.amount > 0.0 }
        if (valid.isEmpty()) return
        val baseId = System.currentTimeMillis()
        val mapped = valid.mapIndexed { idx, p ->
            Entry(
                id = (baseId + idx).toString(),
                date = p.date.takeIf { it.length == 10 } ?: todayIso(),
                type = p.type,
                amount = p.amount,
                category = p.category,
                subcategory = p.subcategory,
                account = if (accountOverride == "Credit Card") "Credit Card" else "Bank",
                person = p.person,
                note = p.note.ifBlank { p.category },
                syncStatus = "PENDING"
            )
        }
        repo.addEntriesOfflineFirst(mapped)
        _aiChatResult.value = null
        closeAiChat()
        showMessage(if (mapped.size == 1) "Logged ${com.tijori.app.data.fmtRs(mapped.first().amount)}" else "Logged ${mapped.size} items")
    }

    // ═══════════════════════════════════════════════════════════════
    // 2-IN-1 SPACE SWITCHING & KITCHEN ACTIONS
    // ═══════════════════════════════════════════════════════════════

    fun toggleSpace() {
        val next = if (_activeSpace.value == AppSpace.Finance) AppSpace.Kitchen else AppSpace.Finance
        _activeSpace.value = next
        repo.setActiveSpace(if (next == AppSpace.Kitchen) "KITCHEN" else "FINANCE")
    }

    fun switchToSpace(space: AppSpace) {
        _activeSpace.value = space
        repo.setActiveSpace(if (space == AppSpace.Kitchen) "KITCHEN" else "FINANCE")
    }

    fun selectKitchenTab(tab: KitchenTab) {
        _activeSpace.value = AppSpace.Kitchen
        repo.setActiveSpace("KITCHEN")
        _kitchenTab.value = tab
    }

    fun saveFourKeyVault(slots: List<String>, openRouterKey: String) {
        repo.saveFourKeyVaultToFirebase(slots, openRouterKey)
        showMessage("AI keys saved & synced to Firebase")
    }

    fun saveKitchenApiKeys(geminiMultiline: String, openRouterKey: String) {
        repo.saveKitchenKeysWithFirebase(geminiMultiline, openRouterKey)
        showMessage("Kitchen AI keys saved & synced")
    }

    fun addOrUpdateApiKey(entry: ApiKeyEntry) {
        val isNew = apiKeys.value.none { it.id == entry.id }
        repo.addOrUpdateApiKey(entry)
        showMessage(if (isNew) "API key added & synced" else "API key updated & synced")
    }

    fun deleteApiKey(id: String) {
        repo.deleteApiKey(id)
        showMessage("API key removed")
    }

    fun toggleApiKeyEnabled(id: String) {
        repo.toggleApiKeyEnabled(id)
    }

    fun updateKitchenProfile(heightCm: Int, weightKg: Double, kcalTarget: Int, proteinTarget: Int) {
        repo.updateKitchenState { k ->
            k.copy(
                profile = k.profile.copy(
                    heightCm = heightCm.coerceIn(120, 220),
                    weightKg = weightKg.coerceIn(35.0, 200.0),
                    dailyKcalTarget = kcalTarget.coerceIn(1100, 4000),
                    dailyProteinTarget = proteinTarget.coerceIn(50, 260)
                )
            )
        }
        showMessage("Profile saved")
    }

    fun logKitchenWeight(weightKg: Double) {
        repo.updateKitchenState { k ->
            val today = todayIso()
            val hist = (k.profile.weightHistory.filterNot { it.date == today } + WeightEntry(today, weightKg)).takeLast(60)
            k.copy(profile = k.profile.copy(weightKg = weightKg, weightHistory = hist))
        }
        showMessage("Logged $weightKg kg")
    }

    fun toggleKitchenGear(gear: String) {
        repo.updateKitchenState { k ->
            val cur = k.profile.equipment
            val next = if (gear in cur) cur - gear else cur + gear
            k.copy(profile = k.profile.copy(equipment = next))
        }
    }

    fun addCustomKitchenGear(gear: String) {
        repo.updateKitchenState { k ->
            if (gear in k.profile.equipment) k else k.copy(profile = k.profile.copy(equipment = k.profile.equipment + gear))
        }
    }

    fun addKitchenZone(name: String, kind: String) {
        repo.updateKitchenState { k ->
            k.copy(zones = k.zones + KitchenZone(id = "z_${System.currentTimeMillis()}", name = name, kind = kind))
        }
        showMessage("Zone added")
    }

    fun setZonePhoto(zoneId: String, photoPath: String) {
        repo.updateKitchenState { k ->
            k.copy(zones = k.zones.map { if (it.id == zoneId) it.copy(photoPath = photoPath) else it })
        }
        showMessage("Zone photo saved")
    }

    fun deleteKitchenZone(zoneId: String) {
        repo.updateKitchenState { k ->
            val remaining = k.zones.filterNot { it.id == zoneId }
            val fallback = remaining.firstOrNull()?.id ?: ""
            k.copy(
                zones = remaining,
                items = k.items.map { if (it.zoneId == zoneId) it.copy(zoneId = fallback) else it },
                emptyDabbas = k.emptyDabbas.map { if (it.zoneId == zoneId) it.copy(zoneId = fallback) else it }
            )
        }
    }

    fun scanPantryImageForZone(zoneId: String, imagePath: String) {
        if (_isScanningPantry.value) return
        val zoneName = kitchen.value.zones.find { it.id == zoneId }?.name ?: "Kitchen"
        viewModelScope.launch {
            _isScanningPantry.value = true
            val res = repo.scanPantryPhotoNow(imagePath, zoneName)
            _isScanningPantry.value = false
            res.onSuccess { list ->
                _pendingPantryScan.value = Triple(zoneId, list, imagePath)
            }
            res.onFailure { e ->
                showMessage(e.message ?: "Scan failed — check internet")
            }
        }
    }

    fun closePantryScanReview() { _pendingPantryScan.value = null }

    fun commitScannedPantryItems(zoneId: String, items: List<ScannedPantryItem>, photoPath: String) {
        val baseId = System.currentTimeMillis()
        val today = todayIso()
        repo.updateKitchenState { k ->
            val nextItems = k.items.toMutableList()
            val nextEmpty = k.emptyDabbas.toMutableList()
            items.forEachIndexed { idx, sc ->
                if (sc.isEmptyContainer) {
                    nextEmpty.add(
                        0,
                        EmptyDabba(
                            id = "ed_${baseId + idx}",
                            zoneId = zoneId,
                            size = sc.dabbaSize.ifBlank { "Medium" },
                            label = sc.name
                        )
                    )
                } else {
                    nextItems.add(
                        0,
                        PantryItem(
                            id = "pi_${baseId + idx}",
                            zoneId = zoneId,
                            name = sc.name,
                            category = sc.category,
                            fillLevel = sc.fillLevel,
                            estimatedPortions = sc.estimatedPortions.coerceAtLeast(1),
                            portionUnit = sc.portionUnit,
                            isPerishable = sc.isPerishable,
                            addedDate = today,
                            freshDays = sc.freshDays,
                            dabbaSize = sc.dabbaSize,
                            photoPath = photoPath
                        )
                    )
                }
            }
            k.copy(items = nextItems, emptyDabbas = nextEmpty)
        }
        closePantryScanReview()
        showMessage("Mapped ${items.size} item(s)")
    }

    fun openManualPantryItemSheet(zoneId: String, consumeDabbaId: String? = null) {
        _manualPantrySheet.value = zoneId to consumeDabbaId
    }

    fun closeManualPantryItemSheet() { _manualPantrySheet.value = null }

    fun addManualPantryItem(item: PantryItem, consumeDabbaId: String?) {
        repo.updateKitchenState { k ->
            k.copy(
                items = listOf(item) + k.items,
                emptyDabbas = if (consumeDabbaId != null) k.emptyDabbas.filterNot { it.id == consumeDabbaId } else k.emptyDabbas
            )
        }
        closeManualPantryItemSheet()
        showMessage("Added ${item.name}")
    }

    fun setPantryItemFill(itemId: String, nextFill: String) = repo.setPantryItemFill(itemId, nextFill)

    fun deletePantryItem(itemId: String) {
        repo.updateKitchenState { k -> k.copy(items = k.items.filterNot { it.id == itemId }) }
    }

    fun addEmptyDabba(zoneId: String, size: String, label: String) {
        repo.updateKitchenState { k ->
            k.copy(emptyDabbas = listOf(EmptyDabba(id = "ed_${System.currentTimeMillis()}", zoneId = zoneId, size = size, label = label)) + k.emptyDabbas)
        }
        showMessage("Registered empty $size dabba")
    }

    fun deleteEmptyDabba(dabbaId: String) {
        repo.updateKitchenState { k -> k.copy(emptyDabbas = k.emptyDabbas.filterNot { it.id == dabbaId }) }
    }

    fun completeKitchenMappingAndLaunch() {
        repo.updateKitchenState { k ->
            k.copy(profile = k.profile.copy(mappingCompleted = true))
        }
        _kitchenTab.value = KitchenTab.Tonight
        showMessage("Kitchen launched! Generating your 4-day meal plan…")
        generateFourDayMealPlan()
    }

    fun reopenKitchenMappingWizard() {
        repo.updateKitchenState { k ->
            k.copy(profile = k.profile.copy(mappingCompleted = false))
        }
    }

    private val _kitchenImportSheet = MutableStateFlow<String?>(null) // null = closed, "" or JSON = open
    val kitchenImportSheet: StateFlow<String?> = _kitchenImportSheet.asStateFlow()

    fun openKitchenImportExportSheet(prefillJson: String = "") {
        _kitchenImportSheet.value = prefillJson
    }

    fun updateKitchenImportSheetText(text: String) {
        if (_kitchenImportSheet.value != null) {
            _kitchenImportSheet.value = text
        }
    }

    fun closeKitchenImportExportSheet() {
        _kitchenImportSheet.value = null
    }

    fun addOrUpdateUtensil(utensil: com.tijori.app.data.KitchenUtensil) {
        repo.addOrUpdateUtensil(utensil)
        showMessage("Saved ${utensil.name}")
    }

    fun removeUtensil(utensilId: String) {
        repo.removeUtensil(utensilId)
        showMessage("Removed cookware item")
    }

    fun exportKitchenInventoryJson(): String = repo.exportKitchenInventoryJson()

    fun importKitchenInventory(
        rawJson: String,
        mode: com.tijori.app.data.KitchenInventoryCodec.ImportMode
    ): Result<com.tijori.app.data.KitchenInventoryCodec.ParsedKitchenImport> {
        val hadPlanBefore = kitchen.value.mealPlan != null
        val res = repo.importKitchenInventory(rawJson, mode)
        res.onSuccess { parsed ->
            val zCount = parsed.zones.size.takeIf { it > 0 } ?: kitchen.value.zones.size
            val iCount = parsed.items.size
            val uCount = parsed.utensils.size
            closeKitchenImportExportSheet()
            _kitchenTab.value = KitchenTab.Pantry
            showMessage("Imported $iCount items & $uCount vada across $zCount zones ✓")
            if (!hadPlanBefore && kitchen.value.mealPlan == null) {
                generateFourDayMealPlan()
            }
        }
        return res
    }

    fun generateFourDayMealPlan() {
        if (_isGeneratingMealPlan.value) return
        viewModelScope.launch {
            _isGeneratingMealPlan.value = true
            val res = repo.generateFourDayPlanNow()
            _isGeneratingMealPlan.value = false
            res.onSuccess { p -> showMessage("4-day plan ready (${p.model})") }
            res.onFailure { e -> showMessage(e.message ?: "Offline — cached backup active") }
        }
    }

    fun openMealSnapSheet(photoPath: String?, hint: String) {
        _mealPhotoAnalysis.value = null
        _mealSnapSheet.value = photoPath to hint
    }

    fun closeMealSnapSheet() {
        _mealSnapSheet.value = null
        _mealPhotoAnalysis.value = null
    }

    fun analyzeMealNow(photoPath: String?, hint: String, ateOutside: Boolean) {
        if (_isAnalyzingMeal.value) return
        viewModelScope.launch {
            _isAnalyzingMeal.value = true
            val res = repo.analyzeMealPlateNow(photoPath, hint, ateOutside)
            _isAnalyzingMeal.value = false
            res.onSuccess { _mealPhotoAnalysis.value = it }
            res.onFailure { e -> showMessage(e.message ?: "Offline — AI needs internet") }
        }
    }

    fun commitMealLog(meal: MealLog, deductions: List<PantryDeductionProposal>) {
        repo.logMealAndApplyDeductions(meal, deductions)
        closeMealSnapSheet()
        showMessage("Logged ${meal.title} (${meal.kcal} kcal · ${meal.proteinG}g P)")
    }

    fun quickLogPlannedMeal(plan: MealSlotPlan) {
        val deducted = repo.logTonightMealAndDeduct(plan, ateOutside = false)
        val suffix = if (deducted.isNotEmpty()) " · deducted ${deducted.joinToString(", ")}" else ""
        showKitchenUndoMessage("Marked eaten (${plan.kcal} kcal · ${plan.proteinG}g P)$suffix")
    }

    fun deleteMealLog(mealId: String) = repo.deleteMealLog(mealId)

    fun selectPantrySubTab(idx: Int) {
        _pantrySubTab.value = idx.coerceIn(0, 2)
    }

    fun openKitchenChat(autoStartVoice: Boolean = false) {
        _activeSpace.value = AppSpace.Kitchen
        repo.setActiveSpace("KITCHEN")
        _kitchenTab.value = KitchenTab.Chat
        _kitchenChatAutoVoice.value = autoStartVoice
    }

    fun consumeKitchenChatAutoVoice() {
        _kitchenChatAutoVoice.value = false
    }

    fun openCookMode(meal: MealSlotPlan) {
        _activeCookMeal.value = meal
    }

    fun openCookModeForSlot(slotKey: String?) {
        val k = kitchen.value
        val now = java.time.LocalTime.now()
        val day = KitchenEngine.selectDayPlan(k.mealPlan, todayIso())
        val target = when {
            day == null -> null
            !slotKey.isNullOrBlank() -> day.meals.firstOrNull {
                KitchenEngine.normalizeSlot(it.slot) == KitchenEngine.normalizeSlot(slotKey)
            }
            else -> KitchenEngine.selectUpNextMeal(k.mealPlan, todayIso(), now.hour, now.minute)?.second
        }
        if (target != null) {
            _activeSpace.value = AppSpace.Kitchen
            repo.setActiveSpace("KITCHEN")
            _activeCookMeal.value = target
        } else {
            selectKitchenTab(KitchenTab.Saved)
        }
    }

    fun closeCookMode() {
        _activeCookMeal.value = null
    }

    // ─── Process-Death-Resilient Cook Mode Timers ──────────────────────
    fun startOrResumeCookTimer(
        timerKey: String,
        mealTitle: String,
        stepLabel: String,
        durationSec: Int
    ) {
        val cur = cookTimers.value.toMutableMap()
        val existing = cur[timerKey]
        val remainingSec = when {
            existing != null && !existing.isRunning && existing.pausedRemainingSec > 0 -> existing.pausedRemainingSec
            else -> durationSec.coerceAtLeast(1)
        }
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val endElapsed = nowElapsed + remainingSec * 1000L
        val endWall = nowWall + remainingSec * 1000L
        val state = CookTimerState(
            key = timerKey,
            mealTitle = mealTitle,
            stepLabel = stepLabel,
            durationSec = durationSec.coerceAtLeast(1),
            endAtElapsedMs = endElapsed,
            endAtWallMs = endWall,
            pausedRemainingSec = 0,
            isRunning = true
        )
        cur[timerKey] = state
        repo.saveCookTimers(cur)
        CookTimerScheduler.scheduleTimerAlarm(getApplication(), timerKey, mealTitle, stepLabel, endWall)
    }

    fun pauseCookTimer(timerKey: String) {
        val cur = cookTimers.value.toMutableMap()
        val existing = cur[timerKey] ?: return
        val remMs = (existing.endAtWallMs - System.currentTimeMillis()).coerceAtLeast(0L)
        val remSec = ((remMs + 999L) / 1000L).toInt()
        CookTimerScheduler.cancelTimerAlarm(getApplication(), timerKey)
        if (remSec <= 0) {
            cur.remove(timerKey)
        } else {
            cur[timerKey] = existing.copy(isRunning = false, pausedRemainingSec = remSec, endAtElapsedMs = 0L, endAtWallMs = 0L)
        }
        repo.saveCookTimers(cur)
    }

    fun resetCookTimer(timerKey: String) {
        CookTimerScheduler.cancelTimerAlarm(getApplication(), timerKey)
        val cur = cookTimers.value.toMutableMap()
        if (cur.remove(timerKey) != null) {
            repo.saveCookTimers(cur)
        }
    }

    fun finishCookTimerSilently(timerKey: String) {
        CookTimerScheduler.cancelTimerAlarm(getApplication(), timerKey)
        val cur = cookTimers.value.toMutableMap()
        if (cur.remove(timerKey) != null) {
            repo.saveCookTimers(cur)
        }
    }

    fun openFridgeCheckSheet() { _showFridgeCheckSheet.value = true }
    fun closeFridgeCheckSheet() { _showFridgeCheckSheet.value = false }

    fun addPendingChatPhotos(paths: List<String>) {
        val valid = paths.filter { it.isNotBlank() }
        if (valid.isEmpty()) return
        val next = (_pendingChatPhotos.value + valid).distinct().take(6)
        _pendingChatPhotos.value = next
        if (_activeSpace.value != AppSpace.Kitchen || _kitchenTab.value != KitchenTab.Chat) {
            _activeSpace.value = AppSpace.Kitchen
            repo.setActiveSpace("KITCHEN")
            _kitchenTab.value = KitchenTab.Chat
        }
    }

    fun removePendingChatPhoto(path: String) {
        _pendingChatPhotos.value = _pendingChatPhotos.value.filterNot { it == path }
    }

    fun clearPendingChatPhotos() {
        _pendingChatPhotos.value = emptyList()
    }

    fun cancelKitchenChat() {
        val job = activeKitchenChatJob
        activeKitchenChatJob = null
        job?.cancel()
        _isKitchenChatSending.value = false
        showMessage("Cancelled")
    }

    fun sendKitchenChat(
        userText: String,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4",
        imagePath: String? = null,
        imagePaths: List<String> = emptyList(),
        onReplyReady: ((String) -> Unit)? = null
    ) {
        if (_isKitchenChatSending.value) return
        val combinedPaths = (imagePaths + listOfNotNull(imagePath)).filter { it.isNotBlank() }.distinct().take(6)
        _pendingChatPhotos.value = emptyList()
        val job = viewModelScope.launch {
            _isKitchenChatSending.value = true
            try {
                val res = repo.sendKitchenChatMessage(userText, audioB64, audioMimeType, imagePath = null, imagePaths = combinedPaths)
                res.onSuccess { msg -> onReplyReady?.invoke(msg.text) }
                res.onFailure { e -> showMessage(e.message ?: "Offline — Kitchen Chat needs internet") }
            } catch (ignored: kotlinx.coroutines.CancellationException) {
                // User cancelled in-flight chat request
            } finally {
                _isKitchenChatSending.value = false
                activeKitchenChatJob = null
            }
        }
        activeKitchenChatJob = job
    }

    fun applyKitchenChatAction(messageId: String, action: KitchenChatAction) {
        repo.applyKitchenChatAction(messageId, action)
        showKitchenUndoMessage(
            when (action.type) {
                "LOG_MEAL" -> if (!action.ateOutside && action.usesPantryNames.isNotEmpty()) {
                    "Logged ${action.mealTitle} · deducted active stock"
                } else "Logged ${action.mealTitle} (${action.kcal} kcal)"
                "UPDATE_PANTRY" -> "Pantry updated"
                "ADD_SHOP_ITEMS" -> "Added to Buy List"
                "SWAP_TONIGHT", "SWAP_MEAL" -> "Updated meal plan"
                "SAVE_RULE" -> "Saved rule to Memory ✓"
                else -> "Applied"
            }
        )
    }

    fun addPreferenceRule(text: String) {
        repo.addPreferenceRule(text)
        showMessage("Rule saved to Memory ✓")
    }

    fun updatePreferenceRule(rule: PreferenceRule) {
        repo.updatePreferenceRule(rule)
        showMessage("Rule updated ✓")
    }

    fun deletePreferenceRule(ruleId: String) {
        repo.deletePreferenceRule(ruleId)
        showMessage("Rule removed")
    }

    fun retryQueuedMealSnap(id: String) {
        repo.retryQueuedMealSnap(id)
        showMessage("Retrying queued meal scan…")
    }

    fun removeQueuedMealSnap(id: String) {
        repo.removeQueuedMealSnap(id)
        showMessage("Removed queued meal photo")
    }

    fun logTonightMeal(meal: MealSlotPlan, ateOutside: Boolean = false) {
        val deducted = repo.logTonightMealAndDeduct(meal, ateOutside)
        val suffix = if (deducted.isNotEmpty()) " · deducted ${deducted.joinToString(", ")}" else ""
        showKitchenUndoMessage("Cooked ${meal.title}$suffix")
    }

    fun refreshTonightOptions(reason: String = "What should I cook tonight?") {
        if (_isRefreshingTonight.value) return
        viewModelScope.launch {
            _isRefreshingTonight.value = true
            val res = repo.refreshTonightOptionsNow(reason)
            _isRefreshingTonight.value = false
            res.onSuccess { showKitchenUndoMessage("Refreshed Tonight's 3 options ✓") }
            res.onFailure { e -> showMessage(e.message ?: "Showing offline saved options") }
        }
    }

    fun splitIntoFreezerPacks(itemId: String, packCount: Int, gramsPerPack: Int = 200) {
        repo.splitIntoFreezerPacks(itemId, packCount, gramsPerPack)
        showKitchenUndoMessage("Split into $packCount Freezer packs (~${gramsPerPack}g each) ✓")
    }

    fun saveOrUpdateDish(dish: SavedDish) {
        repo.saveOrUpdateDish(dish)
        showMessage("Saved ${dish.title} ✓")
    }

    fun rateSavedDish(dishId: String, stars: Int) {
        repo.rateSavedDish(dishId, stars)
    }

    fun deleteSavedDish(dishId: String) {
        repo.deleteSavedDish(dishId)
        showMessage("Removed from Saved")
    }

    fun planWeeklyShop(monthFoodSpendRs: Double) {
        if (_isPlanningWeeklyShop.value) return
        viewModelScope.launch {
            _isPlanningWeeklyShop.value = true
            val res = repo.planWeeklyShopNow(monthFoodSpendRs)
            _isPlanningWeeklyShop.value = false
            res.onSuccess { pair -> _weeklyShopPlan.value = pair }
            res.onFailure { e -> showMessage(e.message ?: "Offline — try again online") }
        }
    }

    fun clearWeeklyShopPlan() { _weeklyShopPlan.value = null }

    fun clearKitchenChat() {
        repo.clearKitchenChat()
        showMessage("Kitchen chat cleared")
    }

    fun adjustPlannedMeal(
        targetDate: String,
        targetSlot: String,
        reason: String,
        targetKcal: Int,
        targetProteinG: Int
    ) {
        if (_isAdjustingMeal.value) return
        viewModelScope.launch {
            _isAdjustingMeal.value = true
            val res = repo.adjustPlannedMealNow(targetDate, targetSlot, reason, targetKcal, targetProteinG)
            _isAdjustingMeal.value = false
            res.onSuccess { m -> showKitchenUndoMessage("Updated ${KitchenEngine.shortSlotLabel(m.slot)} → ${m.title}") }
            res.onFailure { e -> showMessage(e.message ?: "Offline — couldn't swap meal") }
        }
    }

    fun quickLogUsualMeal(usual: UsualMeal) {
        val deducted = repo.quickLogUsualMeal(usual)
        val suffix = if (deducted.isNotEmpty()) " · deducted ${deducted.joinToString(", ")}" else ""
        showKitchenUndoMessage("Logged ${usual.label} (${usual.kcal} kcal)$suffix")
    }

    fun addUsualMeal(usual: UsualMeal) {
        repo.addUsualMeal(usual)
        showMessage("Added ${usual.label} to My Usuals")
    }

    fun removeUsualMeal(usualId: String) {
        repo.removeUsualMeal(usualId)
    }

    fun confirmQuickFridgeCheck(stillHaveIds: List<String>, goneIds: List<String>) {
        repo.confirmQuickFridgeCheck(stillHaveIds, goneIds)
        _showFridgeCheckSheet.value = false
        showKitchenUndoMessage("Fridge updated (${goneIds.size} marked empty)")
    }

    fun dismissQuickFridgeCheck() {
        repo.dismissQuickFridgeCheck()
    }

    fun refillFromBackup(primaryItemId: String, backupItemId: String, itemName: String) {
        repo.refillFromBackup(primaryItemId, backupItemId)
        showMessage("Refilled $itemName from backup ✓")
    }

    fun updatePantryItem(updated: PantryItem) {
        repo.updatePantryItem(updated)
        showMessage("Updated ${updated.name}")
    }

    suspend fun askCookModeChef(
        meal: MealSlotPlan,
        question: String,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4"
    ): String = repo.askCookModeChefNow(meal, question, audioB64, audioMimeType)

    fun toggleShopItemChecked(itemId: String) = repo.toggleShopItemChecked(itemId)

    fun addShopItem(
        name: String,
        category: String = "Produce",
        quantityHint: String = "1 pack",
        reason: String = "Manual",
        estPriceRs: Double = 0.0
    ) = repo.addShopItem(name, category, quantityHint, reason, estPriceRs = estPriceRs)

    fun deleteShopItem(itemId: String) = repo.deleteShopItem(itemId)

    fun restockCheckedShopItems(): Int {
        val n = repo.restockCheckedShopItems()
        if (n > 0) showMessage("Moved $n item(s) into Pantry ✓")
        return n
    }

    fun restockFromReceiptItems(names: List<String>) {
        val n = repo.restockFromGroceryNames(names)
        if (n > 0) showMessage("Restocked $n grocery item(s) in Kitchen ✓")
    }

    fun restockFromReceiptItemsWithPrices(items: List<Pair<String, Double>>, date: String = todayIso()) {
        val n = repo.restockFromGroceryItems(items, source = "receipt", date = date)
        val priced = items.count { it.second > 0.0 }
        if (n > 0) {
            val extra = if (priced > 0) " · learned $priced price(s)" else ""
            showMessage("Restocked $n grocery item(s) in Kitchen$extra ✓")
        }
    }

    fun recordShopItemPrice(itemName: String, priceRs: Double, category: String) {
        if (priceRs <= 0.0) return
        repo.recordShopItemPrice(itemName, priceRs, category = category, source = "manual")
        showMessage("Saved price memory for $itemName (Rs. ${priceRs.toInt()}) ✓")
    }

    fun confirmGroceryDraft(draftId: String): Int {
        val n = repo.confirmGroceryDraft(draftId)
        if (n > 0) showMessage("Restocked $n item(s) from Finance ✓")
        return n
    }

    fun dismissGroceryDraft(draftId: String) = repo.dismissGroceryDraft(draftId)

    fun openCashSpendInFinance() {
        switchToSpace(AppSpace.Finance)
        selectTab(AppTab.Home)
        openQuickLogFromAi(
            AiParsedEntry(
                type = "expense",
                amount = 0.0,
                account = "ATM Cash",
                category = "Eating out",
                subcategory = "Tea and snacks",
                date = todayIso(),
                note = "cash"
            )
        )
    }

    fun reconcileWalletCash(actualRemainingRs: Double) {
        val diff = repo.reconcileWalletCash(actualRemainingRs)
        when {
            diff > 0.5 -> showMessage("Logged ${com.tijori.app.data.fmtRs(diff)} pocket cash spend ✓")
            diff < -0.5 -> showMessage("Added ${com.tijori.app.data.fmtRs(kotlin.math.abs(diff))} wallet cash ✓")
            else -> showMessage("Wallet matches Tijori ✓")
        }
    }

    fun runDailyHygienePassNow() {
        val count = repo.runDailyHygienePassNow()
        if (count > 0) showMessage("Cleanup found $count item(s) to check")
        else showMessage("Everything looks clean ✓")
    }

    fun undoHygieneItem(itemId: String) {
        if (repo.undoHygieneItem(itemId)) showMessage("Reverted AI change ✓")
    }

    fun dismissHygieneItem(itemId: String) = repo.dismissHygieneItem(itemId)

    fun openEntryForEditById(entryId: String) {
        val e = entries.value.find { it.id == entryId } ?: return
        openQuickLog(edit = e)
    }

    fun saveRecurringBill(bill: RecurringBill) {
        repo.saveRecurringBill(bill)
        showMessage("Saved ${bill.name} ✓")
    }

    fun deleteRecurringBill(billId: String) = repo.deleteRecurringBill(billId)

    fun openGroceryExpenseInFinance(prefillAmountRs: Double = 0.0, noteHint: String = "Kitchen grocery restock") {
        switchToSpace(AppSpace.Finance)
        selectTab(AppTab.Home)
        openQuickLogFromAi(
            AiParsedEntry(
                type = "expense",
                amount = prefillAmountRs,
                account = "Bank",
                category = "Home food",
                subcategory = "Vegetables and fruit",
                date = todayIso(),
                note = noteHint
            )
        )
    }


    // ═══════════════════════════════════════════════════════════════
    // STAGE 3: OFFLINE CATEGORIZATION, CORRECTION CHIP & RE-SORT
    // ═══════════════════════════════════════════════════════════════

    fun previewOfflineCategory(description: String): OfflineClassification =
        repo.previewOfflineClassification(description)

    fun correctEntryCategory(entryId: String, newCategoryId: String) {
        val similar = repo.correctEntryCategory(entryId, newCategoryId)
        val def = CategoryEngine.defById(newCategoryId)
        if (similar.isNotEmpty()) {
            _similarBulkPrompt.value = Triple(def.id, similar.map { it.id }, def.shortLabel)
        } else {
            showMessage("Saved as ${def.shortLabel}")
        }
    }

    fun confirmEntryCategory(entryId: String) {
        repo.confirmEntryCategory(entryId)
        showMessage("Category confirmed")
    }

    fun applySimilarBulkCorrection() {
        val prompt = _similarBulkPrompt.value ?: return
        _similarBulkPrompt.value = null
        val n = repo.applyCategoryToSimilarEntries(prompt.second, prompt.first)
        if (n > 0) showMessage("Applied ${prompt.third} to $n similar past ${if (n == 1) "entry" else "entries"}")
    }

    fun dismissSimilarBulkPrompt() { _similarBulkPrompt.value = null }

    fun openResortHistoryPreview() {
        val items = repo.previewHistoryResort()
        if (items.isEmpty()) {
            showMessage("History is already up to date")
        } else {
            _resortPreview.value = items
        }
    }

    fun closeResortHistoryPreview() { _resortPreview.value = null }

    fun applyResortHistory() {
        val items = _resortPreview.value ?: return
        _resortPreview.value = null
        val n = repo.applyHistoryResort(items)
        _canUndoResort.value = repo.hasResortUndo()
        if (n > 0) showMessage("Re-sorted $n past ${if (n == 1) "entry" else "entries"} (Undo available)")
    }

    fun undoResortHistory() {
        val n = repo.undoLastHistoryResort()
        _canUndoResort.value = repo.hasResortUndo()
        if (n > 0) showMessage("Undid re-sort for $n ${if (n == 1) "entry" else "entries"}")
    }


    // ═══════════════════════════════════════════════════════════════
    // STAGE 4-8 & TALLY VIEWMODEL ACTIONS
    // ═══════════════════════════════════════════════════════════════

    fun buildFacts(periodType: String): FactsBundle = repo.buildFactsForPeriod(periodType)

    fun dismissInsightFact(factId: String) {
        repo.dismissFactId(factId)
        showMessage("Hidden")
    }

    fun dismissInsightKind(kind: FactKind) {
        repo.dismissFactKind(kind)
        showMessage("Won't show this type again")
    }

    fun resetDismissedInsights() {
        repo.resetDismissedInsights()
        showMessage("Restored hidden insights")
    }

    fun runPendingCategoryBatch() {
        viewModelScope.launch {
            val n = try { repo.runPendingCategoryBatchNow() } catch (ignored: Exception) { 0 }
            if (n > 0) showMessage("Sorted $n pending ${if (n == 1) "entry" else "entries"}")
        }
    }

    fun dismissPlateDraft(draftId: String) = repo.dismissPlateDraft(draftId)

    fun setSmsRadarEnabled(enabled: Boolean) {
        repo.setSmsRadarEnabled(enabled)
        showMessage(if (enabled) "Live SMS radar enabled" else "Live SMS radar paused")
    }

    fun saveOwnPhoneNumbers(raw: String) {
        repo.saveOwnPhoneNumbers(raw)
        showMessage("Saved your phone number(s)")
    }

    fun scanSmsInbox(days: Int = 14) {
        viewModelScope.launch {
            val res = repo.scanSmsInboxDays(days)
            when {
                res < 0 -> showMessage("Grant SMS permission first (Allow restricted settings in App Info)")
                res == 0 -> showMessage("SMS inbox up to date")
                else -> showMessage("Found $res bank/card alert${if (res == 1) "" else "s"}")
            }
        }
    }

    fun logSmsAlert(alertId: String) {
        repo.logSmsAlertAsEntry(alertId)
        showMessage("Logged from SMS")
    }

    fun ignoreSmsAlert(alertId: String) {
        repo.ignoreSmsAlert(alertId)
    }

    fun setAutoDeleteStatements(enabled: Boolean) {
        _autoDeleteStatements.value = enabled
        repo.setAutoDeleteStatementsEnabled(enabled)
    }

    fun importStatementFiles(uris: List<Uri>, fromShareIntent: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val res = repo.parseStatementUris(uris, allowDeleteOriginals = !fromShareIntent)
            res.onSuccess { (list, deletedCnt) ->
                if (list.isEmpty()) {
                    showMessage("No transactions detected in selected file(s)")
                } else {
                    val combined = (_uploadedStatements.value.filterNot { ex -> list.any { it.fileName == ex.fileName } } + list)
                    _uploadedStatements.value = combined
                    val batch = SavedStatementBatch(
                        statements = combined,
                        days = _tallyDays.value,
                        partialMode = _tallyPartialMode.value,
                        savedAt = java.time.Instant.now().toString(),
                        aiStatus = "PENDING_AI"
                    )
                    repo.saveStatementBatchLocal(batch)
                    recomputeTally()
                    val delNote = when {
                        deletedCnt > 0 -> " · deleted $deletedCnt original file(s)"
                        fromShareIntent && _autoDeleteStatements.value -> " · shared read-only (clear file from Downloads)"
                        else -> ""
                    }
                    showMessage("Loaded ${list.sumOf { it.rows.size }} rows$delNote · auditing…")
                    runAiTallyDetective()
                }
            }
            res.onFailure { e -> showMessage("Parse error: ${e.message}") }
        }
    }

    fun finishWeeklyTally(): Boolean {
        val sess = _tallySession.value
        val updated = repo.finishWeeklyTallyAndPurge()
        _uploadedStatements.value = emptyList()
        _tallySession.value = null
        showMessage("Week finished · $updated watermark(s) saved & raw files cleared ✓")
        return (sess?.closingBalanceGap?.let { kotlin.math.abs(it) < 1.0 } ?: true)
    }

    fun logAllBankFees() {
        val fees = _tallySession.value?.unloggedBankFees.orEmpty()
        if (fees.isEmpty()) return
        viewModelScope.launch {
            val n = withContext(writes) { repo.logAllUnloggedBankFees(fees) }
            recomputeTallyAsync()
            showMessage("Logged $n bank fee(s) under Admin & learning ✓")
        }
    }

    fun logCcStatementSwipe(row: StatementRow) {
        viewModelScope.launch {
            withContext(writes) { repo.logCcStatementSwipe(row) }
            recomputeTallyAsync()
            showMessage("Logged ${row.description.take(24)}")
        }
    }

    fun learnMerchantAlias(rawDesc: String, cleanLabel: String, phone: String = "") {
        viewModelScope.launch {
            withContext(writes) { repo.learnMerchantAlias(rawDesc, cleanLabel, phone) }
            recomputeTallyAsync()
            showMessage("Saved alias: $cleanLabel")
        }
    }

    fun applyStatementAiProposal(p: AiDetectiveProposal, index: Int) {
        val sess = _tallySession.value ?: return
        when (p.kind) {
            "MISSING_IN_TIJORI" -> {
                val row = (sess.missingInTijori + sess.unloggedBankFees).find { it.id == p.statementRowId }
                if (row != null) logTallyStatementRow(row)
            }
            "LINK_PAIR" -> {
                val eid = p.entryId
                val amt = p.suggestedAmount ?: sess.missingInTijori.find { it.id == p.statementRowId }?.amount
                if (!eid.isNullOrBlank() && amt != null && amt > 0.0) {
                    adjustEntryFromTally(eid, amt)
                }
            }
            "LIKELY_DUPLICATE" -> {
                p.entryId?.let { deleteEntryFromTally(it) }
            }
            "WRONG_ACCOUNT" -> {
                p.entryId?.let { moveEntryToCcFromTally(it) }
            }
        }
        dismissStatementAiProposal(index)
    }

    fun dismissStatementAiProposal(index: Int) {
        viewModelScope.launch {
            withContext(writes) {
                val b = repo.loadSavedStatementBatchLocal() ?: return@withContext
                val next = b.aiProposals.toMutableList()
                if (index in next.indices) {
                    next.removeAt(index)
                    repo.saveStatementBatchLocal(b.copy(aiProposals = next))
                }
            }
            recomputeTallyAsync()
        }
    }

    fun closeAtmEnvelope() {
        viewModelScope.launch {
            val swept = withContext(writes) { repo.closeAtmCashEnvelope() }
            if (swept > 0.5) showMessage("Closed ATM envelope (${com.tijori.app.data.fmtRs(swept)} pocket remainder)")
            else showMessage("ATM cash envelope is already clear")
        }
    }

    fun getUpcoming14DayRadar() = repo.getUpcoming14DayRadar()

    fun clearUploadedStatements() {
        _uploadedStatements.value = emptyList()
        _tallySession.value = null
        viewModelScope.launch {
            withContext(writes) { repo.saveStatementBatchLocal(null) }
        }
    }

    fun setTallyDays(days: Int) {
        _tallyDays.value = days
        viewModelScope.launch {
            withContext(writes) {
                repo.savedStatementBatch.value?.let { b -> repo.saveStatementBatchLocal(b.copy(days = days)) }
            }
            recomputeTallyAsync()
        }
    }

    fun setTallyPartialMode(partial: Boolean) {
        _tallyPartialMode.value = partial
        viewModelScope.launch {
            withContext(writes) {
                repo.savedStatementBatch.value?.let { b -> repo.saveStatementBatchLocal(b.copy(partialMode = partial)) }
            }
            recomputeTallyAsync()
        }
    }

    private suspend fun recomputeTallyAsync() {
        val stmts = _uploadedStatements.value
        if (stmts.isEmpty()) {
            _tallySession.value = null
            return
        }
        val persistedProps = repo.savedStatementBatch.value?.aiProposals.orEmpty()
        val result = withContext(writes) {
            repo.runWeeklyTally(stmts, _tallyDays.value, _tallyPartialMode.value)
        }
        _tallySession.value = result.copy(aiProposals = persistedProps)
    }

    fun recomputeTally() {
        viewModelScope.launch {
            recomputeTallyAsync()
        }
    }

    fun runAiTallyDetective() {
        if (_isRunningTallyAi.value) return
        viewModelScope.launch {
            _isRunningTallyAi.value = true
            val ok = repo.runPendingStatementBatchAuditNow()
            _isRunningTallyAi.value = false
            recomputeTallyAsync()
            if (ok) {
                val props = repo.savedStatementBatch.value?.aiProposals.orEmpty()
                showMessage(if (props.isEmpty()) "All matched cleanly ✓" else "Heavy AI found ${props.size} item(s) to check")
            } else {
                InsightScheduler.scheduleNextOffPeakRetry(getApplication())
                showMessage("Saved locally · queued for automatic off-peak Helium/Hydrogen audit")
            }
        }
    }

    fun runDailySmsAuditNow() {
        viewModelScope.launch {
            val (cnt, done) = repo.runAutonomousDailySmsAuditNow()
            when {
                cnt == 0 -> showMessage("All recent bank/card SMS match your ledger ✓")
                done -> showMessage("AI audited $cnt unmatched SMS alert(s)")
                else -> {
                    InsightScheduler.scheduleNextOffPeakRetry(getApplication())
                    showMessage("$cnt unmatched SMS saved · queued for off-peak AI check")
                }
            }
        }
    }

    fun dismissSmsAiProposal(index: Int) = repo.dismissSmsAiProposal(index)

    fun logTallyStatementRow(row: StatementRow) {
        viewModelScope.launch {
            withContext(writes) { repo.logStatementRowAsEntry(row) }
            recomputeTallyAsync()
            showMessage("Logged ${row.description.take(22)}")
        }
    }

    fun ignoreTallyStatementRow(row: StatementRow) {
        viewModelScope.launch {
            withContext(writes) { repo.ignoreStatementRow(row) }
            recomputeTallyAsync()
            showMessage("Ignored row (remembered)")
        }
    }

    fun confirmTallySubsetSuggestion(row: StatementRow, entryIds: List<String>) {
        viewModelScope.launch {
            withContext(writes) { repo.confirmSubsetSuggestion(row, entryIds) }
            recomputeTallyAsync()
            showMessage("Linked ${entryIds.size} entries")
        }
    }

    fun adjustEntryFromTally(entryId: String, newAmount: Double) {
        viewModelScope.launch {
            withContext(writes) { repo.adjustEntryAmount(entryId, newAmount) }
            recomputeTallyAsync()
            showMessage("Adjusted to ${com.tijori.app.data.fmtRs(newAmount)}")
        }
    }

    fun moveEntryToCcFromTally(entryId: String) {
        viewModelScope.launch {
            withContext(writes) { repo.moveEntryToAccount(entryId, "Credit Card") }
            recomputeTallyAsync()
            showMessage("Moved entry to Credit Card")
        }
    }

    fun deleteEntryFromTally(entryId: String) {
        viewModelScope.launch {
            val deleted = withContext(writes) { repo.deleteEntryOfflineFirst(entryId) }
            _lastDeletedEntry.value = deleted
            _toastMessage.value = "Entry deleted"
            recomputeTallyAsync()
        }
    }

}
