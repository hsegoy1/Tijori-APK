package com.tijori.app

import com.tijori.app.data.Entry
import com.tijori.app.data.EntryLineItem
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.QueuedReceiptItem
import com.tijori.app.data.ReceiptMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Stage16V210ReceiptBranchesTest {

    private fun item(note: String, amount: Double, cat: String = "Food", sub: String = "Groceries") =
        QueuedReceiptItem(note = note, amount = amount, category = cat, subcategory = sub, date = "2026-12-27")

    @Test
    fun `reconcileFinalItemPrices scales down proportionally on discount`() {
        val raw = listOf(
            item("Rice 5kg", 300.0),
            item("Cooking Oil", 700.0)
        )
        val out = ReceiptMath.reconcileFinalItemPrices(raw, printedGrandTotal = 900.0)
        assertEquals(2, out.size)
        assertEquals(270.0, out[0].amount, 0.001)
        assertEquals(630.0, out[1].amount, 0.001)
        assertEquals(900.0, out.sumOf { it.amount }, 0.001)
    }

    @Test
    fun `reconcileFinalItemPrices strips discount and negative lines and folds into item prices`() {
        val raw = listOf(
            item("Headphones", 1000.0, cat = "Shopping", sub = "Electronics"),
            item("Daraz Voucher Discount", -150.0, cat = "Shopping", sub = "Other")
        )
        val out = ReceiptMath.reconcileFinalItemPrices(raw, printedGrandTotal = 0.0)
        assertEquals(1, out.size)
        assertEquals("Headphones", out[0].note)
        assertEquals(850.0, out[0].amount, 0.001)
    }

    @Test
    fun `reconcileFinalItemPrices scales up proportionally for tax or delivery`() {
        val raw = listOf(
            item("Shampoo", 500.0, cat = "Health", sub = "Personal care"),
            item("Soap Pack", 500.0, cat = "Health", sub = "Personal care")
        )
        val out = ReceiptMath.reconcileFinalItemPrices(raw, printedGrandTotal = 1130.0)
        assertEquals(2, out.size)
        assertEquals(565.0, out[0].amount, 0.001)
        assertEquals(565.0, out[1].amount, 0.001)
        assertEquals(1130.0, out.sumOf { it.amount }, 0.001)
    }

    @Test
    fun `reconcileFinalItemPrices puts rounding remainder on largest item so sum matches exact paisa`() {
        val raw = listOf(
            item("Item A", 100.0),
            item("Item B", 100.0),
            item("Item C", 100.0)
        )
        val out = ReceiptMath.reconcileFinalItemPrices(raw, printedGrandTotal = 299.0)
        assertEquals(3, out.size)
        assertEquals(299.0, out.sumOf { it.amount }, 0.0001)
    }

    @Test
    fun `mergeBranchesIntoMain promotes plain existing entry to branch 1 and appends new branches`() {
        val plain = Entry(
            id = "100",
            date = "2026-12-27",
            type = "expense",
            amount = 400.0,
            category = "Food",
            subcategory = "Groceries",
            account = "Credit Card",
            note = "Bhatbhateni"
        )
        val merged = ReceiptMath.mergeBranchesIntoMain(
            main = plain,
            incoming = listOf(
                EntryLineItem(id = "n1", note = "Detergent", amount = 250.0, category = "Home", subcategory = "Supplies"),
                EntryLineItem(id = "n2", note = "Milk", amount = 100.0, category = "Food", subcategory = "Groceries")
            )
        )
        assertEquals(750.0, merged.amount, 0.001)
        assertEquals("Credit Card", merged.account)
        assertTrue(merged.isMixed)
        assertEquals(3, merged.lineItems?.size)
        assertEquals("Bhatbhateni", merged.lineItems!![0].note)
        assertEquals(400.0, merged.lineItems!![0].amount, 0.001)
        assertEquals("PENDING", merged.syncStatus)
    }

    @Test
    fun `mergeBranchesIntoMain appends to already branched split entry and updates shares`() {
        val splitMain = Entry(
            id = "200",
            date = "2026-12-27",
            type = "split",
            amount = 300.0,
            totalAmount = 500.0,
            person = "Sita",
            personShare = 200.0,
            category = "Food",
            subcategory = "Groceries",
            account = "Bank",
            note = "Daraz Order",
            lineItems = listOf(
                EntryLineItem(id = "b1", note = "Tea", amount = 500.0, category = "Food", subcategory = "Groceries")
            )
        )
        val merged = ReceiptMath.mergeBranchesIntoMain(
            main = splitMain,
            incoming = listOf(
                EntryLineItem(id = "b2", note = "Mug", amount = 300.0, category = "Shopping", subcategory = "Home")
            ),
            newAccount = "Credit Card"
        )
        assertEquals(800.0, merged.totalAmount ?: 0.0, 0.001)
        assertEquals(600.0, merged.amount, 0.001)
        assertEquals("Credit Card", merged.account)
        assertTrue(merged.isMixed)
        assertEquals(2, merged.lineItems?.size)
    }

    @Test
    fun `applyEditedBranches recalculates total, mixed flag, and clears when empty`() {
        val main = Entry(
            id = "300",
            date = "2026-12-27",
            type = "expense",
            amount = 1000.0,
            category = "Food",
            subcategory = "Groceries",
            account = "Bank",
            note = "Mart",
            isMixed = true,
            lineItems = listOf(
                EntryLineItem(id = "b1", note = "Rice", amount = 600.0, category = "Food", subcategory = "Groceries"),
                EntryLineItem(id = "b2", note = "Soap", amount = 400.0, category = "Health", subcategory = "Personal care")
            )
        )

        val singleCat = ReceiptMath.applyEditedBranches(
            main,
            listOf(
                EntryLineItem(id = "b1", note = "Soap", amount = 250.0, category = "Health", subcategory = "Personal care"),
                EntryLineItem(id = "b2", note = "Paste", amount = 150.0, category = "Health", subcategory = "Personal care")
            )
        )
        assertEquals(400.0, singleCat.amount, 0.001)
        assertEquals("Health", singleCat.category)
        assertFalse(singleCat.isMixed)
        assertEquals(2, singleCat.lineItems?.size)

        val cleared = ReceiptMath.applyEditedBranches(main, emptyList())
        assertNull(cleared.lineItems)
        assertFalse(cleared.isMixed)
        assertEquals(1000.0, cleared.amount, 0.001)
    }

    @Test
    fun `computeCategoryBreakdown splits mixed lineItems without double counting total spend`() {
        val today = LocalDate.now().toString()
        val mixedMain = Entry(
            id = "400",
            date = today,
            type = "expense",
            amount = 1000.0,
            category = "Food",
            subcategory = "Groceries",
            account = "Bank",
            note = "Supermarket",
            isMixed = true,
            lineItems = listOf(
                EntryLineItem(id = "b1", note = "Veggies", amount = 600.0, category = "Food", subcategory = "Groceries"),
                EntryLineItem(id = "b2", note = "Charger", amount = 400.0, category = "Shopping", subcategory = "Electronics")
            )
        )
        val breakdown = FinanceEngine.computeCategoryBreakdown(listOf(mixedMain), "M").toMap()
        assertEquals(600.0, breakdown["Food"] ?: 0.0, 0.001)
        assertEquals(400.0, breakdown["Shopping"] ?: 0.0, 0.001)
        assertEquals(1000.0, breakdown.values.sum(), 0.001)
    }
}
