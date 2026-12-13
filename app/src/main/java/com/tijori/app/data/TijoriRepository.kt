package com.tijori.app.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.google.gson.Gson
import com.tijori.app.widget.WidgetUpdater
import com.tijori.app.worker.ReceiptScanWorker
import com.tijori.app.worker.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import kotlin.math.max

class TijoriRepository(private val appContext: Context) {
    private val db = LocalDb(appContext)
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

    init {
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
        WidgetUpdater.updateAll(appContext, list, _pendingSyncCount.value, _receipts.value)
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

    fun addEntryOfflineFirst(entry: Entry) {
        val pending = entry.copy(syncStatus = "PENDING")
        db.upsertEntry(pending)
        db.enqueueSyncOp("UPSERT_ENTRY", pending.id, gson.toJson(pending))
        reloadFromLocal()
        scheduleBackgroundSync()
    }

    fun addEntriesOfflineFirst(list: List<Entry>) {
        for (e in list) {
            val pending = e.copy(syncStatus = "PENDING")
            db.upsertEntry(pending)
            db.enqueueSyncOp("UPSERT_ENTRY", pending.id, gson.toJson(pending))
        }
        reloadFromLocal()
        scheduleBackgroundSync()
    }

    fun updateEntryOfflineFirst(entry: Entry) {
        val pending = entry.copy(syncStatus = "PENDING")
        db.upsertEntry(pending)
        db.enqueueSyncOp("UPSERT_ENTRY", pending.id, gson.toJson(pending))
        reloadFromLocal()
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
        reloadFromLocal()
        scheduleBackgroundSync()
        return existing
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
        yourShare: Double?
    ) {
        val valid = items.filter { it.amount > 0.0 }
        if (valid.isEmpty()) return
        val baseId = System.currentTimeMillis()
        val entriesToAdd = mutableListOf<Entry>()

        if (!splitPerson.isNullOrBlank()) {
            val total = valid.sumOf { it.amount }
            val myShare = (yourShare ?: (total / 2.0)).coerceIn(0.0, total)
            val theirShare = max(0.0, total - myShare)
            val noteText = extraNote.ifBlank { valid.joinToString(", ") { it.note }.take(60) }
            entriesToAdd.add(
                Entry(
                    id = baseId.toString(),
                    date = valid.first().date,
                    type = "split",
                    amount = myShare,
                    totalAmount = total,
                    category = valid.first().category,
                    subcategory = valid.first().subcategory,
                    account = account,
                    person = splitPerson.trim(),
                    personShare = theirShare,
                    splitGroupId = "sg$baseId",
                    note = noteText,
                    syncStatus = "PENDING"
                )
            )
        } else {
            val prefix = extraNote.trim()
            valid.forEachIndexed { idx, it ->
                val finalNote = if (prefix.isNotBlank() && !it.note.contains(prefix, ignoreCase = true)) {
                    "$prefix — ${it.note}"
                } else it.note
                entriesToAdd.add(
                    Entry(
                        id = (baseId + idx).toString(),
                        date = it.date,
                        type = "expense",
                        amount = it.amount,
                        category = it.category,
                        subcategory = it.subcategory,
                        account = account,
                        note = finalNote,
                        syncStatus = "PENDING"
                    )
                )
            }
        }
        addEntriesOfflineFirst(entriesToAdd)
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
            for (op in ops) {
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
                }
                db.deleteSyncOp(op.opId)
            }

            val remoteEntries = FirestoreRestClient.fetchEntries()
            db.mergeRemoteEntries(remoteEntries)

            val remoteRent = FirestoreRestClient.fetchRentLedger()
            if (remoteRent != null) {
                db.saveRentLedger(remoteRent)
            }

            for (p in listOf("daily", "weekly", "monthly")) {
                try {
                    FirestoreRestClient.fetchLatestInsight(p)?.let { db.saveInsight(p, it) }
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

    suspend fun regenerateInsightNow(periodType: String): Result<AiInsightDoc> = withContext(Dispatchers.IO) {
        try {
            val doc = AiClient.generatePeriodInsight(periodType, _entries.value, _rentLedger.value)
            db.saveInsight(periodType, doc)
            val docId = when (periodType) {
                "weekly" -> "${todayIso()}_native_wk"
                "monthly" -> "${todayIso().take(7)}_native"
                else -> todayIso()
            }
            try { FirestoreRestClient.saveInsightDoc(periodType, docId, doc) } catch (ignored: Exception) {}
            reloadFromLocal()
            Result.success(doc)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun runAiCommand(text: String): Result<AiChatActionResult> = withContext(Dispatchers.IO) {
        try {
            Result.success(AiClient.handleAiCommand(text, _entries.value, _rentLedger.value))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearAiChat() = AiClient.clearChatHistory()

    fun getPrivacyHidden(): Boolean = db.getKv("privacy_hidden") == "1"
    fun setPrivacyHidden(hidden: Boolean) = db.putKv("privacy_hidden", if (hidden) "1" else "0")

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

    companion object {
        @Volatile private var INSTANCE: TijoriRepository? = null
        fun get(context: Context): TijoriRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TijoriRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
