package com.tijori.app

import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.ParsedStatement
import com.tijori.app.data.StatementParser
import com.tijori.app.data.StatementRow
import com.tijori.app.data.TallyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage13V28TallySyncTest {

    @Test
    fun expenseAfterStatementEndDoesNotChangeGapOrMissingOnStatement() {
        val stmt = ParsedStatement(
            sourceName = "NMB Bank",
            fileName = "nmb.pdf",
            closingBalance = 1000.0,
            rows = listOf(
                StatementRow("r1", "NMB Bank", "2026-12-15", description = "Lunch", debit = 200.0, balance = 1000.0)
            )
        )
        val entries = listOf(
            Entry(id = "open", date = "2026-12-10", type = "income", amount = 1200.0, account = "Bank", note = "Opening"),
            Entry(id = "e1", date = "2026-12-15", type = "expense", amount = 200.0, account = "Bank", note = "Lunch"),
            Entry(id = "after", date = "2026-12-18", type = "expense", amount = 250.0, account = "Bank", note = "Groceries later")
        )
        val res = TallyEngine.reconcileWeekly(
            statements = listOf(stmt),
            tijoriEntries = entries,
            windowStart = "2026-12-15",
            windowEnd = "2026-12-15"
        )
        assertEquals("2026-12-15", res.balanceAsOfDate)
        assertEquals(0.0, res.closingBalanceGap!!, 0.01)
        assertTrue(res.missingOnStatement.isEmpty())
    }

    @Test
    fun feeToleranceRejectsRs40VsRs60AndAllows3PercentOnLargeAmount() {
        val stmt = ParsedStatement(
            sourceName = "NMB Bank",
            fileName = "nmb.pdf",
            rows = listOf(
                StatementRow("small", "NMB Bank", "2026-12-15", description = "Tea", debit = 60.0),
                StatementRow("large", "NMB Bank", "2026-12-15", description = "Vendor", debit = 1020.0)
            )
        )
        val entries = listOf(
            Entry(id = "e_small", date = "2026-12-15", type = "expense", amount = 40.0, account = "Bank", note = "Tea"),
            Entry(id = "e_large", date = "2026-12-15", type = "expense", amount = 1000.0, account = "Bank", note = "Vendor")
        )
        val res = TallyEngine.reconcileWeekly(
            statements = listOf(stmt),
            tijoriEntries = entries,
            windowStart = "2026-12-15",
            windowEnd = "2026-12-15"
        )
        assertEquals(1, res.amountMismatches.size)
        assertEquals("e_large", res.amountMismatches.first().entry.id)
        assertEquals(1, res.missingInTijori.size)
        assertEquals("small", res.missingInTijori.first().id)
    }

    @Test
    fun rankedExactMatchPrefersSameDayEntryOverEarlierEntry() {
        val stmt = ParsedStatement(
            sourceName = "NMB Bank",
            fileName = "nmb.pdf",
            rows = listOf(
                StatementRow("r80", "NMB Bank", "2026-12-16", description = "QR Store", debit = 80.0)
            )
        )
        // Put the 2-day-old entry FIRST to confirm greedy order no longer wins
        val entries = listOf(
            Entry(id = "old_80", date = "2026-12-14", type = "expense", amount = 80.0, account = "Bank", note = "Coffee"),
            Entry(id = "same_80", date = "2026-12-16", type = "expense", amount = 80.0, account = "Bank", note = "Coffee")
        )
        val res = TallyEngine.reconcileWeekly(
            statements = listOf(stmt),
            tijoriEntries = entries,
            windowStart = "2026-12-14",
            windowEnd = "2026-12-17"
        )
        assertEquals(1, res.matched.size)
        assertEquals(listOf("same_80"), res.matched.first().entryIds)
    }

    @Test
    fun subsetSumIsSuggestedFirstAndMatchedWhenRemembered() {
        val row = StatementRow("r150", "NMB Bank", "2026-12-15", description = "QR · ODAN SEK", debit = 150.0, balance = 500.0)
        val stmt = ParsedStatement("NMB Bank", "nmb.pdf", closingBalance = 500.0, rows = listOf(row))
        val entries = listOf(
            Entry(id = "a", date = "2026-12-15", type = "expense", amount = 50.0, account = "Bank", note = "Tea"),
            Entry(id = "b", date = "2026-12-15", type = "expense", amount = 100.0, account = "Bank", note = "Snacks")
        )
        val first = TallyEngine.reconcileWeekly(listOf(stmt), entries, windowStart = "2026-12-15", windowEnd = "2026-12-15")
        assertEquals(0, first.matched.size)
        assertEquals(1, first.subsetSuggestions.size)
        assertEquals(1, first.missingInTijori.size)

        // Fingerprint must ignore description changes caused by merchant aliases
        val aliasedRow = row.copy(description = "Odan Sekuwa")
        assertEquals(TallyEngine.fingerprint(row), TallyEngine.fingerprint(aliasedRow))

        val savedLinks = mapOf(TallyEngine.fingerprint(row) to listOf("a", "b"))
        val second = TallyEngine.reconcileWeekly(
            statements = listOf(stmt),
            tijoriEntries = entries,
            windowStart = "2026-12-15",
            windowEnd = "2026-12-15",
            savedLinks = savedLinks
        )
        assertEquals(1, second.matched.size)
        assertEquals("Remembered link", second.matched.first().matchReason)
        assertTrue(second.missingInTijori.isEmpty())

        val ignored = TallyEngine.reconcileWeekly(
            statements = listOf(stmt),
            tijoriEntries = emptyList(),
            windowStart = "2026-12-15",
            windowEnd = "2026-12-15",
            savedLinks = mapOf(TallyEngine.fingerprint(row) to listOf(TallyEngine.IGNORED_ENTRY_ID))
        )
        assertEquals(1, ignored.ignoredCount)
        assertTrue(ignored.missingInTijori.isEmpty())
    }

    @Test
    fun nabilCcRefundParsesAsCreditAndReducesCcDueWhenLogged() {
        val pdfText = """
            STATEMENT OF CREDIT CARD
            Statement Date: Nov 25, 2026
            Payment Due Date: Dec 10, 2026
            Total Outstanding Balance: NPR 1,000.00
            Total Minimum Payment: NPR 200.00
            Nov 12, 2026 Nov 13, 2026 Card number: 4211****1234, Purchase, Daraz Store REF111111 NPR 1,500.00 1,500.00
            Nov 15, 2026 Nov 16, 2026 Card number: 4211****1234, Refund, Daraz Refund REF222222 NPR 500.00 500.00
        """.trimIndent()
        val cc = StatementParser.parseBankPdfText(pdfText, "nabil_cc.pdf")
        assertTrue(cc.isCreditCardStatement)
        assertEquals(2, cc.rows.size)
        val refundRow = cc.rows[1]
        assertEquals("CREDIT", refundRow.direction)
        assertTrue(refundRow.isCashbackOrRefund)

        val before = listOf(
            Entry(id = "buy1", date = "2026-11-12", type = "expense", amount = 1500.0, account = "Credit Card", note = "Daraz")
        )
        assertEquals(1500.0, FinanceEngine.computeSummary(before).ccDue, 0.01)

        val withRefund = before + Entry(
            id = "ref1",
            date = "2026-11-15",
            type = "income",
            amount = 500.0,
            account = "Credit Card",
            note = refundRow.description
        )
        assertEquals(1000.0, FinanceEngine.computeSummary(withRefund).ccDue, 0.01)

        val reconciled = TallyEngine.reconcileCreditCardStatement(cc, withRefund)
        assertEquals(2, reconciled.matchedCount)
        assertTrue(reconciled.missingPayments.isEmpty())
        assertFalse(reconciled.ccBalanceGap > 0.5)
    }

    @Test
    fun latestRowBalanceHandlesOldestFirstStatements() {
        val oldestFirst = ParsedStatement(
            sourceName = "eSewa",
            fileName = "esewa.xlsx",
            closingBalance = null,
            rows = listOf(
                StatementRow("r1", "eSewa", "2026-12-10", "09:00 AM", "Old", debit = 50.0, balance = 950.0),
                StatementRow("r2", "eSewa", "2026-12-15", "06:00 PM", "New", debit = 150.0, balance = 800.0)
            )
        )
        assertEquals(800.0, TallyEngine.latestRowBalance(oldestFirst)!!, 0.01)
    }
}
