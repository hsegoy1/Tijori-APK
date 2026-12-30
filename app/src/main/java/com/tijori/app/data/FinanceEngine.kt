package com.tijori.app.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

data class ChartBarPoint(
    val label: String,
    val detailLabel: String,
    val amount: Double,
    val datePrefix: String
)

object FinanceEngine {

    fun splitGroupKey(e: Entry): String {
        if (!e.splitGroupId.isNullOrBlank()) return e.splitGroupId
        return "${e.date}|${e.account}|${e.category}|${e.subcategory}|${e.totalAmount ?: 0.0}|${e.amount}"
    }

    fun dedupeSplitGroups(list: List<Entry>): List<Entry> {
        val seen = HashSet<String>()
        return list.filter { e ->
            if (e.type != "split") true
            else seen.add(splitGroupKey(e))
        }
    }

    fun sumExpenseLike(list: List<Entry>): Double {
        return dedupeSplitGroups(list)
            .filter { it.type == "expense" || it.type == "split" }
            .sumOf { it.amount }
    }

    fun computeAccountBalances(entries: List<Entry>): Map<String, Double> {
        val balances = mutableMapOf("Bank" to 0.0, "Cash" to 0.0, AtmCashEngine.ACCOUNT_ATM_CASH to 0.0, "Credit Card" to 0.0)
        val seenSplits = HashSet<String>()
        for (e in entries) {
            val amt = e.amount
            when (e.type) {
                "expense" -> balances[e.account] = (balances[e.account] ?: 0.0) - amt
                "income" -> balances[e.account] = (balances[e.account] ?: 0.0) + amt
                "collect" -> balances[e.account] = (balances[e.account] ?: 0.0) + amt
                "lending" -> balances[e.account] = (balances[e.account] ?: 0.0) - amt
                "split" -> {
                    val key = splitGroupKey(e)
                    if (seenSplits.add(key)) {
                        val total = e.totalAmount ?: amt
                        balances[e.account] = (balances[e.account] ?: 0.0) - total
                    }
                }
                "cc_payment" -> {
                    balances[e.account] = (balances[e.account] ?: 0.0) - amt
                    balances["Credit Card"] = (balances["Credit Card"] ?: 0.0) + amt
                }
                AtmCashEngine.TYPE_ATM_WITHDRAWAL -> {
                    balances[e.account] = (balances[e.account] ?: 0.0) - amt
                    balances[AtmCashEngine.ACCOUNT_ATM_CASH] = (balances[AtmCashEngine.ACCOUNT_ATM_CASH] ?: 0.0) + amt
                }
                "adjustment" -> balances[e.account] = (balances[e.account] ?: 0.0) + amt
            }
        }
        return balances
    }

    fun computeRawBalances(entries: List<Entry>): Pair<Double, Double> {
        val bals = computeAccountBalances(entries)
        return (bals["Bank"] ?: 0.0) to (bals["Credit Card"] ?: 0.0)
    }

    fun computeUnpaidCcItems(entries: List<Entry>): List<UnpaidCcItem> = getUnpaidCcItems(entries)

    fun computeFreeCash(bank: Double, cardOutstanding: Double, unpaidRent: Double): Double {
        return round((bank - cardOutstanding - unpaidRent) * 100.0) / 100.0
    }

    fun computeCashStillToLeave(cardOutstanding: Double, unpaidRent: Double): Double {
        return round((cardOutstanding + unpaidRent) * 100.0) / 100.0
    }

