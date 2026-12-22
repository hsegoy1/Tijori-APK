package com.tijori.app.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class BsDate(
    val year: Int,
    val month: Int, // 0..11
    val monthName: String,
    val day: Int
)

data class RentRemainingMonth(
    val absKey: Int,
    val remaining: Double
) {
    val label: String get() = NepaliCalendar.absToLabel(absKey)
}

data class RentAllocationResult(
    val plan: List<RentAllocationItem>,
    val leftover: Double
)

object NepaliCalendar {
    val MONTHS = listOf(
        "Baisakh", "Jestha", "Ashad", "Shrawan", "Bhadra", "Ashwin",
        "Kartik", "Mangsir", "Poush", "Magh", "Falgun", "Chaitra"
    )

    // Exact Bikram Sambat month lengths (2078 BS .. 2090 BS), anchored to 2078-01-01 BS == 2021-04-14 AD
    private val ANCHOR_AD = LocalDate.of(2021, 4, 14)
    private const val ANCHOR_BS_YEAR = 2078
    private val BS_MONTH_TABLE: Map<Int, IntArray> = mapOf(
        2078 to intArrayOf(31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30),
        2079 to intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30),
        2080 to intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30),
        2081 to intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31),
        2082 to intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30),
        2083 to intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30),
        2084 to intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31),
        2085 to intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 30, 30),
        2086 to intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30),
        2087 to intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30),
        2088 to intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31),
        2089 to intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30),
        2090 to intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30)
    )
    private val FALLBACK_MONTH_LENGTHS = intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30)

    fun getNepaliDate(date: LocalDate = LocalDate.now()): BsDate {
        val diff = ChronoUnit.DAYS.between(ANCHOR_AD, date)
        if (diff >= 0L) {
            var rem = diff.toInt()
            var y = ANCHOR_BS_YEAR
            while (BS_MONTH_TABLE.containsKey(y)) {
                val months = BS_MONTH_TABLE.getValue(y)
                val yLen = months.sum()
                if (rem < yLen) {
                    for (m in 0 until 12) {
                        if (rem < months[m]) {
                            return BsDate(y, m, MONTHS[m], rem + 1)
                        }
                        rem -= months[m]
                    }
                }
                rem -= yLen
                y++
            }
        }
        // Fallback approximation only for dates outside 2078..2090 BS
        var nepaliYear = date.year + 57
        val dayOfYear = (date.monthValue - 1) * 30.4 + date.dayOfMonth
        var nepaliDayOfYear = dayOfYear - 104.0
        if (nepaliDayOfYear < 0) {
            nepaliDayOfYear += 365.0
            nepaliYear -= 1
        }
        var nepaliMonth = 0
        var remaining = nepaliDayOfYear
        for (i in 0 until 12) {
            if (remaining <= FALLBACK_MONTH_LENGTHS[i]) {
                nepaliMonth = i
                break
            }
            remaining -= FALLBACK_MONTH_LENGTHS[i]
            nepaliMonth = i + 1
        }
        if (nepaliMonth >= 12) nepaliMonth = 0
        return BsDate(nepaliYear, nepaliMonth, MONTHS[nepaliMonth], max(1, floor(remaining).toInt()))
    }

    fun absKey(year: Int, monthIdx: Int): Int = year * 12 + monthIdx
    fun absNow(today: LocalDate = LocalDate.now()): Int {
        val c = getNepaliDate(today)
        return absKey(c.year, c.month)
    }
    fun billableAbs(today: LocalDate = LocalDate.now()): Int = absNow(today) - 1

    fun absToLabel(a: Int): String {
        val y = Math.floorDiv(a, 12)
        val mi = ((a % 12) + 12) % 12
        return "${MONTHS[mi]} $y"
    }

    fun bsYearAdRanges(bsYear: Int): Map<Int, String> {
        val starts = mutableMapOf<Int, LocalDate>()
        val ends = mutableMapOf<Int, LocalDate>()
        var d = LocalDate.of(bsYear - 57, 4, 1)
        val endAD = LocalDate.of(bsYear - 56, 4, 30)
        while (!d.isAfter(endAD)) {
            val n = getNepaliDate(d)
            if (n.year == bsYear) {
                val a = absKey(n.year, n.month)
                if (!starts.containsKey(a)) starts[a] = d
                ends[a] = d
            }
            d = d.plusDays(1)
        }
        val fmtShort = DateTimeFormatter.ofPattern("d MMM", Locale.US)
        val fmtFull = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
        return starts.mapValues { (a, s) ->
            val e = ends[a] ?: s
            "≈ ${s.format(fmtShort)} – ${e.format(fmtFull)}"
        }
    }

    fun rentDueFor(ledger: RentLedger, a: Int): Double {
        val h = ledger.rentHistory.filter { it.fromKey <= a }.sortedBy { it.fromKey }
        return if (h.isNotEmpty()) h.last().amount else ledger.monthlyRent
    }

    fun rentPaidLive(a: Int, entries: List<Entry>): Double {
        val target = absToLabel(a)
        var total = 0.0
        for (e in entries) {
            if (e.type != "expense") continue
            val alloc = e.rentAllocation
            if (!alloc.isNullOrEmpty()) {
                total += alloc.filter { it.a == a }.sumOf { it.put }
                continue
            }
            val n = e.note
            if (n.contains("rent", ignoreCase = true) && n.contains(target)) {
                total += e.amount
            }
        }
        return total
    }

    fun rentPaidFor(ledger: RentLedger, a: Int, entries: List<Entry>): Double {
        val stored = ledger.months[a.toString()] ?: 0.0
        val live = rentPaidLive(a, entries)
        return max(stored, live)
    }

    fun rentRemainingMonths(
        ledger: RentLedger,
        entries: List<Entry>,
        today: LocalDate = LocalDate.now()
    ): List<RentRemainingMonth> {
        val out = mutableListOf<RentRemainingMonth>()
        val start = if (ledger.startKey > 0) ledger.startKey else billableAbs(today)
        val end = billableAbs(today)
        for (a in start..end) {
            val r = rentDueFor(ledger, a) - rentPaidFor(ledger, a, entries)
            if (r > 0.5) out.add(RentRemainingMonth(a, r))
        }
        return out
    }

    fun rentPaidTill(
        ledger: RentLedger,
        entries: List<Entry>,
        today: LocalDate = LocalDate.now()
    ): Int? {
        var a = if (ledger.startKey > 0) ledger.startKey else billableAbs(today)
        val end = absNow(today) + 24
        var till: Int? = null
        while (a <= end) {
            val due = rentDueFor(ledger, a)
            if (due <= 0.0) {
                till = a
            } else if (rentPaidFor(ledger, a, entries) + 0.5 >= due) {
                till = a
            } else {
                break
            }
            a++
        }
        return till
    }

    fun rentAdvanceTotal(entries: List<Entry>): Double {
        var sum = 0.0
        val b = billableAbs()
        val regex = Regex("—\\s*([A-Za-z]+)\\s+(\\d{4})")
        for (e in entries) {
            if (e.type != "expense" || !e.note.contains("rent", ignoreCase = true)) continue
            val m = regex.find(e.note) ?: continue
            val mi = MONTHS.indexOfFirst { it.equals(m.groupValues[1], ignoreCase = true) }
            if (mi < 0) continue
            val yr = m.groupValues[2].toIntOrNull() ?: continue
            if (absKey(yr, mi) > b) sum += e.amount
        }
        return sum
    }

    fun rentYearPaidTotal(ledger: RentLedger, year: Int, entries: List<Entry>): Double {
        var sum = 0.0
        for (mi in 0 until 12) {
            sum += rentPaidFor(ledger, absKey(year, mi), entries)
        }
        return sum
    }

    fun allocateRentPayment(
        ledger: RentLedger,
        anchorAbs: Int,
        amount: Double,
        entries: List<Entry>
    ): RentAllocationResult {
        val plan = mutableListOf<RentAllocationItem>()
        var rem = amount
        var a = anchorAbs
        var guard = 0
        while (rem > 0.5 && guard < 36) {
            val due = rentDueFor(ledger, a)
            if (due <= 0.0) break
            val need = due - rentPaidFor(ledger, a, entries)
            if (need > 0.5) {
                val put = min(rem, need)
                plan.add(RentAllocationItem(a, put))
                rem -= put
            }
            a++
            guard++
        }
        return RentAllocationResult(plan, rem)
    }

    fun applyRentPlan(ledger: RentLedger, plan: List<RentAllocationItem>): RentLedger {
        val nextMonths = ledger.months.toMutableMap()
        for (p in plan) {
            val k = p.a.toString()
            nextMonths[k] = (nextMonths[k] ?: 0.0) + p.put
        }
        return ledger.copy(months = nextMonths, updatedAt = java.time.Instant.now().toString())
    }
}
