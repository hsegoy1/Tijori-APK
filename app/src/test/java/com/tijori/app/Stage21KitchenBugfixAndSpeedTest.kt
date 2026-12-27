package com.tijori.app

import com.tijori.app.data.AiModelRouter
import com.tijori.app.data.KitchenAiClient
import com.tijori.app.data.KitchenChatAction
import com.tijori.app.data.KitchenDefaults
import com.tijori.app.data.KitchenEngine
import com.tijori.app.data.KitchenProfile
import com.tijori.app.data.KitchenStateBlob
import com.tijori.app.data.KitchenZone
import com.tijori.app.data.MealSlotPlan
import com.tijori.app.data.KitchenPantryUpdate
import com.tijori.app.data.PantryDeductionProposal
import com.tijori.app.data.PantryItem
import com.tijori.app.data.PreferenceRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class Stage21KitchenBugfixAndSpeedTest {

    private val baseZones = listOf(
        KitchenZone(id = "z_fridge", name = "Fridge", kind = "FRIDGE"),
        KitchenZone(id = "z_freezer", name = "Freezer", kind = "FREEZER"),
        KitchenZone(id = "z_dry", name = "Dry Shelf", kind = "DRY"),
        KitchenZone(id = "z_spice", name = "Spice Rack", kind = "SPICE")
    )

    @Test
    fun `word boundary matcher avoids false substrings and flags unmatched items`() {
        assertFalse(KitchenEngine.matchesPantryToken("dalmoth", "dal"))
        assertFalse(KitchenEngine.matchesPantryToken("eggplant", "egg"))
        assertTrue(KitchenEngine.matchesPantryToken("dal bhat", "dal"))
        assertTrue(KitchenEngine.matchesPantryToken("masoor dal", "dal"))

        val blob = KitchenStateBlob(
            zones = baseZones,
            items = listOf(
                PantryItem(id = "p_dal", zoneId = "z_dry", name = "Dal", category = "Dry Dabba", fillLevel = "FULL", estimatedPortions = 8, capacity = 8),
                PantryItem(id = "p_egg", zoneId = "z_fridge", name = "Eggs", category = "Meat & Eggs", fillLevel = "FULL", estimatedPortions = 12, capacity = 12, portionUnit = "pieces")
            )
        )
        // Eating Dalmoth & Eggplant MUST NOT deduct Dal or Eggs
        val deds = KitchenEngine.computeAutoDeductions(blob, "Evening Dalmoth and Eggplant", listOf("Dalmoth", "Eggplant"))
        assertTrue(deds.isEmpty())

        // Unmatched names MUST be surfaced for the Chat Confirm card
        val unmatched = KitchenEngine.findUnmatchedPantryNames(blob, listOf("Eggs", "Avocado", "Tofu"))
        assertEquals(listOf("Avocado", "Tofu"), unmatched)
    }

    @Test
    fun `nepanglish aliases and parenthetical pantry names match seamlessly`() {
        val blob = KitchenStateBlob(
            zones = baseZones,
            items = listOf(
                PantryItem(id = "p_aalu", zoneId = "z_dry", name = "Potatoes (Aalu)", category = "Produce", fillLevel = "FULL", estimatedPortions = 6, capacity = 6),
                PantryItem(id = "p_chana", zoneId = "z_dry", name = "Dry Chana (Kala Chana)", category = "Dry Dabba", fillLevel = "FULL", estimatedPortions = 6, capacity = 6),
                PantryItem(id = "p_milk", zoneId = "z_fridge", name = "Milk (Doodh)", category = "Dairy & Other", fillLevel = "FULL", estimatedPortions = 4, capacity = 4),
                PantryItem(id = "p_curd", zoneId = "z_fridge", name = "Curd", category = "Dairy & Other", fillLevel = "FULL", estimatedPortions = 4, capacity = 4),
                PantryItem(id = "p_tom", zoneId = "z_fridge", name = "Tomatoes", category = "Produce", fillLevel = "FULL", estimatedPortions = 6, capacity = 6),
                PantryItem(id = "p_egg", zoneId = "z_fridge", name = "Eggs", category = "Meat & Eggs", fillLevel = "FULL", estimatedPortions = 12, capacity = 12, portionUnit = "pieces")
            )
        )
        assertTrue(KitchenEngine.findUnmatchedPantryNames(blob, listOf("aalu", "potato", "chana", "chickpea", "doodh", "dahi", "golbheda", "anda")).isEmpty())
        val deds = KitchenEngine.computeAutoDeductions(blob, "Aalu Chana with Dahi", listOf("aalu", "dahi", "chana"))
        val names = deds.map { it.pantryItemId }.toSet()
        assertTrue("p_aalu" in names)
        assertTrue("p_curd" in names)
        assertTrue("p_chana" in names)
    }

    @Test
    fun `single source of truth syncs quantity capacity and fill band on deduct and set fill`() {
        assertEquals("EMPTY", KitchenEngine.deriveFillBand(0, 12))
        assertEquals("LOW", KitchenEngine.deriveFillBand(3, 12))
        assertEquals("HALF", KitchenEngine.deriveFillBand(6, 12))
        assertEquals("THREE_QUARTER", KitchenEngine.deriveFillBand(9, 12))
        assertEquals("FULL", KitchenEngine.deriveFillBand(12, 12))

        val blob = KitchenStateBlob(
            zones = baseZones,
            items = listOf(
                PantryItem(id = "p_egg", zoneId = "z_fridge", name = "Eggs", category = "Meat & Eggs", fillLevel = "FULL", estimatedPortions = 12, capacity = 12, portionUnit = "pieces")
            )
        )
        // Contradicting nextFill = "EMPTY" must be ignored when numeric remainder is 10 / 12 (FULL)
        val (afterDeduct, _) = KitchenEngine.applyDeductionsToBlob(
            blob,
            listOf(PantryDeductionProposal(pantryItemId = "p_egg", pantryItemName = "Eggs", currentFill = "FULL", nextFill = "EMPTY", portionsUsed = 2, selected = true)),
            nowMs = 100L
        )
        val eggsAfterDeduct = afterDeduct.items.first()
        assertEquals(10, eggsAfterDeduct.estimatedPortions)
        assertEquals("FULL", eggsAfterDeduct.fillLevel)

        // SET_FILL -> EMPTY must zero estimatedPortions immediately
        val afterEmpty = KitchenEngine.applyChatAction(
            blob = afterDeduct,
            action = KitchenChatAction(
                id = "act_empty",
                type = "UPDATE_PANTRY",
                pantryUpdates = listOf(KitchenPantryUpdate(name = "Eggs", action = "SET_FILL", fillLevel = "EMPTY"))
            ),
            todayIso = "2026-12-27",
            nowMs = 200L
        )
        val eggsEmpty = afterEmpty.items.first()
        assertEquals("EMPTY", eggsEmpty.fillLevel)
        assertEquals(0, eggsEmpty.estimatedPortions)
        assertEquals(12, eggsEmpty.capacity)

        // SET_FILL -> HALF scales back proportionally to capacity
        val afterHalf = KitchenEngine.applyChatAction(
            blob = afterEmpty,
            action = KitchenChatAction(
                id = "act_half",
                type = "UPDATE_PANTRY",
                pantryUpdates = listOf(KitchenPantryUpdate(name = "Eggs", action = "SET_FILL", fillLevel = "HALF"))
            ),
            todayIso = "2026-12-27",
            nowMs = 300L
        )
        assertEquals("HALF", afterHalf.items.first().fillLevel)
        assertEquals(6, afterHalf.items.first().estimatedPortions)
    }

    @Test
    fun `swap meal only overwrites tonightOptions for dinner on todayIso`() {
        val originalTonight = listOf(
            MealSlotPlan(slot = KitchenEngine.SLOT_DINNER, title = "Original Tonight 1", cookMinutes = 15, kcal = 450, proteinG = 35),
            MealSlotPlan(slot = KitchenEngine.SLOT_DINNER, title = "Original Tonight 2", cookMinutes = 18, kcal = 480, proteinG = 38)
        )
        val blob = KitchenStateBlob(
            zones = baseZones,
            tonightOptions = originalTonight,
            tonightOptionsDate = "2026-12-27"
        )
        // Swapping Lunch today must NOT touch tonightOptions
        val afterLunchSwap = KitchenEngine.applyChatAction(
            blob = blob,
            action = KitchenChatAction(
                id = "sw_lunch",
                type = "SWAP_MEAL",
                mealSlot = KitchenEngine.SLOT_LUNCH,
                targetDate = "2026-12-27",
                swapIndex = 0,
                swapMeal = MealSlotPlan(slot = KitchenEngine.SLOT_LUNCH, title = "Tiffin Oats Omelette", cookMinutes = 8, kcal = 380, proteinG = 24)
            ),
            todayIso = "2026-12-27",
            nowMs = 10L
        )
        assertEquals("Original Tonight 1", afterLunchSwap.tonightOptions.first().title)

        // Swapping Dinner tomorrow must NOT touch tonightOptions
        val afterTomorrowSwap = KitchenEngine.applyChatAction(
            blob = afterLunchSwap,
            action = KitchenChatAction(
                id = "sw_tmr",
                type = "SWAP_MEAL",
                mealSlot = KitchenEngine.SLOT_DINNER,
                targetDate = "2026-12-28",
                swapIndex = 0,
                swapMeal = MealSlotPlan(slot = KitchenEngine.SLOT_DINNER, title = "Tomorrow Chicken Curry", cookMinutes = 20, kcal = 500, proteinG = 40)
            ),
            todayIso = "2026-12-27",
            nowMs = 20L
        )
        assertEquals("Original Tonight 1", afterTomorrowSwap.tonightOptions.first().title)

        // Swapping Dinner today MUST update tonightOptions[0]
        val afterTonightSwap = KitchenEngine.applyChatAction(
            blob = afterTomorrowSwap,
            action = KitchenChatAction(
                id = "sw_now",
                type = "SWAP_MEAL",
                mealSlot = KitchenEngine.SLOT_DINNER,
                targetDate = "2026-12-27",
                swapIndex = 0,
                swapMeal = MealSlotPlan(slot = KitchenEngine.SLOT_DINNER, title = "15m Air Fryer Chicken", cookMinutes = 15, kcal = 470, proteinG = 42)
            ),
            todayIso = "2026-12-27",
            nowMs = 30L
        )
        assertEquals("15m Air Fryer Chicken", afterTonightSwap.tonightOptions.first().title)
    }

    @Test
    fun `pre 5am late night meals attribute to previous date and aging items stay urgent`() {
        assertEquals("2026-12-26", KitchenEngine.effectiveMealDateIso(LocalDateTime.of(2026, 12, 27, 0, 30)))
        assertEquals("2026-12-26", KitchenEngine.effectiveMealDateIso(LocalDateTime.of(2026, 12, 27, 4, 59)))
        assertEquals("2026-12-27", KitchenEngine.effectiveMealDateIso(LocalDateTime.of(2026, 12, 27, 5, 0)))
        assertEquals("2026-12-27", KitchenEngine.effectiveMealDateIso(LocalDateTime.of(2026, 12, 27, 21, 15)))

        val milk = PantryItem(
            id = "m1", zoneId = "z_fridge", name = "Boiled Milk", category = "Dairy & Other",
            fillLevel = "HALF", isPerishable = true, addedDate = "2026-12-25", freshDays = 2
        )
        val expiring = KitchenEngine.computeExpiringSoon(listOf(milk), LocalDate.of(2026, 12, 27))
        assertTrue(expiring.isNotEmpty())
        assertEquals("Boiled Milk", expiring.first().item.name)
    }

    @Test
    fun `router removes paid neon from chat chains strips helium sampling and persists last working cache`() {
        AiModelRouter.resetBalancerForTest()

        assertTrue(AiModelRouter.KITCHEN_CHAT_MULTIMODAL_CHAIN.none { it.second == "gemini-4-neon" })
        assertTrue(AiModelRouter.KITCHEN_CHAT_TEXT_CHAIN.none { it.second == "gemini-4-neon" })
        assertFalse(AiModelRouter.isSamplingParamsAllowed("gemini-helium"))
        assertFalse(AiModelRouter.isSamplingParamsAllowed("gemini-4-hydrogen"))
        assertTrue(AiModelRouter.isSamplingParamsAllowed("gemini-3.5-flash-lite"))

        val now = 1_700_000_000_000L
        AiModelRouter.recordLastWorking(isMultimodal = false, provider = "gemini", apiKey = "k2", model = "gemini-3.5-flash-lite")
        AiModelRouter.recordServerRateLimit(keyIndex = 0, model = "gemini-4-hydrogen", httpCode = 429, nowMs = now, dayIso = "2026-12-27")

        val exported = AiModelRouter.exportPersistentStateJson(now)
        AiModelRouter.resetBalancerForTest()
        AiModelRouter.importPersistentStateJson(exported, now + 1_000L)

        val plan = AiModelRouter.buildKitchenPriorityPlan(
            geminiPool = listOf("k1", "k2"),
            openRouterPool = emptyList(),
            chain = AiModelRouter.KITCHEN_CHAT_TEXT_CHAIN,
            hasMedia = false,
            nowMs = now + 2_000L,
            dayIso = "2026-12-27"
        )
        assertEquals("gemini-3.5-flash-lite", plan.first().model)
        assertEquals("k2", plan.first().apiKey)
    }

    @Test
    fun `usual meal defaults link home pantry items and save rule injects into chef prompt`() {
        val defaults = KitchenDefaults.DEFAULT_USUAL_MEALS
        assertTrue(defaults.first { it.label == "Black Coffee" }.usesPantryNames.isNotEmpty())
        assertTrue(defaults.first { it.label == "Mix Sattu Shake" }.usesPantryNames.isNotEmpty())
        assertTrue(defaults.first { it.label == "2 Boiled Eggs" }.usesPantryNames.contains("Eggs"))
        assertTrue(defaults.filter { it.ateOutside }.all { it.usesPantryNames.isEmpty() })

        val blob = KitchenStateBlob(zones = baseZones)
        val afterRule = KitchenEngine.applyChatAction(
            blob = blob,
            action = KitchenChatAction(
                id = "r1",
                type = "SAVE_RULE",
                ruleText = "My morning Sattu shake is 240 kcal and 14g protein"
            ),
            todayIso = "2026-12-27",
            nowMs = 500L
        )
        assertEquals(1, afterRule.profile.preferenceRules.size)

        val sysPrompt = KitchenAiClient.buildMealPlanSystemInstruction(
            KitchenProfile(preferenceRules = listOf(PreferenceRule("r1", "No overly spicy dinners on weekdays", "2026-12-27")))
        )
        assertTrue(sysPrompt.contains("STANDING USER RULES"))
        assertTrue(sysPrompt.contains("No overly spicy dinners on weekdays"))
    }
}