    fun weekdayName(isoDate: String): String {
        return try {
            LocalDate.parse(isoDate).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)
        } catch (ignored: Exception) {
            ""
        }
    }

    fun weekdayShort(isoDate: String): String {
        return try {
            LocalDate.parse(isoDate).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)
        } catch (ignored: Exception) {
            ""
        }
    }

    fun computeMedian(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    fun computeSummary(
        entries: List<Entry>,
        rentLedger: RentLedger? = null,
        today: LocalDate = LocalDate.now()
    ): BalancesSummary {
        val bals = computeAccountBalances(entries)
        val bank = bals["Bank"] ?: 0.0
        val ccRaw = bals["Credit Card"] ?: 0.0
        val ccDue = if (ccRaw < -0.5) round(abs(ccRaw) * 100.0) / 100.0 else 0.0
        val unpaidRent = if (rentLedger != null) {
            round(NepaliCalendar.rentRemainingMonths(rentLedger, entries, today).sumOf { it.remaining } * 100.0) / 100.0
        } else 0.0
        val trueLiquid = round((bank - ccDue) * 100.0) / 100.0
        val freeCash = computeFreeCash(bank, ccDue, unpaidRent)
        val cashStillToLeave = computeCashStillToLeave(ccDue, unpaidRent)

        val curYm = today.toString().take(7)
        val dom = today.dayOfMonth

        val monthEntries = entries.filter { it.date.startsWith(curYm) && it.date <= today.toString() }
        val monthSpend = sumExpenseLike(monthEntries)
        val monthIncome = monthEntries.filter { it.type == "income" }.sumOf { it.amount }

        val monthlyBaseline = computeBaseline(entries, "monthly", today)
        val prevSameDaySpend = monthlyBaseline.comparableBaseline ?: 0.0

        val people = computePeopleSummaries(entries)
        val owedTotal = people.sumOf { max(0.0, it.balance) }
        val dailyAvg = if (dom > 0) monthSpend / dom else 0.0

        return BalancesSummary(
            bank = bank,
            ccDue = ccDue,
            trueLiquid = trueLiquid,
            unpaidRent = unpaidRent,
            freeCash = freeCash,
            cashStillToLeave = cashStillToLeave,
            monthSpend = monthSpend,
            monthIncome = monthIncome,
            owedTotal = owedTotal,
            dailyAvgThisMonth = dailyAvg,
            prevMonthSameDaySpend = prevSameDaySpend,
            prevMonthBaselineValid = monthlyBaseline.baselineValid
        )
    }

    private val FIXED_BILL_SUBCATS = setOf("Internet/Mobile", "Internet and mobile", "Electricity", "Utilities", "Water", "Gas", "Gym", "Fitness")

    private fun isFixedOrRentExpense(e: Entry): Boolean {
        if (CategoryEngine.isRentEntry(e)) return true
        if (e.subcategory in FIXED_BILL_SUBCATS) return true
        if (e.categoryId in setOf("home_bills.utilities", "home_bills.internet_mobile", "health.fitness")) return true
        return false
    }

    /**
     * Deterministic month-end spend forecast:
     *   month_spend_forecast = spent_so_far + known_fixed_still_to_occur + median_daily_variable * days_left
     *   cash_still_to_leave  = card_outstanding + unpaid_rent (NEVER added to spend)
     *   runway_months        = free / median(monthly_spend of last 3 complete months)
     */
    fun computeMonthForecast(
        entries: List<Entry>,
        rentLedger: RentLedger? = null,
        today: LocalDate = LocalDate.now()
    ): MonthForecast {
        val deduped = dedupeSplitGroups(entries)
        val expenses = deduped.filter { it.type == "expense" || it.type == "split" }
        val curYm = today.toString().take(7)
        val todayStr = today.toString()
        val mStart = today.withDayOfMonth(1)
        val dom = today.dayOfMonth
        val daysLeft = (today.lengthOfMonth() - dom).coerceAtLeast(0)

        val bals = computeAccountBalances(entries)
        val bank = bals["Bank"] ?: 0.0
        val ccRaw = bals["Credit Card"] ?: 0.0
        val cardOutstanding = if (ccRaw < -0.5) round(abs(ccRaw) * 100.0) / 100.0 else 0.0
        val unpaidRent = if (rentLedger != null) {
            round(NepaliCalendar.rentRemainingMonths(rentLedger, entries, today).sumOf { it.remaining } * 100.0) / 100.0
        } else 0.0
        val freeCash = computeFreeCash(bank, cardOutstanding, unpaidRent)
        val cashStillToLeave = computeCashStillToLeave(cardOutstanding, unpaidRent)

        val curMonthExp = expenses.filter { it.date.startsWith(curYm) && it.date <= todayStr }
        val spentSoFar = round(curMonthExp.sumOf { it.amount } * 100.0) / 100.0

        // Known recurring NON-RENT fixed bills that occurred in >= 3 distinct prior months and not yet this month
        val priorExp = expenses.filter { it.date < mStart.toString() }
        val curPaidSubcats = curMonthExp.map { it.subcategory }.toSet()
        var knownFixedStillToOccur = 0.0
        for (sub in FIXED_BILL_SUBCATS) {
            if (sub in curPaidSubcats) continue
            val byMonth = priorExp.filter { it.subcategory == sub }
                .groupBy { it.date.take(7) }
                .mapValues { (_, l) -> l.sumOf { it.amount } }
            if (byMonth.size >= 3) {
                knownFixedStillToOccur += computeMedian(byMonth.values.toList())
            }
        }
        knownFixedStillToOccur = round(knownFixedStillToOccur * 100.0) / 100.0

        // Median daily variable spend across elapsed days (excluding fixed & rent)
        val variableByDay = expenses.filter { !isFixedOrRentExpense(it) }
            .groupBy { it.date }
            .mapValues { (_, l) -> l.sumOf { it.amount } }

        val earliestDate = expenses.minOfOrNull { it.date }
        val sampleDays: List<Double> = if (dom >= 5 || earliestDate == null || earliestDate > today.minusDays(29).toString()) {
            (0 until dom).map { offset ->
                variableByDay[mStart.plusDays(offset.toLong()).toString()] ?: 0.0
            }
        } else {
            (0..29).map { offset ->
                variableByDay[today.minusDays(offset.toLong()).toString()] ?: 0.0
            }
        }
        val medianDailyVariable = round(computeMedian(sampleDays) * 100.0) / 100.0
        val expectedMonthSpend = round((spentSoFar + knownFixedStillToOccur + medianDailyVariable * daysLeft) * 100.0) / 100.0

        // Runway: free / median(last 3 COMPLETE months)
        val m3Start = today.minusMonths(3).withDayOfMonth(1).toString()
        val complete3Spends = (1L..3L).map { back ->
            val ym = today.minusMonths(back).toString().take(7)
            expenses.filter { it.date.startsWith(ym) }.sumOf { it.amount }
        }
        val runwayMonths = if (earliestDate != null && earliestDate <= m3Start && complete3Spends.all { it > 0.0 }) {
            val medMonthly = computeMedian(complete3Spends)
            if (medMonthly > 0.0) round((freeCash / medMonthly) * 10.0) / 10.0 else null
        } else null

        val rationale = "Spent ${fmtRs(spentSoFar)} so far + median ${fmtRs(medianDailyVariable)}/day × ${daysLeft}d left" +
            (if (knownFixedStillToOccur > 0.5) " + ${fmtRs(knownFixedStillToOccur)} recurring bills" else "")

        return MonthForecast(
            spentSoFar = spentSoFar,
            knownFixedStillToOccur = knownFixedStillToOccur,
            medianDailyVariable = medianDailyVariable,
            daysLeft = daysLeft,
            expectedMonthSpend = expectedMonthSpend,
            cashStillToLeave = cashStillToLeave,
            runwayMonths = runwayMonths,
            rationale = rationale
        )
    }

    /**
     * Strict window-scoped baseline check. Hides comparisons whenever historical logging is incomplete.
     */
    fun computeBaseline(
        entries: List<Entry>,
        periodType: String,
        today: LocalDate = LocalDate.now()
    ): BaselineWindowResult {
        val deduped = dedupeSplitGroups(entries)
        val expenses = deduped.filter { it.type == "expense" || it.type == "split" }
        val todayStr = today.toString()
        val earliestDate = expenses.minOfOrNull { it.date }

        return when (periodType) {
            "weekly" -> {
                val start = today.minusDays(6).toString()
                val baseStart = today.minusDays(13).toString()
                val baseEnd = today.minusDays(7).toString()
                val periodSpend = expenses.filter { it.date in start..todayStr }.sumOf { it.amount }
                val baseExp = expenses.filter { it.date in baseStart..baseEnd }
                val baseDaysLogged = baseExp.map { it.date }.toSet().size
                val valid = earliestDate != null && earliestDate <= baseStart && baseDaysLogged >= 2 && baseExp.sumOf { it.amount } > 1.0
                val baseVal = if (valid) round(baseExp.sumOf { it.amount } * 100.0) / 100.0 else null
                val delta = if (baseVal != null && baseVal > 1.0) round(((periodSpend - baseVal) / baseVal) * 100.0).toInt() else null
                BaselineWindowResult(
                    window = "7d:$start..$todayStr",
                    baselineWindow = "7d:$baseStart..$baseEnd",
                    periodSpend = periodSpend,
                    comparableBaseline = baseVal,
                    deltaPct = delta,
                    baselineValid = valid,
                    invalidReason = if (valid) "" else "Incomplete prior week history"
                )
            }
            "monthly" -> {
                val mStart = today.withDayOfMonth(1)
                val prevM = today.minusMonths(1)
                val prevStart = prevM.withDayOfMonth(1)
                val prevEnd = prevM.withDayOfMonth(kotlin.math.min(today.dayOfMonth, prevM.lengthOfMonth()))
                val periodSpend = expenses.filter { it.date in mStart.toString()..todayStr }.sumOf { it.amount }
                val baseExp = expenses.filter { it.date in prevStart.toString()..prevEnd.toString() }
                val baseDaysLogged = baseExp.map { it.date }.toSet().size
                val minDaysRequired = kotlin.math.min(4, max(2, today.dayOfMonth / 4))
                val baseSum = baseExp.sumOf { it.amount }
                val valid = earliestDate != null && earliestDate <= prevStart.toString() && baseDaysLogged >= minDaysRequired && baseSum > 1.0
                val baseVal = if (valid) round(baseSum * 100.0) / 100.0 else null
                val delta = if (baseVal != null && baseVal > 1.0) round(((periodSpend - baseVal) / baseVal) * 100.0).toInt() else null
                BaselineWindowResult(
                    window = "mtd:${mStart}..$todayStr",
                    baselineWindow = "prev_mtd:${prevStart}..$prevEnd",
                    periodSpend = periodSpend,
                    comparableBaseline = baseVal,
                    deltaPct = delta,
                    baselineValid = valid,
                    invalidReason = if (valid) "" else "Incomplete previous month history"
                )
            }
            else -> {
                val baseStart = today.minusDays(30).toString()
                val baseEnd = today.minusDays(1).toString()
                val periodSpend = expenses.filter { it.date == todayStr }.sumOf { it.amount }
                val baseExp = expenses.filter { it.date in baseStart..baseEnd }
                val baseDaysLogged = baseExp.map { it.date }.toSet().size
                val valid = earliestDate != null && earliestDate <= today.minusDays(14).toString() && baseDaysLogged >= 7
                val baseVal = if (valid) round((baseExp.sumOf { it.amount } / 30.0) * 100.0) / 100.0 else null
                val delta = if (baseVal != null && baseVal > 1.0) round(((periodSpend - baseVal) / baseVal) * 100.0).toInt() else null
                BaselineWindowResult(
                    window = "date:$todayStr",
                    baselineWindow = "30d:$baseStart..$baseEnd",
                    periodSpend = periodSpend,
                    comparableBaseline = baseVal,
                    deltaPct = delta,
                    baselineValid = valid,
                    invalidReason = if (valid) "" else "Under 14 days of history"
                )
            }
        }
    }

    /**
     * Exact DayOfWeek spend aggregation (Monday..Sunday) supplied by Kotlin so weekdays are never guessed.
     */
    fun computeWeekdayStats(
        entries: List<Entry>,
        windowStart: LocalDate,
        windowEnd: LocalDate
    ): List<WeekdaySpendStat> {
        val deduped = dedupeSplitGroups(entries).filter {
            (it.type == "expense" || it.type == "split") &&
                it.date >= windowStart.toString() && it.date <= windowEnd.toString()
        }
        val byDate = deduped.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amount } }
        val totals = LinkedHashMap<DayOfWeek, Double>()
        val counts = LinkedHashMap<DayOfWeek, Int>()
        for (dow in DayOfWeek.values()) {
            totals[dow] = 0.0
            counts[dow] = 0
        }
        var d = windowStart
        while (!d.isAfter(windowEnd)) {
            totals[d.dayOfWeek] = (totals[d.dayOfWeek] ?: 0.0) + (byDate[d.toString()] ?: 0.0)
            counts[d.dayOfWeek] = (counts[d.dayOfWeek] ?: 0) + 1
            d = d.plusDays(1)
        }
        return DayOfWeek.values().map { dow ->
            val tot = round((totals[dow] ?: 0.0) * 100.0) / 100.0
            val cnt = counts[dow] ?: 0
            val avg = if (cnt > 0) round((tot / cnt) * 100.0) / 100.0 else 0.0
            WeekdaySpendStat(
                dayOfWeek = dow.getDisplayName(TextStyle.FULL, Locale.US),
                totalSpend = tot,
                dayCount = cnt,
                averageSpend = avg
            )
        }
    }

    /**
     * Repeat candidates strictly requiring >= minCount occurrences (default 3) so 1-off purchases never become swaps.
     */
    fun computeRepeatCandidates(
        entries: List<Entry>,
        windowStart: LocalDate,
        windowEnd: LocalDate,
        minCount: Int = 3
    ): List<Triple<String, Int, Double>> {
        val deduped = dedupeSplitGroups(entries).filter {
            (it.type == "expense" || it.type == "split") &&
                it.date >= windowStart.toString() && it.date <= windowEnd.toString() &&
                it.note.isNotBlank()
        }
        return deduped.groupBy { it.note.trim().lowercase(Locale.US) }
            .map { (_, list) -> Triple(list.first().note.trim(), list.size, round(list.sumOf { it.amount } * 100.0) / 100.0) }
            .filter { it.second >= minCount }
            .sortedByDescending { it.third }
    }

    /**
     * Single source of truth for Stage 1 correctness across Daily, Weekly, and Monthly windows.
     */
    fun computePeriodCorrectness(
        periodType: String,
        entries: List<Entry>,
        rentLedger: RentLedger?,
        today: LocalDate = LocalDate.now()
    ): PeriodCorrectnessPacket {
        val todayStr = today.toString()
        val startDate = when (periodType) {
            "weekly" -> today.minusDays(6)
            "monthly" -> today.withDayOfMonth(1)
            else -> today
        }
        val deduped = dedupeSplitGroups(entries)
        val periodTxns = deduped.filter { it.date >= startDate.toString() && it.date <= todayStr }
        val periodExp = periodTxns.filter { it.type == "expense" || it.type == "split" }
        val periodSpend = round(periodExp.sumOf { it.amount } * 100.0) / 100.0
        val periodIncome = round(periodTxns.filter { it.type == "income" }.sumOf { it.amount } * 100.0) / 100.0

        // Strict window isolation: food counts NEVER leak outside the active period window!
        val homeFood = periodExp.filter { CategoryEngine.isHomeFood(it) }
        val outFood = periodExp.filter { CategoryEngine.isEatingOut(it) }

        val summary = computeSummary(entries, rentLedger, today)
        val baseline = computeBaseline(entries, periodType, today)
        val forecast = computeMonthForecast(entries, rentLedger, today)

        val wkWindowStart = if (periodType == "monthly") startDate else today.minusDays(29)
        val weekdayStats = computeWeekdayStats(entries, wkWindowStart, today)
        val peakWeekday = weekdayStats.filter { it.totalSpend > 0.0 }.maxByOrNull { it.averageSpend }

        val repeatWindowStart = when (periodType) {
            "weekly" -> today.minusDays(6)
            "monthly" -> today.withDayOfMonth(1)
            else -> today.minusDays(29)
        }
        val repeats = computeRepeatCandidates(entries, repeatWindowStart, today, minCount = 3)

        return PeriodCorrectnessPacket(
            periodType = periodType,
            periodWindow = baseline.window,
            todayIso = todayStr,
            todayWeekday = weekdayName(todayStr),
            bank = summary.bank,
            cardOutstanding = summary.ccDue,
            unpaidRent = summary.unpaidRent,
            freeCash = summary.freeCash,
            cashStillToLeave = summary.cashStillToLeave,
            owedToUser = summary.owedTotal,
            periodSpend = periodSpend,
            periodIncome = periodIncome,
            homeFoodSpend = round(homeFood.sumOf { it.amount } * 100.0) / 100.0,
            homeFoodCount = homeFood.size,
            outsideFoodSpend = round(outFood.sumOf { it.amount } * 100.0) / 100.0,
            outsideFoodCount = outFood.size,
            baseline = baseline,
            forecast = forecast,
            weekdayStats = weekdayStats,
            peakWeekday = peakWeekday,
            repeatCandidates3Plus = repeats
        )
    }

    fun getUnpaidCcItems(entries: List<Entry>): List<UnpaidCcItem> {
        val deduped = dedupeSplitGroups(entries)
        val charges = mutableListOf<UnpaidCcItem>()
        var settledPool = 0.0

        for (e in deduped) {
            if (e.type == "cc_payment") {
                settledPool += e.amount
                continue
            }
            if (e.account != "Credit Card") continue
            when (e.type) {
                "expense" -> charges.add(UnpaidCcItem(e.id, e.date, e.note.ifBlank { e.category }, e.category, e.amount))
                "split" -> charges.add(UnpaidCcItem(e.id, e.date, e.note.ifBlank { e.category }, e.category, e.totalAmount ?: e.amount))
                "lending" -> charges.add(UnpaidCcItem(e.id, e.date, e.note.ifBlank { "Lent to ${e.person}" }, "Lending", e.amount))
                "income", "collect" -> settledPool += e.amount
                "adjustment" -> {
                    if (e.amount > 0) settledPool += e.amount
                    else charges.add(UnpaidCcItem(e.id, e.date, e.note.ifBlank { "CC Adjustment" }, "Adjustment", abs(e.amount)))
                }
            }
        }
        charges.sortWith(compareBy<UnpaidCcItem> { it.date }.thenBy { it.id.toLongOrNull() ?: 0L })
        val unpaid = mutableListOf<UnpaidCcItem>()
        for (item in charges) {
            when {
                settledPool >= item.amount - 0.01 -> settledPool -= item.amount
                settledPool > 0.01 -> {
                    val rem = round((item.amount - settledPool) * 100.0) / 100.0
                    settledPool = 0.0
                    unpaid.add(item.copy(amount = rem, originalAmount = item.amount, partial = true))
                }
                else -> unpaid.add(item)
            }
        }
        return unpaid.reversed()
    }

    fun computePeopleSummaries(entries: List<Entry>): List<PersonSummary> {
        val map = mutableMapOf<String, MutableList<PersonTxn>>()
        val lastDates = mutableMapOf<String, String>()
        val balances = mutableMapOf<String, Double>()

        for (e in entries) {
            val person = e.person.trim()
            if (person.isBlank() || e.type !in listOf("lending", "collect", "split")) continue
            val (amt, label) = when (e.type) {
                "lending" -> e.amount to "Lent"
                "collect" -> -e.amount to "Collected"
                else -> (e.personShare ?: 0.0) to "Split share"
            }
            balances[person] = (balances[person] ?: 0.0) + amt
            val prevDate = lastDates[person]
            if (prevDate == null || e.date > prevDate) lastDates[person] = e.date
            map.getOrPut(person) { mutableListOf() }.add(
                PersonTxn(id = e.id, date = e.date, label = label, amount = amt, note = e.note)
            )
        }

        return map.entries.map { (name, rawTxns) ->
            val sortedDesc = rawTxns.sortedWith(
                compareByDescending<PersonTxn> { it.date }.thenByDescending { it.id.toLongOrNull() ?: 0L }
            )
            val bal = balances[name] ?: 0.0
            val (active, archived) = if (bal > 0.5) computePersonFifo(sortedDesc) else (sortedDesc to 0)
            PersonSummary(
                name = name,
                balance = bal,
                lastDate = lastDates[name] ?: "",
                allTxns = sortedDesc,
                activeTxns = active,
                archivedCount = archived
            )
        }.sortedByDescending { abs(it.balance) }
    }

    private fun computePersonFifo(txnsDesc: List<PersonTxn>): Pair<List<PersonTxn>, Int> {
        val chrono = txnsDesc.reversed()
        var pool = chrono.filter { it.amount < 0 }.sumOf { abs(it.amount) }
        val paymentCount = chrono.count { it.amount < 0 }
        val activeChrono = mutableListOf<PersonTxn>()
        var settledCharges = 0

        for (t in chrono) {
            if (t.amount < 0) continue
            val charge = t.amount
            when {
                pool >= charge - 0.01 -> {
                    pool -= charge
                    settledCharges++
                }
                pool > 0.01 -> {
                    val rem = round((charge - pool) * 100.0) / 100.0
                    pool = 0.0
                    activeChrono.add(t.copy(amount = rem, originalAmount = charge, isPartialRem = true))
                }
                else -> activeChrono.add(t)
            }
        }
        return activeChrono.reversed() to (settledCharges + paymentCount)
    }

    fun computeTopHabits(entries: List<Entry>, limit: Int = 6): List<HabitChip> {
        val exp = dedupeSplitGroups(entries).filter {
            it.type == "expense" && it.note.isNotBlank() && it.note != "—" &&
                !it.note.contains("rent", ignoreCase = true) && it.note.length <= 26
        }
        val grouped = exp.groupBy { it.note.trim().lowercase(Locale.US) }
        return grouped.values
            .filter { it.size >= 2 }
            .map { list ->
                val latest = list.maxByOrNull { it.date }!!
                val sortedAmts = list.map { it.amount }.sorted()
                val median = round(sortedAmts[sortedAmts.size / 2])
                HabitChip(
                    note = latest.note.trim(),
                    amount = median,
                    category = latest.category,
                    subcategory = latest.subcategory,
                    account = if (latest.account == "Credit Card") "Credit Card" else "Bank",
                    count = list.size
                )
            }
            .sortedWith(compareByDescending<HabitChip> { it.count }.thenByDescending { it.amount })
            .take(limit)
    }

    fun getKnownPeople(entries: List<Entry>): List<String> {
        return entries.mapNotNull { it.person.trim().takeIf { p -> p.isNotBlank() } }
            .distinct()
            .sorted()
    }

    fun buildChartSeries(entries: List<Entry>, range: String): List<ChartBarPoint> {
        val exp = dedupeSplitGroups(entries).filter { it.type == "expense" || it.type == "split" }
        val today = LocalDate.now()
        val fmtDay = DateTimeFormatter.ofPattern("EEE", Locale.US)
        val fmtDayFull = DateTimeFormatter.ofPattern("MMM d · EEE", Locale.US)
        val fmtMon = DateTimeFormatter.ofPattern("MMM", Locale.US)
        val fmtMonFull = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

        return when (range) {
            "W" -> {
                (6 downTo 0).map { ago ->
                    val d = today.minusDays(ago.toLong())
                    val iso = d.toString()
                    val amt = exp.filter { it.date == iso }.sumOf { it.amount }
                    ChartBarPoint(d.format(fmtDay), d.format(fmtDayFull), amt, iso)
                }
            }
            "6M" -> {
                (5 downTo 0).map { ago ->
                    val ym = YearMonth.from(today).minusMonths(ago.toLong())
                    val prefix = ym.toString()
                    val amt = exp.filter { it.date.startsWith(prefix) }.sumOf { it.amount }
                    ChartBarPoint(ym.atDay(1).format(fmtMon), ym.atDay(1).format(fmtMonFull), amt, prefix)
                }
            }
            else -> {
                val ym = YearMonth.from(today)
                val maxDay = today.dayOfMonth
                (1..maxDay).map { day ->
                    val d = ym.atDay(day)
                    val iso = d.toString()
                    val amt = exp.filter { it.date == iso }.sumOf { it.amount }
                    ChartBarPoint(day.toString(), d.format(fmtDayFull), amt, iso)
                }
            }
        }
    }

    data class CategorySpendItem(
        val entry: Entry,
        val note: String,
        val amount: Double,
        val date: String,
        val subcategory: String,
        val account: String,
        val isBranch: Boolean,
        val parentNote: String = ""
    )

    private fun filterExpensesByRange(entries: List<Entry>, range: String, today: LocalDate): List<Entry> {
        val exp = dedupeSplitGroups(entries).filter { it.type == "expense" || it.type == "split" }
        return when (range) {
            "W" -> {
                val cutoff = today.minusDays(6).toString()
                exp.filter { it.date >= cutoff }
            }
            "6M" -> {
                val cutoff = YearMonth.from(today).minusMonths(5).atDay(1).toString()
                exp.filter { it.date >= cutoff }
            }
            else -> {
                val prefix = today.toString().take(7)
                exp.filter { it.date.startsWith(prefix) }
            }
        }
    }

    fun computeCategoryBreakdown(entries: List<Entry>, range: String, today: LocalDate = LocalDate.now()): List<Pair<String, Double>> {
        val filtered = filterExpensesByRange(entries, range, today)
        val totals = LinkedHashMap<String, Double>()
        for (e in filtered) {
            val branches = e.lineItems
            if (!branches.isNullOrEmpty()) {
                val branchSum = branches.sumOf { it.amount }
                val ratio = if (branchSum > 0.0) (e.amount / branchSum) else 1.0
                for (li in branches) {
                    val cat = li.category.ifBlank { e.category }
                    totals[cat] = (totals[cat] ?: 0.0) + (li.amount * ratio)
                }
            } else {
                totals[e.category] = (totals[e.category] ?: 0.0) + e.amount
            }
        }
        return totals.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    /**
     * Returns the exact transactions (and matching branch items from mixed receipts)
     * that sum up to a category's total in computeCategoryBreakdown(entries, range, today).
     */
    fun computeCategoryTransactions(
        entries: List<Entry>,
        category: String,
        range: String,
        today: LocalDate = LocalDate.now()
    ): List<CategorySpendItem> {
        val filtered = filterExpensesByRange(entries, range, today)
        val items = mutableListOf<CategorySpendItem>()
        for (e in filtered) {
            val branches = e.lineItems
            if (!branches.isNullOrEmpty()) {
                val branchSum = branches.sumOf { it.amount }
                val ratio = if (branchSum > 0.0) (e.amount / branchSum) else 1.0
                for (li in branches) {
                    val cat = li.category.ifBlank { e.category }
                    if (cat == category) {
                        val amt = round((li.amount * ratio) * 100.0) / 100.0
                        if (amt > 0.0) {
                            items.add(
                                CategorySpendItem(
                                    entry = e,
                                    note = li.note.ifBlank { e.note.ifBlank { cat } },
                                    amount = amt,
                                    date = e.date,
                                    subcategory = li.subcategory.ifBlank { e.subcategory },
                                    account = e.account,
                                    isBranch = true,
                                    parentNote = e.note
                                )
                            )
                        }
                    }
                }
            } else if (e.category == category) {
                items.add(
                    CategorySpendItem(
                        entry = e,
                        note = e.note.ifBlank { e.subcategory.ifBlank { e.category } },
                        amount = round(e.amount * 100.0) / 100.0,
                        date = e.date,
                        subcategory = e.subcategory,
                        account = e.account,
                        isBranch = false
                    )
                )
            }
        }
        return items.sortedWith(
            compareByDescending<CategorySpendItem> { it.date }
                .thenByDescending { it.amount }
        )
    }

    /**
     * Pre-computes exact, window-pure local stats & weekday-tagged transactions in Kotlin.
     * Enforces Stage 1 correctness: exact weekdays, strict windows, complete baselines only,
     * card/rent separated from spend forecast, and >= 3 occurrences for repeat swaps.
     */
    fun buildAnalysisDossier(
        periodType: String,
        entries: List<Entry>,
        rentLedger: RentLedger?,
        confirmedNoSpendToday: Boolean,
        priorReport: AiInsightDoc?,
        today: LocalDate = LocalDate.now()
    ): String {
        val todayStr = today.toString()
        val deduped = dedupeSplitGroups(entries)
        val c = computePeriodCorrectness(periodType, entries, rentLedger, today)

        val startDate = when (periodType) {
            "weekly" -> today.minusDays(6).toString()
            "monthly" -> today.withDayOfMonth(1).toString()
            else -> todayStr
        }
        val periodLabel = when (periodType) {
            "weekly" -> "Last 7 days ($startDate ${weekdayShort(startDate)} to $todayStr ${weekdayShort(todayStr)})"
            "monthly" -> "${today.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${today.year} so far (1..${today.dayOfMonth})"
            else -> "Today ($todayStr, ${c.todayWeekday})"
        }

        val periodTxns = deduped.filter { it.date >= startDate && it.date <= todayStr }
        val periodExp = periodTxns.filter { it.type == "expense" || it.type == "split" }

        val todayLoggedCount = deduped.count { it.date == todayStr && (it.type == "expense" || it.type == "split") }
        val todayStatus = when {
            todayLoggedCount > 0 -> "logged ($todayLoggedCount items)"
            confirmedNoSpendToday -> "confirmed_no_spend"
            else -> "zero_spend_so_far"
        }

        val catCurr = periodExp.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount } to l.size }
        val catRows = catCurr.entries.sortedByDescending { it.value.first }.joinToString("\n") { (cat, pair) ->
            val share = if (c.periodSpend > 0) round((pair.first / c.periodSpend) * 100.0).toInt() else 0
            "$cat|Rs.${pair.first.toInt()}|${pair.second}x|$share%"
        }.ifBlank { "none" }

        val repeatRows = c.repeatCandidates3Plus.take(10)
            .joinToString("\n") { "${it.first}|${it.second}x|Rs.${it.third.toInt()}" }
            .ifBlank { "none (no item reached 3+ occurrences)" }

        val ccPeriodRs = periodExp.filter { it.account == "Credit Card" }.sumOf { it.amount }.toInt()
        val bankPeriodRs = periodExp.filter { it.account != "Credit Card" }.sumOf { it.amount }.toInt()

        val unpaidCc = computeUnpaidCcItems(entries)
        val unpaidCcStr = unpaidCc.take(8).joinToString("; ") { "${it.date} (${weekdayShort(it.date)}) ${it.note} Rs.${it.amount.toInt()}" }.ifBlank { "None" }

        val rentRem = rentLedger?.let { NepaliCalendar.rentRemainingMonths(it, entries, today) }.orEmpty()
        val rentTill = rentLedger?.let { NepaliCalendar.rentPaidTill(it, entries, today)?.let { k -> NepaliCalendar.absToLabel(k) } } ?: "not set"
        val rentDueStr = if (rentRem.isEmpty()) "All clear (paid till $rentTill)"
            else "${rentRem.size} mo due: " + rentRem.joinToString(", ") { "${it.label} Rs.${it.remaining.toInt()}" }

        val peopleOwed = computePeopleSummaries(entries).filter { it.balance > 0.5 }
        val peopleStr = peopleOwed.joinToString("; ") { p ->
            val oldestDate = p.activeTxns.minOfOrNull { it.date } ?: p.lastDate
            val daysAgo = try { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(oldestDate), today) } catch (ignored: Exception) { 0L }
            "${p.name}: Rs.${p.balance.toInt()} (oldest ${daysAgo}d ago)"
        }.ifBlank { "All settled" }

        val maxLines = when (periodType) {
            "monthly" -> 200
            "weekly" -> 120
            else -> 40
        }
        val rawLines = periodTxns
            .filter { it.type in listOf("expense", "split", "income", "lending", "collect", "cc_payment") }
            .sortedWith(compareByDescending<Entry> { it.date }.thenByDescending { it.id.toLongOrNull() ?: 0L })
            .take(maxLines)
            .joinToString("\n") { e ->
                val tag = when (e.type) {
                    "expense" -> "EXP"
                    "split" -> "SPLIT"
                    "income" -> "INC"
                    "lending" -> "LEND"
                    "collect" -> "COLLECT"
                    "cc_payment" -> "CC_PAY"
                    else -> e.type.uppercase(Locale.US)
                }
                val amtStr = if (e.type == "split") {
                    "Rs.${e.amount.toInt()}(my_share,total:${(e.totalAmount ?: e.amount).toInt()},${e.person}:${(e.personShare ?: 0.0).toInt()})"
                } else {
                    "Rs.${e.amount.toInt()}"
                }
                val acc = if (e.account == "Credit Card") "CC" else "Bank"
                val cleanNote = e.note.replace("|", "/").replace("\n", " ").trim().ifBlank { "-" }
                "${e.date} (${weekdayShort(e.date)})|$tag|$amtStr|${e.category}/${e.subcategory}|$acc|$cleanNote"
            }.ifBlank { "(No transactions in ${c.periodWindow})" }

        val baselineBlock = if (c.baseline.baselineValid && c.baseline.comparableBaseline != null && c.baseline.deltaPct != null) {
            "comparableBaselineRs: ${c.baseline.comparableBaseline.toInt()} (${c.baseline.baselineWindow})\npaceDeltaPct: ${if (c.baseline.deltaPct >= 0) "+${c.baseline.deltaPct}%" else "${c.baseline.deltaPct}%"}"
        } else {
            "comparableBaseline: HIDDEN (${c.baseline.invalidReason}; do NOT invent a comparison)"
        }

        val weekdaySummary = c.weekdayStats.joinToString(" | ") { "${it.dayOfWeek.take(3)}: avg Rs.${it.averageSpend.toInt()}" }
        val peakDayLine = c.peakWeekday?.let { "${it.dayOfWeek} (avg Rs.${it.averageSpend.toInt()})" } ?: "none"

        val priorBlock = if (priorReport != null) {
            """
            <prior_report>
            prevDate: ${priorReport.day} (${weekdayName(priorReport.day)})
            prevTip: ${priorReport.tip}
            </prior_report>
            """.trimIndent()
        } else {
            "<prior_report>none</prior_report>"
        }

        return """
            <snapshot>
            periodType: $periodType
            periodWindow: ${c.periodWindow}
            periodLabel: $periodLabel
            today: $todayStr (${c.todayWeekday})
            todayStatus: $todayStatus
            bankRs: ${c.bank.toInt()}
            cardOutstandingRs: ${c.cardOutstanding.toInt()}
            unpaidRentRs: ${c.unpaidRent.toInt()}
            freeCashAfterDuesRs: ${c.freeCash.toInt()}
            cashStillToLeaveRs: ${c.cashStillToLeave.toInt()} (card + unpaid rent; NEVER add to spend forecast)
            owedToUserRs: ${c.owedToUser.toInt()} (never counted as free cash)
            bsRent: $rentDueStr
            unpaidCcItems: $unpaidCcStr
            peopleOwedToUser: $peopleStr
            </snapshot>

            <precomputed_stats window="${c.periodWindow}">
            periodSpendRs: ${c.periodSpend.toInt()}
            periodIncomeRs: ${c.periodIncome.toInt()}
            $baselineBlock
            monthSpendForecastRs: ${c.forecast.expectedMonthSpend.toInt()} (${c.forecast.rationale})
            runwayMonths: ${c.forecast.runwayMonths?.toString() ?: "hidden (need 3 complete months)"}
            foodHomeGroceriesInWindow: Rs.${c.homeFoodSpend.toInt()} (${c.homeFoodCount}x)
            foodEatingOutInWindow: Rs.${c.outsideFoodSpend.toInt()} (${c.outsideFoodCount}x)
            weekdayAverages: $weekdaySummary
            highestSpendWeekday: $peakDayLine
            paymentSplitInWindow: Bank Rs.$bankPeriodRs | CC Rs.$ccPeriodRs
            categoryTableInWindow:
            $catRows
            repeatCandidates3PlusOnly:
            $repeatRows
            </precomputed_stats>

            <period_transactions window="${c.periodWindow}">
            $rawLines
            </period_transactions>

            $priorBlock
        """.trimIndent()
    }

    /**
     * 7-day calm rhythm dots for the 4x4 Smart Radar widget.
     */
    fun compute7DayRhythm(entries: List<Entry>, noSpendDates: Set<String>): List<DayRhythmPoint> {
        val today = LocalDate.now()
        val deduped = dedupeSplitGroups(entries).filter { it.type == "expense" || it.type == "split" }
        val dailyTotals = deduped.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amount } }

        val active30 = (0..29).mapNotNull { i ->
            val v = dailyTotals[today.minusDays(i.toLong()).toString()] ?: 0.0
            if (v > 0.0) v else null
        }.sorted()
        val heavyThreshold = if (active30.isNotEmpty()) {
            max(800.0, active30[(active30.size * 0.7).toInt().coerceAtMost(active30.lastIndex)])
        } else 1200.0

        val out = mutableListOf<DayRhythmPoint>()
        for (i in 6 downTo 0) {
            val d = today.minusDays(i.toLong())
            val iso = d.toString()
            val spend = dailyTotals[iso] ?: 0.0
            val initial = d.dayOfWeek.name.first().toString()
            val status = when {
                spend > heavyThreshold -> "HEAVY"
                spend > 0.0 -> "LIGHT"
                iso in noSpendDates -> "NO_SPEND"
                else -> "EMPTY"
            }
            out.add(DayRhythmPoint(iso, initial, spend, status))
        }
        return out
    }

    /**
     * Local SQLite habit mirrors for the 4x4 Smart Radar widget cycle button (zero AI tokens).
     */
    fun computeLocalHabitMirrors(entries: List<Entry>, hidden: Boolean, today: LocalDate = LocalDate.now()): List<Pair<String, String>> {
        val ym = today.toString().take(7)
        val deduped = dedupeSplitGroups(entries)
        val monthExp = deduped.filter { (it.type == "expense" || it.type == "split") && it.date.startsWith(ym) && it.date <= today.toString() }
        val summary = computeSummary(entries, null, today)
        val mirrors = mutableListOf<Pair<String, String>>()

        if (summary.prevMonthBaselineValid && summary.prevMonthSameDaySpend > 10.0) {
            val pct = round(((summary.monthSpend - summary.prevMonthSameDaySpend) / summary.prevMonthSameDaySpend) * 100.0).toInt()
            val dir = if (pct > 0) "+$pct% above" else "${abs(pct)}% below"
            mirrors.add(
                "LOCAL MIRROR · PACE" to "This month (${fmtRs(summary.monthSpend, hidden)}) is $dir last month's same-day pace."
            )
        }

        val everydayCats = setOf("Food & Dining", "Groceries", "Eating out", "Home food", "Transport", "Personal Care", "Health")
        val topRepeat = monthExp.filter { it.note.isNotBlank() && it.category in everydayCats }
            .groupBy { it.note.trim().lowercase(Locale.US) }
            .values.filter { it.size >= 3 }
            .maxByOrNull { l -> l.sumOf { it.amount } }
        if (topRepeat != null) {
            val total = topRepeat.sumOf { it.amount }
            val name = topRepeat.first().note.trim().take(28).replaceFirstChar { it.uppercase() }
            mirrors.add(
                "LOCAL MIRROR · REPEAT" to "$name logged ${topRepeat.size}x this month totaling ${fmtRs(total, hidden)}."
            )
        }

        val homeRs = monthExp.filter { CategoryEngine.isHomeFood(it) }.sumOf { it.amount }
        val outRs = monthExp.filter { CategoryEngine.isEatingOut(it) }.sumOf { it.amount }
        if (homeRs + outRs > 0) {
            mirrors.add(
                "LOCAL MIRROR · FOOD SPLIT" to "Home groceries ${fmtRs(homeRs, hidden)} vs Eating out & khaja ${fmtRs(outRs, hidden)} this month."
            )
        }

        return mirrors
    }


    data class AllTimeQueryResult(
        val queryTokens: List<String>,
        val matchedCount: Int,
        val totalAmount: Double,
        val firstDate: String,
        val lastDate: String,
        val topMatches: List<Entry>
    )

    /**
     * True All-Time SQLite/in-memory ledger search for "Ask Your Ledger" questions
     * (e.g. "How much did I spend on scooter service in 2026?" or "Total at Samikshya last 3 months?").
     */
    fun searchAllTimeLedger(entries: List<Entry>, userQuestion: String, today: LocalDate = LocalDate.now()): AllTimeQueryResult {
        val q = userQuestion.lowercase(Locale.US)
        val stop = setOf(
            "how", "much", "did", "spend", "spent", "total", "on", "in", "at", "for", "my", "the", "of",
            "last", "this", "past", "month", "months", "year", "week", "weeks", "days", "all", "time",
            "show", "me", "was", "were", "what", "when", "many", "times", "have", "since", "from", "to", "a", "an"
        )

        // Optional date filter inferred from natural question
        var startDate = "1900-01-01"
        var endDate = today.toString()
        Regex("\\b(202[0-9])\\b").find(q)?.let { m ->
            val yr = m.groupValues[1]
            startDate = "$yr-01-01"
            endDate = "$yr-12-31"
        }
        Regex("last\\s+(\\d+)\\s+months?").find(q)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: 1L
            startDate = today.minusMonths(n).toString()
        }
        Regex("last\\s+(\\d+)\\s+weeks?").find(q)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: 1L
            startDate = today.minusWeeks(n).toString()
        }
        if (q.contains("this month")) startDate = today.withDayOfMonth(1).toString()
        else if (q.contains("last month")) {
            val pm = today.minusMonths(1)
            startDate = pm.withDayOfMonth(1).toString()
            endDate = pm.withDayOfMonth(pm.lengthOfMonth()).toString()
        }

        val tokens = q.split(Regex("[^a-z0-9]+"))
            .map { it.trim() }
            .filter { it.length >= 3 && it !in stop && !it.all { c -> c.isDigit() } }
            .distinct()

        val deduped = dedupeSplitGroups(entries).filter {
            (it.type == "expense" || it.type == "split" || it.type == "income" || it.type == "lending" || it.type == "collect") &&
                it.date in startDate..endDate
        }

        val matched = if (tokens.isEmpty()) emptyList() else {
            deduped.filter { e ->
                val hay = "${e.note} ${e.category} ${e.subcategory} ${e.person} ${e.account}".lowercase(Locale.US)
                tokens.all { t -> hay.contains(t) }
            }.ifEmpty {
                // Relax to any-token match if strict all-token returns 0
                deduped.filter { e ->
                    val hay = "${e.note} ${e.category} ${e.subcategory} ${e.person}".lowercase(Locale.US)
                    tokens.any { t -> hay.contains(t) }
                }
            }
        }.sortedByDescending { it.date }

        val sum = round(matched.sumOf { it.amount } * 100.0) / 100.0
        return AllTimeQueryResult(
            queryTokens = tokens,
            matchedCount = matched.size,
            totalAmount = sum,
            firstDate = matched.lastOrNull()?.date.orEmpty(),
            lastDate = matched.firstOrNull()?.date.orEmpty(),
            topMatches = matched.take(15)
        )
    }

    data class UpcomingOutflowItem(
        val label: String,
        val dueDate: String,
        val amount: Double,
        val kind: String // CC_DUE | RENT | RECURRING
    )

    data class Upcoming14DayRadar(
        val totalExpected: Double,
        val items: List<UpcomingOutflowItem>,
        val summaryLine: String
    )

    /**
     * Upcoming 14-Day Cash Outflow Radar:
     * Combines Nabil CC statement due date, unpaid BS rent, and recurring bills detected from 3+ prior cycles.
     */
    fun computeUpcoming14DayRadar(
        entries: List<Entry>,
        rentLedger: RentLedger?,
        ccDueDateIso: String?,
        ccDueAmount: Double?,
        today: LocalDate = LocalDate.now()
    ): Upcoming14DayRadar {
        val items = mutableListOf<UpcomingOutflowItem>()
        val horizon = today.plusDays(14)

        // 1. Nabil Credit Card exact due date (if within next 14 days or overdue, and card still has balance!)
        val curCcDue = computeSummary(entries, rentLedger, today).ccDue
        if (!ccDueDateIso.isNullOrBlank() && curCcDue > 0.5) {
            try {
                val dueD = LocalDate.parse(ccDueDateIso)
                if (!dueD.isAfter(horizon) && !dueD.isBefore(today.minusDays(7))) {
                    val amt = if (ccDueAmount != null && ccDueAmount > 0.5) kotlin.math.min(ccDueAmount, curCcDue) else curCcDue
                    items.add(UpcomingOutflowItem("Nabil CC", dueD.toString(), round(amt * 100.0) / 100.0, "CC_DUE"))
                }
            } catch (ignored: Exception) {}
        }

        // 2. Unpaid BS Rent
        if (rentLedger != null) {
            val rem = NepaliCalendar.rentRemainingMonths(rentLedger, entries, today)
            val rentAmt = round(rem.sumOf { it.remaining } * 100.0) / 100.0
            if (rentAmt > 0.5) {
                items.add(UpcomingOutflowItem("BS Rent (${rem.size} mo)", today.toString(), rentAmt, "RENT"))
            }
        }

        // 3. Recurring bills (3+ prior cycles) whose usual day falls within [today..today+14] and not yet paid this month
        val deduped = dedupeSplitGroups(entries).filter { it.type == "expense" || it.type == "split" }
        val curYm = today.toString().take(7)
        val paidThisMonthSubs = deduped.filter { it.date.startsWith(curYm) }.map { it.subcategory.lowercase(Locale.US) }.toSet()
        val prior = deduped.filter { !it.date.startsWith(curYm) }
        val recurringSubs = listOf("Internet and mobile", "Internet/Mobile", "Utilities", "Electricity", "Fitness", "Gym")
        val seenLabels = HashSet<String>()
        for (sub in recurringSubs) {
            if (sub.lowercase(Locale.US) in paidThisMonthSubs) continue
            val subRows = prior.filter { it.subcategory.equals(sub, ignoreCase = true) }
            val byMo = subRows.groupBy { it.date.take(7) }
            if (byMo.size >= 3) {
                val medDay = computeMedian(byMo.values.mapNotNull { l -> l.minOfOrNull { it.date.drop(8).take(2).toIntOrNull() ?: 1 }?.toDouble() }).toInt().coerceIn(1, 28)
                val nextDue = if (medDay >= today.dayOfMonth) today.withDayOfMonth(medDay) else today.plusMonths(1).withDayOfMonth(medDay)
                if (!nextDue.isAfter(horizon)) {
                    val medAmt = round(computeMedian(byMo.values.map { l -> l.sumOf { it.amount } }) * 100.0) / 100.0
                    val niceName = sub.replace("Internet/Mobile", "Internet").replace("Internet and mobile", "Internet")
                    if (seenLabels.add(niceName) && medAmt > 0.5) {
                        items.add(UpcomingOutflowItem(niceName, nextDue.toString(), medAmt, "RECURRING"))
                    }
                }
            }
        }

        val total = round(items.sumOf { it.amount } * 100.0) / 100.0
        val fmtShort = DateTimeFormatter.ofPattern("MMM d", Locale.US)
        val parts = items.take(3).map { it ->
            val dStr = try { LocalDate.parse(it.dueDate).format(fmtShort) } catch (ignored: Exception) { "" }
            if (it.kind == "RENT") it.label else "${it.label} $dStr"
        }
        val line = if (items.isEmpty()) "" else "Next 14 days: ~${fmtRs(total)} expected — ${parts.joinToString(", ")}"
        return Upcoming14DayRadar(total, items, line)
    }

    data class MoneyWidgetState(
        val hidden: Boolean,
        val yoursAfterDuesText: String,
        val rentText: String,
        val cardText: String,
        val privacyButtonLabel: String,
        val freeCash: Double,
        val unpaidRent: Double,
        val cardDue: Double
    )

    fun mapMoneyWidgetState(
        entries: List<Entry>,
        rentLedger: RentLedger,
        hidden: Boolean,
        today: LocalDate = LocalDate.now()
    ): MoneyWidgetState {
        if (hidden) {
            return MoneyWidgetState(
                hidden = true,
                yoursAfterDuesText = "••••••",
                rentText = "Rent ••••",
                cardText = "Card ••••",
                privacyButtonLabel = "Show",
                freeCash = 0.0,
                unpaidRent = 0.0,
                cardDue = 0.0
            )
        }
        val summary = computeSummary(entries, rentLedger, today)
        val rentDue = summary.unpaidRent
        val cardDue = summary.ccDue
        val rentTxt = if (rentDue > 0.5) "Rent ${fmtRs(rentDue, false)}" else "Rent clear"
        val cardTxt = if (cardDue > 0.5) "Card ${fmtRs(cardDue, false)}" else "Card clear"
        return MoneyWidgetState(
            hidden = false,
            yoursAfterDuesText = fmtRs(summary.freeCash, false),
            rentText = rentTxt,
            cardText = cardTxt,
            privacyButtonLabel = "Hide",
            freeCash = summary.freeCash,
            unpaidRent = rentDue,
            cardDue = cardDue
        )
    }

    data class DrainItem(
        val label: String,
        val amount: Double,
        val count: Int
    )

    data class HumanKpis(
        val safeSpendTotal: Double,
        val safeSpendPerDay: Double,
        val daysLeftInMonth: Int,
        val monthlySavingsGoal: Double,
        val upcomingBillsThisMonth: Double,
        val paceLabel: String,
        val paceDeltaRs: Double?,
        val paceIsGood: Boolean,
        val fixedSpend: Double,
        val everydaySpend: Double,
        val oneOffSpend: Double,
        val monthSpendTotal: Double,
        val monthIncome: Double,
        val savedRs: Double,
        val savingsRatePct: Int?,
        val eatingOutSpend: Double,
        val eatingOutCount: Int,
        val groceriesSpend: Double,
        val groceriesCount: Int,
        val topDrains: List<DrainItem>,
        val feeTotalRs: Double,
        val feeCount: Int,
        val smallRepeatTotalRs: Double,
        val smallRepeatCount: Int,
        val smallRepeatTopLabel: String
    )

    private val FEE_NOTE_WORDS = listOf(
        "fee", "charge", "chg", "ibft", "asba", "tds", "commission", "service chg", "sms fee", "card fee", "annual fee"
    )

    fun isFeeOrChargeEntry(e: Entry): Boolean {
        if (e.categoryId == "admin_learning.fees_docs") return true
        if (e.subcategory.equals("Fees and documents", ignoreCase = true)) return true
        val n = e.note.lowercase(Locale.US)
        return FEE_NOTE_WORDS.any { w ->
            if (w.length <= 3) Regex("\\b${Regex.escape(w)}\\b").containsMatchIn(n) else n.contains(w)
        }
    }

    fun computeHumanKpis(
        entries: List<Entry>,
        rentLedger: RentLedger? = null,
        recurringBills: List<RecurringBill> = emptyList(),
        monthlySavingsGoal: Double = 0.0,
        today: LocalDate = LocalDate.now()
    ): HumanKpis {
        val summary = computeSummary(entries, rentLedger, today)
        val deduped = dedupeSplitGroups(entries)
        val allExp = deduped.filter { it.type == "expense" || it.type == "split" }
        val todayStr = today.toString()
        val mStart = today.withDayOfMonth(1)
        val mStartStr = mStart.toString()
        val daysLeftInclusive = (today.lengthOfMonth() - today.dayOfMonth + 1).coerceAtLeast(1)

        // 1. Daily Safe Spend (free cash minus remaining recurring bills due this month minus savings goal)
        val curMonthExp = allExp.filter { it.date in mStartStr..todayStr }
        val paidNotesAndSubs = curMonthExp.map { "${it.note} ${it.subcategory}".lowercase(Locale.US) }
        val upcomingBillsThisMonth = round(
            recurringBills.filter { bill ->
                bill.dueDay >= today.dayOfMonth &&
                    bill.dueDay <= today.lengthOfMonth() &&
                    paidNotesAndSubs.none { txt ->
                        val bKey = bill.name.lowercase(Locale.US).trim()
                        bKey.length >= 3 && txt.contains(bKey)
                    }
            }.sumOf { it.amountRs } * 100.0
        ) / 100.0

        val goal = monthlySavingsGoal.coerceAtLeast(0.0)
        val safePool = round((summary.freeCash - upcomingBillsThisMonth - goal) * 100.0) / 100.0
        val safePerDay = round((safePool / daysLeftInclusive.toDouble()) * 100.0) / 100.0

        // 2. 3-Bucket Money Split (Fixed · Everyday · One-Offs) + Savings Rate
        val earliestExpDate = allExp.minOfOrNull { it.date }?.let {
            try { LocalDate.parse(it) } catch (ignored: Exception) { null }
        }
        val historyDays = if (earliestExpDate != null) {
            java.time.temporal.ChronoUnit.DAYS.between(earliestExpDate, today).coerceAtLeast(0L)
        } else 0L
        val nonOneOffCats = setOf("Housing & Utilities", "Home and bills", "Groceries", "Home food", "Finance & Fees")
        val recent42Start = today.minusDays(42).toString()
        val counts42 = allExp.filter { it.date in recent42Start..todayStr && it.note.isNotBlank() }
            .groupBy { it.note.trim().lowercase(Locale.US) }
            .mapValues { it.value.size }
        val medianExp = computeMedian(allExp.map { it.amount })
        val oneOffThreshold = max(2000.0, medianExp * 3.0)

        val fixedList = mutableListOf<Entry>()
        val oneOffList = mutableListOf<Entry>()
        val everydayList = mutableListOf<Entry>()
        for (e in curMonthExp) {
            val isFixed = isFixedOrRentExpense(e) ||
                e.categoryId in setOf("home_bills.rent", "home_bills.utilities", "home_bills.internet_mobile", "home_bills.household")
            val noteKey = e.note.trim().lowercase(Locale.US)
            val isOneOff = !isFixed &&
                e.category !in nonOneOffCats &&
                e.amount >= oneOffThreshold &&
                (historyDays < 42L || noteKey.isBlank() || (counts42[noteKey] ?: 1) <= 1) &&
                e.amount >= 3000.0
            when {
                isFixed -> fixedList.add(e)
                isOneOff -> oneOffList.add(e)
                else -> everydayList.add(e)
            }
        }
        val fixedSpend = round(fixedList.sumOf { it.amount } * 100.0) / 100.0
        val oneOffSpend = round(oneOffList.sumOf { it.amount } * 100.0) / 100.0
        val everydaySpend = round(everydayList.sumOf { it.amount } * 100.0) / 100.0
        val monthSpendTotal = round((fixedSpend + oneOffSpend + everydaySpend) * 100.0) / 100.0
        val monthIncome = round(summary.monthIncome * 100.0) / 100.0
        val savedRs = round((monthIncome - monthSpendTotal) * 100.0) / 100.0
        val savingsRatePct = if (monthIncome > 0.5) round((savedRs / monthIncome) * 100.0).toInt() else null

        // 3. Same-Day Pace vs Last Month (everyday spend, comparing Day 1..dom vs prev month Day 1..min(dom, len))
        val prevM = today.minusMonths(1)
        val prevStartStr = prevM.withDayOfMonth(1).toString()
        val prevEndStr = prevM.withDayOfMonth(kotlin.math.min(today.dayOfMonth, prevM.lengthOfMonth())).toString()
        val prevWindowExp = allExp.filter { it.date in prevStartStr..prevEndStr && !isFixedOrRentExpense(it) }
        val prevDaysLogged = prevWindowExp.map { it.date }.toSet().size
        val curEverydayComparable = round(curMonthExp.filter { !isFixedOrRentExpense(it) && it !in oneOffList }.sumOf { it.amount } * 100.0) / 100.0
        val prevSum = round(prevWindowExp.sumOf { it.amount } * 100.0) / 100.0
        val minDaysNeeded = kotlin.math.min(3, max(1, today.dayOfMonth / 5))
        val (paceLabel, paceDeltaRs, paceIsGood) = if (prevDaysLogged >= minDaysNeeded && prevSum > 0.5) {
            val diff = round((curEverydayComparable - prevSum) * 100.0) / 100.0
            when {
                diff < -50.0 -> Triple("${fmtRs(abs(diff), false)} less than this point last month ✓", diff, true)
                diff > 50.0 -> Triple("${fmtRs(diff, false)} ahead of this point last month", diff, false)
                else -> Triple("Right on pace with last month", diff, true)
            }
        } else {
            Triple("Needs a bit more last-month data to compare", null, true)
        }

        // 4. Food Spend Split & Top 3 Money Drains
        val eatingOutList = curMonthExp.filter { CategoryEngine.isEatingOut(it) }
        val groceriesList = curMonthExp.filter { CategoryEngine.isHomeFood(it) }
        val eatingOutSpend = round(eatingOutList.sumOf { it.amount } * 100.0) / 100.0
        val groceriesSpend = round(groceriesList.sumOf { it.amount } * 100.0) / 100.0

        val topDrains = computeCategoryBreakdown(entries, "M", today)
            .take(3)
            .map { (cat, amt) ->
                val cnt = curMonthExp.count { e ->
                    if (!e.lineItems.isNullOrEmpty()) e.lineItems.any { it.category == cat }
                    else e.category == cat
                }
                DrainItem(label = cat, amount = round(amt * 100.0) / 100.0, count = cnt)
            }

        // 5. Quiet Fee & Repeat Leak Counter (last 30 days)
        val last30Start = today.minusDays(29).toString()
        val exp30 = allExp.filter { it.date in last30Start..todayStr }
        val feeEntries = exp30.filter { isFeeOrChargeEntry(it) }
        val feeTotalRs = round(feeEntries.sumOf { it.amount } * 100.0) / 100.0
        val feeCount = feeEntries.size

        val repeatLeakGroups = exp30.filter {
            !isFeeOrChargeEntry(it) &&
                !isFixedOrRentExpense(it) &&
                !CategoryEngine.isHomeFood(it) &&
                it.note.isNotBlank() &&
                it.amount <= 1000.0
        }.groupBy { it.note.trim().lowercase(Locale.US) }
            .values
            .filter { it.size >= 3 }
            .sortedByDescending { g -> g.sumOf { it.amount } }
        val smallRepeatTotalRs = round(repeatLeakGroups.sumOf { g -> g.sumOf { it.amount } } * 100.0) / 100.0
        val smallRepeatCount = repeatLeakGroups.sumOf { it.size }
        val smallRepeatTopLabel = repeatLeakGroups.firstOrNull()?.firstOrNull()?.note?.trim().orEmpty()

        return HumanKpis(
            safeSpendTotal = safePool,
            safeSpendPerDay = safePerDay,
            daysLeftInMonth = daysLeftInclusive,
            monthlySavingsGoal = goal,
            upcomingBillsThisMonth = upcomingBillsThisMonth,
            paceLabel = paceLabel,
            paceDeltaRs = paceDeltaRs,
            paceIsGood = paceIsGood,
            fixedSpend = fixedSpend,
            everydaySpend = everydaySpend,
            oneOffSpend = oneOffSpend,
            monthSpendTotal = monthSpendTotal,
            monthIncome = monthIncome,
            savedRs = savedRs,
            savingsRatePct = savingsRatePct,
            eatingOutSpend = eatingOutSpend,
            eatingOutCount = eatingOutList.size,
            groceriesSpend = groceriesSpend,
            groceriesCount = groceriesList.size,
            topDrains = topDrains,
            feeTotalRs = feeTotalRs,
            feeCount = feeCount,
            smallRepeatTotalRs = smallRepeatTotalRs,
            smallRepeatCount = smallRepeatCount,
            smallRepeatTopLabel = smallRepeatTopLabel
        )
    }

}
