package com.tijori.app

import com.tijori.app.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class Stage19V212KitchenRedesignTest {

    private fun baseBlob(): KitchenStateBlob {
        val zones = listOf(
            KitchenZone(id = "z_fridge", name = "Fridge", kind = "FRIDGE"),
            KitchenZone(id = "z_counter", name = "Stove Counter", kind = "COUNTER"),
            KitchenZone(id = "z_rack", name = "5-Tier Pantry Rack", kind = "DRY"),
            KitchenZone(id = "z_spice", name = "Spice Shelf", kind = "SPICE")
        )
        return KitchenStateBlob(
            profile = KitchenProfile(mappingCompleted = true, dailyKcalTarget = 1800, dailyProteinTarget = 130),
            zones = zones,
            items = listOf(
                PantryItem(id = "p_oil_main", zoneId = "z_counter", name = "Mustard Oil", category = "Dry Dabba", fillLevel = "LOW", isPerishable = false),
                PantryItem(id = "p_oil_bak", zoneId = "z_rack", name = "Mustard Oil (Backup)", category = "Dry Dabba", fillLevel = "FULL", isPerishable = false),
                PantryItem(id = "p_milk", zoneId = "z_fridge", name = "Milk", category = "Dairy & Other", fillLevel = "HALF", isPerishable = true, addedDate = "2026-12-24", freshDays = 4),
                PantryItem(id = "p_eggs", zoneId = "z_fridge", name = "Eggs", category = "Meat & Eggs", fillLevel = "LOW", isPerishable = true, addedDate = "2026-12-25", freshDays = 10),
                PantryItem(id = "p_salt", zoneId = "z_spice", name = "Salt", category = "Spice", fillLevel = "LOW", isPerishable = false)
            ),
            shopItems = listOf(
                ShopItem(id = "s_chicken", name = "Chicken Breast", category = "Meat & Eggs", checked = false)
            ),
            mealPlan = MealPlanBundle(
                generatedAt = "2026-12-27",
                startDate = "2026-12-27",
                model = "Gemini Pro",
                days = listOf(
                    DayMealPlan(
                        date = "2026-12-27",
                        dayLabel = "Today",
                        meals = listOf(
                            MealSlotPlan(slot = "Morning", title = "Mix Sattu Shake", cookMinutes = 3, gear = "Mug + spoon", gearBadge = listOf("No Cook")),
                            MealSlotPlan(slot = "Lunch / Khaja", title = "Oats Omelette", cookMinutes = 10, gear = "Non-stick Pan + gas stove + spatula", gearBadge = listOf("Frying Pan")),
                            MealSlotPlan(
                                slot = "Dinner",
                                title = "Air Fryer Chicken Sekuwa",
                                cookMinutes = 18,
                                gear = "Air Fryer + Rice Cooker + gas stove + ladle + serving bowl",
                                gearBadge = listOf("Air Fryer", "Rice Cooker", "Gas Stove"),
                                prepAhead = "Thaw chicken before work",
                                kcal = 520,
                                proteinG = 48
                            )
                        )
                    )
                )
            )
        )
    }

    @Test
    fun chatActionParser_handlesFencedJsonAllActionsAndMalformedFallback() {
        val fenced = """
            ```json
            {
              "reply": "Got it — queued all 4 actions for you.",
              "actions": [
                {"type":"LOG_MEAL","mealTitle":"Canteen Chana Aalu + 2x Omelette","mealSlot":"lunch","kcal":510,"proteinG":26,"fiberG":8,"ateOutside":true},
                {"type":"UPDATE_PANTRY","pantryUpdates":[{"name":"Chicken Breast","action":"ADD_OR_RESTOCK","fillLevel":"FULL","portions":6},{"name":"Milk","action":"MARK_EMPTY"}]},
                {"type":"ADD_SHOP_ITEMS","shopItems":[{"name":"Curd","quantityHint":"500g"},{"name":"Red Onions"}]},
                {"type":"SWAP_MEAL","mealSlot":"Dinner","title":"15m Air Fryer Egg-Curd Toast","cookMinutes":15,"gearBadge":["Air Fryer","Gas Stove","Ladle"],"kcal":420,"proteinG":30}
              ]
            }
            ```
        """.trimIndent()

        val msg = KitchenEngine.parseKitchenChatResponse(fenced, modelLabel = "Gemini Pro", nowMs = 1000L)
        assertEquals("Got it — queued all 4 actions for you.", msg.text)
        assertEquals(4, msg.actions.size)
        assertEquals("LOG_MEAL", msg.actions[0].type)
        assertEquals("Lunch / Khaja", msg.actions[0].mealSlot)
        assertTrue(msg.actions[0].ateOutside)
        assertEquals("UPDATE_PANTRY", msg.actions[1].type)
        assertEquals(2, msg.actions[1].pantryUpdates.size)
        assertEquals("ADD_SHOP_ITEMS", msg.actions[2].type)
        assertEquals(2, msg.actions[2].shopItems.size)
        assertEquals("SWAP_MEAL", msg.actions[3].type)
        assertEquals(listOf("Air Fryer"), msg.actions[3].swapMeal?.gearBadge)

        val broken = KitchenEngine.parseKitchenChatResponse("Just eat 2 boiled eggs tonight!", modelLabel = "Gemini", nowMs = 2000L)
        assertEquals("Just eat 2 boiled eggs tonight!", broken.text)
        assertTrue(broken.actions.isEmpty())
    }

    @Test
    fun applyChatAction_executesAllFourActionTypesCleanly() {
        var state = baseBlob()
        val nowMs = 5000L
        val today = "2026-12-27"

        // 1) LOG_MEAL
        state = KitchenEngine.applyChatAction(
            state,
            KitchenChatAction(id = "a1", type = "LOG_MEAL", mealTitle = "2 Boiled Eggs", mealSlot = "Morning", kcal = 140, proteinG = 12),
            todayIso = today,
            nowMs = nowMs
        )
        assertEquals(1, state.mealLogs.size)
        assertEquals(140, state.mealLogs.first().kcal)

        // 2) UPDATE_PANTRY: restock Chicken Breast (clears Buy List) + empty Milk (adds to Buy List)
        state = KitchenEngine.applyChatAction(
            state,
            KitchenChatAction(
                id = "a2",
                type = "UPDATE_PANTRY",
                pantryUpdates = listOf(
                    KitchenPantryUpdate(name = "Chicken Breast", action = "ADD_OR_RESTOCK", fillLevel = "FULL", category = "Meat & Eggs", portions = 5),
                    KitchenPantryUpdate(name = "Milk", action = "MARK_EMPTY", fillLevel = "EMPTY")
                )
            ),
            todayIso = today,
            nowMs = nowMs + 1
        )
        assertTrue(state.items.any { it.name == "Chicken Breast" && it.fillLevel == "FULL" })
        assertTrue(state.items.any { it.name == "Milk" && it.fillLevel == "EMPTY" })
        assertTrue(state.shopItems.none { it.name.equals("Chicken Breast", ignoreCase = true) })
        assertTrue(state.shopItems.any { it.name.equals("Milk", ignoreCase = true) })

        // 3) ADD_SHOP_ITEMS (dedupes Milk, adds Curd)
        state = KitchenEngine.applyChatAction(
            state,
            KitchenChatAction(
                id = "a3",
                type = "ADD_SHOP_ITEMS",
                shopItems = listOf(ShopItem(name = "Milk"), ShopItem(name = "Curd", quantityHint = "500g"))
            ),
            todayIso = today,
            nowMs = nowMs + 2
        )
        assertEquals(1, state.shopItems.count { it.name.equals("Milk", ignoreCase = true) })
        assertEquals(1, state.shopItems.count { it.name.equals("Curd", ignoreCase = true) })

        // 4) SWAP_MEAL replaces Dinner in today's plan
        state = KitchenEngine.applyChatAction(
            state,
            KitchenChatAction(
                id = "a4",
                type = "SWAP_MEAL",
                mealSlot = "Dinner",
                swapMeal = MealSlotPlan(slot = "Dinner", title = "15m Paneer Bhurji", cookMinutes = 15, gearBadge = listOf("Frying Pan"))
            ),
            todayIso = today,
            nowMs = nowMs + 3
        )
        val dinner = state.mealPlan!!.days.first().meals.first { it.slot == "Dinner" }
        assertEquals("15m Paneer Bhurji", dinner.title)
    }

    @Test
    fun timeWindowSlotBoundaries_andGearBadgeSanitization() {
        assertEquals("Morning", KitchenEngine.timeWindowSlot(5, 0))
        assertEquals("Morning", KitchenEngine.timeWindowSlot(10, 29))
        assertEquals("Lunch / Khaja", KitchenEngine.timeWindowSlot(10, 30))
        assertEquals("Lunch / Khaja", KitchenEngine.timeWindowSlot(16, 29))
        assertEquals("Dinner", KitchenEngine.timeWindowSlot(16, 30))
        assertEquals("Dinner", KitchenEngine.timeWindowSlot(23, 59))
        assertEquals("Dinner", KitchenEngine.timeWindowSlot(2, 0))

        val clean = KitchenEngine.sanitizeGearBadge(
            rawBadges = listOf("Air Fryer (medium)", "Gas Stove", "Serving Bowl", "Non-stick Frying Pan", "Rice Cooker"),
            legacyGear = ""
        )
        assertEquals(listOf("Air Fryer", "Frying Pan"), clean)

        val fallback = KitchenEngine.sanitizeGearBadge(
            rawBadges = emptyList(),
            legacyGear = "Pressure Cooker + gas burner + ladle + Dal Rakhne Vado (serving only) + Karai"
        )
        assertEquals(listOf("Pressure Cooker", "Karai"), fallback)
    }

    @Test
    fun backupAwareRestock_andTwoTierStapleSkipping() {
        val blob = baseBlob()
        val oilMain = blob.items.first { it.id == "p_oil_main" }
        val backup = KitchenEngine.detectBackupMatch(oilMain, blob.items, blob.zones)
        assertNotNull(backup)
        assertEquals("5-Tier Pantry Rack", backup!!.second)

        assertTrue(KitchenEngine.isStapleItem(blob.items.first { it.id == "p_salt" }))
        assertFalse(KitchenEngine.isStapleItem(blob.items.first { it.id == "p_eggs" }))

        val suggested = KitchenEngine.computeSuggestedRestocks(blob)
        // Eggs (active, LOW, no backup) MUST appear; Mustard Oil (backup stocked) and Salt (staple) MUST NOT.
        assertTrue(suggested.any { it.name.equals("Eggs", ignoreCase = true) })
        assertTrue(suggested.none { it.name.contains("Mustard Oil", ignoreCase = true) })
        assertTrue(suggested.none { it.name.equals("Salt", ignoreCase = true) })
    }

    @Test
    fun widgetStateMapper_andLegacyNullSafety_andStepTimers() {
        val blob = baseBlob().copy(
            mealLogs = listOf(MealLog(id = "m1", date = "2026-12-27", slot = "Morning", title = "Sattu", kcal = 300, proteinG = 140))
        )
        val wState = KitchenEngine.mapKitchenWidgetState(blob, todayIso = "2026-12-27", hour = 18, minute = 15)
        assertEquals(1500, wState.kcalLeft)
        assertEquals(100, wState.proteinPct)
        assertTrue(wState.hasPlan)
        assertEquals("Dinner", wState.upNextSlot)
        assertEquals(listOf("Air Fryer", "Rice Cooker"), wState.gearBadges)
        assertEquals("Thaw chicken before work".take(22), wState.alertBadge)

        val emptyState = KitchenEngine.mapKitchenWidgetState(
            KitchenStateBlob(profile = KitchenProfile(mappingCompleted = true)),
            todayIso = "2026-12-27",
            hour = 8,
            minute = 0
        )
        assertFalse(emptyState.hasPlan)
        assertEquals("Morning", emptyState.upNextSlot)
        assertTrue(emptyState.upNextTitle.isNotBlank())
        assertFalse(emptyState.upNextMeta.contains("-"))

        val timers = KitchenEngine.extractStepTimers("Air fry 12 min, flip and simmer 2-3 mins, rest 45 sec.")
        assertEquals(listOf(720, 120), timers)
        assertEquals("12m", KitchenEngine.formatDurationChip(720))
        assertEquals("0:45", KitchenEngine.formatDurationChip(45))

        // Confirm expiring detection uses exact date math
        val expiring = KitchenEngine.computeExpiringSoon(blob.items, today = LocalDate.parse("2026-12-27"))
        assertTrue(expiring.any { it.item.name == "Milk" && it.daysLeft == 1 })
    }
}
