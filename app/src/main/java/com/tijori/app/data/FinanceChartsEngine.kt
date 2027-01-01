package com.tijori.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

enum class ChartTimeframe(val key: String, val label: String) {
    THIS_MONTH("this_month", "This Month"),
    LAST_MONTH("last_month", "Last Month"),
    THREE_MONTHS("3m", "3 Months"),
    SIX_MONTHS("6m", "6 Months");

    fun dateRange(today: LocalDate = LocalDate.now()): Pair<LocalDate, LocalDate> = when (this) {
        THIS_MONTH -> today.withDayOfMonth(1) to today
        LAST_MONTH -> {
            val prev = YearMonth.from(today).minusMonths(1)
            prev.atDay(1) to prev.atEndOfMonth()
        }
        THREE_MONTHS -> today.minusMonths(2).withDayOfMonth(1) to today
        SIX_MONTHS -> today.minusMonths(5).withDayOfMonth(1) to today
    }

    companion object {
        fun fromKey(key: String?): ChartTimeframe =
            values().firstOrNull { it.key == key } ?: THIS_MONTH
    }
}

data class SpendingSlice(
    val label: String,
    val amount: Double,
    val pct: Int,
    val colorIndex: Int
)

data class SpendingMixData(
    val slices: List<SpendingSlice>,
    val totalSpend: Double
)

data class ActivityRingItem(
    val id: String,
    val label: String,
    val valueRs: Double,
    val targetRs: Double,
    val pct: Int,
    val progress: Float,
    val colorIndex: Int
)

data class RingSnapshot(
    val monthLabel: String,
    val centerSpend: Double,
    val rings: List<ActivityRingItem>
)

data class MonthlyRingsData(
    val thisMonth: RingSnapshot,
    val lastMonth: RingSnapshot
)

data class CashflowMonthPoint(
    val monthKey: String,
    val shortLabel: String,
    val income: Double,
    val spend: Double,
    val net: Double,
    val incomePct: Int,
    val spendPct: Int
)

data class CashflowTrendData(
    val points: List<CashflowMonthPoint>,
    val totalIncome: Double,
    val totalSpend: Double,
    val netSaved: Double,
    val savingsRatePct: Double,
    val deltaPtsVsPrior: Double?
)

data class WeekdayBucketPoint(
    val dayLabel: String,
    val dayFull: String,
    val everyday: Double,
    val eatingOut: Double,
    val fixedOther: Double,
    val total: Double
)

data class WeekdayRhythmData(
    val days: List<WeekdayBucketPoint>,
    val totalEveryday: Double,
    val totalEatingOut: Double,
    val totalFixedOther: Double,
    val grandTotal: Double
)

data class WaterfallStep(
    val label: String,
    val amount: Double,
    val startY: Double,
    val endY: Double,
    val isPositiveTotal: Boolean = false,
    val isFinalNet: Boolean = false,
    val pctOfBase: Int = 0
)

data class WaterfallData(
    val monthLabel: String,
    val usedStartCashFallback: Boolean,
    val baseAmount: Double,
    val totalOutflows: Double,
    val netLeft: Double,
    val steps: List<WaterfallStep>
)

data class CashPulsePoint(
    val dateIso: String,
    val shortLabel: String,
    val balance: Double,
    val ma7: Double,
    val daySpend: Double,
    val isAboveAvgSpend: Boolean,
    val topExpenseNote: String
)

data class CashPulseData(
    val points: List<CashPulsePoint>,
    val startBalance: Double,
    val highBalance: Double,
    val lowBalance: Double,
    val currentBalance: Double,
    val deltaRs: Double,
    val avgDaySpend: Double
)

data class BudgetArcData(
    val monthLabel: String,
    val spent: Double,
    val budget: Double,
    val ratio: Float,
    val paceMarkerRatio: Float,
    val daysLeft: Int,
    val status: String // GOOD | WARN | OVER
)

data class HeatmapDayCell(
    val dateIso: String,
    val dayOfMonth: Int,
    val spend: Double,
    val intensity: Int, // 0 = no-spend, 1..4 = increasing intensity
    val topNote: String,
    val isFuture: Boolean = false
)

data class SpendHeatmapData(
    val monthLabel: String,
    val yearMonth: String,
    val leadingBlankDays: Int, // 0 = Mon .. 6 = Sun
    val days: List<HeatmapDayCell>,
    val noSpendDays: Int,
    val maxDaySpend: Double
)

data class ChartAiAnnotations(
    val spotlight: String = "",
    val captions: Map<String, String> = emptyMap(),
    val highlightDate: String? = null,
    val highlightReason: String? = null,
    val generatedAt: String = "",
    val modelUsed: String = "",
    val dataHash: String = "",
    val isOfflineFallback: Boolean = false
)

data class ChartsDashboardData(
    val timeframe: ChartTimeframe,
    val startDate: String,
    val endDate: String,
    val spendingMix: SpendingMixData,
    val monthlyRings: MonthlyRingsData,
    val cashflowTrend: CashflowTrendData,
    val weekdayRhythm: WeekdayRhythmData,
    val waterfall: WaterfallData,
    val cashPulse: CashPulseData,
    val budgetArc: BudgetArcData,
    val spendHeatmap: SpendHeatmapData,
    val dataHash: String
)

/**
 * Pure-JVM deterministic data engine for Insights -> Charts (zero android.* imports).
 * Every figure matches Home & Ledger exactly (split-deduped, excludes adjustments/CC payments/self-transfers).
 */
object FinanceChartsEngine {
    val CAPTION_KEYS = listOf("mix", "rings", "trend", "rhythm", "waterfall", "pulse", "budget", "heatmap")

