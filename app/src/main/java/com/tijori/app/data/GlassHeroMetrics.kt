package com.tijori.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

data class WeeklyBarPoint(
    val dateIso: String,
    val dayOfWeek: DayOfWeek,
    val shortLetter: String,
    val fullDayName: String,
    val amount: Double,
    val fractionOfMax: Float,
    val isToday: Boolean,
    val isPeak: Boolean
)

data class CurrentWeekBarsData(
    val weekStartIso: String,
    val weekEndIso: String,
    val bars: List<WeeklyBarPoint>,
    val totalSpend: Double,
    val maxDaySpend: Double,
    val peakDayIndex: Int?
)

data class MonthlySavingsRingData(
    val hasIncome: Boolean,
    val ratio: Float,
    val primaryLabel: String,
    val primaryAmount: Double,
    val secondaryLabel: String,
    val monthIncome: Double,
    val monthSpend: Double,
    val dayOfMonth: Int,
    val daysInMonth: Int,
    val isOverspent: Boolean
)

/**
 * Pure-JVM metrics and privacy-safe formatting for the Morphing Home Hero Card
 * and Floating Frosted Confirmation Pill. Zero android.* imports.
 */
object GlassHeroMetrics {

    private val WEEK_LETTERS = listOf("M", "T", "W", "T", "F", "S", "S")

    fun computeCurrentWeekBars(
        entries: List<Entry>,
        today: LocalDate = LocalDate.now()
    ): CurrentWeekBarsData {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val sunday = monday.plusDays(6)
        val mondayIso = monday.toString()
        val sundayIso = sunday.toString()

        val dedupedRealSpend = FinanceEngine.dedupeSplitGroups(entries).filter { e ->
            (e.type == "expense" || e.type == "split") &&
                e.date >= mondayIso && e.date <= sundayIso
        }

        val byDate = dedupedRealSpend
            .groupBy { it.date }
            .mapValues { (_, list) -> round(list.sumOf { it.amount } * 100.0) / 100.0 }

        val rawAmounts = (0..6).map { offset ->
            val d = monday.plusDays(offset.toLong())
            byDate[d.toString()] ?: 0.0
        }
        val maxDaySpend = rawAmounts.maxOrNull() ?: 0.0
        val peakIdx = if (maxDaySpend > 0.005) rawAmounts.indexOfFirst { abs(it - maxDaySpend) < 0.005 } else null
        val totalSpend = round(rawAmounts.sum() * 100.0) / 100.0

        val bars = (0..6).map { offset ->
            val d = monday.plusDays(offset.toLong())
            val amt = rawAmounts[offset]
            val frac = if (maxDaySpend > 0.005 && amt > 0.005) {
                (amt / maxDaySpend).toFloat().coerceIn(0f, 1f)
            } else 0f
            WeeklyBarPoint(
                dateIso = d.toString(),
                dayOfWeek = d.dayOfWeek,
                shortLetter = WEEK_LETTERS[offset],
                fullDayName = d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US),
                amount = amt,
                fractionOfMax = frac,
                isToday = d == today,
                isPeak = peakIdx == offset
            )
        }

        return CurrentWeekBarsData(
            weekStartIso = mondayIso,
            weekEndIso = sundayIso,
            bars = bars,
            totalSpend = totalSpend,
            maxDaySpend = maxDaySpend,
            peakDayIndex = peakIdx
        )
    }

    fun computeMonthlySavingsRing(
        entries: List<Entry>,
        summary: BalancesSummary,
        today: LocalDate = LocalDate.now()
    ): MonthlySavingsRingData {
        val curYm = today.toString().take(7)
        val todayStr = today.toString()
        val monthEntries = entries.filter { it.date.startsWith(curYm) && it.date <= todayStr }
        val monthIncome = if (summary.monthIncome > 0.0) {
            summary.monthIncome
        } else {
            monthEntries.filter { it.type == "income" }.sumOf { it.amount }
        }
        val monthSpend = if (summary.monthSpend > 0.0 || monthEntries.none { it.type == "expense" || it.type == "split" }) {
            summary.monthSpend
        } else {
            FinanceEngine.sumExpenseLike(monthEntries)
        }
        val dom = today.dayOfMonth
        val daysInMonth = today.lengthOfMonth()

        return if (monthIncome > 0.5) {
            val saved = round((monthIncome - monthSpend) * 100.0) / 100.0
            val ratio = ((monthIncome - monthSpend) / monthIncome).coerceIn(0.0, 1.0).toFloat()
            MonthlySavingsRingData(
                hasIncome = true,
                ratio = ratio,
                primaryLabel = "Saved",
                primaryAmount = saved,
                secondaryLabel = "of ${fmtRs(monthIncome, masked = false)} income",
                monthIncome = monthIncome,
                monthSpend = monthSpend,
                dayOfMonth = dom,
                daysInMonth = daysInMonth,
                isOverspent = saved < -0.5
            )
        } else {
            val dayFraction = (dom.toFloat() / daysInMonth.coerceAtLeast(1).toFloat()).coerceIn(0.05f, 1f)
            MonthlySavingsRingData(
                hasIncome = false,
                ratio = dayFraction,
                primaryLabel = "Month pace",
                primaryAmount = monthSpend,
                secondaryLabel = "Day $dom of $daysInMonth",
                monthIncome = 0.0,
                monthSpend = monthSpend,
                dayOfMonth = dom,
                daysInMonth = daysInMonth,
                isOverspent = false
            )
        }
    }

    fun formatGlassToastAmount(
        amountRs: Double,
        isPositive: Boolean = false,
        masked: Boolean = false
    ): String {
        if (masked) return "• • •"
        val clean = fmtRs(abs(amountRs), masked = false)
        return if (isPositive) "+$clean" else clean
    }
}
