package com.tijori.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.util.concurrent.TimeUnit

object FirestoreRestClient {
    const val PROJECT_ID = "tijori-11a51"
    private const val BASE = "https://firestore.googleapis.com/v1/projects/$PROJECT_ID/databases/(default)/documents"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private fun fsStr(v: String): JsonObject = JsonObject().apply { addProperty("stringValue", v) }
    private fun fsNum(v: Double): JsonObject = JsonObject().apply {
        if (v % 1.0 == 0.0 && v >= Long.MIN_VALUE && v <= Long.MAX_VALUE) {
            addProperty("integerValue", v.toLong().toString())
        } else {
            addProperty("doubleValue", v)
        }
    }
    private fun fsInt(v: Int): JsonObject = JsonObject().apply { addProperty("integerValue", v.toString()) }

    private fun readStr(fields: JsonObject?, key: String, def: String = ""): String {
        val obj = fields?.getAsJsonObject(key) ?: return def
        return when {
            obj.has("stringValue") -> obj.get("stringValue").asString
            obj.has("integerValue") -> obj.get("integerValue").asString
            obj.has("doubleValue") -> obj.get("doubleValue").asString
            obj.has("timestampValue") -> obj.get("timestampValue").asString
            else -> def
        }
    }

    private fun readDouble(fields: JsonObject?, key: String, def: Double? = null): Double? {
        val obj = fields?.getAsJsonObject(key) ?: return def
        return when {
            obj.has("doubleValue") -> obj.get("doubleValue").asDouble
            obj.has("integerValue") -> obj.get("integerValue").asString.toDoubleOrNull() ?: def
            obj.has("stringValue") -> obj.get("stringValue").asString.toDoubleOrNull() ?: def
            else -> def
        }
    }

    private fun readInt(fields: JsonObject?, key: String, def: Int = 0): Int {
        return readDouble(fields, key, def.toDouble())?.toInt() ?: def
    }

    private fun readBool(fields: JsonObject?, key: String, def: Boolean = true): Boolean {
        val obj = fields?.getAsJsonObject(key) ?: return def
        return when {
            obj.has("booleanValue") -> obj.get("booleanValue").asBoolean
            obj.has("integerValue") -> obj.get("integerValue").asString != "0"
            obj.has("stringValue") -> obj.get("stringValue").asString.equals("true", ignoreCase = true)
            else -> def
        }
    }

    private fun fsBool(v: Boolean): JsonObject = JsonObject().apply { addProperty("booleanValue", v) }

    private fun readArray(fields: JsonObject?, key: String): List<JsonElement> {
        val arr = fields?.getAsJsonObject(key)?.getAsJsonObject("arrayValue")?.getAsJsonArray("values")
            ?: return emptyList()
        return arr.toList()
    }

    private fun readMapFields(fields: JsonObject?, key: String): JsonObject? {
        return fields?.getAsJsonObject(key)?.getAsJsonObject("mapValue")?.getAsJsonObject("fields")
    }

