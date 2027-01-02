package com.tijori.app

import com.tijori.app.data.AtmCashEngine
import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.GlassHeroMetrics
import com.tijori.app.ui.GlassToastEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class Stage25GlassHeroAndToastTest {

    private fun entry(
        id: String,
        date: String,
        type: String,
        amount: Double,
        account: String = "Bank",
        note: String = "item",
        splitGroupId: String? = null,
        totalAmount: Double? = null
    ) = Entry(
        id = id,
        date = date,
        type = type,
        amount = amount,
        totalAmount = totalAmount,
        account = account,
        note = note,
        splitGroupId = splitGroupId
    )

    @Test
    fun weeklyBarsAlignMondayToSundayAndExcludePriorWeek() {
        // 2027-01-02 is Saturday; week is Mon 2026-12-28 .. Sun 2027-01-03
        val today = LocalDate.of(2027, 1, 2)
        val entries = listOf(
            entry("e0", "2026-12-27", "expense", 900.0, note = "last sunday"),
            entry("e1", "2026-12-28", "expense", 200.0, note = "monday chiya"),
            entry("e2", "2026-12-30", "expense", 500.0, note = "wed lunch"),
            entry("e3", "2027-01-01", "expense", 1200.0, note = "fri dinner"),
            entry("e4", "2027-01-02", "expense", 300.0, note = "sat taxi"),
            entry("e5", "2027-01-04", "expense", 700.0, note = "next monday")
        )

        val res = GlassHeroMetrics.computeCurrentWeekBars(entries, today)

        assertEquals("2026-12-28", res.weekStartIso)
        assertEquals("2027-01-03", res.weekEndIso)
        assertEquals(7, res.bars.size)
        assertEquals(listOf("M", "T", "W", "T", "F", "S", "S"), res.bars.map { it.shortLetter })
        assertEquals(DayOfWeek.MONDAY, res.bars[0].dayOfWeek)
        assertEquals(DayOfWeek.SUNDAY, res.bars[6].dayOfWeek)
        assertEquals(200.0, res.bars[0].amount, 0.01)
        assertEquals(0.0, res.bars[1].amount, 0.01)
        assertEquals(500.0, res.bars[2].amount, 0.01)
        assertEquals(1200.0, res.bars[4].amount, 0.01)
        assertEquals(300.0, res.bars[5].amount, 0.01)
        assertEquals(0.0, res.bars[6].amount, 0.01)
        assertEquals(2200.0, res.totalSpend, 0.01)
        assertEquals(4, res.peakDayIndex) // Friday
        assertTrue(res.bars[4].isPeak)
        assertTrue(res.bars[5].isToday)
        assertEquals(1.0f, res.bars[4].fractionOfMax, 0.001f)
        assertEquals(0.0f, res.bars[1].fractionOfMax, 0.001f)
    }

    @Test
    fun weeklyBarsDedupeSplitGroupsByShareAmount() {
        val today = LocalDate.of(2027, 1, 2)
        val entries = listOf(
            entry("s1", "2026-12-29", "split", amount = 450.0, totalAmount = 900.0, splitGroupId = "grp_1", note = "dinner"),
            entry("s2", "2026-12-29", "split", amount = 450.0, totalAmount = 900.0, splitGroupId = "grp_1", note = "dinner"),
            entry("e1", "2026-12-29", "expense", amount = 150.0, note = "snacks")
        )

        val res = GlassHeroMetrics.computeCurrentWeekBars(entries, today)

        assertEquals(600.0, res.bars[1].amount, 0.01) // Tuesday = 450 + 150, NOT 900 + 150
        assertEquals(600.0, res.totalSpend, 0.01)
    }

    @Test
    fun weeklyBarsExcludeNonSpendingTypesAndAtmTransfers() {
        val today = LocalDate.of(2027, 1, 2)
        val entries = listOf(
            entry("e1", "2026-12-28", "expense", 100.0),
            entry("c1", "2026-12-28", "cc_payment", 5000.0),
            entry("a1", "2026-12-29", "adjustment", 1200.0),
            entry("i1", "2026-12-29", "income", 40000.0),
            entry("l1", "2026-12-30", "lending", 2500.0),
            entry("co1", "2026-12-30", "collect", 2500.0),
            entry("atm1", "2026-12-31", AtmCashEngine.TYPE_ATM_WITHDRAWAL, 3000.0),
            entry("cashSpend", "2027-01-01", "expense", 250.0, account = AtmCashEngine.ACCOUNT_ATM_CASH)
        )

        val res = GlassHeroMetrics.computeCurrentWeekBars(entries, today)

        assertEquals(100.0, res.bars[0].amount, 0.01)
        assertEquals(250.0, res.bars[4].amount, 0.01)
        assertEquals(350.0, res.totalSpend, 0.01)
    }

    @Test
    fun weeklyBarsEmptyReturnsNullPeakAndZeroTotal() {
        val today = LocalDate.of(2027, 1, 2)
        val res = GlassHeroMetrics.computeCurrentWeekBars(emptyList(), today)
        assertEquals(0.0, res.totalSpend, 0.01)
        assertNull(res.peakDayIndex)
        assertTrue(res.bars.all { it.amount == 0.0 && it.fractionOfMax == 0f && !it.isPeak })
    }

    @Test
    fun monthlySavingsRingComputesSavedRatioAndClampsOverspend() {
        val today = LocalDate.of(2027, 1, 15)
        val normalEntries = listOf(
            entry("inc1", "2027-01-01", "income", 50000.0),
            entry("exp1", "2027-01-05", "expense", 15000.0)
        )
        val normalSummary = FinanceEngine.computeSummary(normalEntries, today = today)
        val normalRing = GlassHeroMetrics.computeMonthlySavingsRing(normalEntries, normalSummary, today)

        assertTrue(normalRing.hasIncome)
        assertEquals("Saved", normalRing.primaryLabel)
        assertEquals(35000.0, normalRing.primaryAmount, 0.01)
        assertEquals(0.70f, normalRing.ratio, 0.001f)
        assertFalse(normalRing.isOverspent)
        assertEquals("of Rs. 50,000 income", normalRing.secondaryLabel)

        val overEntries = listOf(
            entry("inc2", "2027-01-01", "income", 20000.0),
            entry("exp2", "2027-01-05", "expense", 32000.0)
        )
        val overSummary = FinanceEngine.computeSummary(overEntries, today = today)
        val overRing = GlassHeroMetrics.computeMonthlySavingsRing(overEntries, overSummary, today)

        assertTrue(overRing.hasIncome)
        assertEquals(-12000.0, overRing.primaryAmount, 0.01)
        assertEquals(0.0f, overRing.ratio, 0.001f)
        assertTrue(overRing.isOverspent)
    }

    @Test
    fun monthlySavingsRingFallsBackToMonthPaceWithoutIncome() {
        val today = LocalDate.of(2027, 1, 10)
        val entries = listOf(entry("e1", "2027-01-04", "expense", 4200.0))
        val summary = FinanceEngine.computeSummary(entries, today = today)
        val ring = GlassHeroMetrics.computeMonthlySavingsRing(entries, summary, today)

        assertFalse(ring.hasIncome)
        assertEquals("Month pace", ring.primaryLabel)
        assertEquals(4200.0, ring.primaryAmount, 0.01)
        assertEquals("Day 10 of 31", ring.secondaryLabel)
        assertEquals(10f / 31f, ring.ratio, 0.001f)
        assertFalse(ring.isOverspent)
    }

    @Test
    fun glassToastEventPrivacyMaskingHidesExactAmount() {
        val expenseEvent = GlassToastEvent(
            id = 1L,
            title = "Coffee",
            subtitle = "Logged · Bank",
            amountRs = 260.0,
            isPositive = false
        )
        val incomeEvent = GlassToastEvent(
            id = 2L,
            title = "Salary",
            subtitle = "Added · Bank",
            amountRs = 85000.0,
            isPositive = true
        )

        assertEquals("Rs. 260", GlassHeroMetrics.formatGlassToastAmount(expenseEvent.amountRs!!, expenseEvent.isPositive, masked = false))
        assertEquals("+Rs. 85,000", GlassHeroMetrics.formatGlassToastAmount(incomeEvent.amountRs!!, incomeEvent.isPositive, masked = false))
        assertEquals("• • •", GlassHeroMetrics.formatGlassToastAmount(expenseEvent.amountRs!!, expenseEvent.isPositive, masked = true))
        assertEquals("• • •", GlassHeroMetrics.formatGlassToastAmount(incomeEvent.amountRs!!, incomeEvent.isPositive, masked = true))
    }
}
