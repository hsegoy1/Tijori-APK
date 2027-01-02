package com.tijori.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tijori.app.data.AccountWatermark
import com.tijori.app.data.AiChatActionResult
import com.tijori.app.data.AiCleanupItem
import com.tijori.app.data.AiDetectiveProposal
import com.tijori.app.data.AiInsightDoc
import com.tijori.app.data.AiParsedEntry
import com.tijori.app.data.AnalystV2Doc
import com.tijori.app.data.ApiKeyEntry
import com.tijori.app.data.CaReportDoc
import com.tijori.app.data.CategoryEngine
import com.tijori.app.data.Entry
import com.tijori.app.data.FactKind
import com.tijori.app.data.FactsBundle
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.MerchantAlias
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.OfflineClassification
import com.tijori.app.data.ParsedPaymentScreenshot
import com.tijori.app.data.ParsedSmsAlert
import com.tijori.app.data.ParsedStatement
import com.tijori.app.data.PhraseRule
import com.tijori.app.data.QueuedReceipt
import com.tijori.app.data.QueuedReceiptItem
import com.tijori.app.data.RecurringBill
import com.tijori.app.data.RentHistoryPoint
import com.tijori.app.data.RentLedger
import com.tijori.app.data.ResortPreviewItem
import com.tijori.app.data.SavedStatementBatch
import com.tijori.app.data.StatementRow
import com.tijori.app.data.TallyEngine
import com.tijori.app.data.TallySessionResult
import com.tijori.app.data.TijoriRepository
import com.tijori.app.data.AiClient
import com.tijori.app.data.fmtRs
import com.tijori.app.data.todayIso
import kotlinx.coroutines.Job
import com.tijori.app.worker.InsightScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.math.abs

enum class AppTab { Home, Ledger, RentPeople, Insights }

data class GlassToastEvent(
    val id: Long = System.currentTimeMillis(),
    val title: String,
    val subtitle: String = "Just now",
    val amountRs: Double? = null,
    val isPositive: Boolean = false,
    val isWarning: Boolean = false,
    val canUndo: Boolean = false
)

class TijoriViewModel(app: Application) : AndroidViewModel(app) {
    val repo = TijoriRepository.get(app)
    private val writes = Dispatchers.IO.limitedParallelism(1)

    val entries: StateFlow<List<Entry>> = repo.entries
    val rentLedger: StateFlow<RentLedger> = repo.rentLedger
    val receipts: StateFlow<List<QueuedReceipt>> = repo.receipts
    val pendingSyncCount: StateFlow<Int> = repo.pendingSyncCount
    val insights: StateFlow<Map<String, AiInsightDoc>> = repo.insights
    val isSyncing: StateFlow<Boolean> = repo.isSyncing
    val phraseRules: StateFlow<Map<String, PhraseRule>> = repo.phraseRules
    val analystV2Docs: StateFlow<Map<String, AnalystV2Doc>> = repo.analystV2Docs
    val caReports: StateFlow<Map<String, CaReportDoc>> = repo.caReports
    val caArchive: StateFlow<List<CaReportDoc>> = repo.caArchive
    val merchantAliases: StateFlow<Map<String, MerchantAlias>> = repo.merchantAliases
    val watermarks: StateFlow<Map<String, AccountWatermark>> = repo.watermarks
    val apiKeys: StateFlow<List<ApiKeyEntry>> = repo.apiKeys
    val monthlySavingsGoal: StateFlow<Double> = repo.monthlySavingsGoal

    private val _autoDeleteStatements = MutableStateFlow(repo.isAutoDeleteStatementsEnabled())
    val autoDeleteStatements: StateFlow<Boolean> = _autoDeleteStatements.asStateFlow()
    val savedStatementBatch: StateFlow<SavedStatementBatch?> = repo.savedStatementBatch
    val smsAlerts: StateFlow<List<ParsedSmsAlert>> = repo.smsAlerts
    val smsAiProposals: StateFlow<List<AiDetectiveProposal>> = repo.smsAiProposals
    val hygieneItems: StateFlow<List<AiCleanupItem>> = repo.hygieneItems
    val recurringBills: StateFlow<List<RecurringBill>> = repo.recurringBills

