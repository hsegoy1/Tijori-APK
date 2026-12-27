package com.tijori.app.data

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Locale

/**
 * Pure-JVM, crash-proof JSON codec & merger for external Kitchen Inventory audits.
 * Never uses raw Gson reflection into Kotlin data classes (avoids null lists/fields when keys are omitted).
 */
object KitchenInventoryCodec {

    enum class ImportMode {
        REPLACE_INVENTORY,
        MERGE
    }

    data class ParsedProfilePatch(
        val heightCm: Int? = null,
        val weightKg: Double? = null,
        val goal: String? = null,
        val dailyKcalTarget: Int? = null,
        val dailyProteinTarget: Int? = null,
        val dailyFiberTarget: Int? = null,
        val householdSize: Int? = null,
        val allowedProteins: List<String>? = null,
        val favoriteProteins: List<String>? = null,
        val avoidedFoods: List<String>? = null,
        val scheduleNote: String? = null,
        val tasteProfile: String? = null,
        val favoriteDishes: List<String>? = null,
        val equipment: List<String>? = null,
        val weightHistory: List<WeightEntry>? = null
    )

    data class ParsedKitchenImport(
        val hasProfile: Boolean = false,
        val profilePatch: ParsedProfilePatch? = null,
        val hasZones: Boolean = false,
        val zones: List<KitchenZone> = emptyList(),
        val hasItems: Boolean = false,
        val items: List<PantryItem> = emptyList(),
        val hasEmptyDabbas: Boolean = false,
        val emptyDabbas: List<EmptyDabba> = emptyList(),
        val hasUtensils: Boolean = false,
        val utensils: List<KitchenUtensil> = emptyList(),
        val hasShopItems: Boolean = false,
        val shopItems: List<ShopItem> = emptyList(),
        val hasPriceHistory: Boolean = false,
        val priceHistory: List<GroceryPriceRecord> = emptyList()
    ) {
        val gearCount: Int
            get() = profilePatch?.equipment?.size ?: 0
    }

    private val prettyGson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val SLUG_RE = Regex("[^a-z0-9]+")