    fun fetchEntries(): List<Entry> {
        val out = mutableListOf<Entry>()
        var pageToken: String? = null
        var guard = 0
        while (guard++ < 20) {
            val url = buildString {
                append("$BASE/entries?pageSize=1000")
                if (!pageToken.isNullOrBlank()) append("&pageToken=$pageToken")
            }
            val req = Request.Builder().url(url).get().build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw RuntimeException("Firestore entries HTTP ${res.code}")
                val body = res.body?.string().orEmpty()
                if (body.isBlank()) return out
                val root = JsonParser.parseString(body).asJsonObject
                val docs = root.getAsJsonArray("documents")
                if (docs != null) {
                    for (el in docs) {
                        val docObj = el.asJsonObject
                        val name = docObj.get("name")?.asString.orEmpty()
                        val docId = name.substringAfterLast("/")
                        val f = docObj.getAsJsonObject("fields") ?: continue
                        val allocList = readArray(f, "rentAllocation").mapNotNull { itemEl ->
                            val mf = itemEl.asJsonObject.getAsJsonObject("mapValue")?.getAsJsonObject("fields")
                            if (mf != null) RentAllocationItem(
                                a = readInt(mf, "a"),
                                put = readDouble(mf, "put", 0.0) ?: 0.0
                            ) else null
                        }.takeIf { it.isNotEmpty() }

                        val lineItemsList = readArray(f, "lineItems").mapNotNull { itemEl ->
                            val mf = itemEl.asJsonObject.getAsJsonObject("mapValue")?.getAsJsonObject("fields")
                            if (mf != null) EntryLineItem(
                                id = readStr(mf, "id", ""),
                                note = readStr(mf, "note", ""),
                                amount = readDouble(mf, "amount", 0.0) ?: 0.0,
                                category = readStr(mf, "category", "Unsorted"),
                                subcategory = readStr(mf, "subcategory", "Unsorted"),
                                categoryId = readStr(mf, "categoryId", "").takeIf { it.isNotBlank() }
                            ) else null
                        }.takeIf { it.isNotEmpty() }

                        out.add(
                            Entry(
                                id = docId,
                                date = readStr(f, "date", todayIso()),
                                type = readStr(f, "type", "expense"),
                                amount = readDouble(f, "amount", 0.0) ?: 0.0,
                                totalAmount = readDouble(f, "totalAmount", null),
                                category = readStr(f, "category", "Miscellaneous"),
                                subcategory = readStr(f, "subcategory", "Uncategorized"),
                                account = readStr(f, "account", "Bank"),
                                person = readStr(f, "person", ""),
                                personShare = readDouble(f, "personShare", null),
                                splitGroupId = readStr(f, "splitGroupId", "").takeIf { it.isNotBlank() },
                                note = readStr(f, "note", ""),
                                rentAllocation = allocList,
                                syncStatus = "SYNCED",
                                categoryId = readStr(f, "categoryId", "").takeIf { it.isNotBlank() },
                                catSource = readStr(f, "catSource", "").takeIf { it.isNotBlank() },
                                catSure = readBool(f, "catSure", true),
                                tags = readArray(f, "tags").mapNotNull { t ->
                                    try { t.asJsonObject.get("stringValue")?.asString } catch (ignored: Exception) { null }
                                },
                                legacyCategory = readStr(f, "legacyCategory", "").takeIf { it.isNotBlank() },
                                taxonomyVer = readInt(f, "taxonomyVer", 1),
                                isMixed = readBool(f, "isMixed", false),
                                lineItems = lineItemsList,
                                aiState = AiState.normalize(readStr(f, "aiState", AiState.NONE)),
                                aiFingerprint = readStr(f, "aiFingerprint", "")
                            )
                        )
                    }
                }
                pageToken = root.get("nextPageToken")?.asString
            }
            if (pageToken.isNullOrBlank()) break
        }
        return out
    }

    fun upsertEntry(e: Entry) {
        val fields = JsonObject().apply {
            val idLong = e.id.toLongOrNull()
            if (idLong != null) add("id", JsonObject().apply { addProperty("integerValue", idLong.toString()) })
            else add("id", fsStr(e.id))
            add("date", fsStr(e.date))
            add("type", fsStr(e.type))
            add("amount", fsNum(e.amount))
            if (e.totalAmount != null) add("totalAmount", fsNum(e.totalAmount))
            add("category", fsStr(e.category))
            add("subcategory", fsStr(e.subcategory))
            add("account", fsStr(e.account))
            if (e.person.isNotBlank()) add("person", fsStr(e.person))
            if (e.personShare != null) add("personShare", fsNum(e.personShare))
            if (!e.splitGroupId.isNullOrBlank()) add("splitGroupId", fsStr(e.splitGroupId))
            add("note", fsStr(e.note))
            if (!e.categoryId.isNullOrBlank()) add("categoryId", fsStr(e.categoryId))
            if (!e.catSource.isNullOrBlank()) add("catSource", fsStr(e.catSource))
            add("catSure", fsBool(e.catSure))
            if (e.tags.isNotEmpty()) {
                val tVals = JsonArray()
                for (t in e.tags) tVals.add(fsStr(t))
                add("tags", JsonObject().apply {
                    add("arrayValue", JsonObject().apply { add("values", tVals) })
                })
            }
            if (!e.legacyCategory.isNullOrBlank()) add("legacyCategory", fsStr(e.legacyCategory))
            add("taxonomyVer", fsInt(e.taxonomyVer))
            add("isMixed", fsBool(e.isMixed))
            add("aiState", fsStr(AiState.normalize(e.aiState)))
            if (e.aiFingerprint.isNotBlank()) add("aiFingerprint", fsStr(e.aiFingerprint))
            add("createdAt", JsonObject().apply { addProperty("timestampValue", Instant.now().toString()) })
            if (!e.rentAllocation.isNullOrEmpty()) {
                val vals = JsonArray()
                for (item in e.rentAllocation) {
                    val m = JsonObject().apply {
                        add("a", fsInt(item.a))
                        add("put", fsNum(item.put))
                    }
                    vals.add(JsonObject().apply {
                        add("mapValue", JsonObject().apply { add("fields", m) })
                    })
                }
                add("rentAllocation", JsonObject().apply {
                    add("arrayValue", JsonObject().apply { add("values", vals) })
                })
            }
            if (!e.lineItems.isNullOrEmpty()) {
                val liVals = JsonArray()
                for (li in e.lineItems) {
                    val m = JsonObject().apply {
                        add("id", fsStr(li.id))
                        add("note", fsStr(li.note))
                        add("amount", fsNum(li.amount))
                        add("category", fsStr(li.category))
                        add("subcategory", fsStr(li.subcategory))
                        if (!li.categoryId.isNullOrBlank()) add("categoryId", fsStr(li.categoryId))
                    }
                    liVals.add(JsonObject().apply {
                        add("mapValue", JsonObject().apply { add("fields", m) })
                    })
                }
                add("lineItems", JsonObject().apply {
                    add("arrayValue", JsonObject().apply { add("values", liVals) })
                })
            }
        }
        val payload = JsonObject().apply { add("fields", fields) }
        val req = Request.Builder()
            .url("$BASE/entries/${e.id}")
            .patch(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw RuntimeException("Firestore upsertEntry HTTP ${res.code}")
        }
    }

    fun deleteEntry(id: String) {
        val req = Request.Builder().url("$BASE/entries/$id").delete().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful && res.code != 404) {
                throw RuntimeException("Firestore deleteEntry HTTP ${res.code}")
            }
        }
    }

    fun fetchRentLedger(): RentLedger? {
        val req = Request.Builder().url("$BASE/rentLedger/current").get().build()
        http.newCall(req).execute().use { res ->
            if (res.code == 404) return null
            if (!res.isSuccessful) throw RuntimeException("Firestore rentLedger HTTP ${res.code}")
            val body = res.body?.string().orEmpty()
            val f = JsonParser.parseString(body).asJsonObject.getAsJsonObject("fields") ?: return null
            val monthsMap = mutableMapOf<String, Double>()
            val mf = readMapFields(f, "months")
            if (mf != null) {
                for (k in mf.keySet()) {
                    monthsMap[k] = readDouble(mf, k, 0.0) ?: 0.0
                }
            }
            val hist = readArray(f, "rentHistory").mapNotNull { el ->
                val hf = el.asJsonObject.getAsJsonObject("mapValue")?.getAsJsonObject("fields")
                if (hf != null) RentHistoryPoint(
                    fromKey = readInt(hf, "fromKey"),
                    amount = readDouble(hf, "amount", 0.0) ?: 0.0
                ) else null
            }.sortedBy { it.fromKey }

            return RentLedger(
                monthlyRent = readDouble(f, "monthlyRent", 0.0) ?: 0.0,
                startKey = readInt(f, "startKey", NepaliCalendar.billableAbs()),
                months = monthsMap,
                rentHistory = hist,
                updatedAt = readStr(f, "updatedAt", "")
            )
        }
    }

    fun saveRentLedger(ledger: RentLedger) {
        val monthsFields = JsonObject()
        for ((k, v) in ledger.months) {
            monthsFields.add(k, fsNum(v))
        }
        val histArr = JsonArray()
        for (h in ledger.rentHistory) {
            val hf = JsonObject().apply {
                add("fromKey", fsInt(h.fromKey))
                add("amount", fsNum(h.amount))
            }
            histArr.add(JsonObject().apply {
                add("mapValue", JsonObject().apply { add("fields", hf) })
            })
        }
        val fields = JsonObject().apply {
            add("monthlyRent", fsNum(ledger.monthlyRent))
            add("startKey", fsInt(ledger.startKey))
            add("updatedAt", fsStr(ledger.updatedAt.ifBlank { Instant.now().toString() }))
            add("months", JsonObject().apply { add("mapValue", JsonObject().apply { add("fields", monthsFields) }) })
            add("rentHistory", JsonObject().apply { add("arrayValue", JsonObject().apply { add("values", histArr) }) })
        }
        val payload = JsonObject().apply { add("fields", fields) }
        val req = Request.Builder()
            .url("$BASE/rentLedger/current")
            .patch(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw RuntimeException("Firestore saveRentLedger HTTP ${res.code}")
        }
    }

    fun fetchLatestInsight(periodType: String): AiInsightDoc? {
        val col = when (periodType) {
            "weekly" -> "insights_weekly"
            "monthly" -> "insights_monthly"
            else -> "insights_daily"
        }
        val req = Request.Builder().url("$BASE/$col?pageSize=25").get().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            val body = res.body?.string().orEmpty()
            val root = JsonParser.parseString(body).asJsonObject
            val docs = root.getAsJsonArray("documents") ?: return null
            val parsed = docs.mapNotNull { el ->
                val f = el.asJsonObject.getAsJsonObject("fields") ?: return@mapNotNull null
                parseInsightDoc(f, periodType)
            }
            return parsed.maxByOrNull { it.generatedAt }
        }
    }

    fun saveInsightDoc(periodType: String, docId: String, doc: AiInsightDoc) {
        val col = when (periodType) {
            "weekly" -> "insights_weekly"
            "monthly" -> "insights_monthly"
            else -> "insights_daily"
        }
        val insArr = JsonArray()
        for (ins in doc.insights) {
            val mf = JsonObject().apply {
                add("type", fsStr(ins.type))
                add("title", fsStr(ins.title))
                add("desc", fsStr(ins.desc))
                add("suggestion", fsStr(ins.suggestion))
            }
            insArr.add(JsonObject().apply { add("mapValue", JsonObject().apply { add("fields", mf) }) })
        }
        val patArr = JsonArray()
        for (p in doc.patterns) {
            val mf = JsonObject().apply {
                add("title", fsStr(p.title))
                add("desc", fsStr(p.desc))
            }
            patArr.add(JsonObject().apply { add("mapValue", JsonObject().apply { add("fields", mf) }) })
        }
        val fields = JsonObject().apply {
            add("periodType", fsStr(doc.periodType))
            add("periodLabel", fsStr(doc.periodLabel))
            add("day", fsStr(doc.day))
            add("generatedAt", fsStr(doc.generatedAt))
            add("model", fsStr(doc.model))
            add("healthScore", fsInt(doc.healthScore))
            add("healthSummary", fsStr(doc.healthSummary))
            add("periodSpend", fsNum(doc.periodSpend))
            add("periodIncome", fsNum(doc.periodIncome))
            add("tip", fsStr(doc.tip))
            if (doc.widgetBrief.isNotBlank()) add("widgetBrief", fsStr(doc.widgetBrief))
            if (doc.followUpCheck.isNotBlank()) add("followUpCheck", fsStr(doc.followUpCheck))
            add("insights", JsonObject().apply { add("arrayValue", JsonObject().apply { add("values", insArr) }) })
            add("patterns", JsonObject().apply { add("arrayValue", JsonObject().apply { add("values", patArr) }) })

            doc.lifestyleCoach?.let { lc ->
                val swapsArr = JsonArray()
                for (s in lc.smartSwaps) {
                    val sf = JsonObject().apply {
                        add("insteadOf", fsStr(s.insteadOf))
                        add("tryThis", fsStr(s.tryThis))
                        add("monthlySavingRs", fsNum(s.monthlySavingRs))
                        add("lifeBenefit", fsStr(s.lifeBenefit))
                    }
                    swapsArr.add(JsonObject().apply { add("mapValue", JsonObject().apply { add("fields", sf) }) })
                }
                val lcf = JsonObject().apply {
                    add("foodAudit", fsStr(lc.foodAudit))
                    add("healthAndFitness", fsStr(lc.healthAndFitness))
                    add("spendingHabits", fsStr(lc.spendingHabits))
                    add("smartSwaps", JsonObject().apply { add("arrayValue", JsonObject().apply { add("values", swapsArr) }) })
                }
                add("lifestyleCoach", JsonObject().apply { add("mapValue", JsonObject().apply { add("fields", lcf) }) })
            }

            doc.forecast?.let { fc ->
                val fcf = JsonObject().apply {
                    add("expectedTotal", fsNum(fc.expectedTotal))
                    add("rationale", fsStr(fc.rationale))
                    add("upcomingFixed", fsStr(fc.upcomingFixed))
                    add("riskDays", fsStr(fc.riskDays))
                }
                add("forecast", JsonObject().apply { add("mapValue", JsonObject().apply { add("fields", fcf) }) })
            }

            doc.trajectory?.let { tr ->
                val trf = JsonObject().apply {
                    add("direction", fsStr(tr.direction))
                    add("evidence", fsStr(tr.evidence))
                }
                add("trajectory", JsonObject().apply { add("mapValue", JsonObject().apply { add("fields", trf) }) })
            }

            if (doc.watchlist.isNotEmpty()) {
                val wlArr = JsonArray()
                for (w in doc.watchlist) {
                    val wf = JsonObject().apply {
                        add("what", fsStr(w.what))
                        add("threshold", fsStr(w.threshold))
                    }
                    wlArr.add(JsonObject().apply { add("mapValue", JsonObject().apply { add("fields", wf) }) })
                }
                add("watchlist", JsonObject().apply { add("arrayValue", JsonObject().apply { add("values", wlArr) }) })
            }
        }
        val payload = JsonObject().apply { add("fields", fields) }
        val req = Request.Builder()
            .url("$BASE/$col/$docId")
            .patch(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val errBody = try { res.body?.string()?.take(180).orEmpty() } catch (ignored: Exception) { "" }
                throw RuntimeException("Firestore saveInsightDoc HTTP ${res.code}${if (errBody.isNotBlank()) ": $errBody" else ""}")
            }
        }
    }

    private fun parseInsightDoc(f: JsonObject, fallbackType: String): AiInsightDoc {
        val insightsList = readArray(f, "insights").mapNotNull { el ->
            val mf = el.asJsonObject.getAsJsonObject("mapValue")?.getAsJsonObject("fields") ?: return@mapNotNull null
            InsightItem(
                type = readStr(mf, "type", "info"),
                title = readStr(mf, "title"),
                desc = readStr(mf, "desc"),
                suggestion = readStr(mf, "suggestion")
            )
        }
        val patternsList = readArray(f, "patterns").mapNotNull { el ->
            val mf = el.asJsonObject.getAsJsonObject("mapValue")?.getAsJsonObject("fields") ?: return@mapNotNull null
            PatternItem(title = readStr(mf, "title"), desc = readStr(mf, "desc"))
        }
        val lcFields = readMapFields(f, "lifestyleCoach")
        val lc = if (lcFields != null) {
            val swaps = readArray(lcFields, "smartSwaps").mapNotNull { el ->
                val sf = el.asJsonObject.getAsJsonObject("mapValue")?.getAsJsonObject("fields") ?: return@mapNotNull null
                SmartSwapItem(
                    insteadOf = readStr(sf, "insteadOf"),
                    tryThis = readStr(sf, "tryThis"),
                    monthlySavingRs = readDouble(sf, "monthlySavingRs", 0.0) ?: 0.0,
                    lifeBenefit = readStr(sf, "lifeBenefit")
                )
            }
            LifestyleCoach(
                foodAudit = readStr(lcFields, "foodAudit"),
                healthAndFitness = readStr(lcFields, "healthAndFitness"),
                spendingHabits = readStr(lcFields, "spendingHabits"),
                smartSwaps = swaps
            )
        } else null

        val fcFields = readMapFields(f, "forecast")
        val fc = if (fcFields != null) ForecastInfo(
            expectedTotal = readDouble(fcFields, "expectedTotal", 0.0) ?: 0.0,
            rationale = readStr(fcFields, "rationale"),
            upcomingFixed = readStr(fcFields, "upcomingFixed"),
            riskDays = readStr(fcFields, "riskDays")
        ) else null

        val trFields = readMapFields(f, "trajectory")
        val tr = if (trFields != null) TrajectoryInfo(
            direction = readStr(trFields, "direction", "stable"),
            evidence = readStr(trFields, "evidence")
        ) else null

        val wl = readArray(f, "watchlist").mapNotNull { el ->
            val wf = el.asJsonObject.getAsJsonObject("mapValue")?.getAsJsonObject("fields") ?: return@mapNotNull null
            WatchlistItem(what = readStr(wf, "what"), threshold = readStr(wf, "threshold"))
        }

        return AiInsightDoc(
            periodType = readStr(f, "periodType", fallbackType),
            periodLabel = readStr(f, "periodLabel", readStr(f, "day")),
            day = readStr(f, "day"),
            generatedAt = readStr(f, "generatedAt"),
            model = readStr(f, "model", "ai"),
            healthScore = readInt(f, "healthScore", 50),
            healthSummary = readStr(f, "healthSummary"),
            periodSpend = readDouble(f, "periodSpend", 0.0) ?: 0.0,
            periodIncome = readDouble(f, "periodIncome", 0.0) ?: 0.0,
            tip = readStr(f, "tip", readStr(f, "tomorrowTip")),
            widgetBrief = readStr(f, "widgetBrief", ""),
            followUpCheck = readStr(f, "followUpCheck", ""),
            insights = insightsList,
            patterns = patternsList,
            lifestyleCoach = lc,
            forecast = fc,
            trajectory = tr,
            watchlist = wl
        )
    }

    internal fun ensureWriteSuccess(opName: String, code: Int, errorBody: String = "", allow404: Boolean = false) {
        if (code in 200..299 || (allow404 && code == 404)) return
        val detail = errorBody.take(180).trim()
        throw RuntimeException("Firestore $opName HTTP $code${if (detail.isNotBlank()) ": $detail" else ""}")
    }

    private fun executeWrite(opName: String, req: Request, allow404: Boolean = false) {
        http.newCall(req).execute().use { res ->
            val err = if (res.isSuccessful || (allow404 && res.code == 404)) "" else {
                try { res.body?.string().orEmpty() } catch (ignored: Exception) { "" }
            }
            ensureWriteSuccess(opName, res.code, err, allow404)
        }
    }

    fun updateWidgetSummary(summary: BalancesSummary) {
        try {
            val fields = JsonObject().apply {
                add("bank", fsNum(summary.bank))
                add("cc", fsNum(-summary.ccDue))
                add("net", fsNum(summary.trueLiquid))
                add("updatedAt", JsonObject().apply { addProperty("timestampValue", Instant.now().toString()) })
            }
            val payload = JsonObject().apply { add("fields", fields) }
            val req = Request.Builder()
                .url("$BASE/widget/summary")
                .patch(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            executeWrite("updateWidgetSummary", req)
        } catch (ignored: Exception) {}
    }

    private fun phraseDocId(phraseKey: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(phraseKey.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun upsertPhraseRule(rule: PhraseRule) {
        val docId = phraseDocId(rule.phraseKey)
        val tArr = JsonArray()
        for (t in rule.tags) tArr.add(fsStr(t))
        val fields = JsonObject().apply {
            add("phraseKey", fsStr(rule.phraseKey))
            add("categoryId", fsStr(rule.categoryId))
            add("tags", JsonObject().apply { add("arrayValue", JsonObject().apply { add("values", tArr) }) })
            add("source", fsStr(rule.source))
            add("hits", fsInt(rule.hits))
            add("updatedAt", JsonObject().apply { addProperty("integerValue", rule.updatedAt.toString()) })
        }
        val payload = JsonObject().apply { add("fields", fields) }
        val req = Request.Builder()
            .url("$BASE/phrase_rules/$docId")
            .patch(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        executeWrite("upsertPhraseRule", req)
    }

    fun fetchPhraseRules(): List<PhraseRule> {
        val out = mutableListOf<PhraseRule>()
        val req = Request.Builder().url("$BASE/phrase_rules?pageSize=1000").get().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return out
            val body = res.body?.string().orEmpty()
            if (body.isBlank()) return out
            val root = JsonParser.parseString(body).asJsonObject
            val docs = root.getAsJsonArray("documents") ?: return out
            for (el in docs) {
                val f = el.asJsonObject.getAsJsonObject("fields") ?: continue
                val key = readStr(f, "phraseKey", "")
                val cid = readStr(f, "categoryId", "")
                if (key.isBlank() || cid.isBlank()) continue
                val tags = readArray(f, "tags").mapNotNull { t ->
                    try { t.asJsonObject.get("stringValue")?.asString } catch (ignored: Exception) { null }
                }
                val src = readStr(f, "source", "USER_RULE")
                val hits = readInt(f, "hits", 0)
                val upd = readDouble(f, "updatedAt", 0.0)?.toLong() ?: 0L
                out.add(PhraseRule(key, cid, tags, src, hits, upd))
            }
        }
        return out
    }


    data class RemoteAiKeyVault(
        val apiKeys: List<ApiKeyEntry> = emptyList(),
        val googleKeys: List<String> = emptyList(),
        val openRouterKey: String = "",
        val kitchenGeminiKeys: List<String> = emptyList(),
        val kitchenOpenRouterKey: String = "",
        val updatedAt: String = ""
    )

    fun saveAiKeyVault(vault: RemoteAiKeyVault) {
        val entriesArr = JsonArray().apply {
            vault.apiKeys.forEach { entry ->
                add(JsonObject().apply {
                    add("mapValue", JsonObject().apply {
                        add("fields", JsonObject().apply {
                            add("id", fsStr(entry.id))
                            add("label", fsStr(entry.label))
                            add("provider", fsStr(entry.provider.name))
                            add("apiKey", fsStr(entry.apiKey))
                            add("enabled", fsBool(entry.enabled))
                        })
                    })
                })
            }
        }
        val gArr = JsonArray().apply { vault.googleKeys.forEach { add(fsStr(it)) } }
        val fields = JsonObject().apply {
            add("apiKeys", JsonObject().apply { add("arrayValue", JsonObject().apply { add("values", entriesArr) }) })
            add("googleKeys", JsonObject().apply { add("arrayValue", JsonObject().apply { add("values", gArr) }) })
            add("openRouterKey", fsStr(vault.openRouterKey))
            add("updatedAt", fsStr(vault.updatedAt.ifBlank { java.time.Instant.now().toString() }))
        }
        val payload = JsonObject().apply { add("fields", fields) }
        val req = Request.Builder()
            .url("$BASE/config/ai_keys")
            .patch(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        executeWrite("saveAiKeyVault", req)
    }

    fun fetchAiKeyVault(): RemoteAiKeyVault? {
        val req = Request.Builder().url("$BASE/config/ai_keys").get().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            val body = res.body?.string().orEmpty()
            if (body.isBlank()) return null
            val obj = JsonParser.parseString(body).asJsonObject
            val f = obj.getAsJsonObject("fields") ?: return null
            val gKeys = readArray(f, "googleKeys").mapNotNull { el ->
                try { el.asJsonObject.get("stringValue")?.asString?.trim()?.takeIf { it.isNotBlank() } } catch (ignored: Exception) { null }
            }
            val kKeys = readArray(f, "kitchenGeminiKeys").mapNotNull { el ->
                try { el.asJsonObject.get("stringValue")?.asString?.trim()?.takeIf { it.isNotBlank() } } catch (ignored: Exception) { null }
            }
            val orKey = readStr(f, "openRouterKey", "")
            val kOrKey = readStr(f, "kitchenOpenRouterKey", "")
            val parsedEntries = readArray(f, "apiKeys").mapNotNull { el ->
                val mf = el.asJsonObject.getAsJsonObject("mapValue")?.getAsJsonObject("fields") ?: return@mapNotNull null
                val rawKey = readStr(mf, "apiKey", "").trim()
                if (rawKey.isBlank()) return@mapNotNull null
                ApiKeyEntry(
                    id = readStr(mf, "id", "").ifBlank { "key_${rawKey.hashCode()}" },
                    label = readStr(mf, "label", "").ifBlank { "API Key" },
                    provider = ApiProvider.fromRaw(readStr(mf, "provider", "GEMINI")),
                    apiKey = rawKey,
                    enabled = readBool(mf, "enabled", true)
                )
            }
            val finalEntries = parsedEntries.ifEmpty {
                AiModelRouter.migrateLegacyKeysToEntries(gKeys, orKey, kKeys, kOrKey)
            }
            return RemoteAiKeyVault(
                apiKeys = finalEntries,
                googleKeys = gKeys,
                openRouterKey = orKey,
                kitchenGeminiKeys = kKeys,
                kitchenOpenRouterKey = kOrKey,
                updatedAt = readStr(f, "updatedAt", "")
            )
        }
    }


    fun saveCaReportArchive(periodKey: String, jsonBlob: String) {
        val safeKey = periodKey.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val fields = JsonObject().apply {
            add("periodKey", fsStr(safeKey))
            add("blob", fsStr(jsonBlob))
            add("updatedAt", fsStr(java.time.Instant.now().toString()))
        }
        val payload = JsonObject().apply { add("fields", fields) }
        val req = Request.Builder()
            .url("$BASE/ca_reports/$safeKey")
            .patch(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        executeWrite("saveCaReportArchive", req)
    }

    fun fetchCaReportArchive(): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val req = Request.Builder().url("$BASE/ca_reports?pageSize=60").get().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return out
            val body = res.body?.string().orEmpty()
            if (body.isBlank()) return out
            val root = JsonParser.parseString(body).asJsonObject
            val docs = root.getAsJsonArray("documents") ?: return out
            for (el in docs) {
                val f = el.asJsonObject.getAsJsonObject("fields") ?: continue
                val key = readStr(f, "periodKey", "")
                val blob = readStr(f, "blob", "")
                if (key.isNotBlank() && blob.isNotBlank()) out.add(key to blob)
            }
        }
        return out
    }

    fun saveConfigBlob(docName: String, jsonBlob: String) {
        val fields = JsonObject().apply {
            add("blob", fsStr(jsonBlob))
            add("updatedAt", fsStr(java.time.Instant.now().toString()))
        }
        val payload = JsonObject().apply { add("fields", fields) }
        val req = Request.Builder()
            .url("$BASE/config/$docName")
            .patch(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        executeWrite("saveConfigBlob($docName)", req)
    }

    fun fetchConfigBlob(docName: String): Pair<String, String>? {
        val req = Request.Builder().url("$BASE/config/$docName").get().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            val body = res.body?.string().orEmpty()
            if (body.isBlank()) return null
            val f = JsonParser.parseString(body).asJsonObject.getAsJsonObject("fields") ?: return null
            val blob = readStr(f, "blob", "")
            val upd = readStr(f, "updatedAt", "")
            return if (blob.isNotBlank()) (blob to upd) else null
        }
    }

}