    private val _tallyBannerDismissed = MutableStateFlow(repo.isTallyBannerDismissedForLastMonth())
    val tallyBannerDismissed: StateFlow<Boolean> = _tallyBannerDismissed.asStateFlow()

    private val _showTallyScreen = MutableStateFlow(false)
    val showTallyScreen: StateFlow<Boolean> = _showTallyScreen.asStateFlow()

    private val _uploadedStatements = MutableStateFlow<List<ParsedStatement>>(repo.savedStatementBatch.value?.statements.orEmpty())
    val uploadedStatements: StateFlow<List<ParsedStatement>> = _uploadedStatements.asStateFlow()

    private val initialWindow = TallyEngine.defaultMonthlyWindow()
    private val _tallyWindowMode = MutableStateFlow(repo.savedStatementBatch.value?.windowMode?.ifBlank { "LAST_MONTH" } ?: "LAST_MONTH")
    val tallyWindowMode: StateFlow<String> = _tallyWindowMode.asStateFlow()

    private val _tallyWindowStart = MutableStateFlow(repo.savedStatementBatch.value?.windowStart?.ifBlank { initialWindow.first } ?: initialWindow.first)
    val tallyWindowStart: StateFlow<String> = _tallyWindowStart.asStateFlow()

    private val _tallyWindowEnd = MutableStateFlow(repo.savedStatementBatch.value?.windowEnd?.ifBlank { initialWindow.second } ?: initialWindow.second)
    val tallyWindowEnd: StateFlow<String> = _tallyWindowEnd.asStateFlow()

    private val _tallyPartialMode = MutableStateFlow(repo.savedStatementBatch.value?.partialMode ?: true)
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

    private val _glassToast = MutableStateFlow<GlassToastEvent?>(null)
    val glassToast: StateFlow<GlassToastEvent?> = _glassToast.asStateFlow()
    private var lastGlassToastId: Long = 0L

    private val _lastDeletedEntry = MutableStateFlow<Entry?>(null)
    val lastDeletedEntry: StateFlow<Entry?> = _lastDeletedEntry.asStateFlow()

    private val _isRegeneratingInsight = MutableStateFlow(false)
    val isRegeneratingInsight: StateFlow<Boolean> = _isRegeneratingInsight.asStateFlow()

    private val _aiChatResult = MutableStateFlow<AiChatActionResult?>(null)
    val aiChatResult: StateFlow<AiChatActionResult?> = _aiChatResult.asStateFlow()

    private val _aiChatLoading = MutableStateFlow(false)
    val aiChatLoading: StateFlow<Boolean> = _aiChatLoading.asStateFlow()

    private val _askMyMoneyAnswer = MutableStateFlow<String?>(null)
    val askMyMoneyAnswer: StateFlow<String?> = _askMyMoneyAnswer.asStateFlow()

    private val _askMyMoneyError = MutableStateFlow<String?>(null)
    val askMyMoneyError: StateFlow<String?> = _askMyMoneyError.asStateFlow()

    private val _askMyMoneyLoading = MutableStateFlow(false)
    val askMyMoneyLoading: StateFlow<Boolean> = _askMyMoneyLoading.asStateFlow()

    private var askMyMoneyJob: Job? = null

    data class SharedScreenshotItem(
        val uri: Uri,
        val tempPath: String,
        val parsed: ParsedPaymentScreenshot
    )

    private val _sharedScreenshots = MutableStateFlow<List<SharedScreenshotItem>>(emptyList())
    val sharedScreenshots: StateFlow<List<SharedScreenshotItem>> = _sharedScreenshots.asStateFlow()

    private val _isScanningScreenshots = MutableStateFlow(false)
    val isScanningScreenshots: StateFlow<Boolean> = _isScanningScreenshots.asStateFlow()

