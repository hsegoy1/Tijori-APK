package com.tijori.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class SyncOp(
    val opId: Long,
    val opType: String,
    val docId: String,
    val payloadJson: String,
    val createdAt: Long
)

class LocalDb(context: Context) : SQLiteOpenHelper(context, "tijori_local.db", null, 1) {
    private val gson = Gson()
    private val rentAllocType = object : TypeToken<List<RentAllocationItem>>() {}.type
    private val receiptItemsType = object : TypeToken<List<QueuedReceiptItem>>() {}.type

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE entries (
                id TEXT PRIMARY KEY,
                date TEXT NOT NULL,
                type TEXT NOT NULL,
                amount REAL NOT NULL,
                total_amount REAL,
                category TEXT NOT NULL,
                subcategory TEXT NOT NULL,
                account TEXT NOT NULL,
                person TEXT NOT NULL,
                person_share REAL,
                split_group_id TEXT,
                note TEXT NOT NULL,
                rent_alloc_json TEXT,
                sync_status TEXT NOT NULL DEFAULT 'SYNCED'
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE sync_ops (
                op_id INTEGER PRIMARY KEY AUTOINCREMENT,
                op_type TEXT NOT NULL,
                doc_id TEXT NOT NULL,
                payload_json TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE pending_receipts (
                id TEXT PRIMARY KEY,
                image_path TEXT NOT NULL,
                status TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                vendor TEXT NOT NULL,
                total_amount REAL NOT NULL,
                category TEXT NOT NULL,
                subcategory TEXT NOT NULL,
                date TEXT NOT NULL,
                items_json TEXT NOT NULL,
                error_msg TEXT NOT NULL,
                model_used TEXT NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE kv_store (
                k TEXT PRIMARY KEY,
                v TEXT NOT NULL
            )
        """.trimIndent())
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    @Synchronized
    fun getAllEntries(): List<Entry> {
        val out = mutableListOf<Entry>()
        readableDatabase.rawQuery(
            "SELECT id,date,type,amount,total_amount,category,subcategory,account,person,person_share,split_group_id,note,rent_alloc_json,sync_status FROM entries ORDER BY date DESC, CAST(id AS INTEGER) DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val raJson = c.getString(12)
                val ra: List<RentAllocationItem>? = if (!raJson.isNullOrBlank()) {
                    try { gson.fromJson(raJson, rentAllocType) } catch (ignored: Exception) { null }
                } else null
                out.add(
                    Entry(
                        id = c.getString(0),
                        date = c.getString(1),
                        type = c.getString(2),
                        amount = c.getDouble(3),
                        totalAmount = if (c.isNull(4)) null else c.getDouble(4),
                        category = c.getString(5),
                        subcategory = c.getString(6),
                        account = c.getString(7),
                        person = c.getString(8),
                        personShare = if (c.isNull(9)) null else c.getDouble(9),
                        splitGroupId = if (c.isNull(10)) null else c.getString(10),
                        note = c.getString(11),
                        rentAllocation = ra,
                        syncStatus = c.getString(13)
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun upsertEntry(e: Entry) {
        val cv = ContentValues().apply {
            put("id", e.id)
            put("date", e.date)
            put("type", e.type)
            put("amount", e.amount)
            if (e.totalAmount != null) put("total_amount", e.totalAmount) else putNull("total_amount")
            put("category", e.category)
            put("subcategory", e.subcategory)
            put("account", e.account)
            put("person", e.person)
            if (e.personShare != null) put("person_share", e.personShare) else putNull("person_share")
            if (e.splitGroupId != null) put("split_group_id", e.splitGroupId) else putNull("split_group_id")
            put("note", e.note)
            if (e.rentAllocation != null) put("rent_alloc_json", gson.toJson(e.rentAllocation)) else putNull("rent_alloc_json")
            put("sync_status", e.syncStatus)
        }
        writableDatabase.insertWithOnConflict("entries", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun deleteEntryById(id: String) {
        writableDatabase.delete("entries", "id = ?", arrayOf(id))
    }

    @Synchronized
    fun mergeRemoteEntries(remote: List<Entry>) {
        val pendingOps = getPendingSyncOps()
        val pendingIds = pendingOps.filter { it.opType == "UPSERT_ENTRY" || it.opType == "DELETE_ENTRY" }
            .map { it.docId }.toSet()

        val db = writableDatabase
        db.beginTransaction()
        try {
            val remoteIds = remote.map { it.id }.toSet()
            val localRows = getAllEntries()
            for (loc in localRows) {
                if (loc.id !in pendingIds && loc.id !in remoteIds) {
                    db.delete("entries", "id = ?", arrayOf(loc.id))
                }
            }
            for (r in remote) {
                if (r.id !in pendingIds) {
                    upsertEntry(r.copy(syncStatus = "SYNCED"))
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun enqueueSyncOp(opType: String, docId: String, payloadJson: String) {
        val cv = ContentValues().apply {
            put("op_type", opType)
            put("doc_id", docId)
            put("payload_json", payloadJson)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("sync_ops", null, cv)
    }

    @Synchronized
    fun getPendingSyncOps(): List<SyncOp> {
        val out = mutableListOf<SyncOp>()
        readableDatabase.rawQuery(
            "SELECT op_id, op_type, doc_id, payload_json, created_at FROM sync_ops ORDER BY op_id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(SyncOp(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4)))
            }
        }
        return out
    }

    @Synchronized
    fun deleteSyncOp(opId: Long) {
        writableDatabase.delete("sync_ops", "op_id = ?", arrayOf(opId.toString()))
    }

    @Synchronized
    fun markEntrySynced(id: String) {
        val cv = ContentValues().apply { put("sync_status", "SYNCED") }
        writableDatabase.update("entries", cv, "id = ?", arrayOf(id))
    }

    @Synchronized
    fun upsertReceipt(r: QueuedReceipt) {
        val cv = ContentValues().apply {
            put("id", r.id)
            put("image_path", r.imagePath)
            put("status", r.status)
            put("created_at", r.createdAt)
            put("vendor", r.vendor)
            put("total_amount", r.totalAmount)
            put("category", r.category)
            put("subcategory", r.subcategory)
            put("date", r.date)
            put("items_json", gson.toJson(r.items))
            put("error_msg", r.errorMsg)
            put("model_used", r.modelUsed)
        }
        writableDatabase.insertWithOnConflict("pending_receipts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun getAllReceipts(): List<QueuedReceipt> {
        val out = mutableListOf<QueuedReceipt>()
        readableDatabase.rawQuery(
            "SELECT id,image_path,status,created_at,vendor,total_amount,category,subcategory,date,items_json,error_msg,model_used FROM pending_receipts ORDER BY created_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val items: List<QueuedReceiptItem> = try {
                    gson.fromJson(c.getString(9), receiptItemsType) ?: emptyList()
                } catch (ignored: Exception) { emptyList() }
                out.add(
                    QueuedReceipt(
                        id = c.getString(0),
                        imagePath = c.getString(1),
                        status = c.getString(2),
                        createdAt = c.getLong(3),
                        vendor = c.getString(4),
                        totalAmount = c.getDouble(5),
                        category = c.getString(6),
                        subcategory = c.getString(7),
                        date = c.getString(8),
                        items = items,
                        errorMsg = c.getString(10),
                        modelUsed = c.getString(11)
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun deleteReceipt(id: String) {
        writableDatabase.delete("pending_receipts", "id = ?", arrayOf(id))
    }

    @Synchronized
    fun putKv(key: String, value: String) {
        val cv = ContentValues().apply {
            put("k", key)
            put("v", value)
        }
        writableDatabase.insertWithOnConflict("kv_store", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun getKv(key: String): String? {
        readableDatabase.rawQuery("SELECT v FROM kv_store WHERE k = ?", arrayOf(key)).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun saveRentLedger(ledger: RentLedger) = putKv("rent_ledger", gson.toJson(ledger))
    fun loadRentLedger(): RentLedger? = getKv("rent_ledger")?.let {
        try { gson.fromJson(it, RentLedger::class.java) } catch (ignored: Exception) { null }
    }

    fun saveInsight(periodType: String, doc: AiInsightDoc) = putKv("insight_$periodType", gson.toJson(doc))
    fun loadInsight(periodType: String): AiInsightDoc? = getKv("insight_$periodType")?.let {
        try { gson.fromJson(it, AiInsightDoc::class.java) } catch (ignored: Exception) { null }
    }
}
