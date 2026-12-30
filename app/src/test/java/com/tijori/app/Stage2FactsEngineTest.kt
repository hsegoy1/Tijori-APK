package com.tijori.app

import com.tijori.app.data.Entry
import com.tijori.app.data.FactConfidence
import com.tijori.app.data.FactKind
import com.tijori.app.data.FactsEngine
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.RentAllocationItem
import com.tijori.app.data.RentHistoryPoint
import com.tijori.app.data.RentLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Stage2FactsEngineTest {

    @Test
    fun bsCalendarYearRolloverAndMultiMonthRentAllocationEdges() {
        // Edge 1: Dec 31, 2026 AD and Jan 1, 2027 AD MUST stay in the same BS year (2083, Poush)
        val dec31 = NepaliCalendar.getNepaliDate(LocalDate.of(2026, 12, 31))
        val jan01 = NepaliCalendar.getNepaliDate(LocalDate.of(2027, 1, 1))
        assertEquals(2083, dec31.year)
        assertEquals(2083, jan01.year)
        assertEquals("Poush", dec31.monthName)
        assertEquals("Poush", jan01.monthName)

        // Edge 2: Chaitra 2083 -> Baisakh 2084 absKey continuity
        val chaitra2083 = NepaliCalendar.absKey(2083, 11)
        val baisakh2084 = NepaliCalendar.absKey(2084, 0)
        assertEquals(chaitra2083 + 1, baisakh2084)
        assertEquals("Chaitra 2083", NepaliCalendar.absToLabel(chaitra2083))
        assertEquals("Baisakh 2084", NepaliCalendar.absToLabel(baisakh2084))

        // Edge 3: Mid-year rent hike via rentHistory + multi-month rentAllocation must NOT double-count payment
        val kartik = NepaliCalendar.absKey(2083, 6)
        val mangsir = NepaliCalendar.absKey(2083, 7)
        val ledger = RentLedger(
            monthlyRent = 12000.0,
            startKey = kartik,
            months = emptyMap(),
            rentHistory = listOf(
                RentHistoryPoint(fromKey = kartik, amount = 12000.0),
                RentHistoryPoint(fromKey = mangsir, amount = 13000.0)
            )
        )
        // Pay Rs 18,000 covering Kartik (12,000 full) + Mangsir (6,000 partial -> 7,000 remaining)
        val partialEntry = Entry(
            id = "rent_1",
            date = "2026-12-15",
            type = "expense",
            amount = 18000.0,
            category = "Housing & Utilities",
            subcategory = "Rent",
            note = "Rent — Kartik 2083 + Mangsir 2083 (incl. advance)",
            rentAllocation = listOf(
                RentAllocationItem(a = kartik, put = 12000.0),
                RentAllocationItem(a = mangsir, put = 6000.0)
            )
        )
        val rem = NepaliCalendar.rentRemainingMonths(ledger, listOf(partialEntry), LocalDate.of(2026, 12, 20))
        assertEquals(1, rem.size)
        assertEquals(mangsir, rem.first().absKey)
        assertEquals(7000.0, rem.first().remaining, 0.01)
    }

    @Test
    fun splitSharesCountUserOnceInSpendAndTrackReceivablesWithEvidenceAndPrivacyAliases() {
        val today = LocalDate.of(2026, 12, 20)
        val entries = listOf(
            Entry(id = "inc1", date = "2026-12-01", type = "income", amount = 100000.0, account = "Bank", note = "Salary"),
            // 3-way split of Rs 1,500 dinner: user share 500, Abhishek 600, Ranjan 400 (shared splitGroupId!)
            Entry(
                id = "sp_1", date = "2026-11-20", type = "split",
                amount = 500.0, totalAmount = 1500.0, account = "Bank",
                category = "Food & Dining", subcategory = "Eating Out",
                person = "Abhishek", personShare = 600.0, splitGroupId = "sg_dinner", note = "Kalimati dinner"
            ),
            Entry(
                id = "sp_2", date = "2026-11-20", type = "split",
                amount = 500.0, totalAmount = 1500.0, account = "Bank",
                category = "Food & Dining", subcategory = "Eating Out",
                person = "Ranjan", personShare = 400.0, splitGroupId = "sg_dinner", note = "Kalimati dinner"
            ),
            // Separate older lending to Abhishek (48 days ago -> 45d+ bucket)
            Entry(
                id = "lend_1", date = "2026-11-02", type = "lending",
                amount = 20000.0, account = "Bank", person = "Abhishek", note = "Ticket advance"
            )
        )

        val bundle = FactsEngine.buildFacts("monthly", entries, null, null, today = today)
        val shelf = bundle.byId("tijori_shelf")!!
        // Bank = 100,000 - 1,500 (total split paid) - 20,000 (lending) = 78,500
        assertEquals(78500.0, shelf.values["bank"] as Double, 0.01)
        assertEquals(78500.0, shelf.values["freeCash"] as Double, 0.01)
        assertEquals(21000.0, shelf.values["owedToUser"] as Double, 0.01)

        // Period spend in Dec is 0 (split was in Nov; lending is a transfer, not spend)
        val spend = bundle.byId("period_spend")!!
        assertEquals(0.0, spend.values["amount"] as Double, 0.01)

        // Receivables aliased to P1 (Abhishek 20,600, 48d -> 45d+) and P2 (Ranjan 400, 30d -> 30d+)
        assertEquals("Abhishek", bundle.personAliasToReal["P1"])
        assertEquals("Ranjan", bundle.personAliasToReal["P2"])

        val recP1 = bundle.byId("receivable_p1")!!
        assertEquals("P1", recP1.values["personAlias"])
        assertEquals(20600.0, recP1.values["amount"] as Double, 0.01)
        assertEquals(48, recP1.values["daysOverdue"])
        assertEquals("45d+", recP1.values["ageBucket"])
        assertTrue(recP1.evidence.containsAll(listOf("sp_1", "lend_1")))

        val recP2 = bundle.byId("receivable_p2")!!
        assertEquals(400.0, recP2.values["amount"] as Double, 0.01)
        assertEquals("30d+", recP2.values["ageBucket"])
        assertEquals(listOf("sp_2"), recP2.evidence)

        // Placeholder renderer restores P1 -> Abhishek and formats Rs. locally
        val rendered = FactsEngine.renderPlaceholders(
            "{receivable_p1.personAlias} owes {receivable_p1.amount} ({receivable_p1.daysOverdue} days)",
            bundle
        )
        assertEquals("Abhishek owes Rs. 20,600 (48 days)", rendered)
    }

    @Test
    fun missingExpectedBillAndHabitsVsOneOffsAndDataConfidence() {
        val today = LocalDate.of(2026, 12, 20)
        val entries = mutableListOf<Entry>()

        // 3 prior cycles of Internet/Mobile paid around the 5th -> missing on Dec 20 (20 >= 5 + 3)
        entries.add(Entry(id = "net_1", date = "2026-09-05", type = "expense", amount = 1500.0, category = "Housing & Utilities", subcategory = "Internet/Mobile", note = "Worldlink"))
        entries.add(Entry(id = "net_2", date = "2026-10-06", type = "expense", amount = 1500.0, category = "Housing & Utilities", subcategory = "Internet/Mobile", note = "Worldlink"))
        entries.add(Entry(id = "net_3", date = "2026-11-05", type = "expense", amount = 1500.0, category = "Housing & Utilities", subcategory = "Internet/Mobile", note = "Worldlink"))

        // Regular everyday spend across 6+ weeks so median is small (~150) and historyDays >= 42
        entries.add(Entry(id = "t1", date = "2026-11-10", type = "expense", amount = 40.0, category = "Food & Dining", subcategory = "Tea & Coffee", note = "Milk tea"))
        entries.add(Entry(id = "t2", date = "2026-11-25", type = "expense", amount = 40.0, category = "Food & Dining", subcategory = "Tea & Coffee", note = "Milk tea"))
        entries.add(Entry(id = "t3", date = "2026-12-16", type = "expense", amount = 40.0, category = "Food & Dining", subcategory = "Tea & Coffee", note = "Milk tea"))
        entries.add(Entry(id = "t4", date = "2026-12-18", type = "expense", amount = 40.0, category = "Food & Dining", subcategory = "Tea & Coffee", note = "Milk tea"))

        // Rare & large one-off in December (Rs 3,000 degree fee)
        entries.add(Entry(id = "deg_1", date = "2026-12-14", type = "expense", amount = 3000.0, category = "Miscellaneous", subcategory = "Uncategorized", note = "Degree certificate fee"))

        val bundle = FactsEngine.buildFacts("monthly", entries, null, null, today = today)

        // Missing expected bill detected with 3 cycles
        val missingNet = bundle.byId("missing_bill_internet_mobile")
        assertNotNull(missingNet)
        assertEquals(1500.0, missingNet!!.values["expectedAmount"] as Double, 0.01)
        assertEquals(3, missingNet.values["cyclesCount"])
        assertEquals(3, missingNet.evidence.size)

        // Habit detected (Milk tea: 4x across >= 2 ISO weeks)
        val teaHabit = bundle.byId("habit_milk_tea")
        assertNotNull(teaHabit)
        assertEquals(4, teaHabit!!.values["count"])
        assertEquals(FactConfidence.HIGH, teaHabit.confidence)

        // One-off detected & subtracted from everydaySpend
        val degOneOff = bundle.byId("one_off_deg_1")
        assertNotNull(degOneOff)
        val spend = bundle.byId("period_spend")!!
        assertEquals(3080.0, spend.values["amount"] as Double, 0.01)
        assertEquals(3000.0, spend.values["oneOffSpend"] as Double, 0.01)
        assertEquals(80.0, spend.values["everydaySpend"] as Double, 0.01)

        // Data confidence gap detected (many unlogged days in last 14d without confirmed_no_spend)
        val conf = bundle.byId("data_confidence")
        assertNotNull(conf)
        assertTrue((conf!!.values["unloggedDays"] as Int) >= 3)
    }

    @Test
    fun quietDayWorksCleanlyWithoutKitchen() {
        val today = LocalDate.of(2026, 12, 20)
        val entries = listOf(
            Entry(id = "inc1", date = "2026-12-01", type = "income", amount = 50000.0, account = "Bank", note = "Salary")
        )
        val bundle = FactsEngine.buildFacts("daily", entries, null, today = today)
        assertTrue(bundle.isQuietDay)
        assertNull(bundle.byId("rent_unpaid"))
    }

    @Test
    fun dismissedFactsAndKindsAreFilteredBeforeLlmSeesThem() {
        val today = LocalDate.of(2026, 12, 20)
        val entries = listOf(
            Entry(id = "e1", date = "2026-12-10", type = "expense", amount = 5000.0, account = "Credit Card", note = "Shoes")
        )
        val bundle = FactsEngine.buildFacts(
            periodType = "daily",
            entries = entries,
            dismissedFactIds = setOf("card_due"),
            dismissedKinds = setOf(FactKind.FORECAST),
            today = today
        )
        assertNull(bundle.byId("card_due"))
        assertTrue(bundle.byKind(FactKind.FORECAST).isEmpty())
        assertNotNull(bundle.byId("tijori_shelf"))
    }
}