    private val _reclassifyingEntryId = MutableStateFlow<String?>(null)
    val reclassifyingEntryId: StateFlow<String?> = _reclassifyingEntryId.asStateFlow()

    private val _chartTimeframe = MutableStateFlow(com.tijori.app.data.ChartTimeframe.THIS_MONTH)
    val chartTimeframe: StateFlow<com.tijori.app.data.ChartTimeframe> = _chartTimeframe.asStateFlow()

    private val _chartAnnotations = MutableStateFlow<Map<String, com.tijori.app.data.ChartAiAnnotations>>(emptyMap())
    val chartAnnotations: StateFlow<Map<String, com.tijori.app.data.ChartAiAnnotations>> = _chartAnnotations.asStateFlow()

    private val _chartAiLoading = MutableStateFlow(false)
    val chartAiLoading: StateFlow<Boolean> = _chartAiLoading.asStateFlow()

    fun setChartTimeframe(tf: com.tijori.app.data.ChartTimeframe) {
        _chartTimeframe.value = tf
        repo.loadChartAiCached(tf)?.let { cached ->
            _chartAnnotations.value = _chartAnnotations.value + (tf.key to cached)
        }
    }

    fun loadChartAnnotationsIfNeeded(data: com.tijori.app.data.ChartsDashboardData, forceRefresh: Boolean = false) {
        val key = data.timeframe.key
        val inMem = _chartAnnotations.value[key] ?: repo.loadChartAiCached(data.timeframe)?.also {
            _chartAnnotations.value = _chartAnnotations.value + (key to it)
        }
        if (!forceRefresh && inMem != null && inMem.dataHash == data.dataHash && !inMem.isOfflineFallback) {
            return
        }
        if (_chartAiLoading.value && !forceRefresh) return
        viewModelScope.launch {
            _chartAiLoading.value = true
            val res = repo.refreshChartAiAnnotations(data, forceRefresh = forceRefresh)
            _chartAnnotations.value = _chartAnnotations.value + (key to res)
            _chartAiLoading.value = false
            if (forceRefresh) {
                showMessage(if (res.isOfflineFallback) "Using local math (offline)" else "AI chart captions updated ✓")
            }
        }
    }