    fun stripMarkdownFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val lines = trimmed.lines()
        val startIdx = if (lines.firstOrNull()?.trim()?.startsWith("```") == true) 1 else 0
        val endIdx = if (lines.size > startIdx && lines.lastOrNull()?.trim()?.startsWith("```") == true) {
            lines.size - 1
        } else lines.size
        return lines.subList(startIdx, endIdx).joinToString("\n").trim()
    }

    fun parse(
        rawJson: String,
        existingZones: List<KitchenZone> = emptyList()
    ): Result<ParsedKitchenImport> {
        val cleaned = stripMarkdownFences(rawJson)
        if (cleaned.isBlank()) {
            return Result.failure(IllegalArgumentException("JSON is empty."))
        }
        val root: JsonObject = try {
            val el = JsonParser.parseString(cleaned)
            if (!el.isJsonObject) {
                return Result.failure(IllegalArgumentException("Top-level JSON must be an object { ... }."))
            }
            el.asJsonObject
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Invalid JSON: ${e.message ?: "check commas and quotes"}"))
        }

        val today = todayIso()

        val hasProfile = root.has("profile") && root.get("profile").isJsonObject
        val profilePatch = if (hasProfile) parseProfilePatch(root.getAsJsonObject("profile")) else null

        val hasZones = root.has("zones") && root.get("zones").isJsonArray
        val resolvedZones = mutableListOf<KitchenZone>()
        val usedZoneIds = HashSet<String>()

        fun registerZone(z: KitchenZone) {
            if (resolvedZones.none { it.id == z.id }) {
                resolvedZones.add(z)
                usedZoneIds.add(z.id)
            }
        }

        if (hasZones) {
            root.getAsJsonArray("zones").forEachIndexed { idx, el ->
                if (!el.isJsonObject) return@forEachIndexed
                val o = el.asJsonObject
                val name = str(o, "name").ifBlank { "Zone ${idx + 1}" }
                val rawId = str(o, "id")
                val id = if (rawId.isNotBlank()) rawId else uniqueSlugId("z", name, usedZoneIds)
                val kind = normalizeZoneKind(str(o, "kind"), name)
                val photoPath = str(o, "photoPath")
                registerZone(KitchenZone(id = id, name = name, kind = kind, photoPath = photoPath))
            }
        }

        // Seed lookup with imported zones first, then existing zones (so referenced existing names resolve cleanly).
        val zoneLookupPool = mutableListOf<KitchenZone>()
        zoneLookupPool.addAll(resolvedZones)
        existingZones.forEach { ez ->
            if (zoneLookupPool.none { it.id == ez.id }) zoneLookupPool.add(ez)
        }

        fun resolveOrCreateZone(rawZoneId: String, rawZoneName: String, required: Boolean): String {
            val candidate = rawZoneId.ifBlank { rawZoneName }.trim()
            if (candidate.isBlank()) {
                if (!required) return ""
                val fallback = zoneLookupPool.firstOrNull()
                if (fallback != null) {
                    if (resolvedZones.none { it.id == fallback.id }) registerZone(fallback)
                    return fallback.id
                }
                val def = KitchenZone(id = "z_kitchen", name = "Kitchen", kind = "DRY")
                registerZone(def)
                zoneLookupPool.add(def)
                return def.id
            }

            // Match by exact id first, then case-insensitive name
            val byId = zoneLookupPool.firstOrNull { it.id == candidate }
                ?: zoneLookupPool.firstOrNull { it.id.equals(candidate, ignoreCase = true) }
            if (byId != null) {
                if (resolvedZones.none { it.id == byId.id }) registerZone(byId)
                return byId.id
            }
            val byName = zoneLookupPool.firstOrNull { it.name.equals(candidate, ignoreCase = true) }
            if (byName != null) {
                if (resolvedZones.none { it.id == byName.id }) registerZone(byName)
                return byName.id
            }

            // Brand-new zone referenced by name -> auto-create cleanly
            val newId = uniqueSlugId("z", candidate, (usedZoneIds + zoneLookupPool.map { it.id }).toSet())
            val created = KitchenZone(
                id = newId,
                name = candidate,
                kind = inferZoneKind(candidate),
                photoPath = ""
            )
            registerZone(created)
            zoneLookupPool.add(created)
            return created.id
        }

        val hasItems = root.has("items") && root.get("items").isJsonArray
        val items = mutableListOf<PantryItem>()
        if (hasItems) {
            root.getAsJsonArray("items").forEachIndexed { idx, el ->
                if (!el.isJsonObject) return@forEachIndexed
                val o = el.asJsonObject
                val name = str(o, "name")
                if (name.isBlank()) return@forEachIndexed
                val zId = resolveOrCreateZone(str(o, "zoneId"), str(o, "zone"), required = true)
                val zKind = zoneLookupPool.firstOrNull { it.id == zId }?.kind ?: "DRY"
                val id = str(o, "id").ifBlank { "pi_${slug(name)}_${idx + 1}" }
                val category = normalizeCategory(str(o, "category"))
                val fillLevel = normalizeFillLevel(str(o, "fillLevel").ifBlank { str(o, "fill") })
                val (defQty, defUnit) = KitchenEngine.defaultQtyForItem(name, category, zKind)
                val portions = optInt(o, "estimatedPortions")?.coerceAtLeast(0) ?: defQty
                val portionUnit = str(o, "portionUnit").ifBlank { defUnit }
                val isPerishable = boolVal(o, "isPerishable", category in setOf("Produce", "Meat & Eggs", "Dairy & Other") || zKind == "FREEZER")
                val addedDate = str(o, "addedDate").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: today
                val defFresh = KitchenEngine.safeFreshnessDays(name, category, zKind)
                val freshDays = optInt(o, "freshDays")?.coerceAtLeast(1) ?: defFresh
                val dabbaSize = normalizeDabbaSize(str(o, "dabbaSize"))
                val photoPath = str(o, "photoPath")
                val note = str(o, "note")
                items.add(
                    PantryItem(
                        id = id,
                        zoneId = zId,
                        name = name,
                        category = category,
                        fillLevel = fillLevel,
                        estimatedPortions = portions,
                        portionUnit = portionUnit,
                        isPerishable = isPerishable,
                        addedDate = addedDate,
                        freshDays = freshDays,
                        dabbaSize = dabbaSize,
                        photoPath = photoPath,
                        note = note
                    )
                )
            }
        }

        val hasEmptyDabbas = root.has("emptyDabbas") && root.get("emptyDabbas").isJsonArray
        val emptyDabbas = mutableListOf<EmptyDabba>()
        if (hasEmptyDabbas) {
            root.getAsJsonArray("emptyDabbas").forEachIndexed { idx, el ->
                if (!el.isJsonObject) return@forEachIndexed
                val o = el.asJsonObject
                val zId = resolveOrCreateZone(str(o, "zoneId"), str(o, "zone"), required = true)
                val id = str(o, "id").ifBlank { "ed_${idx + 1}" }
                val size = normalizeEmptyDabbaSize(str(o, "size"))
                val label = str(o, "label")
                val lastHeld = str(o, "lastHeld")
                emptyDabbas.add(EmptyDabba(id = id, zoneId = zId, size = size, label = label, lastHeld = lastHeld))
            }
        }

        // Accept either "utensils" or friendly alias "vada"
        val utensilArray: JsonArray? = when {
            root.has("utensils") && root.get("utensils").isJsonArray -> root.getAsJsonArray("utensils")
            root.has("vada") && root.get("vada").isJsonArray -> root.getAsJsonArray("vada")
            else -> null
        }
        val hasUtensils = utensilArray != null
        val utensils = mutableListOf<KitchenUtensil>()
        utensilArray?.forEachIndexed { idx, el ->
            if (!el.isJsonObject) return@forEachIndexed
            val o = el.asJsonObject
            val name = str(o, "name")
            if (name.isBlank()) return@forEachIndexed
            val id = str(o, "id").ifBlank { "ut_${slug(name)}_${idx + 1}" }
            val kind = normalizeUtensilKind(str(o, "kind"))
            val size = normalizeUtensilSize(str(o, "size"))
            val count = intVal(o, "count", 1).coerceAtLeast(1)
            val zId = resolveOrCreateZone(str(o, "zoneId"), str(o, "zone"), required = false)
            val note = str(o, "note")
            utensils.add(
                KitchenUtensil(
                    id = id,
                    name = name,
                    kind = kind,
                    size = size,
                    count = count,
                    zoneId = zId,
                    note = note
                )
            )
        }

        val hasShopItems = root.has("shopItems") && root.get("shopItems").isJsonArray
        val shopItems = mutableListOf<ShopItem>()
        if (hasShopItems) {
            root.getAsJsonArray("shopItems").forEachIndexed { idx, el ->
                if (!el.isJsonObject) return@forEachIndexed
                val o = el.asJsonObject
                val name = str(o, "name")
                if (name.isBlank()) return@forEachIndexed
                val id = str(o, "id").ifBlank { "si_${idx + 1}" }
                val category = normalizeCategory(str(o, "category"))
                val quantityHint = str(o, "quantityHint").ifBlank { "1 pack" }
                val reason = normalizeShopReason(str(o, "reason"))
                val checked = boolVal(o, "checked", false)
                val targetZoneId = resolveOrCreateZone(str(o, "targetZoneId"), str(o, "zone"), required = false)
                shopItems.add(
                    ShopItem(
                        id = id,
                        name = name,
                        category = category,
                        quantityHint = quantityHint,
                        reason = reason,
                        checked = checked,
                        targetZoneId = targetZoneId
                    )
                )
            }
        }

        val hasPriceHistory = root.has("priceHistory") && root.get("priceHistory").isJsonArray
        val priceHistory = mutableListOf<GroceryPriceRecord>()
        if (hasPriceHistory) {
            root.getAsJsonArray("priceHistory").forEachIndexed { idx, el ->
                if (!el.isJsonObject) return@forEachIndexed
                val o = el.asJsonObject
                val itemName = str(o, "itemName")
                if (itemName.isBlank()) return@forEachIndexed
                val id = str(o, "id").ifBlank { "pr_${idx + 1}" }
                val normalizedKey = str(o, "normalizedKey").ifBlank { slug(itemName) }
                val priceRs = doubleVal(o, "priceRs", 0.0).coerceAtLeast(0.0)
                val source = str(o, "source").lowercase(Locale.US)
                    .takeIf { it in setOf("receipt", "shop", "expense", "manual") } ?: "manual"
                val date = str(o, "date").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: today
                val category = normalizeCategory(str(o, "category"))
                priceHistory.add(
                    GroceryPriceRecord(
                        id = id,
                        itemName = itemName,
                        normalizedKey = normalizedKey,
                        priceRs = priceRs,
                        source = source,
                        date = date,
                        category = category
                    )
                )
            }
        }

        if (!hasProfile && !hasZones && !hasItems && !hasEmptyDabbas && !hasUtensils && !hasShopItems && !hasPriceHistory) {
            return Result.failure(
                IllegalArgumentException("No recognized keys found. Include any of: profile, zones, items, emptyDabbas, utensils (or vada), shopItems, priceHistory.")
            )
        }

        return Result.success(
            ParsedKitchenImport(
                hasProfile = hasProfile,
                profilePatch = profilePatch,
                hasZones = hasZones || resolvedZones.isNotEmpty(),
                zones = resolvedZones,
                hasItems = hasItems,
                items = items,
                hasEmptyDabbas = hasEmptyDabbas,
                emptyDabbas = emptyDabbas,
                hasUtensils = hasUtensils,
                utensils = utensils,
                hasShopItems = hasShopItems,
                shopItems = shopItems,
                hasPriceHistory = hasPriceHistory,
                priceHistory = priceHistory
            )
        )
    }

    fun mergeInto(
        current: KitchenStateBlob,
        parsed: ParsedKitchenImport,
        mode: ImportMode
    ): KitchenStateBlob {
        val baseZones = if (current.zones.isEmpty()) KitchenDefaults.defaultZones() else current.zones
        val mergedProfile = applyProfilePatch(current.profile, parsed.profilePatch).copy(mappingCompleted = true)

        val mergedPrices = if (parsed.hasPriceHistory && parsed.priceHistory.isNotEmpty()) {
            val seen = current.priceHistory.map { "${it.normalizedKey}|${it.date}|${it.priceRs}" }.toMutableSet()
            val extra = parsed.priceHistory.filter { seen.add("${it.normalizedKey}|${it.date}|${it.priceRs}") }
            current.priceHistory + extra
        } else {
            current.priceHistory
        }

        return when (mode) {
            ImportMode.REPLACE_INVENTORY -> {
                val nextZones = when {
                    parsed.zones.isNotEmpty() -> parsed.zones
                    parsed.hasZones -> KitchenDefaults.defaultZones()
                    else -> baseZones
                }
                val nextItems = if (parsed.hasItems) parsed.items else current.items
                val nextDabbas = if (parsed.hasEmptyDabbas) parsed.emptyDabbas else current.emptyDabbas
                val nextUtensils = if (parsed.hasUtensils) parsed.utensils else current.utensils
                val nextShop = if (parsed.hasShopItems) parsed.shopItems else current.shopItems
                current.copy(
                    profile = mergedProfile,
                    zones = nextZones,
                    items = nextItems,
                    emptyDabbas = nextDabbas,
                    utensils = nextUtensils,
                    shopItems = nextShop,
                    priceHistory = mergedPrices
                    // Always preserves mealPlan and mealLogs!
                )
            }

            ImportMode.MERGE -> {
                // Zones: keep existing, append new by id or case-insensitive name
                val nextZones = baseZones.toMutableList()
                val zoneRemap = HashMap<String, String>()
                for (z in parsed.zones) {
                    val existing = nextZones.firstOrNull {
                        it.id == z.id || it.name.equals(z.name, ignoreCase = true)
                    }
                    if (existing != null) {
                        zoneRemap[z.id] = existing.id
                    } else {
                        nextZones.add(z)
                        zoneRemap[z.id] = z.id
                    }
                }
                fun remapZone(id: String): String = if (id.isBlank()) "" else (zoneRemap[id] ?: id)

                // PantryItems: update matching (same resolved zoneId + case-insensitive name), append new
                val nextItems = current.items.toMutableList()
                if (parsed.hasItems) {
                    for (inc in parsed.items) {
                        val targetZ = remapZone(inc.zoneId)
                        val matchIdx = nextItems.indexOfFirst {
                            it.zoneId == targetZ && it.name.equals(inc.name, ignoreCase = true)
                        }
                        if (matchIdx >= 0) {
                            val prev = nextItems[matchIdx]
                            nextItems[matchIdx] = inc.copy(
                                id = prev.id,
                                zoneId = targetZ,
                                photoPath = inc.photoPath.ifBlank { prev.photoPath },
                                note = inc.note.ifBlank { prev.note }
                            )
                        } else {
                            nextItems.add(inc.copy(zoneId = targetZ))
                        }
                    }
                }

                // EmptyDabbas: update matching (same zoneId + size + case-insensitive label), append new
                val nextDabbas = current.emptyDabbas.toMutableList()
                if (parsed.hasEmptyDabbas) {
                    for (inc in parsed.emptyDabbas) {
                        val targetZ = remapZone(inc.zoneId)
                        val matchIdx = nextDabbas.indexOfFirst {
                            it.zoneId == targetZ &&
                                it.size.equals(inc.size, ignoreCase = true) &&
                                it.label.equals(inc.label, ignoreCase = true)
                        }
                        if (matchIdx >= 0) {
                            val prev = nextDabbas[matchIdx]
                            nextDabbas[matchIdx] = inc.copy(id = prev.id, zoneId = targetZ)
                        } else {
                            nextDabbas.add(inc.copy(zoneId = targetZ))
                        }
                    }
                }

                // Utensils / Vada: update matching (case-insensitive name), append new
                val nextUtensils = current.utensils.toMutableList()
                if (parsed.hasUtensils) {
                    for (inc in parsed.utensils) {
                        val targetZ = remapZone(inc.zoneId)
                        val matchIdx = nextUtensils.indexOfFirst {
                            it.name.equals(inc.name, ignoreCase = true)
                        }
                        if (matchIdx >= 0) {
                            val prev = nextUtensils[matchIdx]
                            nextUtensils[matchIdx] = inc.copy(
                                id = prev.id,
                                zoneId = targetZ.ifBlank { prev.zoneId },
                                note = inc.note.ifBlank { prev.note }
                            )
                        } else {
                            nextUtensils.add(inc.copy(zoneId = targetZ))
                        }
                    }
                }

                // ShopItems: update matching (case-insensitive name), append new
                val nextShop = current.shopItems.toMutableList()
                if (parsed.hasShopItems) {
                    for (inc in parsed.shopItems) {
                        val targetZ = remapZone(inc.targetZoneId)
                        val matchIdx = nextShop.indexOfFirst {
                            it.name.equals(inc.name, ignoreCase = true)
                        }
                        if (matchIdx >= 0) {
                            val prev = nextShop[matchIdx]
                            nextShop[matchIdx] = inc.copy(id = prev.id, targetZoneId = targetZ.ifBlank { prev.targetZoneId })
                        } else {
                            nextShop.add(inc.copy(targetZoneId = targetZ))
                        }
                    }
                }

                current.copy(
                    profile = mergedProfile,
                    zones = nextZones,
                    items = nextItems,
                    emptyDabbas = nextDabbas,
                    utensils = nextUtensils,
                    shopItems = nextShop,
                    priceHistory = mergedPrices
                    // Always preserves mealPlan and mealLogs!
                )
            }
        }
    }

    fun exportPrettyJson(blob: KitchenStateBlob): String {
        val root = linkedMapOf<String, Any>(
            "profile" to blob.profile,
            "zones" to blob.zones,
            "items" to blob.items,
            "emptyDabbas" to blob.emptyDabbas,
            "utensils" to blob.utensils,
            "shopItems" to blob.shopItems,
            "priceHistory" to blob.priceHistory
        )
        return prettyGson.toJson(root)
    }

    private fun parseProfilePatch(o: JsonObject): ParsedProfilePatch {
        val weights: List<WeightEntry>? = if (o.has("weightHistory") && o.get("weightHistory").isJsonArray) {
            o.getAsJsonArray("weightHistory").mapNotNull { el ->
                if (!el.isJsonObject) return@mapNotNull null
                val wo = el.asJsonObject
                val w = doubleVal(wo, "weightKg", -1.0)
                if (w <= 0.0) return@mapNotNull null
                val d = str(wo, "date").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: todayIso()
                WeightEntry(date = d, weightKg = w)
            }
        } else null

        return ParsedProfilePatch(
            heightCm = optInt(o, "heightCm")?.coerceIn(100, 250),
            weightKg = optDouble(o, "weightKg")?.coerceIn(25.0, 250.0),
            goal = str(o, "goal").takeIf { it.isNotBlank() },
            dailyKcalTarget = optInt(o, "dailyKcalTarget")?.coerceIn(800, 6000),
            dailyProteinTarget = optInt(o, "dailyProteinTarget")?.coerceIn(20, 400),
            dailyFiberTarget = optInt(o, "dailyFiberTarget")?.coerceIn(5, 120),
            householdSize = optInt(o, "householdSize")?.coerceIn(1, 20),
            allowedProteins = optStrList(o, "allowedProteins"),
            favoriteProteins = optStrList(o, "favoriteProteins"),
            avoidedFoods = optStrList(o, "avoidedFoods"),
            scheduleNote = str(o, "scheduleNote").takeIf { it.isNotBlank() },
            tasteProfile = str(o, "tasteProfile").takeIf { it.isNotBlank() },
            favoriteDishes = optStrList(o, "favoriteDishes"),
            equipment = optStrList(o, "equipment"),
            weightHistory = weights
        )
    }

    private fun applyProfilePatch(base: KitchenProfile, patch: ParsedProfilePatch?): KitchenProfile {
        if (patch == null) return base
        val mergedAvoided = (patch.avoidedFoods ?: base.avoidedFoods).toMutableList()
        for (banned in KitchenDefaults.STRICT_BANNED_FOODS) {
            if (mergedAvoided.none { it.equals(banned, ignoreCase = true) }) {
                mergedAvoided.add(0, banned)
            }
        }
        return base.copy(
            heightCm = patch.heightCm ?: base.heightCm,
            weightKg = patch.weightKg ?: base.weightKg,
            goal = patch.goal ?: base.goal,
            dailyKcalTarget = patch.dailyKcalTarget ?: base.dailyKcalTarget,
            dailyProteinTarget = patch.dailyProteinTarget ?: base.dailyProteinTarget,
            dailyFiberTarget = patch.dailyFiberTarget ?: base.dailyFiberTarget,
            householdSize = patch.householdSize ?: base.householdSize,
            allowedProteins = patch.allowedProteins ?: base.allowedProteins,
            favoriteProteins = patch.favoriteProteins ?: base.favoriteProteins,
            avoidedFoods = mergedAvoided,
            scheduleNote = patch.scheduleNote ?: base.scheduleNote,
            tasteProfile = patch.tasteProfile ?: base.tasteProfile,
            favoriteDishes = patch.favoriteDishes ?: base.favoriteDishes,
            equipment = patch.equipment ?: base.equipment,
            weightHistory = patch.weightHistory ?: base.weightHistory
        )
    }

    fun normalizeFillLevel(raw: String): String {
        val clean = raw.trim().uppercase(Locale.US).replace("-", "_").replace(" ", "_")
        return when {
            clean in KitchenDefaults.FILL_LEVELS -> clean
            clean in setOf("3/4", "75%", "75", "MOSTLY_FULL", "THREE_QUARTERS", "ALMOST_FULL") -> "THREE_QUARTER"
            clean in setOf("1/2", "50%", "50", "MEDIUM", "MID") -> "HALF"
            clean in setOf("1/4", "25%", "25", "FEW", "ALMOST_EMPTY", "LITTLE", "RUNNING_LOW") -> "LOW"
            clean in setOf("0%", "0", "NONE", "OUT", "FINISHED", "DONE") -> "EMPTY"
            clean in setOf("100%", "100", "NEW", "FULL_PACK", "SEALED") -> "FULL"
            else -> "FULL"
        }
    }

    fun normalizeCategory(raw: String): String {
        val c = raw.trim()
        KitchenDefaults.ITEM_CATEGORIES.firstOrNull { it.equals(c, ignoreCase = true) }?.let { return it }
        val l = c.lowercase(Locale.US)
        return when {
            l.contains("prod") || l.contains("veg") || l.contains("fruit") || l.contains("saag") || l.contains("green") -> "Produce"
            l.contains("meat") || l.contains("egg") || l.contains("chicken") || l.contains("mutton") || l.contains("protein") -> "Meat & Eggs"
            l.contains("spice") || l.contains("masala") || l.contains("herb") || l.contains("oil") || l.contains("condiment") -> "Spice"
            l.contains("dairy") || l.contains("milk") || l.contains("curd") || l.contains("paneer") || l.contains("other") -> "Dairy & Other"
            else -> "Dry Dabba"
        }
    }

    fun normalizeDabbaSize(raw: String): String {
        val l = raw.trim().lowercase(Locale.US)
        return when {
            l.startsWith("s") -> "Small"
            l.startsWith("l") || l.contains("big") -> "Large"
            l.startsWith("p") || l.contains("bag") || l.contains("box") || l.contains("bottle") -> "Packet"
            else -> "Medium"
        }
    }

    fun normalizeEmptyDabbaSize(raw: String): String {
        val l = raw.trim().lowercase(Locale.US)
        return when {
            l.startsWith("s") -> "Small"
            l.startsWith("l") || l.contains("big") -> "Large"
            else -> "Medium"
        }
    }

    fun normalizeUtensilKind(raw: String): String {
        val clean = raw.trim().uppercase(Locale.US).replace("-", "_").replace(" ", "_")
        if (clean in KitchenDefaults.UTENSIL_KINDS) return clean
        return when {
            clean.contains("APPL") || clean.contains("ELEC") || clean.contains("GADGET") -> "APPLIANCE"
            clean.contains("PREP") || clean.contains("TOOL") || clean.contains("KNIFE") || clean.contains("BOARD") -> "PREP_TOOL"
            clean.contains("SERV") || clean.contains("PLATE") || clean.contains("BOWL") || clean.contains("CUP") || clean.contains("SPOON") -> "SERVING"
            else -> "COOKWARE"
        }
    }

    fun normalizeUtensilSize(raw: String): String {
        val l = raw.trim().lowercase(Locale.US)
        return when {
            l.startsWith("sm") || l == "s" -> "Small"
            l.startsWith("la") || l == "l" || l.contains("big") -> "Large"
            l.startsWith("st") || l.contains("reg") || l.contains("one") -> "Standard"
            else -> "Medium"
        }
    }

    fun normalizeShopReason(raw: String): String {
        val l = raw.trim().lowercase(Locale.US)
        return when {
            l.contains("empty") -> "Empty dabba"
            l.contains("recipe") || l.contains("idea") -> "Recipe"
            l.contains("manual") -> "Manual"
            else -> "Low"
        }
    }

    fun normalizeZoneKind(rawKind: String, zoneName: String): String {
        val k = rawKind.trim().uppercase(Locale.US)
        if (k in KitchenDefaults.ZONE_KINDS) return k
        return inferZoneKind(zoneName)
    }

    fun inferZoneKind(zoneName: String): String {
        val l = zoneName.lowercase(Locale.US)
        return when {
            l.contains("freezer") || l.contains("deep freeze") || l.contains("ice box") || l.contains("frozen") -> "FREEZER"
            l.contains("fridge") || l.contains("chill") -> "FRIDGE"
            l.contains("spice") || l.contains("masala") -> "SPICE"
            l.contains("counter") || l.contains("slab") || l.contains("table") -> "COUNTER"
            else -> "DRY"
        }
    }

    private fun slug(raw: String): String {
        return raw.trim().lowercase(Locale.US).replace(SLUG_RE, "_").trim('_').take(24).ifBlank { "item" }
    }

    private fun uniqueSlugId(prefix: String, name: String, taken: Set<String>): String {
        val base = "${prefix}_${slug(name)}"
        if (base !in taken) return base
        var n = 2
        while ("${base}_$n" in taken) n++
        return "${base}_$n"
    }

    private fun str(o: JsonObject, key: String): String {
        val el: JsonElement = o.get(key) ?: return ""
        return if (el.isJsonNull) "" else try { el.asString.trim() } catch (ignored: Exception) { "" }
    }

    private fun intVal(o: JsonObject, key: String, def: Int): Int {
        return optInt(o, key) ?: def
    }

    private fun optInt(o: JsonObject, key: String): Int? {
        val el = o.get(key) ?: return null
        if (el.isJsonNull) return null
        return try {
            el.asDouble.toInt()
        } catch (ignored: Exception) {
            try { el.asString.trim().toDoubleOrNull()?.toInt() } catch (ignored2: Exception) { null }
        }
    }

    private fun doubleVal(o: JsonObject, key: String, def: Double): Double {
        return optDouble(o, key) ?: def
    }

    private fun optDouble(o: JsonObject, key: String): Double? {
        val el = o.get(key) ?: return null
        if (el.isJsonNull) return null
        return try {
            val d = el.asDouble
            if (d.isFinite()) d else null
        } catch (ignored: Exception) {
            try { el.asString.trim().toDoubleOrNull() } catch (ignored2: Exception) { null }
        }
    }

    private fun boolVal(o: JsonObject, key: String, def: Boolean): Boolean {
        val el = o.get(key) ?: return def
        if (el.isJsonNull) return def
        return try {
            el.asBoolean
        } catch (ignored: Exception) {
            when (str(o, key).lowercase(Locale.US)) {
                "true", "1", "yes" -> true
                "false", "0", "no" -> false
                else -> def
            }
        }
    }

    private fun optStrList(o: JsonObject, key: String): List<String>? {
        val el = o.get(key) ?: return null
        if (!el.isJsonArray) return null
        return el.asJsonArray.mapNotNull { item ->
            if (item.isJsonNull) null else try { item.asString.trim().takeIf { it.isNotBlank() } } catch (ignored: Exception) { null }
        }
    }
}
