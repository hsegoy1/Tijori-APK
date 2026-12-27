package com.tijori.app

import com.tijori.app.data.AiModelRouter
import com.tijori.app.data.KitchenAiClient
import com.tijori.app.data.KitchenDefaults
import com.tijori.app.data.KitchenInventoryCodec
import com.tijori.app.data.KitchenProfile
import com.tijori.app.data.KitchenStateBlob
import com.tijori.app.data.KitchenZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage18V211KitchenAiPriorityTest {

    @Test
    fun `kitchen priority routing puts flagship tier first and rotates across full unified key pool`() {
        AiModelRouter.resetBalancerForTest()
        val now = 1_700_000_000_000L
        val day = "2026-12-27"

        val gemPool = AiModelRouter.buildUnifiedGeminiPool(
            kitchenKeys = listOf("kGem1"),
            financeKeys = listOf("fGem1", "fGem2", "kGem1") // duplicate must be deduped
        )
        val orPool = AiModelRouter.buildUnifiedOpenRouterPool(
            kitchenKey = "kOr1",
            financeKey = "fOr1"
        )
        assertEquals(listOf("kGem1", "fGem1", "fGem2"), gemPool)
        assertEquals(listOf("kOr1", "fOr1"), orPool)

        val plan1 = AiModelRouter.buildKitchenPriorityPlan(
            geminiPool = gemPool,
            openRouterPool = orPool,
            chain = AiModelRouter.KITCHEN_FLAGSHIP_CHAIN,
            nowMs = now,
            dayIso = day
        )
        // First 3 candidates MUST all be Tier-0 flagship (gemini-helium) across all 3 pooled keys before stepping down!
        assertEquals("gemini-helium", plan1[0].model)
        assertEquals("gemini-helium", plan1[1].model)
        assertEquals("gemini-helium", plan1[2].model)
        assertEquals(setOf("kGem1", "fGem1", "fGem2"), plan1.take(3).map { it.apiKey }.toSet())
        assertEquals("gemini-4-hydrogen", plan1[3].model)

        // When key 0 hits 429 on gemini-helium, key 1 and key 2 on gemini-helium STILL beat gemini-4-hydrogen!
        AiModelRouter.recordServerRateLimit(0, "gemini-helium", 429, now, day)
        val plan2 = AiModelRouter.buildKitchenPriorityPlan(
            geminiPool = gemPool,
            openRouterPool = orPool,
            chain = AiModelRouter.KITCHEN_FLAGSHIP_CHAIN,
            nowMs = now + 1000L,
            dayIso = day
        )
        assertEquals("gemini-helium", plan2[0].model)
        assertEquals("fGem1", plan2[0].apiKey)
        assertEquals("gemini-helium", plan2[1].model)
        assertEquals("fGem2", plan2[1].apiKey)

        // Multimodal vision/audio chain strictly uses Gemini models (helium -> hydrogen -> neon), never text-only OpenRouter/xAI
        assertEquals("gemini-helium", AiModelRouter.KITCHEN_VISION_CHAIN.first().second)
        assertEquals(
            listOf("gemini-helium", "gemini-4-hydrogen", "gemini-4-neon"),
            AiModelRouter.KITCHEN_VISION_CHAIN.map { it.second }
        )
        assertTrue(AiModelRouter.KITCHEN_VISION_CHAIN.all { it.first == "gemini" })
        // Routine Finance fast entry stays lightweight
        assertEquals("gemini-3.5-flash-lite", AiModelRouter.FAST_ENTRY_CHAIN.first().second)
    }

    @Test
    fun `KitchenInventoryCodec parses round-trips new profile fields and preserves v2_9 compatibility`() {
        val v29Minimal = """
            {
              "profile": {
                "heightCm": 170,
                "weightKg": 74.5,
                "dailyKcalTarget": 1800,
                "dailyProteinTarget": 130
              },
              "zones": [{"name": "Fridge", "kind": "FRIDGE"}],
              "items": [{"name": "Eggs", "zone": "Fridge", "category": "Meat & Eggs", "fillLevel": "FULL", "estimatedPortions": 12}]
            }
        """.trimIndent()

        val parsedMinimal = KitchenInventoryCodec.parse(v29Minimal).getOrThrow()
        val mergedMinimal = KitchenInventoryCodec.mergeInto(KitchenStateBlob(), parsedMinimal, KitchenInventoryCodec.ImportMode.REPLACE_INVENTORY)
        assertEquals(1, mergedMinimal.profile.householdSize)
        assertTrue(mergedMinimal.profile.favoriteProteins.contains("Chicken"))
        assertTrue(mergedMinimal.profile.avoidedFoods.contains("Buff"))
        assertTrue(mergedMinimal.profile.avoidedFoods.contains("Pork"))
        assertTrue(mergedMinimal.profile.scheduleNote.contains("9 AM–6 PM"))
        assertTrue(mergedMinimal.profile.favoriteDishes.size >= 20)

        // Full v2.11 profile patch (even if caller omits Buff/Pork in avoidedFoods, hard ban stays enforced!)
        val v211Json = """
            {
              "profile": {
                "householdSize": 1,
                "favoriteProteins": ["Chicken", "Eggs", "Curd"],
                "avoidedFoods": ["Seafood / Fish"],
                "scheduleNote": "Solo 9-6 office, cold winter 6 AM, dinner after 7 PM.",
                "tasteProfile": "Nepali comfort + air-fried protein twists.",
                "favoriteDishes": ["Air Fryer Chicken / Sekuwa", "Oats Omelette", "Nepali Chicken Curry"]
              },
              "zones": [{"id": "z_fridge", "name": "Fridge", "kind": "FRIDGE"}]
            }
        """.trimIndent()
        val parsedFull = KitchenInventoryCodec.parse(v211Json).getOrThrow()
        val mergedFull = KitchenInventoryCodec.mergeInto(KitchenStateBlob(), parsedFull, KitchenInventoryCodec.ImportMode.REPLACE_INVENTORY)
        assertEquals(1, mergedFull.profile.householdSize)
        assertEquals(listOf("Chicken", "Eggs", "Curd"), mergedFull.profile.favoriteProteins)
        assertTrue(mergedFull.profile.avoidedFoods.contains("Buff"))
        assertTrue(mergedFull.profile.avoidedFoods.contains("Pork"))
        assertTrue(mergedFull.profile.avoidedFoods.contains("Seafood / Fish"))
        assertEquals("Solo 9-6 office, cold winter 6 AM, dinner after 7 PM.", mergedFull.profile.scheduleNote)
        assertEquals("Nepali comfort + air-fried protein twists.", mergedFull.profile.tasteProfile)
        assertEquals(3, mergedFull.profile.favoriteDishes.size)

        // Round-trip export -> import
        val exported = KitchenInventoryCodec.exportPrettyJson(mergedFull)
        val reParsed = KitchenInventoryCodec.parse(exported).getOrThrow()
        val reMerged = KitchenInventoryCodec.mergeInto(KitchenStateBlob(), reParsed, KitchenInventoryCodec.ImportMode.REPLACE_INVENTORY)
        assertEquals(mergedFull.profile.favoriteProteins, reMerged.profile.favoriteProteins)
        assertEquals(mergedFull.profile.scheduleNote, reMerged.profile.scheduleNote)
        assertEquals(mergedFull.profile.tasteProfile, reMerged.profile.tasteProfile)
        assertEquals(mergedFull.profile.favoriteDishes, reMerged.profile.favoriteDishes)
    }

    @Test
    fun `Chef AI prompt enforces Buff and Pork ban, solo scaling, 9-6 schedule, chicken preference, and favorite dishes`() {
        val profile = KitchenProfile()
        val sys = KitchenAiClient.buildMealPlanSystemInstruction(profile)
        val usr = KitchenAiClient.buildMealPlanUserPrompt(
            next4Dates = "2026-12-27|Today",
            gearAndVadaLines = "Air Fryer, Karai (Medium x1)",
            pantryLines = "Chicken Breast|Meat & Eggs|zone:Fridge|fill:FULL|~4 servings|PERISHABLE(day 1/3)",
            emptyLines = "1x Medium",
            recentLines = "none",
            profile = profile
        )

        assertTrue(sys.contains("HARD BAN", ignoreCase = true))
        assertTrue(sys.contains("Buff", ignoreCase = true))
        assertTrue(sys.contains("Pork", ignoreCase = true))
        assertTrue(sys.contains("householdSize=1"))
        assertTrue(sys.contains("Chicken"))
        assertTrue(sys.contains("0–5 min"))
        assertTrue(sys.contains("9 AM–6 PM"))
        assertTrue(sys.contains("7:00 PM"))
        assertTrue(sys.contains("Dinner-to-Tiffin"))
        assertTrue(sys.contains("Air Fryer Chicken / Sekuwa"))
        assertTrue(sys.contains("Oats Omelette"))
        assertTrue(sys.contains("Suji Haluwa"))
        assertTrue(usr.contains("coachNote"))
        assertFalse(usr.isBlank())
        assertTrue(usr.contains("strictly for 1 person"))
        assertTrue(KitchenDefaults.DEFAULT_FAVORITE_DISHES.contains("Nepali Chicken Curry"))
    }
}