    init {
        if (_uploadedStatements.value.isNotEmpty()) {
            recomputeTally()
        }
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

    fun dismissTallyBanner() {
        repo.dismissTallyBannerForLastMonth()
        _tallyBannerDismissed.value = true
    }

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

    fun setMonthlySavingsGoal(goalRs: Double) {
        repo.setMonthlySavingsGoal(goalRs)
        showMessage(if (goalRs > 0.5) "Savings goal set to ${fmtRs(goalRs, false)}/mo" else "Savings goal cleared")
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

    private fun emitGlassToast(
        title: String,
        subtitle: String = "Just now",
        amountRs: Double? = null,
        isPositive: Boolean = false,
        isWarning: Boolean = false,
        canUndo: Boolean = false
    ) {
        val nextId = maxOf(System.currentTimeMillis(), lastGlassToastId + 1L)
        lastGlassToastId = nextId
        _toastMessage.value = title
        _glassToast.value = GlassToastEvent(
            id = nextId,
            title = title,
            subtitle = subtitle,
            amountRs = amountRs,
            isPositive = isPositive,
            isWarning = isWarning,
            canUndo = canUndo
        )
    }

    fun clearToast() {
        _toastMessage.value = null
        _glassToast.value = null
    }

    fun clearGlassToast(eventId: Long? = null) {
        if (eventId == null || _glassToast.value?.id == eventId) {
            _glassToast.value = null
            _toastMessage.value = null
        }
    }

    fun clearUndoBuffer() { _lastDeletedEntry.value = null }

    fun showMessage(msg: String) {
        _lastDeletedEntry.value = null
        emitGlassToast(title = msg, subtitle = "Just now")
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
            val displayAmount = if (entry.type == "split") (entry.totalAmount ?: entry.amount) else entry.amount
            val isInflow = entry.type == "income" || entry.type == "collect"
            when {
                isEdit -> emitGlassToast(
                    title = entry.note.ifBlank { entry.category },
                    subtitle = "Updated · ${entry.account}",
                    amountRs = displayAmount,
                    isPositive = isInflow
                )
                isInflow -> emitGlassToast(
                    title = entry.note.ifBlank { entry.category.ifBlank { "Income" } },
                    subtitle = "Added · ${entry.account}",
                    amountRs = displayAmount,
                    isPositive = true
                )
                entry.type == "cc_payment" -> emitGlassToast(
                    title = "Credit Card",
                    subtitle = "Bill paid",
                    amountRs = displayAmount
                )
                else -> emitGlassToast(
                    title = entry.note.ifBlank { entry.category },
                    subtitle = "Logged · ${entry.account}",
                    amountRs = displayAmount
                )
            }
        }
    }

    fun saveSplitEntries(entriesList: List<Entry>) {
        closeQuickLog()
        viewModelScope.launch {
            withContext(writes) { repo.addEntriesOfflineFirst(entriesList) }
            val first = entriesList.firstOrNull()
            val total = first?.totalAmount ?: entriesList.sumOf { it.amount }
            emitGlassToast(
                title = first?.note?.ifBlank { first.category } ?: "Split",
                subtitle = "Logged · ${entriesList.size} ${if (entriesList.size == 1) "person" else "people"}",
                amountRs = total
            )
        }
    }

    fun deleteEntry(id: String) {
        viewModelScope.launch {
            val deleted = withContext(writes) { repo.deleteEntryOfflineFirst(id) }
            if (deleted != null) {
                _lastDeletedEntry.value = deleted
                val label = deleted.note.ifBlank { deleted.category }.take(20)
                emitGlassToast(
                    title = "Removed $label",
                    subtitle = "Tap Undo to restore",
                    amountRs = deleted.amount,
                    isWarning = true,
                    canUndo = true
                )
            }
        }
    }

    fun undoDelete() {
        val item = _lastDeletedEntry.value ?: return
        _lastDeletedEntry.value = null
        viewModelScope.launch {
            withContext(writes) { repo.restoreEntryOfflineFirst(item) }
            emitGlassToast(
                title = "Restored ${item.note.ifBlank { item.category }.take(20)}",
                subtitle = "Back in ${item.account}",
                amountRs = item.amount,
                isPositive = item.type == "income" || item.type == "collect"
            )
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
            emitGlassToast(
                title = "Credit Card",
                subtitle = "Bill paid",
                amountRs = amount
            )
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
        emitGlassToast(
            title = note.ifBlank { "From $person" },
            subtitle = "Added · Bank",
            amountRs = amount,
            isPositive = true
        )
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
        if (covered > 0) {
            val bsMonthName = NepaliCalendar.absToLabel(anchorAbs).substringBefore(" ")
            emitGlassToast(
                title = "$bsMonthName Rent",
                subtitle = if (covered > 1) "Paid just now · $covered mo" else "Paid just now",
                amountRs = amount
            )
        } else showMessage("Set monthly rent first")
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
            res.onSuccess { showMessage("Money check updated (${it.model})") }
            res.onFailure { e -> showMessage(e.message ?: "Offline — try when online") }
        }
    }

    fun runAutoInsightCheckNow() {
        if (_isRegeneratingInsight.value) return
        viewModelScope.launch {
            _isRegeneratingInsight.value = true
            val ran = try { repo.runScheduledInsightsIfDue() } catch (ignored: Exception) { emptyList() }
            _isRegeneratingInsight.value = false
            showMessage(if (ran.isNotEmpty()) "Updated ${ran.joinToString(", ")} brief" else "All scheduled briefs up to date")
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

    fun clearAiResult() { _aiChatResult.value = null }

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

    fun logAiParsedEntries(list: List<AiParsedEntry>, accountOverride: String? = null) {
        val valid = list.filter { it.amount > 0.0 }
        if (valid.isEmpty()) return
        val adjusted = if (!accountOverride.isNullOrBlank()) {
            valid.map { p ->
                val acc = if (p.account == "ATM Cash" && accountOverride == "Bank") "ATM Cash" else accountOverride
                p.copy(account = acc)
            }
        } else valid
        viewModelScope.launch {
            val n = withContext(writes) { repo.saveMultiEntriesAsAiFinal(adjusted) }
            _aiChatResult.value = null
            closeAiChat()
            if (n == 1) {
                val one = adjusted.first()
                val isInflow = one.type == "income" || one.type == "collect"
                emitGlassToast(
                    title = one.note.ifBlank { one.category },
                    subtitle = if (isInflow) "Added · ${one.account}" else "Logged · ${one.account}",
                    amountRs = one.amount,
                    isPositive = isInflow
                )
            } else {
                showMessage("Saved $n items ✓")
            }
        }
    }

    fun askMyMoney(question: String) {
        val clean = question.trim()
        if (clean.isBlank()) return
        askMyMoneyJob?.cancel()
        _askMyMoneyAnswer.value = null
        _askMyMoneyError.value = null
        _askMyMoneyLoading.value = true
        askMyMoneyJob = viewModelScope.launch {
            val res = repo.askMyMoney(clean, _privacyHidden.value)
            _askMyMoneyLoading.value = false
            res.onSuccess { ans -> _askMyMoneyAnswer.value = ans }
            res.onFailure { err -> _askMyMoneyError.value = err.message ?: "Could not answer right now" }
        }
    }

    fun cancelAskMyMoney() {
        askMyMoneyJob?.cancel()
        askMyMoneyJob = null
        _askMyMoneyLoading.value = false
    }

    fun clearAskMyMoney() {
        askMyMoneyJob?.cancel()
        askMyMoneyJob = null
        _askMyMoneyLoading.value = false
        _askMyMoneyAnswer.value = null
        _askMyMoneyError.value = null
    }

    fun onSharedImagesReceived(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanningScreenshots.value = true
            showMessage("Reading ${uris.size} payment screenshot${if (uris.size == 1) "" else "s"}…")
            val res = repo.decodeSharedScreenshots(uris)
            _isScanningScreenshots.value = false
            res.onSuccess { pairs ->
                val items = pairs.mapIndexedNotNull { idx, (tmpPath, parsed) ->
                    val u = uris.getOrNull(idx) ?: return@mapIndexedNotNull null
                    SharedScreenshotItem(uri = u, tempPath = tmpPath, parsed = parsed)
                }
                if (items.size == 1 && items.first().parsed.isStatementHint) {
                    val stmtUri = items.first().uri
                    runCatching { java.io.File(items.first().tempPath).delete() }
                    openTallyScreen()
                    importStatementFiles(listOf(stmtUri), fromShareIntent = true)
                } else {
                    _sharedScreenshots.value = items
                }
            }
            res.onFailure { err ->
                showMessage(err.message ?: "Could not read screenshot")
            }
        }
    }

    fun confirmSharedScreenshots(selected: List<Pair<SharedScreenshotItem, String>>) {
        if (selected.isEmpty()) return
        val allItems = _sharedScreenshots.value
        _sharedScreenshots.value = emptyList()
        viewModelScope.launch {
            withContext(writes) {
                selected.forEach { (item, acc) ->
                    repo.saveParsedScreenshot(item.parsed, accountOverride = acc)
                }
                allItems.forEach { runCatching { java.io.File(it.tempPath).delete() } }
            }
            showMessage("Saved ${selected.size} payment${if (selected.size == 1) "" else "s"} ✓")
        }
    }

    fun routeSharedScreenshotToTally(item: SharedScreenshotItem) {
        val next = _sharedScreenshots.value.filterNot { it.tempPath == item.tempPath }
        _sharedScreenshots.value = next
        runCatching { java.io.File(item.tempPath).delete() }
        openTallyScreen()
        importStatementFiles(listOf(item.uri), fromShareIntent = true)
    }

    fun dismissSharedScreenshots() {
        val old = _sharedScreenshots.value
        _sharedScreenshots.value = emptyList()
        old.forEach { runCatching { java.io.File(it.tempPath).delete() } }
    }

    fun reclassifyEntry(entryId: String) {
        if (_reclassifyingEntryId.value != null) return
        viewModelScope.launch {
            _reclassifyingEntryId.value = entryId
            val res = repo.reclassifyEntryNow(entryId)
            _reclassifyingEntryId.value = null
            res.onSuccess { updated ->
                if (_editingEntry.value?.id == entryId) {
                    _editingEntry.value = updated
                }
                showMessage("Sorted as ${updated.category} · ${updated.subcategory}")
            }
            res.onFailure { err ->
                showMessage(err.message ?: "Could not re-classify right now")
            }
        }
    }

    fun deleteDuplicateHygieneItem(itemId: String, entryId: String) {
        viewModelScope.launch {
            val deleted = withContext(writes) { repo.deleteDuplicateHygieneItem(itemId, entryId) }
            if (deleted != null) {
                _lastDeletedEntry.value = deleted
                val label = deleted.note.ifBlank { deleted.category }.take(20)
                emitGlassToast(
                    title = "Removed $label",
                    subtitle = "Tap Undo to restore",
                    amountRs = deleted.amount,
                    isWarning = true,
                    canUndo = true
                )
            }
        }
    }

    fun saveFourKeyVault(slots: List<String>, openRouterKey: String) {
        repo.saveFourKeyVaultToFirebase(slots, openRouterKey)
        showMessage("AI keys saved & synced to Firebase")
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

    fun reconcileWalletCash(actualRemainingRs: Double) {
        val diff = repo.reconcileWalletCash(actualRemainingRs)
        when {
            diff > 0.5 -> showMessage("Logged ${fmtRs(diff)} pocket cash spend ✓")
            diff < -0.5 -> showMessage("Added ${fmtRs(abs(diff))} wallet cash ✓")
            else -> showMessage("Wallet matches Tijori ✓")
        }
    }

    fun openCashSpendInFinance() {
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

    // ═══════════════════════════════════════════════════════════════
    // OFFLINE CATEGORIZATION, CORRECTION CHIP & RE-SORT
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
        if (items.isEmpty()) showMessage("History is already up to date")
        else _resortPreview.value = items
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
    // INSIGHTS, SMS RADAR & MONTHLY TALLY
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
        val alert = smsAlerts.value.find { it.id == alertId }
        repo.logSmsAlertAsEntry(alertId)
        if (alert != null) {
            val isInflow = alert.direction == "CREDIT"
            emitGlassToast(
                title = alert.merchant.ifBlank { "SMS entry" },
                subtitle = if (isInflow) "Added · ${alert.account}" else "SMS logged · ${alert.account}",
                amountRs = alert.amount,
                isPositive = isInflow
            )
        } else {
            showMessage("Logged from SMS")
        }
    }

    fun ignoreSmsAlert(alertId: String) = repo.ignoreSmsAlert(alertId)

    fun setAutoDeleteStatements(enabled: Boolean) {
        _autoDeleteStatements.value = enabled
        repo.setAutoDeleteStatementsEnabled(enabled)
    }

    fun setTallyWindowMode(mode: String) {
        val (s, e) = when (mode) {
            "THIS_MONTH" -> TallyEngine.thisMonthWindow()
            "CUSTOM" -> _tallyWindowStart.value to _tallyWindowEnd.value
            else -> TallyEngine.defaultMonthlyWindow()
        }
        _tallyWindowMode.value = mode
        _tallyWindowStart.value = s
        _tallyWindowEnd.value = e
        viewModelScope.launch {
            withContext(writes) {
                repo.savedStatementBatch.value?.let { b ->
                    repo.saveStatementBatchLocal(b.copy(windowMode = mode, windowStart = s, windowEnd = e))
                }
            }
            recomputeTallyAsync()
        }
    }

    fun setTallyCustomWindow(startIso: String, endIso: String) {
        if (startIso.length != 10 || endIso.length != 10 || startIso > endIso) {
            showMessage("Enter valid YYYY-MM-DD dates")
            return
        }
        _tallyWindowMode.value = "CUSTOM"
        _tallyWindowStart.value = startIso
        _tallyWindowEnd.value = endIso
        viewModelScope.launch {
            withContext(writes) {
                repo.savedStatementBatch.value?.let { b ->
                    repo.saveStatementBatchLocal(b.copy(windowMode = "CUSTOM", windowStart = startIso, windowEnd = endIso))
                }
            }
            recomputeTallyAsync()
        }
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
                        days = 30,
                        partialMode = _tallyPartialMode.value,
                        windowMode = _tallyWindowMode.value,
                        windowStart = _tallyWindowStart.value,
                        windowEnd = _tallyWindowEnd.value,
                        savedAt = Instant.now().toString(),
                        aiStatus = "PENDING_AI"
                    )
                    repo.saveStatementBatchLocal(batch)
                    recomputeTally()
                    val delNote = when {
                        deletedCnt > 0 -> " · deleted $deletedCnt original file(s)"
                        fromShareIntent && _autoDeleteStatements.value -> " · shared read-only (clear file from Downloads)"
                        else -> ""
                    }
                    showMessage("Loaded ${list.sumOf { it.rows.size }} rows$delNote · checking…")
                    runAiTallyDetective()
                }
            }
            res.onFailure { e -> showMessage("Parse error: ${e.message}") }
        }
    }

    fun finishMonthlyTally(): Boolean {
        val sess = _tallySession.value
        val updated = repo.finishMonthlyTallyAndPurge()
        _uploadedStatements.value = emptyList()
        _tallySession.value = null
        _tallyBannerDismissed.value = true
        showMessage("Month finished · $updated watermark(s) saved & raw files cleared ✓")
        return (sess?.closingBalanceGap?.let { abs(it) < 1.0 } ?: true)
    }

    fun finishWeeklyTally(): Boolean = finishMonthlyTally()

    fun logAllBankFees() {
        val fees = _tallySession.value?.unloggedBankFees.orEmpty()
        if (fees.isEmpty()) return
        viewModelScope.launch {
            val n = withContext(writes) { repo.logAllUnloggedBankFees(fees) }
            recomputeTallyAsync()
            showMessage("Logged $n bank fee(s) ✓")
        }
    }

    fun logAllInterestAndTds() {
        val rows = _tallySession.value?.interestAndTdsRows.orEmpty()
        if (rows.isEmpty()) return
        viewModelScope.launch {
            val n = withContext(writes) { repo.logAllInterestAndTds(rows) }
            recomputeTallyAsync()
            showMessage("Logged $n interest/TDS row(s) ✓")
        }
    }

    fun ignoreAllInterestAndTds() {
        val rows = _tallySession.value?.interestAndTdsRows.orEmpty()
        if (rows.isEmpty()) return
        viewModelScope.launch {
            withContext(writes) { rows.forEach { repo.ignoreStatementRow(it) } }
            recomputeTallyAsync()
            showMessage("Ignored ${rows.size} interest/TDS row(s)")
        }
    }

    fun autoLinkAllSubsets() {
        val sugs = _tallySession.value?.subsetSuggestions.orEmpty().filter { it.isSameDayExact }
        if (sugs.isEmpty()) return
        viewModelScope.launch {
            withContext(writes) {
                sugs.forEach { sug -> repo.confirmSubsetSuggestion(sug.statementRow, sug.entries.map { it.id }) }
            }
            recomputeTallyAsync()
            showMessage("Auto-linked ${sugs.size} same-day sum(s) ✓")
        }
    }

    fun acceptAllQuickAccept() {
        val sess = _tallySession.value ?: return
        viewModelScope.launch {
            var actions = 0
            withContext(writes) {
                if (sess.interestAndTdsRows.isNotEmpty()) {
                    repo.logAllInterestAndTds(sess.interestAndTdsRows)
                    actions += sess.interestAndTdsRows.size
                }
                if (sess.unloggedBankFees.isNotEmpty()) {
                    repo.logAllUnloggedBankFees(sess.unloggedBankFees)
                    actions += sess.unloggedBankFees.size
                }
                sess.subsetSuggestions.filter { it.isSameDayExact }.forEach { sug ->
                    repo.confirmSubsetSuggestion(sug.statementRow, sug.entries.map { it.id })
                    actions++
                }
            }
            recomputeTallyAsync()
            if (actions > 0) showMessage("Accepted $actions quick item(s) ✓")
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
                val row = (sess.missingInTijori + sess.unloggedBankFees + sess.interestAndTdsRows).find { it.id == p.statementRowId }
                if (row != null) logTallyStatementRow(row)
            }
            "LINK_PAIR" -> {
                val eid = p.entryId
                val row = (sess.missingInTijori + sess.amountMismatches.map { it.statementRow }).find { it.id == p.statementRowId }
                val amt = p.suggestedAmount ?: row?.amount
                if (!eid.isNullOrBlank() && amt != null && amt > 0.0) {
                    adjustEntryFromTally(eid, amt)
                    if (row != null) {
                        val entryNote = entries.value.find { it.id == eid }?.note.orEmpty().trim()
                        viewModelScope.launch {
                            withContext(writes) {
                                repo.confirmSubsetSuggestion(row, listOf(eid))
                                if (entryNote.length >= 3 && !entryNote.equals(row.description.trim(), ignoreCase = true)) {
                                    repo.learnMerchantAlias(row.description, entryNote)
                                }
                            }
                        }
                    }
                }
            }
            "LIKELY_DUPLICATE" -> { p.entryId?.let { deleteEntryFromTally(it) } }
            "WRONG_ACCOUNT" -> { p.entryId?.let { moveEntryToCcFromTally(it) } }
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
            if (swept > 0.5) showMessage("Closed ATM envelope (${fmtRs(swept)} pocket remainder)")
            else showMessage("ATM cash envelope is already clear")
        }
    }

    fun getUpcoming14DayRadar() = repo.getUpcoming14DayRadar()

    fun clearUploadedStatements() {
        _uploadedStatements.value = emptyList()
        _tallySession.value = null
        viewModelScope.launch { withContext(writes) { repo.saveStatementBatchLocal(null) } }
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
            repo.runMonthlyTally(stmts, _tallyWindowStart.value, _tallyWindowEnd.value, _tallyPartialMode.value)
        }
        _tallySession.value = result.copy(aiProposals = persistedProps)
    }

    fun recomputeTally() {
        viewModelScope.launch { recomputeTallyAsync() }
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
                showMessage(if (props.isEmpty()) "All matched cleanly ✓" else "Found ${props.size} item(s) to check")
            } else {
                InsightScheduler.scheduleNextOffPeakRetry(getApplication())
                showMessage("Saved locally · queued for automatic AI check")
            }
        }
    }

    fun runDailySmsAuditNow() {
        viewModelScope.launch {
            val (cnt, done) = repo.runAutonomousDailySmsAuditNow()
            when {
                cnt == 0 -> showMessage("All recent bank/card SMS match your ledger ✓")
                done -> showMessage("Checked $cnt unmatched SMS alert(s)")
                else -> {
                    InsightScheduler.scheduleNextOffPeakRetry(getApplication())
                    showMessage("$cnt unmatched SMS saved · queued for AI check")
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
            showMessage("Adjusted to ${fmtRs(newAmount)}")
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
            if (deleted != null) {
                _lastDeletedEntry.value = deleted
                val label = deleted.note.ifBlank { deleted.category }.take(20)
                emitGlassToast(
                    title = "Removed $label",
                    subtitle = "Tap Undo to restore",
                    amountRs = deleted.amount,
                    isWarning = true,
                    canUndo = true
                )
            }
            recomputeTallyAsync()
        }
    }
}
