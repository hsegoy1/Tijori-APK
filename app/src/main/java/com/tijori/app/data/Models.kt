package com.tijori.app.data

import java.time.LocalDate

data class RentAllocationItem(
    val a: Int,
    val put: Double
)

data class EntryLineItem(
    val id: String = "",
    val note: String = "",
    val amount: Double = 0.0,
    val category: String = "Unsorted",
    val subcategory: String = "Unsorted",
    val categoryId: String? = null
)

object AiState {
    const val NONE = "NONE"
    const val PENDING = "PENDING"
    const val AI_FINAL = "AI_FINAL"
    const val USER_LOCKED = "USER_LOCKED"

    fun rank(state: String?): Int = when (state?.trim()?.uppercase()) {
        USER_LOCKED -> 3
        AI_FINAL -> 2
        PENDING -> 1
        else -> 0
    }

    fun normalize(raw: String?): String = when (raw?.trim()?.uppercase()) {
        USER_LOCKED -> USER_LOCKED
        AI_FINAL -> AI_FINAL
        PENDING -> PENDING
        else -> NONE
    }
}

fun computeAiFingerprint(note: String, amount: Double, account: String): String {
    val normNote = note.trim().lowercase().replace(Regex("\\s+"), " ")
    val roundedAmt = kotlin.math.round(amount).toLong()
    val normAcc = account.trim().lowercase().replace(Regex("\\s+"), " ")
    return "$normNote|$roundedAmt|$normAcc"
}

data class Entry(
    val id: String,
    val date: String,
    val type: String, // expense, income, split, lending, collect, cc_payment, adjustment
    val amount: Double,
    val totalAmount: Double? = null,
    val category: String = "Unsorted",
    val subcategory: String = "Unsorted",
    val account: String = "Bank",
    val person: String = "",
    val personShare: Double? = null,
    val splitGroupId: String? = null,
    val note: String = "",
    val rentAllocation: List<RentAllocationItem>? = null,
    val syncStatus: String = "SYNCED", // SYNCED or PENDING
    val categoryId: String? = null,
    val catSource: String? = null, // USER, USER_RULE, HISTORY, WORDLIST, LLM, LEGACY, PENDING_LLM
    val catSure: Boolean = true,
    val tags: List<String> = emptyList(),
    val legacyCategory: String? = null,
    val taxonomyVer: Int = 2,
    val isMixed: Boolean = false,
    val lineItems: List<EntryLineItem>? = null,
    val aiState: String = AiState.NONE, // NONE, PENDING, AI_FINAL, USER_LOCKED
    val aiFingerprint: String = ""
) {
    fun currentAiFingerprint(): String {
        val effAmt = if (type == "split") (totalAmount ?: amount) else amount
        return computeAiFingerprint(note, effAmt, account)
    }

    fun isAiFinalizedForCurrentContent(): Boolean {
        val state = AiState.normalize(aiState)
        return (state == AiState.AI_FINAL || state == AiState.USER_LOCKED) &&
            aiFingerprint.isNotBlank() &&
            aiFingerprint == currentAiFingerprint()
    }
}

fun resolveUpgradeAiState(entry: Entry): Pair<String, String> {
    if (entry.type != "expense" && entry.type != "split") {
        return AiState.NONE to ""
    }
    val fp = entry.currentAiFingerprint()
    val src = entry.catSource?.trim()?.uppercase().orEmpty()
    val isUnsorted = entry.category.equals("Unsorted", ignoreCase = true) || entry.categoryId == "unsorted"
    return when {
        src == "USER" || src == "USER_RULE" -> AiState.USER_LOCKED to fp
        entry.catSure && !isUnsorted -> AiState.AI_FINAL to fp
        else -> AiState.PENDING to ""
    }
}


