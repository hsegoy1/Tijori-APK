package com.tijori.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

data class SyncOp(
    val opId: Long,
    val opType: String,
    val docId: String,
    val payloadJson: String,
    val createdAt: Long
)

class LocalDb(context: Context) : SQLiteOpenHelper(
    context.also { backupIfMigrationPending(it) },
    DB_NAME,
    null,
    DB_VERSION
) {
    private val gson = Gson()
    private val rentAllocType = object : TypeToken<List<RentAllocationItem>>() {}.type
    private val lineItemsType = object : TypeToken<List<EntryLineItem>>() {}.type
    private val receiptItemsType = object : TypeToken<List<QueuedReceiptItem>>() {}.type
    private val strListType = object : TypeToken<List<String>>() {}.type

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
                sync_status TEXT NOT NULL DEFAULT 'SYNCED',
                category_id TEXT,
                cat_source TEXT,
                cat_sure INTEGER NOT NULL DEFAULT 1,
                tags TEXT,
                legacy_category TEXT,
                taxonomy_ver INTEGER NOT NULL DEFAULT 2,
                is_mixed INTEGER NOT NULL DEFAULT 0,
                line_items_json TEXT,
                ai_state TEXT NOT NULL DEFAULT 'NONE',
                ai_fingerprint TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE phrase_rule (
                phrase_key TEXT PRIMARY KEY,
                category_id TEXT NOT NULL,
                tags TEXT,
                source TEXT NOT NULL,
                hits INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE VIRTUAL TABLE IF NOT EXISTS entries_fts USING fts4(
                entry_id,
                norm_phrase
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

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS tally_link (
                fingerprint TEXT NOT NULL,
                entry_id TEXT NOT NULL,
                created_at INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (fingerprint, entry_id)
            )
        """.trimIndent())
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            migrateV1ToV2(db)
        }
        if (oldVersion < 3) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS tally_link (
                    fingerprint TEXT NOT NULL,
                    entry_id TEXT NOT NULL,
                    created_at INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY (fingerprint, entry_id)
                )
            """.trimIndent())
        }
        if (oldVersion < 4) {
            val cols = getTableColumns(db, "entries")
            if ("line_items_json" !in cols) {
                db.execSQL("ALTER TABLE entries ADD COLUMN line_items_json TEXT")
            }
        }
        if (oldVersion < 5) {
            migrateV4ToV5(db)
        }
    }

    private fun getTableColumns(db: SQLiteDatabase, table: String): Set<String> {
        val cols = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIdx >= 0) cols.add(c.getString(nameIdx))
            }
        }
        return cols
    }

    private fun migrateV4ToV5(db: SQLiteDatabase) {
        val cols = getTableColumns(db, "entries")
        if ("ai_state" !in cols) {
            db.execSQL("ALTER TABLE entries ADD COLUMN ai_state TEXT NOT NULL DEFAULT 'NONE'")
        }
        if ("ai_fingerprint" !in cols) {
            db.execSQL("ALTER TABLE entries ADD COLUMN ai_fingerprint TEXT NOT NULL DEFAULT ''")
        }

        // Safe one-time backfill without wiping or altering amount/date/note/category
        val updates = mutableListOf<Triple<String, String, String>>()
        db.rawQuery(
            "SELECT id, type, amount, total_amount, category, account, note, category_id, cat_source, cat_sure, ai_state FROM entries",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val curState = if (c.isNull(10)) AiState.NONE else c.getString(10)
                if (curState.isNotBlank() && curState != AiState.NONE) continue
                val temp = Entry(
                    id = c.getString(0),
                    date = "",
                    type = c.getString(1) ?: "expense",
                    amount = c.getDouble(2),
                    totalAmount = if (c.isNull(3)) null else c.getDouble(3),
                    category = c.getString(4) ?: "Unsorted",
                    account = c.getString(5) ?: "Bank",
                    note = c.getString(6) ?: "",
                    categoryId = if (c.isNull(7)) null else c.getString(7),
                    catSource = if (c.isNull(8)) null else c.getString(8),
                    catSure = if (c.isNull(9)) true else c.getInt(9) != 0
                )
                val (nextState, nextFp) = resolveUpgradeAiState(temp)
                if (nextState != AiState.NONE) {
                    updates.add(Triple(temp.id, nextState, nextFp))
                }
            }
        }
        for ((id, state, fp) in updates) {
            val cv = ContentValues().apply {
                put("ai_state", state)
                put("ai_fingerprint", fp)
            }
            db.update("entries", cv, "id = ?", arrayOf(id))
        }
    }

    private fun migrateV1ToV2(db: SQLiteDatabase) {
        val existingCols = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info(entries)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIdx >= 0) existingCols.add(c.getString(nameIdx))
            }
        }
        fun addColIfMissing(name: String, ddl: String) {
            if (name !in existingCols) {
                db.execSQL("ALTER TABLE entries ADD COLUMN $name $ddl")
            }
        }
        addColIfMissing("category_id", "TEXT")
        addColIfMissing("cat_source", "TEXT")
        addColIfMissing("cat_sure", "INTEGER NOT NULL DEFAULT 1")
        addColIfMissing("tags", "TEXT")
        addColIfMissing("legacy_category", "TEXT")
        addColIfMissing("taxonomy_ver", "INTEGER NOT NULL DEFAULT 1")
        addColIfMissing("is_mixed", "INTEGER NOT NULL DEFAULT 0")

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS phrase_rule (
                phrase_key TEXT PRIMARY KEY,
                category_id TEXT NOT NULL,
                tags TEXT,
                source TEXT NOT NULL,
                hits INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE VIRTUAL TABLE IF NOT EXISTS entries_fts USING fts4(
                entry_id,
                norm_phrase
            )
        """.trimIndent())

        // Backfill new categorization metadata WITHOUT ever touching amount, date, or note!
        val toBackfill = mutableListOf<Triple<String, Pair<String, String>, String>>()
        db.rawQuery("SELECT id, category, subcategory, note, category_id FROM entries", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val cat = c.getString(1) ?: "Miscellaneous"
                val sub = c.getString(2) ?: "Uncategorized"
                val note = c.getString(3) ?: ""
                val existingCid = c.getString(4)
                if (existingCid.isNullOrBlank()) {
                    toBackfill.add(Triple(id, cat to sub, note))
                }
            }
        }
        for ((id, catPair, note) in toBackfill) {
            val mappedId = CategoryEngine.mapLegacyToCategoryId(catPair.first, catPair.second)
            val cv = ContentValues().apply {
                put("category_id", mappedId)
                put("cat_source", CatSource.LEGACY.name)
                put("cat_sure", 1)
                put("legacy_category", "${catPair.first} / ${catPair.second}")
                put("taxonomy_ver", CategoryEngine.TAXONOMY_VERSION)
            }
            db.update("entries", cv, "id = ?", arrayOf(id))

            val normKey = CategoryEngine.normalizePhrase(note).key
            if (normKey.isNotBlank()) {
                val ftsCv = ContentValues().apply {
                    put("entry_id", id)
                    put("norm_phrase", normKey)
                }
                db.insert("entries_fts", null, ftsCv)
            }
        }
    }

    private fun parseTags(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return if (raw.trim().startsWith("[")) {
            try { gson.fromJson(raw, strListType) ?: emptyList() } catch (ignored: Exception) { emptyList() }
        } else {
            raw.split(",").map { it.trim() }.filter { it.isNotBlank() }
        }
    }

    private fun updateFtsIndex(db: SQLiteDatabase, entryId: String, note: String) {
        try {
            db.delete("entries_fts", "entry_id = ?", arrayOf(entryId))
            val normKey = CategoryEngine.normalizePhrase(note).key
            if (normKey.isNotBlank()) {
                val cv = ContentValues().apply {
                    put("entry_id", entryId)
                    put("norm_phrase", normKey)
                }
                db.insert("entries_fts", null, cv)
            }
        } catch (ignored: Exception) {}
    }

    @Synchronized
    fun searchFtsCandidateIds(tokens: Set<String>, limit: Int = 50): Set<String> {
        val cleanTokens = tokens.map { it.replace(Regex("[^a-z0-9]"), "") }.filter { it.length >= 2 }.take(6)
        if (cleanTokens.isEmpty()) return emptySet()
        val matchExpr = cleanTokens.joinToString(" OR ") { "$it*" }
        val out = LinkedHashSet<String>()
        try {
            readableDatabase.rawQuery(
                "SELECT entry_id FROM entries_fts WHERE norm_phrase MATCH ? LIMIT ?",
                arrayOf(matchExpr, limit.toString())
            ).use { c ->
                while (c.moveToNext()) out.add(c.getString(0))
            }
        } catch (ignored: Exception) {}
        return out
    }

    @Synchronized
    fun getAllEntries(): List<Entry> {
        val out = mutableListOf<Entry>()
        readableDatabase.rawQuery(
            "SELECT id,date,type,amount,total_amount,category,subcategory,account,person,person_share,split_group_id,note,rent_alloc_json,sync_status,category_id,cat_source,cat_sure,tags,legacy_category,taxonomy_ver,is_mixed,line_items_json,ai_state,ai_fingerprint FROM entries ORDER BY date DESC, CAST(id AS INTEGER) DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val raJson = c.getString(12)
                val ra: List<RentAllocationItem>? = if (!raJson.isNullOrBlank()) {
                    try { gson.fromJson(raJson, rentAllocType) } catch (ignored: Exception) { null }
                } else null
                val liJson = if (c.isNull(21)) null else c.getString(21)
                val li: List<EntryLineItem>? = if (!liJson.isNullOrBlank()) {
                    try { gson.fromJson(liJson, lineItemsType) } catch (ignored: Exception) { null }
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
                        syncStatus = c.getString(13),
                        categoryId = if (c.isNull(14)) null else c.getString(14),
                        catSource = if (c.isNull(15)) null else c.getString(15),
                        catSure = if (c.isNull(16)) true else c.getInt(16) != 0,
                        tags = parseTags(if (c.isNull(17)) null else c.getString(17)),
                        legacyCategory = if (c.isNull(18)) null else c.getString(18),
                        taxonomyVer = if (c.isNull(19)) 1 else c.getInt(19),
                        isMixed = if (c.isNull(20)) false else c.getInt(20) != 0,
                        lineItems = li,
                        aiState = if (c.isNull(22)) AiState.NONE else AiState.normalize(c.getString(22)),
                        aiFingerprint = if (c.isNull(23)) "" else c.getString(23)
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun upsertEntry(e: Entry) {
        val db = writableDatabase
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
            if (e.categoryId != null) put("category_id", e.categoryId) else putNull("category_id")
            if (e.catSource != null) put("cat_source", e.catSource) else putNull("cat_source")
            put("cat_sure", if (e.catSure) 1 else 0)
            put("tags", e.tags.joinToString(","))
            if (e.legacyCategory != null) put("legacy_category", e.legacyCategory) else putNull("legacy_category")
            put("taxonomy_ver", e.taxonomyVer)
            put("is_mixed", if (e.isMixed) 1 else 0)
            if (!e.lineItems.isNullOrEmpty()) put("line_items_json", gson.toJson(e.lineItems)) else putNull("line_items_json")
            put("ai_state", AiState.normalize(e.aiState))
            put("ai_fingerprint", e.aiFingerprint)
        }
        db.insertWithOnConflict("entries", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        updateFtsIndex(db, e.id, e.note)
    }

    @Synchronized
    fun deleteEntryById(id: String) {
        val db = writableDatabase
        db.delete("entries", "id = ?", arrayOf(id))
        try { db.delete("entries_fts", "entry_id = ?", arrayOf(id)) } catch (ignored: Exception) {}
    }

    @Synchronized
    fun mergeRemoteEntries(remote: List<Entry>) {
        if (remote.isEmpty()) return
        val pendingOps = getPendingSyncOps()
        val pendingIds = pendingOps.filter { it.opType == "UPSERT_ENTRY" || it.opType == "DELETE_ENTRY" }
            .map { it.docId }.toSet()

        val db = writableDatabase
        db.beginTransaction()
        try {
            val remoteIds = remote.map { it.id }.toSet()
            val localRows = getAllEntries()
            val localById = localRows.associateBy { it.id }
            for (loc in localRows) {
                if (loc.id !in pendingIds && loc.id !in remoteIds) {
                    db.delete("entries", "id = ?", arrayOf(loc.id))
                    try { db.delete("entries_fts", "entry_id = ?", arrayOf(loc.id)) } catch (ignored: Exception) {}
                }
            }
            for (r in remote) {
                if (r.id !in pendingIds) {
                    val loc = localById[r.id]
                    val keepLocalLock = loc != null && (
                        (loc.aiState == AiState.USER_LOCKED && r.aiState != AiState.USER_LOCKED) ||
                            CatSource.fromString(loc.catSource).rank > CatSource.fromString(r.catSource).rank ||
                            (loc.isAiFinalizedForCurrentContent() && !r.isAiFinalizedForCurrentContent() && loc.currentAiFingerprint() == r.currentAiFingerprint())
                        )
                    val merged = if (keepLocalLock && loc != null) {
                        r.copy(
                            category = loc.category,
                            subcategory = loc.subcategory,
                            categoryId = loc.categoryId,
                            catSource = loc.catSource,
                            catSure = loc.catSure,
                            tags = loc.tags,
                            legacyCategory = loc.legacyCategory ?: r.legacyCategory,
                            taxonomyVer = loc.taxonomyVer,
                            isMixed = loc.isMixed,
                            aiState = loc.aiState,
                            aiFingerprint = loc.aiFingerprint,
                            syncStatus = "SYNCED"
                        )
                    } else {
                        val cid = r.categoryId ?: CategoryEngine.mapLegacyToCategoryId(r.category, r.subcategory)
                        val normalizedRemote = r.copy(
                            categoryId = cid,
                            catSource = r.catSource ?: CatSource.LEGACY.name,
                            legacyCategory = r.legacyCategory ?: "${r.category} / ${r.subcategory}",
                            syncStatus = "SYNCED"
                        )
                        if (normalizedRemote.aiState == AiState.NONE || normalizedRemote.aiState.isBlank()) {
                            val (st, fp) = resolveUpgradeAiState(normalizedRemote)
                            normalizedRemote.copy(aiState = st, aiFingerprint = fp)
                        } else {
                            normalizedRemote
                        }
                    }
                    upsertEntry(merged)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun getAllPhraseRules(): Map<String, PhraseRule> {
        val out = LinkedHashMap<String, PhraseRule>()
        readableDatabase.rawQuery(
            "SELECT phrase_key, category_id, tags, source, hits, updated_at FROM phrase_rule",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0)
                out[key] = PhraseRule(
                    phraseKey = key,
                    categoryId = c.getString(1),
                    tags = parseTags(if (c.isNull(2)) null else c.getString(2)),
                    source = c.getString(3),
                    hits = c.getInt(4),
                    updatedAt = c.getLong(5)
                )
            }
        }
        return out
    }

    @Synchronized
    fun upsertPhraseRule(rule: PhraseRule) {
        val existing = getAllPhraseRules()[rule.phraseKey]
        // Precedence guard: an LLM rule NEVER overwrites a USER_RULE!
        if (existing != null &&
            CatSource.fromString(existing.source) == CatSource.USER_RULE &&
            CatSource.fromString(rule.source) != CatSource.USER_RULE
        ) {
            return
        }
        val cv = ContentValues().apply {
            put("phrase_key", rule.phraseKey)
            put("category_id", rule.categoryId)
            put("tags", rule.tags.joinToString(","))
            put("source", rule.source)
            put("hits", rule.hits)
            put("updated_at", rule.updatedAt)
        }
        writableDatabase.insertWithOnConflict("phrase_rule", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun incrementPhraseRuleHit(phraseKey: String) {
        writableDatabase.execSQL(
            "UPDATE phrase_rule SET hits = hits + 1 WHERE phrase_key = ?",
            arrayOf(phraseKey)
        )
    }

    @Synchronized
    fun mergeRemotePhraseRules(remote: List<PhraseRule>) {
        val local = getAllPhraseRules()
        for (r in remote) {
            val loc = local[r.phraseKey]
            val shouldTake = when {
                loc == null -> true
                CatSource.fromString(loc.source) == CatSource.USER_RULE && CatSource.fromString(r.source) != CatSource.USER_RULE -> false
                CatSource.fromString(r.source) == CatSource.USER_RULE && CatSource.fromString(loc.source) != CatSource.USER_RULE -> true
                else -> r.updatedAt > loc.updatedAt
            }
            if (shouldTake) upsertPhraseRule(r)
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

    @Synchronized
    fun getAllTallyLinks(): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        try {
            readableDatabase.rawQuery(
                "SELECT fingerprint, entry_id FROM tally_link ORDER BY created_at ASC",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val fp = c.getString(0)
                    val eid = c.getString(1)
                    out.getOrPut(fp) { mutableListOf() }.add(eid)
                }
            }
        } catch (ignored: Exception) {}
        return out
    }

    @Synchronized
    fun replaceTallyLinks(fingerprint: String, entryIds: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("tally_link", "fingerprint = ?", arrayOf(fingerprint))
            val now = System.currentTimeMillis()
            for (eid in entryIds.distinct()) {
                val cv = ContentValues().apply {
                    put("fingerprint", fingerprint)
                    put("entry_id", eid)
                    put("created_at", now)
                }
                db.insertWithOnConflict("tally_link", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun deleteTallyLinks(fingerprint: String) {
        writableDatabase.delete("tally_link", "fingerprint = ?", arrayOf(fingerprint))
    }

    companion object {
        private const val DB_NAME = "tijori_local.db"
        private const val DB_VERSION = 5

        /**
         * Safely backs up tijori_local.db to filesDir/db_backups/ BEFORE any schema upgrade runs.
         */
        @Synchronized
        fun backupIfMigrationPending(context: Context) {
            try {
                val dbFile = context.getDatabasePath(DB_NAME)
                if (!dbFile.exists() || dbFile.length() <= 0L) return
                var currentVer = DB_VERSION
                val ro = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
                try {
                    currentVer = ro.version
                } finally {
                    ro.close()
                }
                if (currentVer < DB_VERSION) {
                    val backupDir = File(context.filesDir, "db_backups").apply { mkdirs() }
                    val backupFile = File(backupDir, "tijori_pre_v${DB_VERSION}_${System.currentTimeMillis()}.db")
                    dbFile.copyTo(backupFile, overwrite = true)
                }
            } catch (ignored: Exception) {}
        }
    }
}
