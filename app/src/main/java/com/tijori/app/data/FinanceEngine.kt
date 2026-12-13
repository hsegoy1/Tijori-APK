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
}
