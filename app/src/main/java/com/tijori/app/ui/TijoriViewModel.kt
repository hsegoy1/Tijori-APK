package com.tijori.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tijori.app.data.AiChatActionResult
import com.tijori.app.data.AiInsightDoc
import com.tijori.app.data.AiParsedEntry
import com.tijori.app.data.Entry
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.QueuedReceipt
import com.tijori.app.data.QueuedReceiptItem
import com.tijori.app.data.RentHistoryPoint
import com.tijori.app.data.RentLedger
import com.tijori.app.data.TijoriRepository
import com.tijori.app.data.todayIso
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AppTab { Home, Ledger, RentPeople, Insights }

class TijoriViewModel(app: Application) : AndroidViewModel(app) {
    val repo = TijoriRepository.get(app)

    val entries: StateFlow<List<Entry>> = repo.entries
    val rentLedger: StateFlow<RentLedger> = repo.rentLedger
    val receipts: StateFlow<List<QueuedReceipt>> = repo.receipts
    val pendingSyncCount: StateFlow<Int> = repo.pendingSyncCount
    val insights: StateFlow<Map<String, AiInsightDoc>> = repo.insights
    val isSyncing: StateFlow<Boolean> = repo.isSyncing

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
        _selectedTab.value = tab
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
    fun clearUndoBuffer() { _lastDeletedEntry.value = null }

    fun showMessage(msg: String) {
        _lastDeletedEntry.value = null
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
        if (isEdit) repo.updateEntryOfflineFirst(entry) else repo.addEntryOfflineFirst(entry)
        closeQuickLog()
        showMessage(if (isEdit) "Updated" else "Saved")
    }

    fun saveSplitEntries(entriesList: List<Entry>) {
        repo.addEntriesOfflineFirst(entriesList)
        closeQuickLog()
        showMessage("Split saved (${entriesList.size} ${if (entriesList.size == 1) "person" else "people"})")
    }

    fun deleteEntry(id: String) {
        val deleted = repo.deleteEntryOfflineFirst(id)
        _lastDeletedEntry.value = deleted
        _toastMessage.value = "Entry deleted"
    }

    fun undoDelete() {
        val item = _lastDeletedEntry.value ?: return
        _lastDeletedEntry.value = null
        repo.restoreEntryOfflineFirst(item)
        showMessage("Restored entry")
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
        repo.addEntryOfflineFirst(entry)
        closePayCc()
        showMessage("CC bill settled from Bank")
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
        repo.addEntryOfflineFirst(entry)
        closeReconcile()
        showMessage("$account reconciled")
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
        yourShare: Double?
    ) {
        repo.commitReviewedReceipt(receiptId, items, account, extraNote, splitPerson, yourShare)
        closeReceiptReview()
        showMessage("Receipt logged")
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
}