data class PhraseRule(
    val phraseKey: String,
    val categoryId: String,
    val tags: List<String> = emptyList(),
    val source: String = "USER_RULE", // USER_RULE or LLM
    val hits: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

data class RentHistoryPoint(
    val fromKey: Int,
    val amount: Double
)

data class RentLedger(
    val monthlyRent: Double = 0.0,
    val startKey: Int = 0,
    val months: Map<String, Double> = emptyMap(),
    val rentHistory: List<RentHistoryPoint> = emptyList(),
    val updatedAt: String = ""
)

data class QueuedReceiptItem(
    val note: String,
    val amount: Double,
    val category: String = "Miscellaneous",
    val subcategory: String = "Uncategorized",
    val date: String = todayIso()
)

data class QueuedReceipt(
    val id: String,
    val imagePath: String,
    val status: String, // PENDING, SCANNING, READY, FAILED
    val createdAt: Long,
    val vendor: String = "",
    val totalAmount: Double = 0.0,
    val category: String = "Food & Dining",
    val subcategory: String = "Eating Out",
    val date: String = todayIso(),
    val items: List<QueuedReceiptItem> = emptyList(),
    val errorMsg: String = "",
    val modelUsed: String = ""
)

data class InsightItem(
    val type: String = "info",
    val title: String = "",
    val desc: String = "",
    val suggestion: String = ""
)

data class PatternItem(
    val title: String = "",
    val desc: String = ""
)

data class SmartSwapItem(
    val insteadOf: String = "",
    val tryThis: String = "",
    val monthlySavingRs: Double = 0.0,
    val lifeBenefit: String = ""
)

data class LifestyleCoach(
    val foodAudit: String = "",
    val healthAndFitness: String = "",
    val spendingHabits: String = "",
    val smartSwaps: List<SmartSwapItem> = emptyList()
)

data class WatchlistItem(
    val what: String = "",
    val threshold: String = ""
)

data class ForecastInfo(
    val expectedTotal: Double = 0.0,
    val rationale: String = "",
    val upcomingFixed: String = "",
    val riskDays: String = ""
)

data class TrajectoryInfo(
    val direction: String = "stable",
    val evidence: String = ""
)

data class AiInsightDoc(
    val periodType: String = "daily",
    val periodLabel: String = "",
    val day: String = "",
    val generatedAt: String = "",
    val model: String = "",
    val healthScore: Int = 50,
    val healthSummary: String = "",
    val periodSpend: Double = 0.0,
    val periodIncome: Double = 0.0,
    val tip: String = "",
    val widgetBrief: String = "",
    val followUpCheck: String = "",
    val insights: List<InsightItem> = emptyList(),
    val patterns: List<PatternItem> = emptyList(),
    val lifestyleCoach: LifestyleCoach? = null,
    val forecast: ForecastInfo? = null,
    val trajectory: TrajectoryInfo? = null,
    val watchlist: List<WatchlistItem> = emptyList()
)

data class HabitChip(
    val note: String,
    val amount: Double,
    val category: String,
    val subcategory: String,
    val account: String,
    val count: Int
)

data class PersonTxn(
    val id: String,
    val date: String,
    val label: String,
    val amount: Double,
    val note: String,
    val originalAmount: Double? = null,
    val isPartialRem: Boolean = false
)

data class PersonSummary(
    val name: String,
    val balance: Double,
    val lastDate: String,
    val allTxns: List<PersonTxn>,
    val activeTxns: List<PersonTxn>,
    val archivedCount: Int
)

data class UnpaidCcItem(
    val id: String,
    val date: String,
    val note: String,
    val category: String,
    val amount: Double,
    val originalAmount: Double? = null,
    val partial: Boolean = false
)

data class BalancesSummary(
    val bank: Double = 0.0,
    val ccDue: Double = 0.0,
    val trueLiquid: Double = 0.0,
    val unpaidRent: Double = 0.0,
    val freeCash: Double = 0.0,
    val cashStillToLeave: Double = 0.0,
    val monthSpend: Double = 0.0,
    val monthIncome: Double = 0.0,
    val owedTotal: Double = 0.0,
    val dailyAvgThisMonth: Double = 0.0,
    val prevMonthSameDaySpend: Double = 0.0,
    val prevMonthBaselineValid: Boolean = false
)

data class MonthForecast(
    val spentSoFar: Double = 0.0,
    val knownFixedStillToOccur: Double = 0.0,
    val medianDailyVariable: Double = 0.0,
    val daysLeft: Int = 0,
    val expectedMonthSpend: Double = 0.0,
    val cashStillToLeave: Double = 0.0,
    val runwayMonths: Double? = null,
    val rationale: String = ""
)

data class BaselineWindowResult(
    val window: String,
    val baselineWindow: String,
    val periodSpend: Double,
    val comparableBaseline: Double?,
    val deltaPct: Int?,
    val baselineValid: Boolean,
    val invalidReason: String = ""
)

data class WeekdaySpendStat(
    val dayOfWeek: String,
    val totalSpend: Double,
    val dayCount: Int,
    val averageSpend: Double
)

data class PeriodCorrectnessPacket(
    val periodType: String,
    val periodWindow: String,
    val todayIso: String,
    val todayWeekday: String,
    val bank: Double,
    val cardOutstanding: Double,
    val unpaidRent: Double,
    val freeCash: Double,
    val cashStillToLeave: Double,
    val owedToUser: Double,
    val periodSpend: Double,
    val periodIncome: Double,
    val homeFoodSpend: Double,
    val homeFoodCount: Int,
    val outsideFoodSpend: Double,
    val outsideFoodCount: Int,
    val baseline: BaselineWindowResult,
    val forecast: MonthForecast,
    val weekdayStats: List<WeekdaySpendStat>,
    val peakWeekday: WeekdaySpendStat?,
    val repeatCandidates3Plus: List<Triple<String, Int, Double>>
)


data class AiParsedEntry(
    val type: String = "expense", // expense, income, collect, lending, split, cc_payment
    val amount: Double = 0.0,
    val account: String = "Bank",
    val category: String = "Miscellaneous",
    val subcategory: String = "Uncategorized",
    val date: String = todayIso(),
    val note: String = "",
    val person: String = "",
    val personShare: Double? = null,
    val categoryId: String? = null,
    val tags: List<String> = emptyList()
)

data class AiChatActionResult(
    val type: String = "chat", // complete, multi, clarify, action, chat
    val message: String = "",
    val question: String = "",
    val suggestions: List<String> = emptyList(),
    val data: AiParsedEntry? = null,
    val entries: List<AiParsedEntry> = emptyList(),
    val action: String = "",
    val targetId: String = "",
    val model: String = ""
)

object TijoriCategories {
    val EXPENSE: Map<String, List<String>> = linkedMapOf(
        "Home food" to listOf("Protein", "Dal and staples", "Vegetables and fruit", "Other"),
        "Eating out" to listOf("Meal", "Khaja", "Chiya and coffee", "Delivery"),
        "Transport" to listOf("Ride-hail and taxi", "Public", "Scooter fuel", "Scooter service"),
        "Home and bills" to listOf("Rent", "Utilities", "Internet and mobile", "Household"),
        "Shopping" to listOf("Clothing", "Electronics", "Home items"),
        "Health" to listOf("Fitness", "Medical", "Personal care"),
        "Social and fun" to listOf("Outings", "Movies", "Gifts"),
        "Admin and learning" to listOf("Fees and documents", "Courses", "Subscriptions"),
        "Unsorted" to listOf("Unsorted")
    )

    val INCOME: Map<String, List<String>> = linkedMapOf(
        "Salary" to listOf("Monthly Salary"),
        "Gift Received" to listOf("Family Gift", "Other Gift"),
        "Found / Refund" to listOf("Cash Found", "Refund"),
        "Loan Repayment Received" to listOf("From Person"),
        "Other Income" to listOf("Other")
    )
}

fun todayIso(): String = LocalDate.now().toString()

fun fmtRs(amount: Double, masked: Boolean = false): String {
    if (masked) return "• • • • •"
    val neg = amount < -0.005
    val absVal = kotlin.math.abs(amount)
    val formatted = formatIndianNumber(absVal)
    return if (neg) "-Rs. $formatted" else "Rs. $formatted"
}

fun formatIndianNumber(value: Double): String {
    val rounded = kotlin.math.round(value * 100.0) / 100.0
    val whole = rounded.toLong()
    val frac = kotlin.math.round((rounded - whole) * 100.0).toInt()
    val s = whole.toString()
    val intPart = if (s.length <= 3) {
        s
    } else {
        val last3 = s.takeLast(3)
        val rest = s.dropLast(3)
        val sb = StringBuilder()
        var i = rest.length
        while (i > 0) {
            val start = maxOf(0, i - 2)
            if (sb.isNotEmpty()) sb.insert(0, ',')
            sb.insert(0, rest.substring(start, i))
            i = start
        }
        "$sb,$last3"
    }
    return if (frac == 0) intPart else "$intPart.${frac.toString().padStart(2, '0')}"
}

data class DayRhythmPoint(
    val isoDate: String,
    val dayInitial: String,
    val spend: Double,
    val status: String // "NO_SPEND", "LIGHT", "HEAVY", "EMPTY"
)

data class SplitPersonInput(
    val id: String = System.nanoTime().toString(),
    val name: String = "",
    val amountTxt: String = ""
)

/**
 * Safe recursive-descent arithmetic evaluator for quick inline math like "250+180", "1200/3", "(150+50)*2".
 * Returns null if blank or invalid.
 */
private class AmountExprParser(private val clean: String) {
    private var pos = 0

    private fun peek(): Char? = if (pos < clean.length) clean[pos] else null

    fun parseAll(): Double? {
        val result = parseExpr() ?: return null
        if (pos != clean.length || !result.isFinite()) return null
        return kotlin.math.round(result * 100.0) / 100.0
    }

    private fun parseExpr(): Double? {
        var left: Double = parseTerm() ?: return null
        while (peek() == '+' || peek() == '-') {
            val op = clean[pos++]
            val right: Double = parseTerm() ?: return null
            left = if (op == '+') left + right else left - right
        }
        return left
    }

    private fun parseTerm(): Double? {
        var left: Double = parseFactor() ?: return null
        while (peek() == '*' || peek() == '/' || peek() == 'x' || peek() == 'X') {
            val op = clean[pos++]
            val right: Double = parseFactor() ?: return null
            left = if (op == '/') {
                if (right == 0.0) return null else left / right
            } else {
                left * right
            }
        }
        return left
    }

    private fun parseFactor(): Double? {
        return when (peek()) {
            '(' -> {
                pos++
                val v = parseExpr() ?: return null
                if (peek() == ')') pos++
                v
            }
            '+' -> {
                pos++
                parseFactor()
            }
            '-' -> {
                pos++
                parseFactor()?.let { -it }
            }
            else -> parseNumber()
        }
    }

    private fun parseNumber(): Double? {
        val start = pos
        if (peek() == '+' || peek() == '-') pos++
        var dots = 0
        while (pos < clean.length && (clean[pos].isDigit() || clean[pos] == '.')) {
            if (clean[pos] == '.') dots++
            pos++
        }
        if (pos == start || dots > 1) return null
        return clean.substring(start, pos).toDoubleOrNull()
    }
}

fun sanitizeAmountExprInput(raw: String): String {
    return raw.filter { it.isDigit() || it in "+-*/×÷−xX.() " }
}

/**
 * Normalizes quick calculator input where spaces between operands act as addition:
 * - "10 20" -> "10+20"
 * - "10 20 30" -> "10+20+30"
 * - "10 -20" -> "10-20"
 * - "10 * 20" / "10×20" / "10x20" -> "10*20"
 * - "10 / 2" / "10÷2" -> "10/2"
 * - "(10 20)*2" -> "(10+20)*2"
 */
fun normalizeAmountExpr(raw: String): String {
    val unified = raw
        .replace(",", "")
        .replace("×", "*")
        .replace("÷", "/")
        .replace("−", "-")
        .replace('x', '*')
        .replace('X', '*')
        .replace(Regex("""\s+"""), " ")
        .trim()
    if (unified.isEmpty()) return ""

    val out = StringBuilder(unified.length)
    for (i in unified.indices) {
        val c = unified[i]
        if (c == ' ') {
            val prev = if (out.isNotEmpty()) out[out.length - 1] else null
            val next = if (i + 1 < unified.length) unified[i + 1] else null
            val prevIsOperandEnd = prev != null && (prev.isDigit() || prev == '.' || prev == ')')
            val nextIsOperandStart = next != null && (next.isDigit() || next == '.' || next == '(')
            if (prevIsOperandEnd && nextIsOperandStart) {
                out.append('+')
            }
        } else {
            out.append(c)
        }
    }
    return out.toString()
}

fun evaluateAmountExpr(raw: String): Double? {
    val clean = normalizeAmountExpr(raw)
    if (clean.isEmpty()) return null
    clean.toDoubleOrNull()?.let { return if (it.isFinite()) kotlin.math.round(it * 100.0) / 100.0 else null }
    return AmountExprParser(clean).parseAll()
}

fun hasMathOperator(raw: String): Boolean {
    val norm = normalizeAmountExpr(raw)
    if (norm.length < 2) return false
    return norm.drop(1).any { it == '+' || it == '-' || it == '*' || it == '/' }
}

fun formatAmountExprResult(v: Double): String {
    val rounded = kotlin.math.round(v * 100.0) / 100.0
    if (rounded % 1.0 == 0.0) return rounded.toLong().toString()
    val s = String.format(java.util.Locale.US, "%.2f", rounded)
    return s.trimEnd('0').trimEnd('.')
}

fun formatAmountExprPreview(raw: String): String? {
    if (!hasMathOperator(raw)) return null
    val evaluated = evaluateAmountExpr(raw) ?: return null
    val norm = normalizeAmountExpr(raw)
    val usedSpaceAsPlus = raw.trim().contains(' ') && !raw.contains('+') && norm.contains('+')
    return if (usedSpaceAsPlus) {
        val pretty = norm
            .replace("+", " + ")
            .replace("-", " - ")
            .replace("*", " × ")
            .replace("/", " ÷ ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        "$pretty = ${fmtRs(evaluated)}"
    } else {
        "= ${fmtRs(evaluated)}"
    }
}

/**
 * Auto-replaces completed expressions right inside the input box:
 * - Typing a space after a multi-term expression ("90 30 ") -> "120 "
 * - Typing "=" after an expression ("90 30=") -> "120"
 * - Keeps multi-digit typing intact ("90 30" stays until space, "=", or focus loss)
 */
fun applyLiveAmountExpr(previous: String, rawNext: String): String {
    if (rawNext.endsWith("=") && !previous.endsWith("=")) {
        val withoutEq = rawNext.dropLast(1)
        evaluateAmountExpr(withoutEq)?.let { return formatAmountExprResult(it) }
        return sanitizeAmountExprInput(withoutEq)
    }
    val clean = sanitizeAmountExprInput(rawNext)
    if (clean.endsWith(" ") && !previous.endsWith(" ") && clean.length > previous.length && hasMathOperator(clean)) {
        evaluateAmountExpr(clean)?.let { return "${formatAmountExprResult(it)} " }
    }
    return clean
}

/**
 * Evaluates and replaces an expression when the user leaves the field or hits Next/Done.
 * Example: "90 30" -> "120", "10 -20" -> "-10", "10*20" -> "200", "10/2" -> "5".
 */
fun resolveAmountExprOnBlur(current: String): String {
    val trimmed = current.trim()
    if (trimmed.isEmpty()) return ""
    if (!hasMathOperator(trimmed)) return trimmed
    return evaluateAmountExpr(trimmed)?.let { formatAmountExprResult(it) } ?: trimmed
}

enum class ApiProvider(val displayName: String, val shortTag: String) {
    GEMINI("Gemini", "GEMINI"),
    OPENROUTER("OpenRouter", "OPENROUTER"),
    XAI("xAI (Grok)", "XAI");

    companion object {
        fun fromRaw(raw: String?): ApiProvider = when (raw?.trim()?.uppercase()) {
            "OPENROUTER", "OR" -> OPENROUTER
            "XAI", "GROK", "X_AI" -> XAI
            else -> GEMINI
        }
    }
}

data class ApiKeyEntry(
    val id: String = "",
    val label: String = "",
    val provider: ApiProvider = ApiProvider.GEMINI,
    val apiKey: String = "",
    val enabled: Boolean = true
)