    val BANNED_CA_JARGON = listOf(
        "liquidity", "cashflow retention", "opportunity cost", "float discipline",
        "receivable ageing", "discretionary burn", "category concentration",
        "verified 3+ repeats", "ca watchlist", "ca analysis"
    )

    private val FIXED_SUBCATS = setOf(
        "Rent", "Utilities", "Electricity", "Water", "Gas", "Internet and mobile",
        "Internet/Mobile", "Household", "Fitness", "Gym", "Fees and documents", "Subscriptions"
    )

    fun formatAxisCompact(value: Double, masked: Boolean = false): String {
        if (masked) return "••••"
        val sign = if (value < -0.5) "−" else ""
        val absV = abs(value)
        return when {
            absV >= 1_000_000.0 -> "${sign}${trimDec(absV / 1_000_000.0)}M"
            absV >= 1_000.0 -> "${sign}${trimDec(absV / 1_000.0)}K"
            else -> "${sign}${round(absV).toLong()}"
        }
    }

    fun formatCompactRs(value: Double, masked: Boolean = false): String {
        if (masked) return "••••"
        val sign = if (value < -0.5) "−" else ""
        val absV = abs(value)
        return when {
            absV >= 1_000_000.0 -> "${sign}Rs. ${trimDec(absV / 1_000_000.0)}M"
            absV >= 10_000.0 -> "${sign}Rs. ${trimDec(absV / 1_000.0)}K"
            else -> "${sign}${fmtRs(absV, masked = false)}"
        }
    }

    fun formatSignedDeltaRs(value: Double, masked: Boolean = false): String {
        if (masked) return "••••"
        val arrow = if (value >= -0.5) "↗ +" else "↘ −"
        return "$arrow${fmtRs(abs(value), masked = false)}"
    }

    fun formatSignedPctDelta(value: Double, suffix: String = "%"): String {
        val arrow = if (value >= 0.0) "↗ +" else "↘ "
        return "$arrow${String.format(Locale.US, "%.1f", value)}$suffix"
    }

    private fun trimDec(v: Double): String {
        val r = round(v * 10.0) / 10.0
        return if (r % 1.0 == 0.0) r.toLong().toString() else String.format(Locale.US, "%.1f", r)
    }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0

    fun buildDashboardData(
        entries: List<Entry>,
        rentLedger: RentLedger? = null,
        timeframe: ChartTimeframe = ChartTimeframe.THIS_MONTH,
        monthlySavingsGoal: Double = 0.0,
        today: LocalDate = LocalDate.now()
    ): ChartsDashboardData {
        val (startDate, endDate) = timeframe.dateRange(today)
        val startIso = startDate.toString()
        val endIso = endDate.toString()

        val deduped = FinanceEngine.dedupeSplitGroups(entries)
        val allSpend = deduped.filter { (it.type == "expense" || it.type == "split") && it.date.length == 10 }
        val windowSpend = allSpend.filter { it.date in startIso..endIso }

        val spendingMix = computeSpendingMix(windowSpend)
        val monthlyRings = computeMonthlyRings(allSpend, deduped, rentLedger, monthlySavingsGoal, today)
        val cashflowTrend = computeCashflowTrend(deduped, today, months = 6)
        val weekdayRhythm = computeWeekdayRhythm(windowSpend)

        val focusMonth = if (timeframe == ChartTimeframe.LAST_MONTH) YearMonth.from(today).minusMonths(1) else YearMonth.from(today)
        val waterfall = computeWaterfall(deduped, entries, focusMonth, today)
        val cashPulse = computeCashPulse(entries, deduped, startDate, endDate)
        val budgetArc = computeBudgetArc(allSpend, deduped, rentLedger, monthlySavingsGoal, focusMonth, today)
        val spendHeatmap = computeSpendHeatmap(allSpend, focusMonth, today)

        val provisional = ChartsDashboardData(
            timeframe = timeframe,
            startDate = startIso,
            endDate = endIso,
            spendingMix = spendingMix,
            monthlyRings = monthlyRings,
            cashflowTrend = cashflowTrend,
            weekdayRhythm = weekdayRhythm,
            waterfall = waterfall,
            cashPulse = cashPulse,
            budgetArc = budgetArc,
            spendHeatmap = spendHeatmap,
            dataHash = ""
        )
        return provisional.copy(dataHash = computeDataHash(provisional))
    }

    // ── Chart 1: Spending Mix (Top 4 + Others = 100%) ──
    fun computeSpendingMix(windowSpend: List<Entry>): SpendingMixData {
        val totals = LinkedHashMap<String, Double>()
        for (e in windowSpend) {
            val branches = e.lineItems
            if (!branches.isNullOrEmpty()) {
                val bSum = branches.sumOf { it.amount }
                val ratio = if (bSum > 0.0) e.amount / bSum else 1.0
                for (li in branches) {
                    val cat = li.category.ifBlank { e.category }.ifBlank { "Unsorted" }
                    totals[cat] = (totals[cat] ?: 0.0) + (li.amount * ratio)
                }
            } else {
                val cat = e.category.ifBlank { "Unsorted" }
                totals[cat] = (totals[cat] ?: 0.0) + e.amount
            }
        }
        val sorted = totals.entries.filter { it.value > 0.01 }.sortedByDescending { it.value }
        val grand = round2(sorted.sumOf { it.value })
        if (grand <= 0.01) return SpendingMixData(emptyList(), 0.0)

        val rawBuckets = if (sorted.size <= 5) {
            sorted.map { it.key to round2(it.value) }
        } else {
            val top4 = sorted.take(4).map { it.key to round2(it.value) }
            val othersAmt = round2(sorted.drop(4).sumOf { it.value })
            if (othersAmt > 0.01) top4 + ("Others" to othersAmt) else top4
        }

        // Largest-remainder rounding so percentages always sum cleanly to 100
        val exactPcts = rawBuckets.map { (it.second / grand) * 100.0 }
        val floors = exactPcts.map { kotlin.math.floor(it).toInt() }.toMutableList()
        var rem = 100 - floors.sum()
        val remainders = exactPcts.mapIndexed { idx, p -> idx to (p - floors[idx]) }.sortedByDescending { it.second }
        var rIdx = 0
        while (rem > 0 && remainders.isNotEmpty()) {
            floors[remainders[rIdx % remainders.size].first]++
            rem--
            rIdx++
        }
        val slices = rawBuckets.mapIndexed { idx, (label, amt) ->
            SpendingSlice(label = label, amount = amt, pct = floors[idx], colorIndex = idx % 5)
        }
        return SpendingMixData(slices = slices, totalSpend = grand)
    }

