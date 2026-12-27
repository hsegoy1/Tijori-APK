package com.tijori.app

import com.tijori.app.data.Entry
import com.tijori.app.data.EntryLineItem
import com.tijori.app.data.FinanceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Stage17V2101CategoryDrilldownTest {

    private val today = LocalDate.of(2026, 12, 27)

    @Test
    fun `computeCategoryTransactions matches computeCategoryBreakdown across W M and 6M`() {
        val entries = listOf(
            Entry(
                id = "1",
                date = "2026-12-27",
                type = "expense",
                amount = 1000.0,
                category = "Shopping",
                subcategory = "Clothes",
                account = "Bank",
                note = "Jacket"
            ),
            Entry(
                id = "2",
                date = "2026-12-22",
                type = "expense",
                amount = 400.0,
                category = "Shopping",
                subcategory = "Other",
                account = "Credit Card",
                note = "Accessories"
            ),
            Entry(
                id = "3",
                date = "2026-12-10",
                type = "expense",
                amount = 600.0,
                category = "Shopping",
                subcategory = "Electronics",
                account = "Bank",
                note = "Cable"
            ),
            Entry(
                id = "4",
                date = "2026-10-05",
                type = "expense",
                amount = 1500.0,
                category = "Shopping",
                subcategory = "Home",
                account = "Bank",
                note = "Lamp"
            ),
            Entry(
                id = "5",
                date = "2026-05-01",
                type = "expense",
                amount = 900.0,
                category = "Shopping",
                subcategory = "Other",
                account = "Bank",
                note = "Old order"
            )
        )

        for (range in listOf("W", "M", "6M")) {
            val expected = FinanceEngine.computeCategoryBreakdown(entries, range, today)
                .toMap()["Shopping"] ?: 0.0
            val txns = FinanceEngine.computeCategoryTransactions(entries, "Shopping", range, today)
            assertEquals("range=$range total mismatch", expected, txns.sumOf { it.amount }, 0.001)
        }

        assertEquals(2, FinanceEngine.computeCategoryTransactions(entries, "Shopping", "W", today).size)
        assertEquals(3, FinanceEngine.computeCategoryTransactions(entries, "Shopping", "M", today).size)
        assertEquals(4, FinanceEngine.computeCategoryTransactions(entries, "Shopping", "6M", today).size)
    }

    @Test
    fun `computeCategoryTransactions surfaces only matching branch items proportionally from mixed receipts`() {
        val mixed = Entry(
            id = "10",
            date = "2026-12-26",
            type = "expense",
            amount = 900.0, // e.g., post-discount or scaled Main total vs 1000 raw branch sum
            category = "Shopping",
            subcategory = "Other",
            account = "Credit Card",
            note = "Daraz Order",
            isMixed = true,
            lineItems = listOf(
                EntryLineItem(id = "b1", note = "Headphones", amount = 600.0, category = "Shopping", subcategory = "Electronics"),
                EntryLineItem(id = "b2", note = "Olive Oil", amount = 400.0, category = "Home food", subcategory = "Groceries")
            )
        )
        val plain = Entry(
            id = "11",
            date = "2026-12-27",
            type = "expense",
            amount = 200.0,
            category = "Shopping",
            subcategory = "Other",
            account = "Bank",
            note = "Mousepad"
        )

        val shopping = FinanceEngine.computeCategoryTransactions(listOf(mixed, plain), "Shopping", "M", today)
        assertEquals(2, shopping.size)
        // Newest first
        assertEquals("Mousepad", shopping[0].note)
        assertFalse(shopping[0].isBranch)
        assertEquals(200.0, shopping[0].amount, 0.001)

        assertEquals("Headphones", shopping[1].note)
        assertTrue(shopping[1].isBranch)
        assertEquals("Daraz Order", shopping[1].parentNote)
        assertEquals(540.0, shopping[1].amount, 0.001)

        val homeFood = FinanceEngine.computeCategoryTransactions(listOf(mixed, plain), "Home food", "M", today)
        assertEquals(1, homeFood.size)
        assertEquals("Olive Oil", homeFood[0].note)
        assertEquals(360.0, homeFood[0].amount, 0.001)
    }

    @Test
    fun `computeCategoryTransactions ignores income and dedupes split groups`() {
        val entries = listOf(
            Entry(id = "20", date = "2026-12-27", type = "income", amount = 5000.0, category = "Shopping", note = "Refund"),
            Entry(id = "21", date = "2026-12-26", type = "split", amount = 300.0, totalAmount = 600.0, splitGroupId = "sg21", person = "A", personShare = 300.0, category = "Eating out", note = "Lunch"),
            Entry(id = "22", date = "2026-12-26", type = "split", amount = 300.0, totalAmount = 600.0, splitGroupId = "sg21", person = "B", personShare = 300.0, category = "Eating out", note = "Lunch")
        )
        assertEquals(0, FinanceEngine.computeCategoryTransactions(entries, "Shopping", "M", today).size)
        val eating = FinanceEngine.computeCategoryTransactions(entries, "Eating out", "M", today)
        assertEquals(1, eating.size)
        assertEquals(300.0, eating[0].amount, 0.001)
    }
}
