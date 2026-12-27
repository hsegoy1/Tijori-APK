package com.tijori.app

import com.tijori.app.data.Entry
import com.tijori.app.data.FoodEconomyEngine
import com.tijori.app.data.GroceryPriceRecord
import com.tijori.app.data.KitchenStateBlob
import com.tijori.app.data.MealLog
import com.tijori.app.data.ShopItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage11V25BridgeTest {

    @Test
    fun normalizeItemKey_stripsUnitsAndNoiseWords() {
        assertEquals("chicken breast", FoodEconomyEngine.normalizeItemKey("Fresh Chicken Breast 500g"))
        assertEquals("eggs", FoodEconomyEngine.normalizeItemKey("Eggs 1 tray"))
        assertEquals("moong dal", FoodEconomyEngine.normalizeItemKey("Organic Moong Dal 1kg"))
    }

    @Test
    fun guessKitchenCategory_mapsNepalGroceriesAccurately() {
        assertEquals("Meat & Eggs", FoodEconomyEngine.guessKitchenCategory("Chicken 500g"))
        assertEquals("Meat & Eggs", FoodEconomyEngine.guessKitchenCategory("Farm eggs"))
        assertEquals("Dairy & Other", FoodEconomyEngine.guessKitchenCategory("Fresh Paneer 200g"))
        assertEquals("Dry Dabba", FoodEconomyEngine.guessKitchenCategory("Masoor Dal 1kg"))
        assertEquals("Spice", FoodEconomyEngine.guessKitchenCategory("Garam masala"))
        assertEquals("Produce", FoodEconomyEngine.guessKitchenCategory("Palungo saag"))
    }

    @Test
    fun matchPriceStat_detectsUpAndDownTrends() {
        val history = listOf(
            GroceryPriceRecord(id = "1", itemName = "Farm Eggs 1 tray", priceRs = 620.0, date = "2026-12-20"),
            GroceryPriceRecord(id = "2", itemName = "Eggs", priceRs = 520.0, date = "2026-12-10"),
            GroceryPriceRecord(id = "3", itemName = "Eggs", priceRs = 500.0, date = "2026-12-01")
        )
        val stat = FoodEconomyEngine.matchPriceStat("Eggs", history)
        assertNotNull(stat)
        assertEquals(620.0, stat!!.lastPriceRs, 0.01)
        assertEquals("UP", stat.trend)
        assertTrue(stat.deltaPct >= 10)
    }

    @Test
    fun estimateShopCart_onlyCountsUncheckedItemsAndFlagsHikes() {
        val history = listOf(
            GroceryPriceRecord(id = "1", itemName = "Eggs", priceRs = 600.0, date = "2026-12-20"),
            GroceryPriceRecord(id = "2", itemName = "Eggs", priceRs = 500.0, date = "2026-12-10"),
            GroceryPriceRecord(id = "3", itemName = "Chicken 500g", priceRs = 260.0, date = "2026-12-18"),
            GroceryPriceRecord(id = "4", itemName = "Milk", priceRs = 110.0, date = "2026-12-19")
        )
        val shop = listOf(
            ShopItem(id = "s1", name = "Eggs", checked = false),
            ShopItem(id = "s2", name = "Chicken", checked = false),
            ShopItem(id = "s3", name = "Milk", checked = true),
            ShopItem(id = "s4", name = "Mystery Spice", checked = false)
        )
        val est = FoodEconomyEngine.estimateShopCart(shop, history)
        assertEquals(3, est.totalCount)
        assertEquals(2, est.knownCount)
        assertEquals(860.0, est.estimatedTotalRs, 0.01)
        assertEquals(1, est.priceHikeAlerts.size)
        assertTrue(est.priceHikeAlerts.first().contains("Eggs"))
    }

    @Test
    fun extractCandidateGroceryItems_matchesPantryAndSplitsNote() {
        val found = FoodEconomyEngine.extractCandidateGroceryItems(
            note = "Bigmart chicken 500g, eggs and rayo saag cash",
            knownPantryNames = listOf("Chicken Breast", "Eggs"),
            openShopNames = listOf("Oats")
        )
        assertTrue(found.any { it.contains("Eggs", ignoreCase = true) })
        assertTrue(found.any { it.contains("Chicken", ignoreCase = true) })
        assertTrue(found.any { it.contains("Rayo", ignoreCase = true) })
        assertTrue(found.none { it.equals("cash", ignoreCase = true) || it.equals("bigmart", ignoreCase = true) })
    }

    @Test
    fun computeFoodRoi_calculatesMealCostsProteinAndSavingsInsight() {
        val entries = listOf(
            Entry(
                id = "e1",
                type = "expense",
                amount = 1000.0,
                category = "Home food",
                categoryId = "home_food.protein",
                date = "2026-12-20",
                note = "Chicken and eggs"
            ),
            Entry(
                id = "e2",
                type = "expense",
                amount = 1200.0,
                category = "Eating out",
                categoryId = "eat_out.meals",
                date = "2026-12-21",
                note = "Momo and pizza"
            )
        )
        val kitchen = KitchenStateBlob(
            mealLogs = listOf(
                MealLog(id = "m1", date = "2026-12-20", title = "Chicken Dal", proteinG = 50, ateOutside = false),
                MealLog(id = "m2", date = "2026-12-21", title = "Egg Bowl", proteinG = 40, ateOutside = false),
                MealLog(id = "m3", date = "2026-12-21", title = "Momo", proteinG = 25, ateOutside = true),
                MealLog(id = "m4", date = "2026-12-22", title = "Pizza", proteinG = 35, ateOutside = true)
            ),
            shopItems = listOf(ShopItem(id = "s1", name = "Eggs", checked = false)),
            priceHistory = listOf(GroceryPriceRecord(id = "p1", itemName = "Eggs", priceRs = 550.0, date = "2026-12-19"))
        )
        val roi = FoodEconomyEngine.computeFoodRoi(entries, kitchen, windowDays = 30, asOfDate = "2026-12-25")
        assertEquals(1000.0, roi.grocerySpendRs, 0.01)
        assertEquals(1200.0, roi.outsideSpendRs, 0.01)
        assertEquals(2200.0, roi.totalFoodSpendRs, 0.01)
        assertEquals(2, roi.homeMealCount)
        assertEquals(2, roi.outsideMealCount)
        assertEquals(150, roi.totalProteinG)
        assertEquals(550.0, roi.upcomingGroceryReserveRs, 0.01)
        assertTrue(roi.smartInsight.contains("Home Rs. 1000"))
        assertTrue(roi.smartInsight.contains("Outside Rs. 1200"))
    }
}