    // ── Chart 2: Monthly Rings (This Mo vs Last Mo) ──
    fun computeMonthlyRings(
        allSpend: List<Entry>,
        deduped: List<Entry>,
        rentLedger: RentLedger?,
        monthlySavingsGoal: Double,
        today: LocalDate
    ): MonthlyRingsData {
        val thisYm = YearMonth.from(today)
        val lastYm = thisYm.minusMonths(1)
        val prior2Ym = thisYm.minusMonths(2)

        fun monthSpendEntries(ym: YearMonth): List<Entry> {
            val p = ym.toString()
            return allSpend.filter { it.date.startsWith(p) }
        }
        fun monthIncome(ym: YearMonth): Double {
            val p = ym.toString()
            return round2(deduped.filter { it.type == "income" && it.date.startsWith(p) }.sumOf { it.amount })
        }
        fun isFood(e: Entry): Boolean = CategoryEngine.isHomeFood(e) || CategoryEngine.isEatingOut(e)
        fun isTransportOrBills(e: Entry): Boolean {
            val cid = e.categoryId.orEmpty()
            return cid.startsWith("transport.") || cid.startsWith("home_bills.") ||
                e.category.equals("Transport", true) || e.category.equals("Home and bills", true)
        }

        val lastList = monthSpendEntries(lastYm)
        val prior2List = monthSpendEntries(prior2Ym)
        val lastTotal = lastList.sumOf { it.amount }
        val prior2Total = prior2List.sumOf { it.amount }
        val lastFood = lastList.filter { isFood(it) }.sumOf { it.amount }
        val prior2Food = prior2List.filter { isFood(it) }.sumOf { it.amount }
        val lastTb = lastList.filter { isTransportOrBills(it) }.sumOf { it.amount }
        val prior2Tb = prior2List.filter { isTransportOrBills(it) }.sumOf { it.amount }

        fun buildSnapshot(ym: YearMonth, overallBench: Double, foodBench: Double, tbBench: Double): RingSnapshot {
            val list = monthSpendEntries(ym)
            val total = round2(list.sumOf { it.amount })
            val food = round2(list.filter { isFood(it) }.sumOf { it.amount })
            val tb = round2(list.filter { isTransportOrBills(it) }.sumOf { it.amount })
            val inc = monthIncome(ym)
            val saved = max(0.0, round2(inc - total))

            val safeOverall = max(1.0, overallBench)
            val safeFood = max(1.0, foodBench)
            val safeTb = max(1.0, tbBench)

            val ring4 = if (inc > 0.5) {
                val savTarget = max(1.0, if (monthlySavingsGoal > 0.5) monthlySavingsGoal else inc * 0.25)
                val pct = round((saved / savTarget) * 100.0).toInt()
                ActivityRingItem("savings", "Savings goal", saved, round2(savTarget), pct, (saved / savTarget).toFloat().coerceIn(0f, 1f), 3)
            } else {
                val rentTotal = rentLedger?.let { max(0.0, it.monthlyRent) } ?: 0.0
                val rentPaid = round2(list.filter { CategoryEngine.isRentEntry(it) }.sumOf { it.amount })
                val target = max(1.0, if (rentTotal > 0.5) rentTotal else 15000.0)
                val pct = round((rentPaid / target) * 100.0).toInt()
                ActivityRingItem("rent", "Rent funded", rentPaid, round2(target), pct, (rentPaid / target).toFloat().coerceIn(0f, 1f), 3)
            }

            return RingSnapshot(
                monthLabel = ym.month.getDisplayName(TextStyle.SHORT, Locale.US),
                centerSpend = total,
                rings = listOf(
                    ActivityRingItem("overall", "Overall pace", total, round2(safeOverall), round((total / safeOverall) * 100.0).toInt(), (total / safeOverall).toFloat().coerceIn(0f, 1f), 0),
                    ActivityRingItem("food", "Food & dining", food, round2(safeFood), round((food / safeFood) * 100.0).toInt(), (food / safeFood).toFloat().coerceIn(0f, 1f), 1),
                    ActivityRingItem("tb", "Transport & bills", tb, round2(safeTb), round((tb / safeTb) * 100.0).toInt(), (tb / safeTb).toFloat().coerceIn(0f, 1f), 2),
                    ring4
                )
            )
        }

        val thisTotalBench = max(max(lastTotal, prior2Total), 20000.0)
        val lastTotalBench = max(if (prior2Total > 0.5) prior2Total else lastTotal, 20000.0)
        val thisFoodBench = max(if (lastFood > 0.5) lastFood else thisTotalBench * 0.30, 5000.0)
        val lastFoodBench = max(if (prior2Food > 0.5) prior2Food else lastTotalBench * 0.30, 5000.0)
        val thisTbBench = max(if (lastTb > 0.5) lastTb else thisTotalBench * 0.35, 5000.0)
        val lastTbBench = max(if (prior2Tb > 0.5) prior2Tb else lastTotalBench * 0.35, 5000.0)

        return MonthlyRingsData(
            thisMonth = buildSnapshot(thisYm, thisTotalBench, thisFoodBench, thisTbBench),
            lastMonth = buildSnapshot(lastYm, lastTotalBench, lastFoodBench, lastTbBench)
        )
    }

