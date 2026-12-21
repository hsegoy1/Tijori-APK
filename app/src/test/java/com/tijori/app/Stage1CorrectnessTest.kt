package com.tijori.app

import com.tijori.app.data.AiModelRouter
import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.RentLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Stage1CorrectnessTest {

    @Test
    fun freeCashAndForecastExcludeCardSettlementAndUnpaidRentFromSpend() {
        // Spec test: bank 589,465, card 10,133, rent 24,295 -> free 555,037; card and rent are not added to spend.
        val today = LocalDate.of(2026, 12, 20)
        val entries = listOf(
            // Opening bank inflow so bank ends at 589,465 after bank expenses below
            Entry(id = "1", date = "2026-12-01", type = "income", amount = 612331.0, account = "Bank", category = "Salary", subcategory = "Monthly Salary", note = "Opening + salary"),
            // Bank spend in Dec: 22,866
            Entry(id = "2", date = "2026-12-05", type = "expense", amount = 12866.0, account = "Bank", category = "Shopping", subcategory = "Clothing", note = "Winter jacket + shoes"),
            Entry(id = "3", date = "2026-12-10", type = "expense", amount = 10000.0, account = "Bank", category = "Food & Dining", subcategory = "Eating Out", note = "Dining & groceries"),
            // Card spend in Dec: 10,133 (already counted in month spend = 32,999; creates card outstanding 10,133)
            Entry(id = "4", date = "2026-12-12", type = "expense", amount = 10133.0, account = "Credit Card", category = "Food & Dining", subcategory = "Eating Out", note = "Card dining")
        )
        // Two unpaid BS months (Kartik + Mangsir) totaling 24,295 (12,147.50 each)
        val billable = NepaliCalendar.billableAbs(today)
        val rentLedger = RentLedger(
            monthlyRent = 12147.5,
            startKey = billable - 1,
            months = emptyMap()
        )

        val summary = FinanceEngine.computeSummary(entries, rentLedger, today)
        assertEquals(589465.0, summary.bank, 0.01)
        assertEquals(10133.0, summary.ccDue, 0.01)
        assertEquals(24295.0, summary.unpaidRent, 0.01)
        assertEquals(555037.0, summary.freeCash, 0.01)
        assertEquals(34428.0, summary.cashStillToLeave, 0.01)
        assertEquals(32999.0, summary.monthSpend, 0.01)

        val forecast = FinanceEngine.computeMonthForecast(entries, rentLedger, today)
        assertEquals(32999.0, forecast.spentSoFar, 0.01)
        assertEquals(34428.0, forecast.cashStillToLeave, 0.01)
        // With only 3 spend days out of 20 elapsed days, median daily variable is 0, so expectedMonthSpend == spentSoFar (32,999).
        // Critically, neither 10,133 (card) nor 24,295 (unpaid rent) is added to expectedMonthSpend!
        assertEquals(32999.0, forecast.expectedMonthSpend, 0.01)
        assertTrue(forecast.expectedMonthSpend < 57294.0)
    }

    @Test
    fun transfersExcludedFromSpendAndSplitCountsUserShareOnly() {
        val today = LocalDate.of(2026, 12, 20)
        val entries = listOf(
            Entry(id = "1", date = "2026-12-01", type = "income", amount = 100000.0, account = "Bank", note = "Salary"),
            Entry(id = "2", date = "2026-12-05", type = "expense", amount = 5000.0, account = "Credit Card", note = "Groceries"),
            Entry(id = "3", date = "2026-12-10", type = "cc_payment", amount = 5000.0, account = "Bank", note = "Pay CC"),
            Entry(id = "4", date = "2026-12-11", type = "lending", amount = 20000.0, account = "Bank", person = "Abhishek", note = "Lent"),
            Entry(id = "5", date = "2026-12-12", type = "collect", amount = 5000.0, account = "Bank", person = "Abhishek", note = "Repaid"),
            Entry(id = "6", date = "2026-12-14", type = "split", amount = 400.0, totalAmount = 1200.0, account = "Bank", person = "Ranjan", personShare = 400.0, splitGroupId = "sg1", note = "Dinner"),
            Entry(id = "7", date = "2026-12-14", type = "split", amount = 400.0, totalAmount = 1200.0, account = "Bank", person = "Dinesh", personShare = 400.0, splitGroupId = "sg1", note = "Dinner")
        )
        val summary = FinanceEngine.computeSummary(entries, null, today)
        // Spend = 5000 (card groceries) + 400 (user's share of split, deduped) = 5400
        assertEquals(5400.0, summary.monthSpend, 0.01)
        // Owed money (15,000 + 800 = 15,800) must NEVER be added to freeCash
        // Bank = 100000 - 5000 (cc_pay) - 20000 (lend) + 5000 (collect) - 1200 (split total) = 78800
        assertEquals(78800.0, summary.bank, 0.01)
        assertEquals(0.0, summary.ccDue, 0.01)
        assertEquals(78800.0, summary.freeCash, 0.01)
        assertEquals(15800.0, summary.owedTotal, 0.01)
    }

    @Test
    fun weekdaysAreExactAndThursdayIsNeverLabeledWeekend() {
        assertEquals("Sunday", FinanceEngine.weekdayName("2026-12-20"))
        assertEquals("Monday", FinanceEngine.weekdayName("2026-12-21"))
        assertEquals("Thursday", FinanceEngine.weekdayName("2026-12-17"))

        val start = LocalDate.of(2026, 12, 14) // Monday
        val end = LocalDate.of(2026, 12, 20)   // Sunday
        val entries = listOf(
            Entry(id = "1", date = "2026-12-17", type = "expense", amount = 8500.0, note = "Thursday shopping"),
            Entry(id = "2", date = "2026-12-19", type = "expense", amount = 300.0, note = "Saturday tea")
        )
        val stats = FinanceEngine.computeWeekdayStats(entries, start, end)
        val peak = stats.maxByOrNull { it.averageSpend }
        assertEquals("Thursday", peak?.dayOfWeek)
    }

    @Test
    fun dailyZeroSpendWindowDoesNotLeakPriorDaysEatingOut() {
        val today = LocalDate.of(2026, 12, 20)
        val entries = (1..9).map { idx ->
            val day = 14 + (idx % 6) // 2026-12-14 .. 2026-12-19 (NOT today!)
            Entry(
                id = idx.toString(),
                date = "2026-12-$day",
                type = "expense",
                amount = 250.0,
                category = "Food & Dining",
                subcategory = "Eating Out",
                note = "Momo"
            )
        }
        val packet = FinanceEngine.computePeriodCorrectness("daily", entries, null, today)
        assertEquals("date:2026-12-20", packet.periodWindow)
        assertEquals("Sunday", packet.todayWeekday)
        assertEquals(0.0, packet.periodSpend, 0.01)
        assertEquals(0, packet.outsideFoodCount)
        assertEquals(0, packet.homeFoodCount)
    }

    @Test
    fun incompletePreviousMonthBaselineIsHidden() {
        val today = LocalDate.of(2026, 12, 20)
        val entries = listOf(
            // History only starts mid-November (incomplete month -> Rs 3,824)
            Entry(id = "1", date = "2026-11-18", type = "expense", amount = 2000.0, note = "Groceries"),
            Entry(id = "2", date = "2026-11-19", type = "expense", amount = 1824.0, note = "Dining"),
            Entry(id = "3", date = "2026-12-05", type = "expense", amount = 12000.0, note = "Shopping")
        )
        val base = FinanceEngine.computeBaseline(entries, "monthly", today)
        assertFalse(base.baselineValid)
        assertNull(base.comparableBaseline)
        assertNull(base.deltaPct)
    }

    @Test
    fun repeatCandidatesRequireAtLeastThreeOccurrences() {
        val start = LocalDate.of(2026, 12, 1)
        val end = LocalDate.of(2026, 12, 20)
        val entries = listOf(
            Entry(id = "1", date = "2026-12-02", type = "expense", amount = 630.0, note = "Cinema snack"),
            Entry(id = "2", date = "2026-12-03", type = "expense", amount = 120.0, note = "Momo"),
            Entry(id = "3", date = "2026-12-08", type = "expense", amount = 150.0, note = "Momo"),
            Entry(id = "4", date = "2026-12-01", type = "expense", amount = 40.0, note = "Milk tea"),
            Entry(id = "5", date = "2026-12-04", type = "expense", amount = 40.0, note = "Milk tea"),
            Entry(id = "6", date = "2026-12-09", type = "expense", amount = 40.0, note = "Milk tea")
        )
        val repeats = FinanceEngine.computeRepeatCandidates(entries, start, end, minCount = 3)
        assertEquals(1, repeats.size)
        assertEquals("Milk tea", repeats.first().first)
        assertEquals(3, repeats.first().second)
        assertEquals(120.0, repeats.first().third, 0.01)
    }

    @Test
    fun modelRoutingUsesHydrogenFirstNoDeprecatedGemini25AndPreservesFallbackTrace() {
        assertEquals("gemini-helium", AiModelRouter.DEEP_ANALYSIS_CHAIN.first().second)
        assertEquals("gemini-4-hydrogen", AiModelRouter.DEEP_ANALYSIS_CHAIN[1].second)
        val allGeminiModels = (AiModelRouter.DEEP_ANALYSIS_CHAIN + AiModelRouter.FAST_VISION_CHAIN + AiModelRouter.FAST_ENTRY_CHAIN)
            .filter { it.first == "gemini" }
            .map { it.second }
        assertTrue(allGeminiModels.none { AiModelRouter.isDeprecatedGeminiModel(it) })

        val aizaUrls = AiModelRouter.endpointsForGeminiKey("AIzaSyDummyKey123", "gemini-4-hydrogen")
        assertEquals(1, aizaUrls.size)
        assertTrue(aizaUrls.first().startsWith("https://generativelanguage.googleapis.com/"))

        val aqUrls = AiModelRouter.endpointsForGeminiKey("AQ.DummyAuthKey123", "gemini-4-hydrogen")
        assertEquals(2, aqUrls.size)
        assertTrue(aqUrls[0].startsWith("https://generativelanguage.googleapis.com/"))
        assertTrue(aqUrls[1].startsWith("https://aiplatform.googleapis.com/"))

        val diag = AiModelRouter.formatDiagnostic(
            usedModel = "gemini-3.8-flash",
            primaryModel = "gemini-4-hydrogen",
            thinkLevel = null,
            failedTraces = listOf("gemini-4-hydrogen: HTTP 429")
        )
        assertTrue(diag.contains("fallback"))
        assertTrue(diag.contains("gemini-4-hydrogen: HTTP 429"))
    }
}
