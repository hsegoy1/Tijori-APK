package com.tijori.app

import com.tijori.app.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class Stage24InsightsChartsTest {

    private val today = LocalDate.of(2026, 12, 20)

    private fun sampleEntries(): List<Entry> = listOf(
        // Income
        Entry(id = "1", date = "2026-12-01", type = "income", amount = 85000.0, account = "Bank", note = "Salary"),
        Entry(id = "2", date = "2026-11-01", type = "income", amount = 80000.0, account = "Bank", note = "Salary"),
        Entry(id = "3", date = "2026-10-01", type = "income", amount = 80000.0, account = "Bank", note = "Salary"),
        // Rent & Bills
        Entry(id = "10", date = "2026-12-03", type = "expense", amount = 14000.0, category = "Home and bills", subcategory = "Rent", categoryId = "home_bills.rent", account = "Bank", note = "Monthly rent"),
        Entry(id = "11", date = "2026-11-03", type = "expense", amount = 14000.0, category = "Home and bills", subcategory = "Rent", categoryId = "home_bills.rent", account = "Bank", note = "Monthly rent"),
        // Split expense (duplicated across 2 friends -> MUST dedupe to 1 share of 600!)
        Entry(id = "20", date = "2026-12-06", type = "split", amount = 600.0, totalAmount = 1800.0, category = "Eating out", subcategory = "Meal", categoryId = "eat_out.meal", account = "Bank", person = "Dinesh", personShare = 600.0, splitGroupId = "sg_dinner", note = "Team dinner"),
        Entry(id = "21", date = "2026-12-06", type = "split", amount = 600.0, totalAmount = 1800.0, category = "Eating out", subcategory = "Meal", categoryId = "eat_out.meal", account = "Bank", person = "Suman", personShare = 600.0, splitGroupId = "sg_dinner", note = "Team dinner"),
        // More categories for top-4 + Others test
        Entry(id = "30", date = "2026-12-08", type = "expense", amount = 5000.0, category = "Home food", subcategory = "Protein", categoryId = "home_food.protein", account = "Bank", note = "Chicken & eggs"),
        Entry(id = "31", date = "2026-12-10", type = "expense", amount = 2500.0, category = "Transport", subcategory = "Scooter fuel", categoryId = "transport.fuel", account = "Bank", note = "Petrol"),
        Entry(id = "32", date = "2026-12-12", type = "expense", amount = 1800.0, category = "Shopping", subcategory = "Clothing", categoryId = "shopping.clothing", account = "Credit Card", note = "Jacket"),
        Entry(id = "33", date = "2026-12-14", type = "expense", amount = 900.0, category = "Health", subcategory = "Medical", categoryId = "health.medical", account = "Bank", note = "Pharmacy"),
        Entry(id = "34", date = "2026-12-15", type = "expense", amount = 400.0, category = "Social and fun", subcategory = "Movies", categoryId = "social_fun.movies", account = "Bank", note = "Cinema"),
        // Non-spend entries (MUST be excluded from spend totals!)
        Entry(id = "90", date = "2026-12-16", type = "cc_payment", amount = 1800.0, account = "Bank", note = "CC settlement"),
        Entry(id = "91", date = "2026-12-16", type = "adjustment", amount = -500.0, account = "Bank", note = "Reconcile adj"),
        Entry(id = "92", date = "2026-12-17", type = "lending", amount = 3000.0, account = "Bank", person = "Raju", note = "Lent Raju"),
        // Last month food/transport
        Entry(id = "100", date = "2026-11-12", type = "expense", amount = 6000.0, category = "Home food", subcategory = "Protein", categoryId = "home_food.protein", account = "Bank", note = "Groceries"),
        Entry(id = "101", date = "2026-11-15", type = "expense", amount = 3000.0, category = "Transport", subcategory = "Scooter fuel", categoryId = "transport.fuel", account = "Bank", note = "Petrol")
    )

    @Test
    fun spendingMix_dedupesSplits_excludesNonSpend_andTop4PlusOthersTotals100() {
        val data = FinanceChartsEngine.buildDashboardData(
            entries = sampleEntries(),
            timeframe = ChartTimeframe.THIS_MONTH,
            today = today
        )
        // 14000 + 600 (deduped!) + 5000 + 2500 + 1800 + 900 + 400 = 25200
        assertEquals(25200.0, data.spendingMix.totalSpend, 0.01)
        assertEquals(5, data.spendingMix.slices.size)
        assertEquals("Others", data.spendingMix.slices.last().label)
        assertEquals(100, data.spendingMix.slices.sumOf { it.pct })
        assertEquals(data.spendingMix.totalSpend, data.spendingMix.slices.sumOf { it.amount }, 0.02)
    }

    @Test
    fun monthlyRings_computesThisMonthAndLastMonthWith4Rings() {
        val data = FinanceChartsEngine.buildDashboardData(
            entries = sampleEntries(),
            monthlySavingsGoal = 25000.0,
            today = today
        )
        assertEquals("Dec", data.monthlyRings.thisMonth.monthLabel)
        assertEquals("Nov", data.monthlyRings.lastMonth.monthLabel)
        assertEquals(4, data.monthlyRings.thisMonth.rings.size)
        assertEquals(4, data.monthlyRings.lastMonth.rings.size)
        assertEquals(25200.0, data.monthlyRings.thisMonth.centerSpend, 0.01)
        assertEquals(23000.0, data.monthlyRings.lastMonth.centerSpend, 0.01)
        assertTrue(data.monthlyRings.thisMonth.rings.all { it.progress in 0f..1f })
    }

    @Test
    fun cashflowTrend_returns6MonthsWithExactNetAndSplitPct() {
        val data = FinanceChartsEngine.buildDashboardData(entries = sampleEntries(), today = today)
        assertEquals(6, data.cashflowTrend.points.size)
        assertEquals("2026-12", data.cashflowTrend.points.last().monthKey)
        val dec = data.cashflowTrend.points.last()
        assertEquals(85000.0, dec.income, 0.01)
        assertEquals(25200.0, dec.spend, 0.01)
        assertEquals(59800.0, dec.net, 0.01)
        assertEquals(100, dec.incomePct + dec.spendPct)
    }

    @Test
    fun weekdayRhythm_has7DaysAndExactBucketTotals() {
        val data = FinanceChartsEngine.buildDashboardData(entries = sampleEntries(), today = today)
        assertEquals(7, data.weekdayRhythm.days.size)
        assertEquals("Mon", data.weekdayRhythm.days.first().dayLabel)
        assertEquals("Sun", data.weekdayRhythm.days.last().dayLabel)
        assertEquals(25200.0, data.weekdayRhythm.grandTotal, 0.01)
        assertEquals(
            data.weekdayRhythm.grandTotal,
            data.weekdayRhythm.totalEveryday + data.weekdayRhythm.totalEatingOut + data.weekdayRhythm.totalFixedOther,
            0.01
        )
    }

    @Test
    fun waterfall_conservesIncomeMinusOutflowsEqualsNetLeft() {
        val data = FinanceChartsEngine.buildDashboardData(entries = sampleEntries(), today = today)
        val wf = data.waterfall
        assertFalse(wf.usedStartCashFallback)
        assertEquals(85000.0, wf.baseAmount, 0.01)
        assertEquals(25200.0, wf.totalOutflows, 0.01)
        assertEquals(59800.0, wf.netLeft, 0.01)
        assertEquals(wf.baseAmount - wf.totalOutflows, wf.netLeft, 0.01)
        assertEquals(6, wf.steps.size)
        assertEquals(wf.netLeft, wf.steps.last().endY, 0.01)
    }

    @Test
    fun cashPulse_computesRunningBalanceAnd7DayMovingAverage() {
        val data = FinanceChartsEngine.buildDashboardData(entries = sampleEntries(), today = today)
        assertEquals(20, data.cashPulse.points.size)
        val last = data.cashPulse.points.last()
        assertEquals("2026-12-20", last.dateIso)
        // Expected 7-day average equals average of last 7 points' balance
        val last7Avg = data.cashPulse.points.takeLast(7).map { it.balance }.average()
        assertEquals(last7Avg, last.ma7, 0.05)
        assertEquals(data.cashPulse.currentBalance - data.cashPulse.startBalance, data.cashPulse.deltaRs, 0.01)
    }

    @Test
    fun budgetArcAndHeatmap_computePaceMarkerAndNoSpendDays() {
        val data = FinanceChartsEngine.buildDashboardData(
            entries = sampleEntries(),
            monthlySavingsGoal = 25000.0,
            today = today
        )
        // Budget = 85000 - 25000 = 60000
        assertEquals(60000.0, data.budgetArc.budget, 0.01)
        assertEquals(20f / 31f, data.budgetArc.paceMarkerRatio, 0.01f)
        assertEquals(11, data.budgetArc.daysLeft)
        assertEquals("GOOD", data.budgetArc.status)

        // Heatmap has 31 days in Dec 2026; 20 elapsed days; spend on 7 distinct days (3,6,8,10,12,14,15) -> 13 no-spend days
        assertEquals(31, data.spendHeatmap.days.size)
        assertEquals(13, data.spendHeatmap.noSpendDays)
        assertEquals(14000.0, data.spendHeatmap.maxDaySpend, 0.01)
    }

    @Test
    fun chartAiAnnotations_parsesStrictJson_rejectsBannedJargon_andChangesDataHashOnNewEntry() {
        val d1 = FinanceChartsEngine.buildDashboardData(entries = sampleEntries(), today = today)
        val d2 = FinanceChartsEngine.buildDashboardData(
            entries = sampleEntries() + Entry(id = "999", date = "2026-12-18", type = "expense", amount = 700.0, category = "Eating out", note = "Pizza"),
            today = today
        )
        assertNotEquals(d1.dataHash, d2.dataHash)

        // Offline fallback has all 8 keys and zero banned CA jargon
        val offline = FinanceChartsEngine.buildOfflineChartCaptions(d1)
        assertTrue(offline.isOfflineFallback)
        assertEquals(FinanceChartsEngine.CAPTION_KEYS.toSet(), offline.captions.keys)
        val allOfflineText = (listOf(offline.spotlight) + offline.captions.values).joinToString(" ").lowercase()
        for (term in FinanceChartsEngine.BANNED_CA_JARGON) {
            assertFalse("Found banned jargon '$term'", allOfflineText.contains(term))
        }

        // Strict JSON parser keeps clean captions and swaps out jargon-containing captions with fallback
        val aiRaw = """
            {
              "spotlight": "Rent and bills took the biggest chunk at Rs. 14,000.",
              "captions": {
                "mix": "Home and bills leads at 56% this month.",
                "rings": "Your liquidity management ratio is strong.",
                "trend": "Kept 70.4% of income across 6 months.",
                "rhythm": "Thursday is your heaviest day.",
                "waterfall": "Rs. 59.8K left after Rs. 25.2K spent.",
                "pulse": "Balance stayed healthy all month.",
                "budget": "Well under pace with 11d left.",
                "heatmap": "12 no-spend days so far!"
              },
              "highlightDate": "2026-12-03",
              "highlightReason": "Rent payment"
            }
        """.trimIndent()
        val parsed = FinanceChartsEngine.parseChartAiResponse(aiRaw, d1, "gemini-3.5-flash-lite")
        assertNotNull(parsed)
        assertFalse(parsed!!.isOfflineFallback)
        assertEquals("Home and bills leads at 56% this month.", parsed.captions["mix"])
        // Jargon caption replaced cleanly with safe offline fallback
        assertFalse(parsed.captions["rings"]!!.lowercase().contains("liquidity"))
        assertEquals(offline.captions["rings"], parsed.captions["rings"])
        assertEquals("2026-12-03", parsed.highlightDate)
    }

    @Test
    fun privacyFormatters_maskAllDigitsWhenHidden() {
        assertEquals("••••", FinanceChartsEngine.formatAxisCompact(24850.0, masked = true))
        assertEquals("••••", FinanceChartsEngine.formatCompactRs(24850.0, masked = true))
        assertEquals("••••", FinanceChartsEngine.formatSignedDeltaRs(-1800.0, masked = true))
        assertFalse(FinanceChartsEngine.formatCompactRs(85000.0, masked = true).any { it.isDigit() })
    }
}