    // ── Chart 3: Income vs Spend Trend (6 months) ──
    fun computeCashflowTrend(deduped: List<Entry>, today: LocalDate, months: Int = 6): CashflowTrendData {
        val curYm = YearMonth.from(today)
        val pts = mutableListOf<CashflowMonthPoint>()
        for (i in (months - 1) downTo 0) {
            val ym = curYm.minusMonths(i.toLong())
            val key = ym.toString()
            val inc = round2(deduped.filter { it.type == "income" && it.date.startsWith(key) }.sumOf { it.amount })
            val spd = round2(deduped.filter { (it.type == "expense" || it.type == "split") && it.date.startsWith(key) }.sumOf { it.amount })
            val sumBoth = inc + spd
            val incPct = if (sumBoth > 0.01) round((inc / sumBoth) * 100.0).toInt() else 50
            val spdPct = if (sumBoth > 0.01) (100 - incPct).coerceAtLeast(0) else 50
            pts.add(
                CashflowMonthPoint(
                    monthKey = key,
                    shortLabel = ym.month.getDisplayName(TextStyle.SHORT, Locale.US),
                    income = inc,
                    spend = spd,
                    net = round2(inc - spd),
                    incomePct = incPct,
                    spendPct = spdPct
                )
            )
        }
        val totInc = round2(pts.sumOf { it.income })
        val totSpd = round2(pts.sumOf { it.spend })
        val net = round2(totInc - totSpd)
        val rate = if (totInc > 0.5) round((net / totInc) * 1000.0) / 10.0 else 0.0

        val curPt = pts.lastOrNull()
        val prevPt = pts.getOrNull(pts.size - 2)
        val delta = if (curPt != null && prevPt != null && curPt.income > 0.5 && prevPt.income > 0.5) {
            val curRate = ((curPt.income - curPt.spend) / curPt.income) * 100.0
            val prevRate = ((prevPt.income - prevPt.spend) / prevPt.income) * 100.0
            round((curRate - prevRate) * 10.0) / 10.0
        } else null

        return CashflowTrendData(
            points = pts,
            totalIncome = totInc,
            totalSpend = totSpd,
            netSaved = net,
            savingsRatePct = rate,
            deltaPtsVsPrior = delta
        )
    }

    // ── Chart 4: Mon–Sun Spending Rhythm (Everyday / Eating Out / Fixed & Other) ──
    fun computeWeekdayRhythm(windowSpend: List<Entry>): WeekdayRhythmData {
        val everydayByDay = DoubleArray(7)
        val eatingOutByDay = DoubleArray(7)
        val fixedByDay = DoubleArray(7)

        for (e in windowSpend) {
            val dow = runCatching { LocalDate.parse(e.date).dayOfWeek }.getOrNull() ?: continue
            val idx = dow.value - 1 // Mon=0 .. Sun=6
            val isFixed = CategoryEngine.isRentEntry(e) ||
                e.subcategory in FIXED_SUBCATS ||
                e.categoryId in setOf("home_bills.rent", "home_bills.utilities", "home_bills.internet_mobile", "home_bills.household", "admin_learning.fees_docs", "admin_learning.subscriptions") ||
                (e.amount >= 3000.0 && !CategoryEngine.isHomeFood(e) && !CategoryEngine.isEatingOut(e))
            when {
                isFixed -> fixedByDay[idx] += e.amount
                CategoryEngine.isEatingOut(e) -> eatingOutByDay[idx] += e.amount
                else -> everydayByDay[idx] += e.amount
            }
        }

        val order = DayOfWeek.values() // MON..SUN
        val days = order.mapIndexed { idx, dow ->
            val ev = round2(everydayByDay[idx])
            val eo = round2(eatingOutByDay[idx])
            val fx = round2(fixedByDay[idx])
            WeekdayBucketPoint(
                dayLabel = dow.getDisplayName(TextStyle.SHORT, Locale.US),
                dayFull = dow.getDisplayName(TextStyle.FULL, Locale.US),
                everyday = ev,
                eatingOut = eo,
                fixedOther = fx,
                total = round2(ev + eo + fx)
            )
        }
        val totEv = round2(days.sumOf { it.everyday })
        val totEo = round2(days.sumOf { it.eatingOut })
        val totFx = round2(days.sumOf { it.fixedOther })
        return WeekdayRhythmData(
            days = days,
            totalEveryday = totEv,
            totalEatingOut = totEo,
            totalFixedOther = totFx,
            grandTotal = round2(totEv + totEo + totFx)
        )
    }

