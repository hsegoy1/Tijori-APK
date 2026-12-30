package com.tijori.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

data class ParsedPaymentScreenshot(
    val vendor: String,
    val amount: Double,
    val account: String, // "Bank" | "Credit Card"
    val date: String,
    val categoryId: String,
    val category: String,
    val subcategory: String,
    val lineItems: List<EntryLineItem> = emptyList(),
    val isStatementHint: Boolean = false
)

data class DecodedMerchantResult(
    val displayName: String,
    val categoryId: String
)

data class SingleClassifyResult(
    val categoryId: String,
    val tags: List<String>,
    val sure: Boolean
)

/**
 * Pure-JVM AI Takeover helpers (zero android.* imports):
 *  - Multi-expense Nepanglish detection & strict JSON parsing
 *  - Gemini responseSchema builders
 *  - Deterministic Ask My Money plain-English snapshot (respects Privacy Mode)
 *  - Silent SMS auto-deduplicator (±1d, ±Rs. 15 fee) & self-transfer filter
 *  - Shared payment screenshot parser & file-kind router
 */
object AiTakeoverEngine {
    private val NUM_TOKEN = Regex("""\b\d+(?:,\d{3})*(?:\.\d{1,2})?\b""")
    private val MULTI_CONNECTOR_WORDS = Regex(
        """\b(ani|sanga|maile|tireko|tyo|bhatbhateni|yesterday|hijo|aaja|split|gave|lent|collected|paid)\b""",
        RegexOption.IGNORE_CASE
    )
    private val FEE_BEARING_SMS = Regex(
        """\b(cips|connect\s*ips|ibft|fonepay|fpqr|ips|transfer|ft|charge|fee|interbank|nchl)\b""",
        RegexOption.IGNORE_CASE
    )
    private val OWN_BANK_KEYWORDS = listOf(
        "sanima", "laxmi", "sunrise", "nmb", "nabil", "esewa", "khalti", "ime pay", "imepay", "connectips", "cips"
    )
    private val SELF_MOVE_KEYWORDS = listOf(
        "self transfer", "own account", "wallet load", "esewa load", "khalti load", "load fund", "wallet topup", "top-up"
    )

    fun stripCodeFencesAndThink(raw: String): String {
        return raw
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
            .trim()
    }

    fun parseJsonObjSafe(raw: String): JsonObject? {
        val cleaned = stripCodeFencesAndThink(raw)
        try {
            val el = JsonParser.parseString(cleaned)
            if (el.isJsonObject) return el.asJsonObject
        } catch (ignored: Exception) {}
        val s = cleaned.indexOf('{')
        val e = cleaned.lastIndexOf('}')
        if (s >= 0 && e > s) {
            try {
                val el = JsonParser.parseString(cleaned.substring(s, e + 1))
                if (el.isJsonObject) return el.asJsonObject
            } catch (ignored: Exception) {}
        }
        return null
    }

