package com.tijori.app.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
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
        val balances = mutableMapOf("Bank" to 0.0, "Cash" to 0.0, "Credit Card" to 0.0)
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

    fun computeSummary(entries: List<Entry>): BalancesSummary {
        val bals = computeAccountBalances(entries)
        val bank = bals["Bank"] ?: 0.0
        val ccRaw = bals["Credit Card"] ?: 0.0
        val ccDue = if (ccRaw < -0.5) round(abs(ccRaw) * 100.0) / 100.0 else 0.0
        val trueLiquid = bank - ccDue

        val now = LocalDate.now()
        val curYm = now.toString().take(7)
        val prevYm = now.minusMonths(1).toString().take(7)
        val dom = now.dayOfMonth

        val monthEntries = entries.filter { it.date.startsWith(curYm) }
        val monthSpend = sumExpenseLike(monthEntries)
        val monthIncome = monthEntries.filter { it.type == "income" }.sumOf { it.amount }

        val prevSameDaySpend = dedupeSplitGroups(entries)
            .filter { (it.type == "expense" || it.type == "split") && it.date.startsWith(prevYm) }
            .filter { (it.date.drop(8).take(2).toIntOrNull() ?: 99) <= dom }
            .sumOf { it.amount }

        val people = computePeopleSummaries(entries)
        val owedTotal = people.sumOf { max(0.0, it.balance) }
        val dailyAvg = if (dom > 0) monthSpend / dom else 0.0

        return BalancesSummary(
            bank = bank,
            ccDue = ccDue,
            trueLiquid = trueLiquid,
            monthSpend = monthSpend,
            monthIncome = monthIncome,
            owedTotal = owedTotal,
            dailyAvgThisMonth = dailyAvg,
            prevMonthSameDaySpend = prevSameDaySpend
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

    fun computeCategoryBreakdown(entries: List<Entry>, range: String): List<Pair<String, Double>> {
        val exp = dedupeSplitGroups(entries).filter { it.type == "expense" || it.type == "split" }
        val today = LocalDate.now()
        val filtered = when (range) {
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
        return filtered.groupBy { it.category }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    /**
     * Pre-computes exact local stats & compact pipe-delimited transaction log with FULL verbatim descriptions
     * so gemini-4-hydrogen spends thinking tokens on insight rather than arithmetic.
     */
    fun buildAnalysisDossier(
        periodType: String,
        entries: List<Entry>,
        rentLedger: RentLedger?,
        confirmedNoSpendToday: Boolean,
        priorReport: AiInsightDoc?
    ): String {
        val today = LocalDate.now()
        val todayStr = today.toString()
        val deduped = dedupeSplitGroups(entries)
        val summary = computeSummary(entries)

        val (startDate, baseStart, baseEnd, periodLabel) = when (periodType) {
            "weekly" -> listOf(
                today.minusDays(6).toString(),
                today.minusDays(13).toString(),
                today.minusDays(7).toString(),
                "Last 7 days (${today.minusDays(6)} to $todayStr)"
            )
            "monthly" -> {
                val mStart = today.withDayOfMonth(1)
                val prevM = today.minusMonths(1)
                val prevStart = prevM.withDayOfMonth(1)
                val prevEnd = prevM.withDayOfMonth(kotlin.math.min(today.dayOfMonth, prevM.lengthOfMonth()))
                listOf(
                    mStart.toString(),
                    prevStart.toString(),
                    prevEnd.toString(),
                    "${today.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${today.year} (1..${today.dayOfMonth})"
                )
            }
            else -> listOf(
                todayStr,
                today.minusDays(30).toString(),
                today.minusDays(1).toString(),
                "Today ($todayStr)"
            )
        }

        val periodTxns = deduped.filter { it.date >= startDate && it.date <= todayStr }
        val periodExp = periodTxns.filter { it.type == "expense" || it.type == "split" }
        val periodSpend = periodExp.sumOf { it.amount }
        val periodIncome = periodTxns.filter { it.type == "income" }.sumOf { it.amount }

        val baseExp = deduped.filter { (it.type == "expense" || it.type == "split") && it.date >= baseStart && it.date <= baseEnd }
        val baseTotal = baseExp.sumOf { it.amount }
        val comparableBaseline = if (periodType == "daily") baseTotal / 30.0 else baseTotal
        val deltaPct = if (comparableBaseline > 1.0) {
            round(((periodSpend - comparableBaseline) / comparableBaseline) * 100.0).toInt()
        } else 0

        val todayLoggedCount = deduped.count { it.date == todayStr && (it.type == "expense" || it.type == "split") }
        val todayStatus = when {
            todayLoggedCount > 0 -> "logged ($todayLoggedCount items)"
            confirmedNoSpendToday -> "confirmed_no_spend"
            else -> "nothing_logged_yet"
        }

        val catCurr = periodExp.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount } to l.size }
        val catBase = baseExp.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount } }
        val catRows = catCurr.entries.sortedByDescending { it.value.first }.joinToString("\n") { (cat, pair) ->
            val share = if (periodSpend > 0) round((pair.first / periodSpend) * 100.0).toInt() else 0
            val bVal = if (periodType == "daily") (catBase[cat] ?: 0.0) / 30.0 else (catBase[cat] ?: 0.0)
            "$cat|Rs.${pair.first.toInt()}|${pair.second}x|$share%|baseline:Rs.${bVal.toInt()}"
        }.ifBlank { "none" }

        val repeatWindowStart = if (periodType == "monthly") startDate else today.minusDays(29).toString()
        val repeatExp = deduped.filter { (it.type == "expense" || it.type == "split") && it.date >= repeatWindowStart && it.note.isNotBlank() }
        val repeatRows = repeatExp.groupBy { it.note.trim().lowercase(Locale.US) }
            .map { (_, list) -> Triple(list.first().note.trim(), list.size, list.sumOf { it.amount }.toInt()) }
            .filter { it.second >= 2 || it.third >= 500 }
            .sortedByDescending { it.third }
            .take(12)
            .joinToString("\n") { "${it.first}|${it.second}x|Rs.${it.third}" }
            .ifBlank { "none" }

        val foodWindow = if (periodType == "daily") deduped.filter { (it.type == "expense" || it.type == "split") && it.date >= today.minusDays(6).toString() } else periodExp
        val homeFood = foodWindow.filter { it.category == "Groceries" }
        val outFood = foodWindow.filter { it.category == "Food & Dining" }
        val homeRs = homeFood.sumOf { it.amount }.toInt()
        val outRs = outFood.sumOf { it.amount }.toInt()

        val last30Exp = deduped.filter { (it.type == "expense" || it.type == "split") && it.date >= today.minusDays(29).toString() }
        val byDay = last30Exp.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amount } }
        var wkdaySum = 0.0; var wkdayCnt = 0; var wkendSum = 0.0; var wkendCnt = 0
        for (i in 0..29) {
            val d = today.minusDays(i.toLong())
            val v = byDay[d.toString()] ?: 0.0
            val dow = d.dayOfWeek.value
            if (dow == 6 || dow == 7) { wkendSum += v; wkendCnt++ } else { wkdaySum += v; wkdayCnt++ }
        }
        val wkdayAvg = if (wkdayCnt > 0) (wkdaySum / wkdayCnt).toInt() else 0
        val wkendAvg = if (wkendCnt > 0) (wkendSum / wkendCnt).toInt() else 0

        val ccPeriodRs = periodExp.filter { it.account == "Credit Card" }.sumOf { it.amount }.toInt()
        val bankPeriodRs = periodExp.filter { it.account != "Credit Card" }.sumOf { it.amount }.toInt()

        val unpaidCc = computeUnpaidCcItems(entries)
        val unpaidCcStr = unpaidCc.take(8).joinToString("; ") { "${it.date} ${it.note} Rs.${it.amount.toInt()}" }.ifBlank { "None" }

        val rentRem = rentLedger?.let { NepaliCalendar.rentRemainingMonths(it, entries) }.orEmpty()
        val rentTill = rentLedger?.let { NepaliCalendar.rentPaidTill(it, entries)?.let { k -> NepaliCalendar.absToLabel(k) } } ?: "not set"
        val rentDueStr = if (rentRem.isEmpty()) "All clear (paid till $rentTill)"
            else "${rentRem.size} mo due: " + rentRem.joinToString(", ") { "${it.label} Rs.${it.remaining.toInt()}" }

        val peopleOwed = computePeopleSummaries(entries).filter { it.balance > 0.5 }
        val peopleStr = peopleOwed.joinToString("; ") { p ->
            val oldestDate = p.activeTxns.minOfOrNull { it.date } ?: p.lastDate
            val daysAgo = try { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(oldestDate), today) } catch (ignored: Exception) { 0L }
            "${p.name}: Rs.${p.balance.toInt()} (oldest ${daysAgo}d ago)"
        }.ifBlank { "All settled" }

        val txnWindowStart = when (periodType) {
            "weekly" -> today.minusDays(13).toString()
            "monthly" -> startDate
            else -> today.minusDays(6).toString()
        }
        val maxLines = when (periodType) {
            "monthly" -> 200
            "weekly" -> 120
            else -> 65
        }
        val rawLines = deduped
            .filter { it.date >= txnWindowStart && it.date <= todayStr && it.type in listOf("expense", "split", "income", "lending", "collect", "cc_payment") }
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
                    "Rs.${e.amount.toInt()}(total:${(e.totalAmount ?: e.amount).toInt()},${e.person}:${(e.personShare ?: 0.0).toInt()})"
                } else {
                    "Rs.${e.amount.toInt()}"
                }
                val acc = if (e.account == "Credit Card") "CC" else "Bank"
                val cleanNote = e.note.replace("|", "/").replace("\n", " ").trim().ifBlank { "-" }
                "${e.date}|$tag|$amtStr|${e.category}/${e.subcategory}|$acc|$cleanNote"
            }.ifBlank { "(No transactions in window)" }

        val priorBlock = if (priorReport != null) {
            """
            <prior_report>
            prevDate: ${priorReport.day}
            prevScore: ${priorReport.healthScore}
            prevTip: ${priorReport.tip}
            prevWatchlist: ${priorReport.watchlist.joinToString("; ") { "${it.what} (${it.threshold})" }.ifBlank { "none" }}
            </prior_report>
            """.trimIndent()
        } else {
            "<prior_report>none</prior_report>"
        }

        return """
            <snapshot>
            periodType: $periodType
            periodLabel: $periodLabel
            today: $todayStr
            todayStatus: $todayStatus
            bankRs: ${summary.bank.toInt()}
            ccDueRs: ${summary.ccDue.toInt()}
            trueLiquidRs: ${summary.trueLiquid.toInt()}
            monthSpendRs: ${summary.monthSpend.toInt()}
            monthIncomeRs: ${summary.monthIncome.toInt()}
            bsRent: $rentDueStr
            unpaidCcItems: $unpaidCcStr
            peopleOwedToUser: $peopleStr
            </snapshot>

            <precomputed_stats>
            periodSpendRs: ${periodSpend.toInt()}
            periodIncomeRs: ${periodIncome.toInt()}
            comparableBaselineRs: ${comparableBaseline.toInt()}
            paceDeltaPct: ${if (deltaPct >= 0) "+$deltaPct%" else "$deltaPct%"}
            foodHomeGroceries: Rs.$homeRs (${homeFood.size}x)
            foodEatingOutKhaja: Rs.$outRs (${outFood.size}x)
            weekdayDailyAvg30d: Rs.$wkdayAvg
            weekendDailyAvg30d: Rs.$wkendAvg
            paymentSplitPeriod: Bank Rs.$bankPeriodRs | CC Rs.$ccPeriodRs
            categoryTable:
            $catRows
            topRepeatedDescriptions:
            $repeatRows
            </precomputed_stats>

            <transactions>
            $rawLines
            </transactions>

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
    fun computeLocalHabitMirrors(entries: List<Entry>, hidden: Boolean): List<Pair<String, String>> {
        val today = LocalDate.now()
        val ym = today.toString().take(7)
        val deduped = dedupeSplitGroups(entries)
        val monthExp = deduped.filter { (it.type == "expense" || it.type == "split") && it.date.startsWith(ym) }
        val summary = computeSummary(entries)
        val mirrors = mutableListOf<Pair<String, String>>()

        if (summary.prevMonthSameDaySpend > 10.0) {
            val pct = round(((summary.monthSpend - summary.prevMonthSameDaySpend) / summary.prevMonthSameDaySpend) * 100.0).toInt()
            val dir = if (pct > 0) "+$pct% above" else "${abs(pct)}% below"
            mirrors.add(
                "LOCAL MIRROR · PACE" to "This month (${fmtRs(summary.monthSpend, hidden)}) is $dir last month's same-day pace."
            )
        }

        val topRepeat = monthExp.filter { it.note.isNotBlank() }
            .groupBy { it.note.trim().lowercase(Locale.US) }
            .values.filter { it.size >= 2 }
            .maxByOrNull { l -> l.sumOf { it.amount } }
        if (topRepeat != null) {
            val total = topRepeat.sumOf { it.amount }
            val name = topRepeat.first().note.trim().replaceFirstChar { it.uppercase() }
            mirrors.add(
                "LOCAL MIRROR · REPEAT" to "$name logged ${topRepeat.size}x this month totaling ${fmtRs(total, hidden)}."
            )
        }

        val homeRs = monthExp.filter { it.category == "Groceries" }.sumOf { it.amount }
        val outRs = monthExp.filter { it.category == "Food & Dining" }.sumOf { it.amount }
        if (homeRs + outRs > 0) {
            mirrors.add(
                "LOCAL MIRROR · FOOD SPLIT" to "Home groceries ${fmtRs(homeRs, hidden)} vs Eating out & khaja ${fmtRs(outRs, hidden)} this month."
            )
        }

        return mirrors
    }

}