    // ── Chart 5: Waterfall (Income -> Top 4 Outflows -> Net Left) ──
    fun computeWaterfall(
        deduped: List<Entry>,
        allRawEntries: List<Entry>,
        focusMonth: YearMonth,
        today: LocalDate
    ): WaterfallData {
        val mKey = focusMonth.toString()
        val mStartIso = focusMonth.atDay(1).toString()
        val monthIncome = round2(deduped.filter { it.type == "income" && it.date.startsWith(mKey) }.sumOf { it.amount })
        val usedFallback = monthIncome <= 0.5
        val baseAmount = if (!usedFallback) {
            monthIncome
        } else {
            val preStart = allRawEntries.filter { it.date < mStartIso }
            val b = FinanceEngine.computeAccountBalances(preStart)
            max(0.0, round2((b["Bank"] ?: 0.0) + min(0.0, b["Credit Card"] ?: 0.0)))
        }

        val monthSpend = deduped.filter { (it.type == "expense" || it.type == "split") && it.date.startsWith(mKey) }
        var rentBills = 0.0
        var food = 0.0
        var transport = 0.0
        var otherFees = 0.0
        for (e in monthSpend) {
            val cid = e.categoryId.orEmpty()
            when {
                CategoryEngine.isRentEntry(e) || cid.startsWith("home_bills.") || e.category.equals("Home and bills", true) -> rentBills += e.amount
                CategoryEngine.isHomeFood(e) || CategoryEngine.isEatingOut(e) -> food += e.amount
                cid.startsWith("transport.") || e.category.equals("Transport", true) -> transport += e.amount
                else -> otherFees += e.amount
            }
        }
        val outflows = listOf(
            "Rent & Bills" to round2(rentBills),
            "Food" to round2(food),
            "Transport" to round2(transport),
            "Other & Fees" to round2(otherFees)
        )
        val totalOut = round2(outflows.sumOf { it.second })
        val steps = mutableListOf<WaterfallStep>()
        val baseLabel = if (usedFallback) "Start Cash" else "Income"
        val denom = max(1.0, baseAmount)
        steps.add(WaterfallStep(baseLabel, baseAmount, 0.0, baseAmount, isPositiveTotal = true, pctOfBase = 100))

        var running = baseAmount
        for ((lbl, amt) in outflows) {
            val next = round2(running - amt)
            val pct = if (baseAmount > 0.5) round((amt / denom) * 100.0).toInt() else 0
            steps.add(WaterfallStep(lbl, amt, running, next, pctOfBase = pct))
            running = next
        }
        val netLeft = round2(baseAmount - totalOut)
        val netPct = if (baseAmount > 0.5) round((netLeft / denom) * 100.0).toInt() else 0
        steps.add(WaterfallStep("Net Left", netLeft, 0.0, netLeft, isFinalNet = true, pctOfBase = netPct))

        return WaterfallData(
            monthLabel = "${focusMonth.month.getDisplayName(TextStyle.SHORT, Locale.US)} ${focusMonth.year}",
            usedStartCashFallback = usedFallback,
            baseAmount = baseAmount,
            totalOutflows = totalOut,
            netLeft = netLeft,
            steps = steps
        )
    }

    // ── Chart 6: Daily Cash Pulse + 7-Day Moving Average + Spend Volume ──
    fun computeCashPulse(
        rawEntries: List<Entry>,
        deduped: List<Entry>,
        startDate: LocalDate,
        endDate: LocalDate
    ): CashPulseData {
        val preEntries = rawEntries.filter { it.date < startDate.toString() }
        val preBals = FinanceEngine.computeAccountBalances(preEntries)
        var runningBal = round2((preBals["Bank"] ?: 0.0) + min(0.0, preBals["Credit Card"] ?: 0.0))

        val rawByDay = rawEntries.filter { it.date.length == 10 }.groupBy { it.date }
        val spendByDay = deduped
            .filter { (it.type == "expense" || it.type == "split") && it.date.length == 10 }
            .groupBy { it.date }

        val dailyList = mutableListOf<Triple<LocalDate, Double, Pair<Double, String>>>()
        var cursor = startDate
        var guard = 0
        while (!cursor.isAfter(endDate) && guard++ < 400) {
            val iso = cursor.toString()
            val dayRaw = rawByDay[iso].orEmpty()
            if (dayRaw.isNotEmpty()) {
                val deltaBals = FinanceEngine.computeAccountBalances(dayRaw)
                val deltaBank = deltaBals["Bank"] ?: 0.0
                val deltaCc = deltaBals["Credit Card"] ?: 0.0
                runningBal = round2(runningBal + deltaBank + deltaCc)
            }
            val dayExp = spendByDay[iso].orEmpty()
            val dSpend = round2(dayExp.sumOf { it.amount })
            val topNote = dayExp.maxByOrNull { it.amount }?.note?.take(28).orEmpty()
            dailyList.add(Triple(cursor, runningBal, dSpend to topNote))
            cursor = cursor.plusDays(1)
        }

        val avgSpend = if (dailyList.isNotEmpty()) {
            round2(dailyList.sumOf { it.third.first } / dailyList.size.toDouble())
        } else 0.0

        val points = dailyList.mapIndexed { idx, (d, bal, spPair) ->
            val windowFrom = max(0, idx - 6)
            val slice = dailyList.subList(windowFrom, idx + 1)
            val ma7 = round2(slice.sumOf { it.second } / slice.size.toDouble())
            val shortLbl = "${d.month.getDisplayName(TextStyle.SHORT, Locale.US)} ${d.dayOfMonth}"
            CashPulsePoint(
                dateIso = d.toString(),
                shortLabel = shortLbl,
                balance = bal,
                ma7 = ma7,
                daySpend = spPair.first,
                isAboveAvgSpend = spPair.first > max(avgSpend * 1.2, 50.0),
                topExpenseNote = spPair.second
            )
        }
        val startBal = points.firstOrNull()?.balance ?: 0.0
        val curBal = points.lastOrNull()?.balance ?: 0.0
        val highBal = points.maxOfOrNull { it.balance } ?: 0.0
        val lowBal = points.minOfOrNull { it.balance } ?: 0.0

        return CashPulseData(
            points = points,
            startBalance = startBal,
            highBalance = highBal,
            lowBalance = lowBal,
            currentBalance = curBal,
            deltaRs = round2(curBal - startBal),
            avgDaySpend = avgSpend
        )
    }

