package com.tijori.app

import com.tijori.app.data.AiModelRouter
import com.tijori.app.data.ApiKeyEntry
import com.tijori.app.data.ApiProvider
import com.tijori.app.data.Entry
import com.tijori.app.data.KitchenChatAction
import com.tijori.app.data.KitchenDefaults
import com.tijori.app.data.KitchenEngine
import com.tijori.app.data.KitchenInventoryCodec
import com.tijori.app.data.KitchenProfile
import com.tijori.app.data.KitchenStateBlob
import com.tijori.app.data.KitchenZone
import com.tijori.app.data.PantryItem
import com.tijori.app.data.RentLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage20V3CohesiveUpgradeTest {

    @Test
    fun `unlimited api key migration pooling and strict multimodal gemini routing`() {
        AiModelRouter.resetBalancerForTest()

        val migrated = AiModelRouter.migrateLegacyKeysToEntries(
            googleKeys = listOf("g1", "g2", "g1"),
            openRouterKey = "or1",
            kitchenGeminiKeys = listOf("kg1", "g2"),
            kitchenOpenRouterKey = "kor1"
        )
        assertEquals(3, migrated.count { it.provider == ApiProvider.GEMINI })
        assertEquals(2, migrated.count { it.provider == ApiProvider.OPENROUTER })
        assertTrue(migrated.all { it.enabled })

        // Disabled key must be excluded from unified pool
        val entries = migrated.mapIndexed { idx, e ->
            if (idx == 0) e.copy(enabled = false) else e
        } + ApiKeyEntry(id = "x1", label = "xAI Backup", provider = ApiProvider.XAI, apiKey = "xai-key-1", enabled = true)

        val gemPool = AiModelRouter.poolEnabledKeysByProvider(entries, ApiProvider.GEMINI)
        val orPool = AiModelRouter.poolEnabledKeysByProvider(entries, ApiProvider.OPENROUTER)
        val xaiPool = AiModelRouter.poolEnabledKeysByProvider(entries, ApiProvider.XAI)
        assertEquals(2, gemPool.size)
        assertEquals(2, orPool.size)
        assertEquals(listOf("xai-key-1"), xaiPool)

        // When media is attached (image or audio), ONLY Gemini multimodal models may be scheduled!
        val mediaPlan = AiModelRouter.buildKitchenPriorityPlan(
            geminiPool = gemPool,
            openRouterPool = orPool,
            chain = AiModelRouter.KITCHEN_MULTIMODAL_CHAIN,
            xaiPool = xaiPool,
            hasMedia = true,
            nowMs = 1_700_000_000_000L,
            dayIso = "2026-12-27"
        )
        assertTrue(mediaPlan.isNotEmpty())
        assertTrue(mediaPlan.all { it.provider == "gemini" })
        assertTrue(mediaPlan.none { it.provider == "openrouter" || it.provider == "xai" })
        assertEquals("gemini-helium", mediaPlan.first().model)
        assertTrue(mediaPlan.any { it.model == "gemini-4-hydrogen" })
        assertTrue(mediaPlan.any { it.model == "gemini-4-neon" })

        // Text-only requests can still fall back to OpenRouter / xAI after Gemini flagship
        val textPlan = AiModelRouter.buildKitchenPriorityPlan(
            geminiPool = gemPool,
            openRouterPool = orPool,
            chain = AiModelRouter.KITCHEN_FLAGSHIP_CHAIN,
            xaiPool = xaiPool,
            hasMedia = false,
            nowMs = 1_700_000_000_000L,
            dayIso = "2026-12-27"
        )
        assertEquals("gemini", textPlan.first().provider)
        assertTrue(textPlan.any { it.provider == "openrouter" })
        assertTrue(textPlan.any { it.provider == "xai" })
    }

    @Test
    fun `money widget masks all sensitive figures when privacy hidden is true`() {
        val entries = listOf(
            Entry(id = "i1", type = "income", amount = 85000.0, account = "Bank", category = "Salary", date = "2026-12-01"),
            Entry(id = "c1", type = "expense", amount = 12345.0, account = "Credit Card", category = "Shopping", date = "2026-12-10")
        )
        val rent = RentLedger(monthlyRent = 18000.0, startKey = 2083 * 12 + 8)

        val hiddenState = KitchenEngine.mapMoneyWidgetState(entries, rent, hidden = true)
        assertTrue(hiddenState.hidden)
        assertEquals("Show", hiddenState.privacyButtonLabel)
        assertEquals("••••••", hiddenState.yoursAfterDuesText)
        assertEquals("Rent ••••", hiddenState.rentText)
        assertEquals("Card ••••", hiddenState.cardText)
        assertEquals(0.0, hiddenState.freeCash, 0.0)
        assertEquals(0.0, hiddenState.unpaidRent, 0.0)
        assertEquals(0.0, hiddenState.cardDue, 0.0)
        // Zero digits leak anywhere
        assertFalse(hiddenState.yoursAfterDuesText.any(Char::isDigit))
        assertFalse(hiddenState.rentText.any(Char::isDigit))
        assertFalse(hiddenState.cardText.any(Char::isDigit))

        val visibleState = KitchenEngine.mapMoneyWidgetState(entries, rent, hidden = false)
        assertFalse(visibleState.hidden)
        assertEquals("Hide", visibleState.privacyButtonLabel)
        assertTrue(visibleState.cardText.contains("12,345"))
    }

    @Test
    fun `safe freshness defaults freezer vs fridge real units and codec freezer parsing`() {
        assertEquals(60, KitchenEngine.safeFreshnessDays("Chicken Breast", "Meat & Eggs", "FREEZER"))
        assertEquals(2, KitchenEngine.safeFreshnessDays("Raw Chicken Breast", "Meat & Eggs", "FRIDGE"))
        assertEquals(21, KitchenEngine.safeFreshnessDays("Eggs", "Meat & Eggs", "FRIDGE"))
        assertEquals(2, KitchenEngine.safeFreshnessDays("Boiled Milk", "Dairy & Other", "FRIDGE"))
        assertEquals(4, KitchenEngine.safeFreshnessDays("Curd (Dahi)", "Dairy & Other", "FRIDGE"))
        assertEquals(5, KitchenEngine.safeFreshnessDays("Paneer", "Dairy & Other", "FRIDGE"))
        assertEquals(4, KitchenEngine.safeFreshnessDays("Rayo Saag", "Produce", "FRIDGE"))
        assertEquals(6, KitchenEngine.safeFreshnessDays("Tomatoes", "Produce", "FRIDGE"))

        val (eggQty, eggUnit) = KitchenEngine.defaultQtyForItem("Eggs", "Meat & Eggs", "FRIDGE")
        assertEquals(12, eggQty)
        assertEquals("pieces", eggUnit)

        val (packQty, packUnit) = KitchenEngine.defaultQtyForItem("Chicken Breast", "Meat & Eggs", "FREEZER")
        assertEquals("packs", packUnit)
        assertTrue(packQty >= 1)

        val (parsedEggQty, parsedEggUnit) = KitchenEngine.parseReceiptQuantityAndUnit("Eggs 6 pcs", "Meat & Eggs", "FRIDGE")
        assertEquals(6, parsedEggQty)
        assertEquals("pieces", parsedEggUnit)

        val (parsedG, parsedGUnit) = KitchenEngine.parseReceiptQuantityAndUnit("Chicken breast 500g", "Meat & Eggs", "FRIDGE")
        assertEquals(500, parsedG)
        assertEquals("g", parsedGUnit)

        // KitchenInventoryCodec recognizes FREEZER zone kind and applies safe freshness
        val json = """
            {
              "zones": [
                {"name": "Freezer", "kind": "FREEZER"},
                {"name": "Fridge", "kind": "FRIDGE"}
              ],
              "items": [
                {"name": "Chicken Breast", "zone": "Freezer", "category": "Meat & Eggs", "fillLevel": "FULL"},
                {"name": "Eggs", "zone": "Fridge", "category": "Meat & Eggs", "fillLevel": "FULL"}
              ]
            }
        """.trimIndent()
        val parsed = KitchenInventoryCodec.parse(json).getOrThrow()
        val merged = KitchenInventoryCodec.mergeInto(KitchenStateBlob(), parsed, KitchenInventoryCodec.ImportMode.REPLACE_INVENTORY)
        assertEquals("FREEZER", merged.zones.first { it.name == "Freezer" }.kind)
        assertEquals(60, merged.items.first { it.name == "Chicken Breast" }.freshDays)
        assertEquals(21, merged.items.first { it.name == "Eggs" }.freshDays)
        assertEquals("pieces", merged.items.first { it.name == "Eggs" }.portionUnit)
        assertEquals(115, merged.profile.dailyProteinTarget)
        assertEquals(9000.0, merged.profile.monthlyFoodBudgetRs, 0.01)
    }

    @Test
    fun `chat log meal auto deducts active items skips staples and detects backups`() {
        val zones = listOf(
            KitchenZone(id = "z_fridge", name = "Fridge", kind = "FRIDGE"),
            KitchenZone(id = "z_freezer", name = "Freezer", kind = "FREEZER"),
            KitchenZone(id = "z_counter", name = "Counter", kind = "COUNTER"),
            KitchenZone(id = "z_rack", name = "Rack", kind = "DRY"),
            KitchenZone(id = "z_spice", name = "Spice Shelf", kind = "SPICE")
        )
        val blob = KitchenStateBlob(
            profile = KitchenProfile(mappingCompleted = true),
            zones = zones,
            items = listOf(
                PantryItem(id = "i_egg", zoneId = "z_fridge", name = "Eggs", category = "Meat & Eggs", fillLevel = "FULL", estimatedPortions = 12, portionUnit = "pieces", isPerishable = true, freshDays = 21),
                PantryItem(id = "i_salt", zoneId = "z_spice", name = "Salt", category = "Spice", fillLevel = "FULL", estimatedPortions = 10, isPerishable = false),
                PantryItem(id = "i_oil_main", zoneId = "z_counter", name = "Mustard Oil", category = "Dry Dabba", fillLevel = "LOW", isPerishable = false),
                PantryItem(id = "i_oil_bak", zoneId = "z_rack", name = "Mustard Oil (Backup)", category = "Dry Dabba", fillLevel = "FULL", isPerishable = false)
            )
        )

        val afterLog = KitchenEngine.applyChatAction(
            blob = blob,
            action = KitchenChatAction(
                id = "a_egg",
                type = "LOG_MEAL",
                mealTitle = "Omelette",
                mealSlot = "Dinner",
                kcal = 280,
                proteinG = 18,
                ateOutside = false,
                usesPantryNames = listOf("Eggs", "Salt")
            ),
            todayIso = "2026-12-27",
            nowMs = 999L
        )
        val eggsAfter = afterLog.items.first { it.id == "i_egg" }
        val saltAfter = afterLog.items.first { it.id == "i_salt" }
        // Eggs (Active) MUST be deducted; Salt (Staple) MUST NOT be deducted
        assertTrue(eggsAfter.estimatedPortions < 12)
        assertEquals(10, saltAfter.estimatedPortions)
        assertTrue(afterLog.mealLogs.first().deductedItems.any { it.contains("Eggs", ignoreCase = true) })

        // Backup-aware restock detects backup jar in Rack
        val backup = KitchenEngine.detectBackupMatch(blob.items.first { it.id == "i_oil_main" }, blob.items, blob.zones)
        assertNotNull(backup)
        assertEquals("Rack", backup!!.second)
    }

    @Test
    fun `tonight widget prioritizes expiring over 9pm thaw reminder and cycles offline`() {
        val zones = listOf(
            KitchenZone(id = "z_fridge", name = "Fridge", kind = "FRIDGE"),
            KitchenZone(id = "z_freezer", name = "Freezer", kind = "FREEZER")
        )
        val frozenOnly = KitchenStateBlob(
            zones = zones,
            items = listOf(
                PantryItem(id = "f1", zoneId = "z_freezer", name = "Chicken Breast", category = "Meat & Eggs", fillLevel = "FULL", estimatedPortions = 4, portionUnit = "packs", isPerishable = true, addedDate = "2026-12-20", freshDays = 60)
            ),
            savedDishes = KitchenDefaults.DEFAULT_SAVED_DISHES.take(3)
        )
        // With NO expiring item, 9 PM thaw reminder shows
        val thawState = KitchenEngine.mapTonightWidgetState(frozenOnly, todayIso = "2026-12-27")
        assertTrue(thawState.useFirstLine.contains("9 PM", ignoreCase = true))
        assertFalse(thawState.useFirstUrgent)

        // With an expiring item added, expiring item MUST outrank 9 PM thaw reminder!
        val withExpiring = frozenOnly.copy(
            items = frozenOnly.items + PantryItem(
                id = "m1", zoneId = "z_fridge", name = "Boiled Milk", category = "Dairy & Other",
                fillLevel = "HALF", isPerishable = true, addedDate = "2026-12-26", freshDays = 2
            )
        )
        val urgentState = KitchenEngine.mapTonightWidgetState(withExpiring, todayIso = "2026-12-27")
        assertTrue(urgentState.useFirstLine.startsWith("Use first: Boiled Milk"))
        assertTrue(urgentState.useFirstUrgent)

        // Offline Another button cycles through saved dish rotation cleanly
        val firstPick = urgentState.dishTitle
        val secondState = KitchenEngine.mapTonightWidgetState(withExpiring.copy(widgetDishIndex = 1), todayIso = "2026-12-27")
        assertTrue(secondState.dishTitle != firstPick)
        assertTrue(secondState.rotationSize >= 3)

        // Offline Cooked deduction updates Active pantry
        val deds = KitchenEngine.computeAutoDeductions(
            withExpiring,
            dishTitle = urgentState.dishTitle,
            usesPantryNames = urgentState.usesPantryNames,
            ingredients = urgentState.ingredients
        )
        val (afterCook, applied) = KitchenEngine.applyDeductionsToBlob(withExpiring, deds, nowMs = 5000L)
        if (deds.isNotEmpty()) {
            assertTrue(applied.isNotEmpty())
            assertTrue(afterCook.items != withExpiring.items)
        }

        // Buy List widget header never mentions empty dabbas
        val buyState = KitchenEngine.mapBuyListWidgetState(withExpiring)
        assertFalse(buyState.headerLine.contains("dabba", ignoreCase = true))
    }

    @Test
    fun `fast chat chains gateway cache timeout cooldown and multi-photo helper`() {
        AiModelRouter.resetBalancerForTest()

        // Fast multimodal chat chain is strictly Gemini-only
        assertTrue(AiModelRouter.KITCHEN_CHAT_MULTIMODAL_CHAIN.all { it.first == "gemini" })
        assertEquals("gemini-4-hydrogen", AiModelRouter.KITCHEN_CHAT_MULTIMODAL_CHAIN.first().second)
        assertEquals("gemini-4-hydrogen", AiModelRouter.KITCHEN_CHAT_TEXT_CHAIN.first().second)
        assertTrue(AiModelRouter.KITCHEN_CHAT_TEXT_CHAIN.any { it.second == "gemini-3.5-flash-lite" })

        // Gateway cache puts aiplatform first once proven working for an AQ. key
        val aqKey = "AQ.TestWorkingGateway123456"
        assertTrue(AiModelRouter.endpointsForGeminiKey(aqKey, "gemini-4-hydrogen").first().contains("generativelanguage"))
        AiModelRouter.rememberWorkingGateway(aqKey, "https://aiplatform.googleapis.com/v1/publishers/google/models/gemini-4-hydrogen:generateContent")
        assertTrue(AiModelRouter.endpointsForGeminiKey(aqKey, "gemini-4-hydrogen").first().contains("aiplatform"))

        // Timeout (code=0) cools down stalled key+model so next turn jumps straight to healthy fallback
        val now = 1_700_000_000_000L
        AiModelRouter.recordServerRateLimit(0, "gemini-4-hydrogen", 0, now, "2026-12-27")
        val planAfterTimeout = AiModelRouter.buildKitchenPriorityPlan(
            geminiPool = listOf("k1"),
            openRouterPool = emptyList(),
            chain = AiModelRouter.KITCHEN_CHAT_MULTIMODAL_CHAIN,
            hasMedia = true,
            nowMs = now + 5_000L,
            dayIso = "2026-12-27"
        )
        assertEquals("gemini-3.5-flash-lite", planAfterTimeout.first().model)

        // Multi-photo message merges legacy single imagePath + imagePaths cleanly
        val msg = com.tijori.app.data.KitchenChatMessage(
            id = "m1",
            role = "user",
            text = "Bought these",
            imagePath = "/tmp/p1.jpg",
            imagePaths = listOf("/tmp/p1.jpg", "/tmp/p2.jpg", "/tmp/p3.jpg")
        )
        assertEquals(listOf("/tmp/p1.jpg", "/tmp/p2.jpg", "/tmp/p3.jpg"), msg.allImagePaths())
    }
}