    /**
     * Keeps simple 1-item logs like "chiya 80" or "250 momo cash" on the instant offline fast-path,
     * while routing multi-item / sentence-like Nepanglish dumps to gemini-3.5-flash-lite.
     */
    fun shouldUseMultiExpenseAi(raw: String): Boolean {
        val text = raw.trim()
        if (text.length < 8) return false
        val nums = NUM_TOKEN.findAll(text).toList()
        if (nums.size >= 2) return true
        if (text.contains(",") || text.contains(";") || text.contains("\n")) return nums.isNotEmpty()
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size >= 5 && nums.isNotEmpty() && MULTI_CONNECTOR_WORDS.containsMatchIn(text)) return true
        return false
    }

    fun parseAccountName(raw: String?): String {
        val a = raw?.trim()?.lowercase(Locale.US).orEmpty()
        return when {
            a.contains("atm") || a == "cash" || a.contains("pocket cash") -> AtmCashEngine.ACCOUNT_ATM_CASH
            a.contains("credit") || a == "cc" || a.contains("card") -> "Credit Card"
            else -> "Bank"
        }
    }

    private fun parseEntryType(raw: String?): String {
        val t = raw?.trim()?.lowercase(Locale.US).orEmpty()
        return when (t) {
            "expense", "split", "income", "lending", "collect", "cc_payment" -> t
            "lent" -> "lending"
            "collected", "repayment" -> "collect"
            "card_payment", "bill_payment" -> "cc_payment"
            else -> "expense"
        }
    }

    private fun parseDateIso(raw: String?, todayIso: String): String {
        val today = runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now() }
        val clean = raw?.trim()?.lowercase(Locale.US).orEmpty()
        return when {
            clean.length == 10 && runCatching { LocalDate.parse(clean) }.isSuccess -> clean
            clean == "yesterday" || clean == "hijo" -> today.minusDays(1).toString()
            clean == "today" || clean == "aaja" -> today.toString()
            else -> today.toString()
        }
    }

    private fun readDoubleSafe(obj: JsonObject, key: String): Double? {
        val el = obj.get(key) ?: return null
        if (el.isJsonNull) return null
        return try {
            el.asDouble
        } catch (ignored: Exception) {
            try {
                el.asString.replace(",", "").replace("Rs.", "", true).replace("NPR", "", true).trim().toDoubleOrNull()
            } catch (ignored2: Exception) {
                null
            }
        }
    }

    fun parseMultiExpenseJson(rawJson: String, todayIso: String = todayIso()): List<AiParsedEntry> {
        val root = parseJsonObjSafe(rawJson) ?: return emptyList()
        val arr = root.getAsJsonArray("entries")
            ?: root.getAsJsonObject("data")?.let { single -> JsonArray().apply { add(single) } }
            ?: return emptyList()
        val validCatIds = CategoryEngine.TAXONOMY.map { it.id }.toSet()
        val out = mutableListOf<AiParsedEntry>()
        for (el in arr) {
            if (!el.isJsonObject) continue
            val o = el.asJsonObject
            val rawAmt = readDoubleSafe(o, "amount") ?: 0.0
            if (rawAmt <= 0.0) continue
            val type = parseEntryType(o.get("type")?.asString)
            val note = o.get("note")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            var account = parseAccountName(o.get("account")?.takeIf { !it.isJsonNull }?.asString)
            if (type == "expense" && account == "Bank" && AtmCashEngine.isStandaloneCashDescription(note)) {
                account = AtmCashEngine.ACCOUNT_ATM_CASH
            }
            val person = o.get("person")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val rawShare = readDoubleSafe(o, "personShare")
            val safeShare = if (type == "split" && rawShare != null && rawShare > 0.0) {
                rawShare.coerceAtMost(rawAmt)
            } else if (type == "split" && person.isNotBlank()) {
                round((rawAmt / 2.0) * 100.0) / 100.0
            } else null

            val rawCid = o.get("categoryId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val rawCat = o.get("category")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val rawSub = o.get("subcategory")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val resolvedCid = when {
                type == "income" -> ""
                rawCid in validCatIds -> rawCid
                rawCat.isNotBlank() -> CategoryEngine.findIdByDisplay(rawCat, rawSub)
                else -> "unsorted"
            }
            val (catGroup, catSub) = if (type == "income") {
                val incCat = if (TijoriCategories.INCOME.containsKey(rawCat)) rawCat else "Other Income"
                val incSub = if (TijoriCategories.INCOME[incCat]?.contains(rawSub) == true) rawSub else incCat
                incCat to incSub
            } else {
                val def = CategoryEngine.defById(resolvedCid)
                def.group to def.sub
            }
            val tags = o.getAsJsonArray("tags")?.mapNotNull { t ->
                try { t.asString.trim().lowercase(Locale.US).takeIf { it in CategoryEngine.ALLOWED_CLASSIFIER_TAGS } }
                catch (ignored: Exception) { null }
            }?.distinct().orEmpty()

            out.add(
                AiParsedEntry(
                    type = type,
                    amount = round(rawAmt * 100.0) / 100.0,
                    account = account,
                    category = catGroup,
                    subcategory = catSub,
                    date = parseDateIso(o.get("date")?.takeIf { !it.isJsonNull }?.asString, todayIso),
                    note = note.ifBlank { catSub },
                    person = person,
                    personShare = safeShare,
                    categoryId = resolvedCid.takeIf { it.isNotBlank() },
                    tags = tags
                )
            )
        }
        return out
    }

    /**
     * Converts a reviewed AiParsedEntry into a persisted Entry stamped AI_FINAL + fingerprint.
     */
    fun toAiFinalEntry(parsed: AiParsedEntry, id: String, splitGroupId: String? = null): Entry {
        val isSplit = parsed.type == "split" && parsed.person.isNotBlank()
        val pShare = if (isSplit) (parsed.personShare ?: round((parsed.amount / 2.0) * 100.0) / 100.0).coerceIn(0.0, parsed.amount) else null
        val myAmt = if (isSplit && pShare != null) (parsed.amount - pShare).coerceAtLeast(0.0) else parsed.amount
        val isExpLike = parsed.type == "expense" || parsed.type == "split"
        val cid = if (isExpLike) (parsed.categoryId?.takeIf { it.isNotBlank() } ?: CategoryEngine.findIdByDisplay(parsed.category, parsed.subcategory)) else null
        val base = Entry(
            id = id,
            date = parsed.date.takeIf { it.length == 10 } ?: todayIso(),
            type = if (isSplit) "split" else parsed.type,
            amount = myAmt,
            totalAmount = if (isSplit) parsed.amount else null,
            category = parsed.category,
            subcategory = parsed.subcategory,
            account = if (parsed.type == "income") "Bank" else parsed.account,
            person = parsed.person,
            personShare = pShare,
            splitGroupId = if (isSplit) (splitGroupId ?: "sg$id") else null,
            note = parsed.note.ifBlank { parsed.subcategory },
            syncStatus = "PENDING",
            categoryId = cid,
            catSource = if (isExpLike) CatSource.LLM.name else null,
            catSure = if (isExpLike) (cid != null && cid != "unsorted") else true,
            tags = if (isExpLike) parsed.tags else emptyList(),
            taxonomyVer = CategoryEngine.TAXONOMY_VERSION
        )
        return if (isExpLike && cid != null && cid != "unsorted") {
            base.copy(aiState = AiState.AI_FINAL, aiFingerprint = base.currentAiFingerprint())
        } else {
            base.copy(aiState = AiState.PENDING, aiFingerprint = "")
        }
    }

    fun isFeeBearingSms(alert: ParsedSmsAlert): Boolean {
        return FEE_BEARING_SMS.containsMatchIn(alert.merchant) || FEE_BEARING_SMS.containsMatchIn(alert.rawSnippet)
    }

    /**
     * Checks existing ledger entries within ±1 day for exact match, OR ±Rs. 15 on fee-bearing
     * CIPS / IBFT / Fonepay / transfer SMS alerts.
     */
    fun matchIncomingSmsToExisting(alert: ParsedSmsAlert, entries: List<Entry>): Entry? {
        val alertDate = runCatching { LocalDate.parse(alert.date) }.getOrNull() ?: return null
        val feeBearing = isFeeBearingSms(alert)
        val deduped = FinanceEngine.dedupeSplitGroups(entries)
        val exact = deduped.firstOrNull { e ->
            smsMatchesCandidate(alert, alertDate, e, maxTolerance = 0.01)
        }
        if (exact != null) return exact
        if (feeBearing) {
            return deduped.firstOrNull { e ->
                smsMatchesCandidate(alert, alertDate, e, maxTolerance = 15.0)
            }
        }
        return null
    }

    private fun smsMatchesCandidate(
        alert: ParsedSmsAlert,
        alertDate: LocalDate,
        e: Entry,
        maxTolerance: Double
    ): Boolean {
        if (e.account == AtmCashEngine.ACCOUNT_ATM_CASH && e.type != AtmCashEngine.TYPE_ATM_WITHDRAWAL) return false
        if (e.account != alert.account) return false
        val eDate = runCatching { LocalDate.parse(e.date) }.getOrNull() ?: return false
        if (abs(ChronoUnit.DAYS.between(eDate, alertDate)) > 1L) return false
        val eDir = if (e.type == "income" || e.type == "collect") "CREDIT" else "DEBIT"
        if (eDir != alert.direction) return false
        val eAmt = if (e.type == "split") (e.totalAmount ?: e.amount) else e.amount
        return abs(eAmt - alert.amount) <= maxTolerance
    }

    /**
     * Suppresses own-account transfers, wallet loads (eSewa/Khalti), connectIPS own moves,
     * and Nabil CC settlement debit/credit pairs across recent alerts.
     */
    fun isSelfTransferAlert(
        alert: ParsedSmsAlert,
        ownPhones: Set<String> = emptySet(),
        recentAlerts: List<ParsedSmsAlert> = emptyList()
    ): Boolean {
        if (alert.isSelfWalletLoad) return true
        val hay = "${alert.merchant} ${alert.rawSnippet}".lowercase(Locale.US)
        if (SELF_MOVE_KEYWORDS.any { hay.contains(it) }) return true

        val cleanOwn = ownPhones.map { it.filter { c -> c.isDigit() }.takeLast(10) }.filter { it.length == 10 }.toSet()
        val hasOwnPhone = cleanOwn.any { p -> alert.recipientPhone.endsWith(p) || hay.contains(p) }
        if (hasOwnPhone && (hay.contains("esewa") || hay.contains("khalti") || hay.contains("load") || hay.contains("transfer") || hay.contains("cips"))) {
            return true
        }
        if ((hay.contains("connectips") || hay.contains("cips")) && (hay.contains("own") || hay.contains("self"))) {
            return true
        }
        // Check opposite-direction pair across two own banks/wallets or Bank <-> Credit Card within ±1 day
        val aDate = runCatching { LocalDate.parse(alert.date) }.getOrNull() ?: return false
        val aSrc = alert.sender.uppercase(Locale.US)
        val isOwnSender = OWN_BANK_KEYWORDS.any { aSrc.contains(it.uppercase(Locale.US)) || hay.contains(it) }
        if (!isOwnSender) return false

        return recentAlerts.any { other ->
            if (other.id == alert.id) return@any false
            if (other.direction == alert.direction) return@any false
            val oDate = runCatching { LocalDate.parse(other.date) }.getOrNull() ?: return@any false
            if (abs(ChronoUnit.DAYS.between(aDate, oDate)) > 1L) return@any false
            val diff = abs(other.amount - alert.amount)
            val isCcSettlement = alert.account != other.account &&
                (alert.account == "Credit Card" || other.account == "Credit Card")
            val isBankSwap = !other.sender.equals(alert.sender, ignoreCase = true)
            (isCcSettlement && diff <= 1.0) || (isBankSwap && diff <= 15.0 && (isFeeBearingSms(alert) || isFeeBearingSms(other) || diff < 0.01))
        }
    }

    fun isLikelyStatementFile(fileName: String, mimeType: String = ""): Boolean {
        val lower = fileName.lowercase(Locale.US)
        val mime = mimeType.lowercase(Locale.US)
        if (lower.endsWith(".pdf") || lower.endsWith(".xlsx") || lower.endsWith(".xls") || lower.endsWith(".csv")) return true
        if (mime.contains("pdf") || mime.contains("spreadsheet") || mime.contains("excel") || mime.contains("csv")) return true
        return listOf("statement", "passbook", "e-statement", "estatement", "account_hist", "acct_stmt").any { lower.contains(it) }
    }

    fun parseScreenshotOutcome(rawJson: String, todayIso: String = todayIso()): ParsedPaymentScreenshot? {
        val o = parseJsonObjSafe(rawJson) ?: return null
        val vendor = o.get("vendor")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty().ifBlank { "Payment" }
        val amount = readDoubleSafe(o, "amount") ?: 0.0
        val account = if (parseAccountName(o.get("account")?.takeIf { !it.isJsonNull }?.asString) == "Credit Card") "Credit Card" else "Bank"
        val date = parseDateIso(o.get("date")?.takeIf { !it.isJsonNull }?.asString, todayIso)
        val validCatIds = CategoryEngine.TAXONOMY.map { it.id }.toSet()
        val rawCid = o.get("categoryId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val cid = if (rawCid in validCatIds) rawCid else "unsorted"
        val def = CategoryEngine.defById(cid)
        val isStmt = try { o.get("isStatement")?.asBoolean == true } catch (ignored: Exception) { false }
        val lineItems = o.getAsJsonArray("lineItems")?.mapIndexedNotNull { idx, el ->
            if (!el.isJsonObject) return@mapIndexedNotNull null
            val io = el.asJsonObject
            val iAmt = readDoubleSafe(io, "amount") ?: 0.0
            val iNote = io.get("note")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (iAmt <= 0.0 || iNote.isBlank()) return@mapIndexedNotNull null
            val iCidRaw = io.get("categoryId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val iCid = if (iCidRaw in validCatIds) iCidRaw else cid
            val iDef = CategoryEngine.defById(iCid)
            EntryLineItem(
                id = "ss_${idx}_${iAmt.toInt()}",
                note = iNote,
                amount = round(iAmt * 100.0) / 100.0,
                category = iDef.group,
                subcategory = iDef.sub,
                categoryId = iDef.id
            )
        }.orEmpty()
        val finalAmt = if (amount > 0.0) amount else lineItems.sumOf { it.amount }
        if (finalAmt <= 0.0 && !isStmt) return null
        return ParsedPaymentScreenshot(
            vendor = vendor,
            amount = round(finalAmt * 100.0) / 100.0,
            account = account,
            date = date,
            categoryId = def.id,
            category = def.group,
            subcategory = def.sub,
            lineItems = lineItems,
            isStatementHint = isStmt
        )
    }

    /**
     * Pre-computes verified numbers for "Ask My Money" so the model answers in 2–4 plain-English
     * sentences with zero CA jargon and never invents totals. Respects Privacy Mode when hidden.
     */
    fun buildAskMyMoneyContext(
        question: String,
        entries: List<Entry>,
        rentLedger: RentLedger?,
        recurringBills: List<RecurringBill>,
        monthlySavingsGoal: Double = 0.0,
        hidden: Boolean = false,
        today: LocalDate = LocalDate.now()
    ): String {
        val summary = FinanceEngine.computeSummary(entries, rentLedger)
        val kpis = FinanceEngine.computeHumanKpis(entries, rentLedger, recurringBills, monthlySavingsGoal, today)
        val rentDue = rentLedger?.let { NepaliCalendar.rentRemainingMonths(it, entries).sumOf { m -> m.remaining } } ?: 0.0
        val freeCash = summary.bank - summary.ccDue - rentDue
        val curYm = YearMonth.from(today)
        val prevYm = curYm.minusMonths(1)
        val curPrefix = curYm.toString()
        val prevPrefix = prevYm.toString()

        val deduped = FinanceEngine.dedupeSplitGroups(entries)
        val curCats = deduped
            .filter { (it.type == "expense" || it.type == "split") && it.date.startsWith(curPrefix) }
            .groupBy { it.category }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
        val prevCats = deduped
            .filter { (it.type == "expense" || it.type == "split") && it.date.startsWith(prevPrefix) }
            .groupBy { it.category }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
        val allCats = (curCats.keys + prevCats.keys).sortedByDescending { curCats[it] ?: 0.0 }.take(10)

        fun amtStr(v: Double): String = if (hidden) "[hidden]" else "Rs. ${round(v).toLong()}"

        val catTable = allCats.joinToString("\n") { cat ->
            val cNow = curCats[cat] ?: 0.0
            val cPrev = prevCats[cat] ?: 0.0
            "- $cat: this month ${amtStr(cNow)} vs last month ${amtStr(cPrev)}"
        }.ifBlank { "- (no expenses yet)" }

        val openReceivables = FinanceEngine.computePeopleSummaries(entries)
            .filter { it.balance > 0.5 }
            .sortedByDescending { it.balance }
            .map { ps ->
                val oldestDate = deduped
                    .filter { (it.type == "lending" || it.type == "split") && it.person.equals(ps.name, ignoreCase = true) }
                    .minOfOrNull { it.date }
                val ageingDays = oldestDate?.let { d ->
                    runCatching { ChronoUnit.DAYS.between(LocalDate.parse(d), today).coerceAtLeast(0L) }.getOrNull()
                }
                val ageTxt = if (ageingDays != null) " (oldest ${ageingDays}d ago)" else ""
                "- ${if (hidden) "Person" else ps.name}: ${amtStr(ps.balance)}$ageTxt"
            }
            .joinToString("\n")
            .ifBlank { "- Nobody owes you right now" }

        val search = FinanceEngine.searchAllTimeLedger(entries, question)
        val matchedLines = if (search.matchedCount > 0) {
            search.topMatches.take(8).joinToString("\n") { e ->
                "- ${e.date} | ${e.note.take(40)} | ${amtStr(if (e.type == "split") (e.totalAmount ?: e.amount) else e.amount)} (${e.account})"
            }
        } else {
            "- No direct keyword matches"
        }

        val privacyRule = if (hidden) {
            "PRIVACY MODE IS ON: balances and names are intentionally masked as [hidden] or Person. Never guess hidden numbers."
        } else {
            "Use exact Rs. figures directly from the snapshot."
        }

        return """
            Today: $today
            $privacyRule

            Key numbers right now:
            - Bank balance: ${amtStr(summary.bank)}
            - Unpaid rent: ${amtStr(rentDue)}
            - Credit card due: ${amtStr(summary.ccDue)}
            - Free cash after rent & card: ${amtStr(freeCash)}
            - Daily safe spend (${kpis.daysLeftInMonth} days left this month): ${amtStr(kpis.safeSpendPerDay)}/day
            - This month spend so far: ${amtStr(summary.monthSpend)} (${kpis.paceLabel})
            - This month income so far: ${amtStr(summary.monthIncome)}

            Category totals (this month vs last month):
            $catTable

            Money owed to you:
            $openReceivables

            Top matching ledger rows for this question (${search.matchedCount} match(es), total ${amtStr(search.totalAmount)}):
            $matchedLines
        """.trimIndent()
    }

    // ── Gemini responseSchema Builders ──

    private fun catEnumArray(): JsonArray = JsonArray().apply {
        CategoryEngine.TAXONOMY.forEach { add(it.id) }
    }

    private fun tagEnumArray(): JsonArray = JsonArray().apply {
        CategoryEngine.ALLOWED_CLASSIFIER_TAGS.forEach { add(it) }
    }

    private fun strProp(desc: String? = null): JsonObject = JsonObject().apply {
        addProperty("type", "STRING")
        if (desc != null) addProperty("description", desc)
    }

    private fun numProp(): JsonObject = JsonObject().apply { addProperty("type", "NUMBER") }
    private fun boolProp(): JsonObject = JsonObject().apply { addProperty("type", "BOOLEAN") }

    fun buildSingleClassifySchema(): JsonObject = JsonObject().apply {
        addProperty("type", "OBJECT")
        add("properties", JsonObject().apply {
            add("categoryId", JsonObject().apply {
                addProperty("type", "STRING")
                add("enum", catEnumArray())
            })
            add("tags", JsonObject().apply {
                addProperty("type", "ARRAY")
                add("items", JsonObject().apply {
                    addProperty("type", "STRING")
                    add("enum", tagEnumArray())
                })
            })
            add("sure", boolProp())
        })
        add("required", JsonArray().apply { add("categoryId"); add("sure") })
    }

    fun buildMultiExpenseSchema(): JsonObject = JsonObject().apply {
        addProperty("type", "OBJECT")
        add("properties", JsonObject().apply {
            add("entries", JsonObject().apply {
                addProperty("type", "ARRAY")
                add("items", JsonObject().apply {
                    addProperty("type", "OBJECT")
                    add("properties", JsonObject().apply {
                        add("type", JsonObject().apply {
                            addProperty("type", "STRING")
                            add("enum", JsonArray().apply {
                                listOf("expense", "split", "income", "lending", "collect", "cc_payment").forEach { add(it) }
                            })
                        })
                        add("amount", numProp())
                        add("account", JsonObject().apply {
                            addProperty("type", "STRING")
                            add("enum", JsonArray().apply { add("Bank"); add("ATM Cash"); add("Credit Card") })
                        })
                        add("date", strProp("YYYY-MM-DD"))
                        add("note", strProp())
                        add("person", strProp())
                        add("personShare", numProp())
                        add("categoryId", JsonObject().apply {
                            addProperty("type", "STRING")
                            add("enum", catEnumArray())
                        })
                        add("tags", JsonObject().apply {
                            addProperty("type", "ARRAY")
                            add("items", JsonObject().apply {
                                addProperty("type", "STRING")
                                add("enum", tagEnumArray())
                            })
                        })
                    })
                    add("required", JsonArray().apply { add("type"); add("amount"); add("account"); add("note"); add("categoryId") })
                })
            })
        })
        add("required", JsonArray().apply { add("entries") })
    }

    fun buildMerchantDecodeSchema(): JsonObject = JsonObject().apply {
        addProperty("type", "OBJECT")
        add("properties", JsonObject().apply {
            add("displayName", strProp("Short clean merchant or payee name"))
            add("categoryId", JsonObject().apply {
                addProperty("type", "STRING")
                add("enum", catEnumArray())
            })
        })
        add("required", JsonArray().apply { add("displayName"); add("categoryId") })
    }

    fun buildScreenshotSchema(): JsonObject = JsonObject().apply {
        addProperty("type", "OBJECT")
        add("properties", JsonObject().apply {
            add("vendor", strProp())
            add("amount", numProp())
            add("account", JsonObject().apply {
                addProperty("type", "STRING")
                add("enum", JsonArray().apply { add("Bank"); add("Credit Card") })
            })
            add("date", strProp("YYYY-MM-DD"))
            add("categoryId", JsonObject().apply {
                addProperty("type", "STRING")
                add("enum", catEnumArray())
            })
            add("isStatement", boolProp())
            add("lineItems", JsonObject().apply {
                addProperty("type", "ARRAY")
                add("items", JsonObject().apply {
                    addProperty("type", "OBJECT")
                    add("properties", JsonObject().apply {
                        add("note", strProp())
                        add("amount", numProp())
                        add("categoryId", JsonObject().apply {
                            addProperty("type", "STRING")
                            add("enum", catEnumArray())
                        })
                    })
                    add("required", JsonArray().apply { add("note"); add("amount"); add("categoryId") })
                })
            })
        })
        add("required", JsonArray().apply { add("vendor"); add("amount"); add("account"); add("date"); add("categoryId"); add("isStatement") })
    }
}