    // ── Chart 7a: Budget Target 270° Arc ──
    fun computeBudgetArc(
        allSpend: List<Entry>,
        deduped: List<Entry>,
        rentLedger: RentLedger?,
        monthlySavingsGoal: Double,
        focusMonth: YearMonth,
        today: LocalDate
    ): BudgetArcData {
        val mKey = focusMonth.toString()
        val spent = round2(allSpend.filter { it.date.startsWith(mKey) }.sumOf { it.amount })
        val prevMonthsTotals = (1L..3L).map { back ->
            val pk = focusMonth.minusMonths(back).toString()
            allSpend.filter { it.date.startsWith(pk) }.sumOf { it.amount }
        }.filter { it > 0.5 }
        val inc = deduped.filter { it.type == "income" && it.date.startsWith(mKey) }.sumOf { it.amount }
        val rentBase = rentLedger?.monthlyRent ?: 0.0
        val budget = round2(
            when {
                inc > 0.5 && monthlySavingsGoal > 0.5 -> max(1000.0, inc - monthlySavingsGoal)
                prevMonthsTotals.isNotEmpty() -> max(prevMonthsTotals.average(), rentBase + 10000.0)
                else -> max(spent * 1.15, max(25000.0, rentBase + 10000.0))
            }
        )
        val ratio = if (budget > 0.5) (spent / budget).toFloat().coerceIn(0f, 1.35f) else 0f
        val isCurrentMonth = focusMonth == YearMonth.from(today)
        val len = focusMonth.lengthOfMonth().coerceAtLeast(1)
        val paceMarker = if (isCurrentMonth) (today.dayOfMonth.toFloat() / len.toFloat()).coerceIn(0f, 1f) else 1f
        val daysLeft = if (isCurrentMonth) (len - today.dayOfMonth).coerceAtLeast(0) else 0
        val status = when {
            ratio > paceMarker + 0.10f || ratio > 1.0f -> "OVER"
            ratio > paceMarker -> "WARN"
            else -> "GOOD"
        }
        return BudgetArcData(
            monthLabel = focusMonth.month.getDisplayName(TextStyle.SHORT, Locale.US),
            spent = spent,
            budget = budget,
            ratio = ratio,
            paceMarkerRatio = paceMarker,
            daysLeft = daysLeft,
            status = status
        )
    }

    // ── Chart 7b: Calendar Spend Intensity Heatmap ──
    fun computeSpendHeatmap(
        allSpend: List<Entry>,
        focusMonth: YearMonth,
        today: LocalDate
    ): SpendHeatmapData {
        val mKey = focusMonth.toString()
        val byDay = allSpend.filter { it.date.startsWith(mKey) }.groupBy { it.date }
        val firstDay = focusMonth.atDay(1)
        val leadingBlank = firstDay.dayOfWeek.value - 1 // Mon=0 .. Sun=6
        val len = focusMonth.lengthOfMonth()

        val totals = (1..len).map { d ->
            val iso = focusMonth.atDay(d).toString()
            round2(byDay[iso].orEmpty().sumOf { it.amount })
        }
        val maxDay = totals.maxOrNull() ?: 0.0
        val nonZero = totals.filter { it > 0.5 }.sorted()
        val q1 = if (nonZero.isNotEmpty()) nonZero[(nonZero.size * 0.25).toInt().coerceIn(0, nonZero.lastIndex)] else 0.0
        val q2 = if (nonZero.isNotEmpty()) nonZero[(nonZero.size * 0.50).toInt().coerceIn(0, nonZero.lastIndex)] else 0.0
        val q3 = if (nonZero.isNotEmpty()) nonZero[(nonZero.size * 0.75).toInt().coerceIn(0, nonZero.lastIndex)] else 0.0

        val cells = mutableListOf<HeatmapDayCell>()
        var noSpendCount = 0
        for (d in 1..len) {
            val date = focusMonth.atDay(d)
            val iso = date.toString()
            val isFuture = date.isAfter(today)
            val spend = totals[d - 1]
            val topNote = byDay[iso].orEmpty().maxByOrNull { it.amount }?.note?.take(28).orEmpty()
            val intensity = when {
                isFuture || spend <= 0.5 -> 0
                spend <= q1 -> 1
                spend <= q2 -> 2
                spend <= q3 -> 3
                else -> 4
            }
            if (!isFuture && spend <= 0.5) noSpendCount++
            cells.add(
                HeatmapDayCell(
                    dateIso = iso,
                    dayOfMonth = d,
                    spend = spend,
                    intensity = intensity,
                    topNote = topNote,
                    isFuture = isFuture
                )
            )
        }
        return SpendHeatmapData(
            monthLabel = "${focusMonth.month.getDisplayName(TextStyle.SHORT, Locale.US)} ${focusMonth.year}",
            yearMonth = mKey,
            leadingBlankDays = leadingBlank,
            days = cells,
            noSpendDays = noSpendCount,
            maxDaySpend = round2(maxDay)
        )
    }

    // ── Hashing, AI Summary JSON, Offline Fallback & Strict Parser ──

