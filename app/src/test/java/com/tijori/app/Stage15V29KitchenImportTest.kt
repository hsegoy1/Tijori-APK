package com.tijori.app

import com.tijori.app.data.EmptyDabba
import com.tijori.app.data.GroceryPriceRecord
import com.tijori.app.data.KitchenDefaults
import com.tijori.app.data.KitchenInventoryCodec
import com.tijori.app.data.KitchenProfile
import com.tijori.app.data.KitchenStateBlob
import com.tijori.app.data.KitchenUtensil
import com.tijori.app.data.MealLog
import com.tijori.app.data.MealPlanBundle
import com.tijori.app.data.PantryItem
import com.tijori.app.data.todayIso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage15V29KitchenImportTest {

    @Test
    fun minimalFencedJsonWithVadaAliasAndAutoCreatedZoneParsesCleanly() {
        val raw = """
            ```json
            {
              "items": [
                {"name": "Eggs", "zone": "Fridge", "category": "Meat & Eggs", "fillLevel": "3/4", "estimatedPortions": 6, "portionUnit": "eggs", "isPerishable": true},
                {"name": "Masoor Dal", "zone": "Dabba Shelf", "fillLevel": "low", "estimatedPortions": 3},
                {"name": "Old Onions", "zone": "Balcony Rack", "category": "Produce", "fillLevel": "HALF", "estimatedPortions": 4}
              ],
              "emptyDabbas": [
                {"zone": "Dabba Shelf", "size": "Large", "label": "Rice dabba"}
              ],
              "vada": [
                {"name": "Karai", "kind": "cookware", "size": "large", "count": 1, "zone": "Countertop", "note": "iron"},
                {"name": "Chopping Board", "kind": "prep tool", "size": "standard", "count": 0}
              ]
            }
            ```
        """.trimIndent()

        val parsed = KitchenInventoryCodec.parse(raw, existingZones = KitchenDefaults.defaultZones()).getOrThrow()
        assertEquals(3, parsed.items.size)
        assertEquals(1, parsed.emptyDabbas.size)
        assertEquals(2, parsed.utensils.size)

        // Zone resolution: existing Fridge & Dabba Shelf matched, Balcony Rack auto-created
        val fridge = parsed.zones.first { it.name == "Fridge" }
        val dabbaShelf = parsed.zones.first { it.name == "Dabba Shelf" }
        val balcony = parsed.zones.first { it.name == "Balcony Rack" }
        assertEquals("z_fridge", fridge.id)
        assertEquals("z_dabba", dabbaShelf.id)
        assertEquals("DRY", balcony.kind)
        assertEquals(balcony.id, parsed.items.first { it.name == "Old Onions" }.zoneId)

        // Omitted addedDate defaults to today; fillLevel normalized; count clamped >= 1
        assertEquals(todayIso(), parsed.items[0].addedDate)
        assertEquals("THREE_QUARTER", parsed.items[0].fillLevel)
        assertEquals("LOW", parsed.items[1].fillLevel)
        assertEquals("COOKWARE", parsed.utensils[0].kind)
        assertEquals("Large", parsed.utensils[0].size)
        assertEquals("PREP_TOOL", parsed.utensils[1].kind)
        assertEquals("Standard", parsed.utensils[1].size)
        assertEquals(1, parsed.utensils[1].count)
    }

    @Test
    fun replaceInventorySetsMappingCompletedAndPreservesLogsPlanAndPrices() {
        val existingPlan = MealPlanBundle(generatedAt = "2026-12-25T10:00:00Z", coachNote = "Keep going")
        val existingLog = MealLog(id = "ml_1", title = "Egg Bhurji", kcal = 420, proteinG = 32)
        val existingPrice = GroceryPriceRecord(id = "pr_1", itemName = "Eggs", normalizedKey = "eggs", priceRs = 250.0)
        val current = KitchenStateBlob(
            profile = KitchenProfile(mappingCompleted = false, weightKg = 75.0),
            zones = KitchenDefaults.defaultZones(),
            items = listOf(PantryItem(id = "old_1", zoneId = "z_fridge", name = "Stale Item")),
            mealPlan = existingPlan,
            mealLogs = listOf(existingLog),
            priceHistory = listOf(existingPrice)
        )

        val json = """
            {
              "profile": {"weightKg": 74.2, "dailyProteinTarget": 140},
              "items": [{"name": "Chicken Breast", "zone": "Fridge", "fillLevel": "full"}],
              "utensils": [{"name": "Pressure Cooker", "kind": "COOKWARE", "size": "Medium", "count": 1, "note": "3L"}],
              "priceHistory": [{"itemName": "Chicken Breast", "priceRs": 450.0}]
            }
        """.trimIndent()

        val parsed = KitchenInventoryCodec.parse(json, current.zones).getOrThrow()
        val updated = KitchenInventoryCodec.mergeInto(current, parsed, KitchenInventoryCodec.ImportMode.REPLACE_INVENTORY)

        assertTrue(updated.profile.mappingCompleted)
        assertEquals(74.2, updated.profile.weightKg, 0.01)
        assertEquals(140, updated.profile.dailyProteinTarget)
        assertEquals(1, updated.items.size)
        assertEquals("Chicken Breast", updated.items.first().name)
        assertEquals(1, updated.utensils.size)
        assertEquals("Pressure Cooker", updated.utensils.first().name)
        // Preserved history
        assertEquals(existingPlan, updated.mealPlan)
        assertEquals(listOf(existingLog), updated.mealLogs)
        assertEquals(2, updated.priceHistory.size)
    }

    @Test
    fun mergeModeUpdatesMatchingPantryItemsAndUtensilsWithoutDuplicates() {
        val current = KitchenStateBlob(
            profile = KitchenProfile(mappingCompleted = true),
            zones = KitchenDefaults.defaultZones(),
            items = listOf(
                PantryItem(id = "keep_1", zoneId = "z_fridge", name = "Eggs", fillLevel = "FULL", estimatedPortions = 10)
            ),
            utensils = listOf(
                KitchenUtensil(id = "ut_k", name = "Karai", kind = "COOKWARE", size = "Medium", count = 1)
            )
        )

        val json = """
            {
              "items": [
                {"name": "eggs", "zone": "Fridge", "fillLevel": "25%", "estimatedPortions": 3},
                {"name": "Curd", "zone": "Fridge", "category": "Dairy & Other", "fillLevel": "HALF"}
              ],
              "vada": [
                {"name": "karai", "size": "Large", "count": 2, "note": "with lid"},
                {"name": "Tawa", "size": "Medium", "count": 1}
              ]
            }
        """.trimIndent()

        val parsed = KitchenInventoryCodec.parse(json, current.zones).getOrThrow()
        val merged = KitchenInventoryCodec.mergeInto(current, parsed, KitchenInventoryCodec.ImportMode.MERGE)

        assertEquals(2, merged.items.size)
        val eggs = merged.items.first { it.name.equals("Eggs", ignoreCase = true) }
        assertEquals("keep_1", eggs.id)
        assertEquals("LOW", eggs.fillLevel)
        assertEquals(3, eggs.estimatedPortions)

        assertEquals(2, merged.utensils.size)
        val karai = merged.utensils.first { it.name.equals("Karai", ignoreCase = true) }
        assertEquals("ut_k", karai.id)
        assertEquals("Large", karai.size)
        assertEquals(2, karai.count)
    }

    @Test
    fun exportAndReimportRoundTripPreservesZonesItemsDabbasAndUtensils() {
        val original = KitchenStateBlob(
            profile = KitchenProfile(mappingCompleted = true, weightKg = 74.0),
            zones = KitchenDefaults.defaultZones(),
            items = listOf(
                PantryItem(id = "pi_1", zoneId = "z_fridge", name = "Rayo ko Saag", category = "Produce", fillLevel = "THREE_QUARTER", isPerishable = true, freshDays = 3),
                PantryItem(id = "pi_2", zoneId = "z_dabba", name = "Sattu", category = "Dry Dabba", fillLevel = "HALF", estimatedPortions = 6)
            ),
            emptyDabbas = listOf(
                EmptyDabba(id = "ed_1", zoneId = "z_dabba", size = "Small", label = "Chana")
            ),
            utensils = listOf(
                KitchenUtensil(id = "ut_1", name = "Air Fryer", kind = "APPLIANCE", size = "Medium", count = 1, zoneId = "z_counter", note = "4.2L")
            )
        )

        val exported = KitchenInventoryCodec.exportPrettyJson(original)
        val parsed = KitchenInventoryCodec.parse(exported).getOrThrow()
        val reimported = KitchenInventoryCodec.mergeInto(KitchenStateBlob(), parsed, KitchenInventoryCodec.ImportMode.REPLACE_INVENTORY)

        assertEquals(original.zones, reimported.zones)
        assertEquals(original.items, reimported.items)
        assertEquals(original.emptyDabbas, reimported.emptyDabbas)
        assertEquals(original.utensils, reimported.utensils)
    }

    @Test
    fun friendlyFallbacksPreventCrashOnWeirdValues() {
        val raw = """
            {
              "items": [
                {"name": "Mystery Jar", "zone": "Fridge", "category": "unknown", "fillLevel": "super_full", "dabbaSize": "gigantic", "estimatedPortions": -5, "freshDays": 0}
              ],
              "vada": [
                {"name": "Spatchula", "kind": "unknown", "size": "tiny", "count": -2}
              ]
            }
        """.trimIndent()
        val parsed = KitchenInventoryCodec.parse(raw, KitchenDefaults.defaultZones()).getOrThrow()
        val item = parsed.items.single()
        assertEquals("Dry Dabba", item.category)
        assertEquals("FULL", item.fillLevel)
        assertEquals("Medium", item.dabbaSize)
        assertEquals(0, item.estimatedPortions)
        assertEquals(1, item.freshDays)

        val ut = parsed.utensils.single()
        assertEquals("COOKWARE", ut.kind)
        assertEquals("Medium", ut.size)
        assertEquals(1, ut.count)
    }
}