    fun computeDataHash(data: ChartsDashboardData): String {
        val raw = buildString {
            append(data.timeframe.key).append('|')
            append(data.startDate).append('|').append(data.endDate).append('|')
            append(round(data.spendingMix.totalSpend).toLong()).append('|')
            data.spendingMix.slices.forEach { append(it.label).append(':').append(round(it.amount).toLong()).append(',') }
            append('|').append(round(data.monthlyRings.thisMonth.centerSpend).toLong())
            append('|').append(round(data.cashflowTrend.totalIncome).toLong()).append(':').append(round(data.cashflowTrend.totalSpend).toLong())
            append('|').append(round(data.weekdayRhythm.grandTotal).toLong())
            append('|').append(round(data.waterfall.netLeft).toLong())
            append('|').append(round(data.cashPulse.currentBalance).toLong())
            append('|').append(round(data.budgetArc.spent).toLong()).append(':').append(round(data.budgetArc.budget).toLong())
            append('|').append(data.spendHeatmap.noSpendDays).append(':').append(round(data.spendHeatmap.maxDaySpend).toLong())
        }
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            md.digest(raw.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }
        } catch (ignored: Exception) {
            raw.hashCode().toUInt().toString(16)
        }
    }

    fun toAiSummaryJson(data: ChartsDashboardData): String {
        val root = JsonObject()
        root.addProperty("timeframe", data.timeframe.label)
        root.addProperty("range", "${data.startDate} to ${data.endDate}")

        root.add("mix", JsonObject().apply {
            addProperty("total", round(data.spendingMix.totalSpend).toLong())
            add("top", JsonArray().apply {
                data.spendingMix.slices.forEach { s ->
                    add(JsonObject().apply {
                        addProperty("cat", s.label)
                        addProperty("rs", round(s.amount).toLong())
                        addProperty("pct", s.pct)
                    })
                }
            })
        })
        root.add("rings", JsonObject().apply {
            addProperty("thisMoSpend", round(data.monthlyRings.thisMonth.centerSpend).toLong())
            addProperty("lastMoSpend", round(data.monthlyRings.lastMonth.centerSpend).toLong())
            add("items", JsonArray().apply {
                data.monthlyRings.thisMonth.rings.forEach { r ->
                    add(JsonObject().apply {
                        addProperty("label", r.label)
                        addProperty("pct", r.pct)
                        addProperty("rs", round(r.valueRs).toLong())
                    })
                }
            })
        })
        root.add("trend", JsonObject().apply {
            addProperty("income6m", round(data.cashflowTrend.totalIncome).toLong())
            addProperty("spend6m", round(data.cashflowTrend.totalSpend).toLong())
            addProperty("net6m", round(data.cashflowTrend.netSaved).toLong())
            addProperty("savingsRatePct", data.cashflowTrend.savingsRatePct)
            data.cashflowTrend.deltaPtsVsPrior?.let { addProperty("deltaPts", it) }
        })
        val peakDay = data.weekdayRhythm.days.maxByOrNull { it.total }
        root.add("rhythm", JsonObject().apply {
            addProperty("peakDay", peakDay?.dayFull.orEmpty())
            addProperty("peakRs", round(peakDay?.total ?: 0.0).toLong())
            addProperty("everyday", round(data.weekdayRhythm.totalEveryday).toLong())
            addProperty("eatingOut", round(data.weekdayRhythm.totalEatingOut).toLong())
            addProperty("fixedOther", round(data.weekdayRhythm.totalFixedOther).toLong())
        })
        root.add("waterfall", JsonObject().apply {
            addProperty("base", round(data.waterfall.baseAmount).toLong())
            addProperty("outflows", round(data.waterfall.totalOutflows).toLong())
            addProperty("netLeft", round(data.waterfall.netLeft).toLong())
            addProperty("usedStartCashFallback", data.waterfall.usedStartCashFallback)
        })
        root.add("pulse", JsonObject().apply {
            addProperty("start", round(data.cashPulse.startBalance).toLong())
            addProperty("now", round(data.cashPulse.currentBalance).toLong())
            addProperty("delta", round(data.cashPulse.deltaRs).toLong())
            addProperty("low", round(data.cashPulse.lowBalance).toLong())
            addProperty("high", round(data.cashPulse.highBalance).toLong())
        })
        root.add("budget", JsonObject().apply {
            addProperty("spent", round(data.budgetArc.spent).toLong())
            addProperty("budget", round(data.budgetArc.budget).toLong())
            addProperty("status", data.budgetArc.status)
            addProperty("daysLeft", data.budgetArc.daysLeft)
        })
        val spikeDay = data.spendHeatmap.days.maxByOrNull { it.spend }
        root.add("heatmap", JsonObject().apply {
            addProperty("noSpendDays", data.spendHeatmap.noSpendDays)
            addProperty("maxDayDate", spikeDay?.dateIso.orEmpty())
            addProperty("maxDayRs", round(spikeDay?.spend ?: 0.0).toLong())
            addProperty("maxDayNote", spikeDay?.topNote.orEmpty())
        })
        return root.toString()
    }

    fun buildOfflineChartCaptions(data: ChartsDashboardData): ChartAiAnnotations {
        val topSlice = data.spendingMix.slices.firstOrNull()
        val mixCap = if (topSlice != null) {
            "${topSlice.label} leads at ${topSlice.pct}% (${formatCompactRs(topSlice.amount)})."
        } else "No spending logged in this range yet."

        val ringsThis = data.monthlyRings.thisMonth
        val overRing = ringsThis.rings.firstOrNull { it.pct >= 90 } ?: ringsThis.rings.firstOrNull()
        val ringsCap = if (overRing != null) {
            "${overRing.label} is at ${overRing.pct}% of its monthly mark."
        } else "Log expenses to fill your monthly rings."

        val trendCap = if (data.cashflowTrend.totalIncome > 0.5) {
            "Kept ${String.format(Locale.US, "%.1f", data.cashflowTrend.savingsRatePct)}% of income over 6 months."
        } else "Add income entries to track how much you keep."

        val peakDay = data.weekdayRhythm.days.maxByOrNull { it.total }
        val rhythmCap = if (peakDay != null && peakDay.total > 0.5) {
            "${peakDay.dayFull} is your heaviest day (${formatCompactRs(peakDay.total)})."
        } else "Weekday patterns appear once you log spending."

        val wfCap = if (data.waterfall.netLeft >= 0.0) {
            "${formatCompactRs(data.waterfall.netLeft)} left after ${formatCompactRs(data.waterfall.totalOutflows)} spent."
        } else "Spent ${formatCompactRs(abs(data.waterfall.netLeft))} more than started."

        val pulseCap = if (data.cashPulse.deltaRs >= 0.0) {
            "Balance is up ${formatCompactRs(data.cashPulse.deltaRs)} since ${data.startDate.takeLast(5)}."
        } else "Balance dipped ${formatCompactRs(abs(data.cashPulse.deltaRs))} over this window."

        val budgetCap = when (data.budgetArc.status) {
            "OVER" -> "Spending is running ahead of today's calendar pace."
            "WARN" -> "Slightly ahead of pace with ${data.budgetArc.daysLeft}d left."
            else -> "Comfortably on pace with ${data.budgetArc.daysLeft}d left."
        }

        val spike = data.spendHeatmap.days.maxByOrNull { it.spend }
        val heatCap = if (data.spendHeatmap.noSpendDays > 0) {
            "${data.spendHeatmap.noSpendDays} no-spend days logged this month."
        } else if (spike != null && spike.spend > 0.5) {
            "Biggest day: ${spike.dateIso.takeLast(2)} at ${formatCompactRs(spike.spend)}."
        } else "Every zero-spend day lights up on this calendar."

        val spotlight = when {
            topSlice != null && topSlice.pct >= 40 ->
                "${topSlice.label} takes ${topSlice.pct}% (${formatCompactRs(topSlice.amount)}) of your ${data.timeframe.label.lowercase()} spend."
            data.budgetArc.status == "OVER" ->
                "Pace check: ${formatCompactRs(data.budgetArc.spent)} spent with ${data.budgetArc.daysLeft} days left in ${data.budgetArc.monthLabel}."
            data.spendHeatmap.noSpendDays >= 5 ->
                "Strong streak: ${data.spendHeatmap.noSpendDays} zero-spend days in ${data.spendHeatmap.monthLabel}."
            else -> mixCap
        }

        return ChartAiAnnotations(
            spotlight = spotlight.take(120),
            captions = mapOf(
                "mix" to mixCap.take(95),
                "rings" to ringsCap.take(95),
                "trend" to trendCap.take(95),
                "rhythm" to rhythmCap.take(95),
                "waterfall" to wfCap.take(95),
                "pulse" to pulseCap.take(95),
                "budget" to budgetCap.take(95),
                "heatmap" to heatCap.take(95)
            ),
            highlightDate = spike?.takeIf { it.spend > 0.5 }?.dateIso,
            highlightReason = spike?.takeIf { it.spend > 0.5 }?.topNote?.takeIf { it.isNotBlank() },
            generatedAt = Instant.now().toString(),
            modelUsed = "local-math",
            dataHash = data.dataHash,
            isOfflineFallback = true
        )
    }

    fun sanitizePlainEnglish(text: String): String {
        var clean = text.trim()
        for (term in BANNED_CA_JARGON) {
            if (clean.contains(term, ignoreCase = true)) {
                return ""
            }
        }
        return clean.replace(Regex("\\s+"), " ").take(120)
    }

    fun parseChartAiResponse(
        rawJson: String,
        data: ChartsDashboardData,
        modelUsed: String
    ): ChartAiAnnotations? {
        val obj = AiTakeoverEngine.parseJsonObjSafe(rawJson) ?: return null
        val fallback = buildOfflineChartCaptions(data)
        val spotlightRaw = obj.get("spotlight")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val spotlight = sanitizePlainEnglish(spotlightRaw).ifBlank { fallback.spotlight }
        val capsObj = obj.getAsJsonObject("captions") ?: return null
        val mergedCaps = LinkedHashMap<String, String>()
        for (key in CAPTION_KEYS) {
            val rawCap = capsObj.get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val cleanCap = sanitizePlainEnglish(rawCap).take(95)
            mergedCaps[key] = cleanCap.ifBlank { fallback.captions[key].orEmpty() }
        }
        val hDate = obj.get("highlightDate")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.length == 10 }
        val hReason = obj.get("highlightReason")?.takeIf { !it.isJsonNull }?.asString?.let { sanitizePlainEnglish(it) }?.takeIf { it.isNotBlank() }
        return ChartAiAnnotations(
            spotlight = spotlight,
            captions = mergedCaps,
            highlightDate = hDate ?: fallback.highlightDate,
            highlightReason = hReason ?: fallback.highlightReason,
            generatedAt = Instant.now().toString(),
            modelUsed = modelUsed,
            dataHash = data.dataHash,
            isOfflineFallback = false
        )
    }

    fun buildGeminiResponseSchema(): JsonObject = JsonObject().apply {
        addProperty("type", "OBJECT")
        add("properties", JsonObject().apply {
            add("spotlight", JsonObject().apply { addProperty("type", "STRING") })
            add("captions", JsonObject().apply {
                addProperty("type", "OBJECT")
                add("properties", JsonObject().apply {
                    CAPTION_KEYS.forEach { k ->
                        add(k, JsonObject().apply { addProperty("type", "STRING") })
                    }
                })
                add("required", JsonArray().apply { CAPTION_KEYS.forEach { add(it) } })
            })
            add("highlightDate", JsonObject().apply { addProperty("type", "STRING") })
            add("highlightReason", JsonObject().apply { addProperty("type", "STRING") })
        })
        add("required", JsonArray().apply { add("spotlight"); add("captions") })
    }
}
