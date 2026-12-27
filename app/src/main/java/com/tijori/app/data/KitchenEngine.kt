package com.tijori.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max

/**
 * Pure-JVM Kitchen Intelligence & State Engine (zero android.* imports).
 * Powers:
 *  - Time-aware Up Next meal slot selection (05:00-10:30 / 10:30-16:30 / 16:30-05:00)
 *  - Max-2 short gearBadge sanitization & full vesselsUsed resolution
 *  - 2-tier pantry classification (Active vs Staples) & backup-aware restock matching
 *  - Quick Fridge Check cadence, prep-ahead nudges, and expiring-soon lists
 *  - Inline Cook Mode step timer extraction
 *  - Crash-proof Kitchen Chat structured action parsing & atomic application
 *  - Suggested Restocks generation & Android Widget display-state mapping
 */
object KitchenEngine {

    const val SLOT_MORNING = "Morning"
    const val SLOT_LUNCH = "Lunch / Khaja"
    const val SLOT_DINNER = "Dinner"

    private val EXCLUDED_GEAR_TOKENS = listOf(
        "gas", "induction", "stove", "burner", "ladle", "spatula", "spoon",
        "serving", "plate", "bowl", "kachaura", "rakhne", "knife", "chopping board",
        "board", "strainer", "chalni", "tongs", "chimta", "whisk", "peeler", "grater",
        "glass", "mug", "cup", "fork", "container", "dabba", "tray"
    )

    private val KNOWN_SHORT_GEAR = listOf(
        "Air Fryer" to listOf("air fryer", "airfryer", "air-fryer"),
        "Rice Cooker" to listOf("rice cooker", "rice-cooker"),
        "Pressure Cooker" to listOf("pressure cooker", "cooker"),
        "Frying Pan" to listOf("frying pan", "non-stick pan", "nonstick pan", "skillet", "pan"),
        "Karai" to listOf("karai", "kadai", "kadhai", "wok"),
        "Tawa" to listOf("tawa", "griddle"),
        "Steamer" to listOf("steamer", "momo maker", "momo"),
        "Dekchi" to listOf("dekchi", "saucepan", "pot"),
        "Kettle" to listOf("kettle"),
        "Blender" to listOf("blender", "mixer", "grinder"),
        "No Cook" to listOf("no cook", "no-cook", "raw", "cold")
    )

    private val STAPLE_KEYWORDS = listOf(
        "salt", "nun", "sugar", "chini", "oil", "tel", "ghee", "butter",
        "spice", "masala", "besar", "turmeric", "jeera", "cumin", "dhaniya", "coriander",
        "methi", "fenugreek", "jwano", "ajwain", "pepper", "marich", "chili", "chilli", "khursani",
        "hing", "asafoetida", "timur", "cardamom", "elaichi", "cinnamon", "dalchini", "clove", "lwang",
        "bay leaf", "tejpatta", "tea", "chiya", "coffee", "vinegar", "soy sauce", "soya sauce",
        "ketchup", "sauce", "honey", "bheli", "jaggery", "baking", "oregano", "chilli flakes",
        "mustard seed", "tori", "rayo seed", "jimbu"
    )

    private val BACKUP_STRIP_WORDS = setOf(
        "backup", "extra", "refill", "reserve", "spare", "new", "sealed",
        "pack", "packet", "pkt", "pouch", "jar", "bottle", "dabba", "box", "stock",
        "small", "medium", "large", "big", "main", "primary", "counter", "stove"
    )

    private val TIMER_REGEX = Regex(
        """(\d{1,2})\s*(?:-\s*\d{1,2}\s*)?(min(?:ute)?s?|mins?|m\b|sec(?:ond)?s?|secs?)""",
        RegexOption.IGNORE_CASE
    )

    data class ExpiringAlert(
        val item: PantryItem,
        val daysLeft: Int,
        val shortLabel: String
    )

    data class WidgetDisplayState(
        val kcalLeft: Int,
        val kcalEaten: Int,
        val kcalTarget: Int,
        val proteinEaten: Int,
        val proteinTarget: Int,
        val proteinPct: Int,
        val alertBadge: String,
        val alertIsUrgent: Boolean,
        val hasPlan: Boolean,
        val upNextSlot: String,
        val upNextSlotKey: String,
        val upNextTitle: String,
        val upNextMeta: String,
        val gearBadges: List<String>,
        val footerHint: String
    )

    /**
     * Exact requested clock windows:
     *  - 05:00–10:29 -> Morning
     *  - 10:30–16:29 -> Lunch / Khaja
     *  - 16:30–04:59 -> Dinner
     */
    fun timeWindowSlot(hour: Int, minute: Int = 0): String {
        val totalMin = hour * 60 + minute
        return when {
            totalMin in 300 until 630 -> SLOT_MORNING   // 05:00 .. 10:29
            totalMin in 630 until 990 -> SLOT_LUNCH     // 10:30 .. 16:29
            else -> SLOT_DINNER                         // 16:30 .. 04:59
        }
    }

    fun shortSlotLabel(slot: String): String = when {
        slot.contains("morning", ignoreCase = true) -> "Morning"
        slot.contains("lunch", ignoreCase = true) || slot.contains("khaja", ignoreCase = true) -> "Lunch"
        else -> "Dinner"
    }

    fun normalizeSlot(raw: String): String = when {
        raw.contains("morning", ignoreCase = true) || raw.contains("breakfast", ignoreCase = true) -> SLOT_MORNING
        raw.contains("lunch", ignoreCase = true) || raw.contains("khaja", ignoreCase = true) || raw.contains("noon", ignoreCase = true) -> SLOT_LUNCH
        else -> SLOT_DINNER
    }

    fun selectDayPlan(plan: MealPlanBundle?, todayIso: String): DayMealPlan? {
        if (plan == null || plan.days.isEmpty()) return null
        return plan.days.find { it.date == todayIso }
            ?: plan.days.firstOrNull { it.date >= todayIso }
            ?: plan.days.first()
    }

    fun selectUpNextMeal(
        plan: MealPlanBundle?,
        todayIso: String,
        hour: Int,
        minute: Int = 0
    ): Pair<DayMealPlan, MealSlotPlan>? {
        val day = selectDayPlan(plan, todayIso) ?: return null
        if (day.meals.isEmpty()) return null
        val targetSlot = timeWindowSlot(hour, minute)
        val matched = day.meals.firstOrNull { normalizeSlot(it.slot) == targetSlot }
            ?: day.meals.first()
        return day to matched
    }

    /**
     * Enforces strictly max 2 concise appliance/cookware tags for cards & widgets.
     * Strips stoves, ladles, serving bowls, spoons, and long descriptions.
     */
    fun sanitizeGearBadge(rawBadges: List<String>, legacyGear: String = ""): List<String> {
        val result = mutableListOf<String>()

        fun addIfClean(candidate: String) {
            if (result.size >= 2) return
            val cleaned = candidate
                .replace(Regex("""\(.*?\)"""), "")
                .replace(Regex("""\b(non-stick|medium|small|large|with lid|serving only|for serving)\b""", RegexOption.IGNORE_CASE), "")
                .trim(' ', '-', '·', ',', ':', ';')
            if (cleaned.isBlank()) return
            val lower = cleaned.lowercase(Locale.US)
            if (EXCLUDED_GEAR_TOKENS.any { tok -> lower.contains(tok) }) return

            val canonical = KNOWN_SHORT_GEAR.firstOrNull { (_, keys) ->
                keys.any { k -> lower.contains(k) }
            }?.first
            val finalTag = canonical ?: cleaned.split(" ").take(2).joinToString(" ").take(16).trim()
            if (finalTag.isNotBlank() && result.none { it.equals(finalTag, ignoreCase = true) }) {
                result.add(finalTag)
            }
        }

        // First inspect explicit rawBadges
        for (b in rawBadges) {
            addIfClean(b)
            if (result.size >= 2) return result
        }

        // Fallback: parse legacyGear string cleanly
        if (result.isEmpty() && legacyGear.isNotBlank()) {
            val parts = legacyGear.split(",", "+", "/", "&", "·", "|", ";")
            for (p in parts) {
                addIfClean(p)
                if (result.size >= 2) return result
            }
            // If legacyGear was a single descriptive phrase (e.g. "Air Fryer + gas stove + ladle")
            if (result.isEmpty()) {
                val lower = legacyGear.lowercase(Locale.US)
                for ((canon, keys) in KNOWN_SHORT_GEAR) {
                    if (keys.any { lower.contains(it) }) {
                        if (result.none { it.equals(canon, ignoreCase = true) }) result.add(canon)
                        if (result.size >= 2) break
                    }
                }
            }
        }

        return if (result.isEmpty()) listOf("1-Pan") else result.take(2)
    }

    fun resolveVesselsUsed(meal: MealSlotPlan): List<String> {
        if (meal.vesselsUsed.isNotEmpty()) return meal.vesselsUsed.filter { it.isNotBlank() }
        if (meal.gear.isBlank()) return emptyList()
        return meal.gear.split(",", "+", ";", "|").map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }

    /**
     * 2-Tier Pantry Anti-Drift:
     *  - Staples: spices, oils, salt, sugar, tea, coffee, seasonings (never auto-deducted, never nagged)
     *  - Active: perishables, proteins, produce, dairy, grains, dals, frozen meals
     */
    fun isStapleItem(item: PantryItem): Boolean {
        if (item.category.equals("Spice", ignoreCase = true)) return true
        val l = item.name.lowercase(Locale.US)
        if (item.isPerishable) return false
        return STAPLE_KEYWORDS.any { kw ->
            if (kw.contains(" ")) l.contains(kw)
            else Regex("""\b${Regex.escape(kw)}s?\b""").containsMatchIn(l)
        }
    }

    fun normalizeBaseItemKey(name: String): String {
        val cleaned = name.lowercase(Locale.US)
            .replace(Regex("""\(.*?\)"""), " ")
            .replace(Regex("""[^a-z0-9\s]+"""), " ")
            .trim()
        val tokens = cleaned.split(Regex("""\s+"""))
            .filter { it.isNotBlank() && it !in BACKUP_STRIP_WORDS }
        return tokens.joinToString(" ").ifBlank { cleaned }
    }

    /**
     * Backup-Aware Restock Detection:
     * Returns (backupItem, backupZoneName) if a stocked backup copy of this item exists in another zone
     * (or explicitly tagged "backup" in name/note).
     */
    fun detectBackupMatch(
        target: PantryItem,
        allItems: List<PantryItem>,
        zones: List<KitchenZone>
    ): Pair<PantryItem, String>? {
        val targetBase = normalizeBaseItemKey(target.name)
        if (targetBase.length < 3) return null
        val zoneNames = zones.associate { it.id to it.name }

        val match = allItems.firstOrNull { candidate ->
            if (candidate.id == target.id) return@firstOrNull false
            if (candidate.fillLevel == "EMPTY" || candidate.fillLevel == "LOW") return@firstOrNull false
            val candBase = normalizeBaseItemKey(candidate.name)
            val namesMatch = candBase == targetBase ||
                (candBase.length >= 4 && targetBase.length >= 4 && (candBase.contains(targetBase) || targetBase.contains(candBase)))
            if (!namesMatch) return@firstOrNull false

            val differentZone = candidate.zoneId != target.zoneId
            val taggedBackup = candidate.name.contains("backup", ignoreCase = true) ||
                candidate.note.contains("backup", ignoreCase = true) ||
                candidate.name.contains("reserve", ignoreCase = true) ||
                candidate.note.contains("refill", ignoreCase = true)
            differentZone || taggedBackup
        } ?: return null

        val zLabel = zoneNames[match.zoneId] ?: if (match.name.contains("backup", ignoreCase = true)) "Backup" else "Storage"
        return match to zLabel
    }

    fun computeExpiringSoon(items: List<PantryItem>, today: LocalDate = LocalDate.now()): List<ExpiringAlert> {
        return items.filter { it.fillLevel != "EMPTY" && it.isPerishable }.mapNotNull { item ->
            val added = try { LocalDate.parse(item.addedDate) } catch (ignored: Exception) { today }
            val age = ChronoUnit.DAYS.between(added, today).toInt().coerceAtLeast(0)
            val daysLeft = item.freshDays - age
            if (daysLeft <= 4) {
                val lbl = when {
                    daysLeft < 0 -> "${item.name} · past"
                    daysLeft == 0 -> "${item.name} · today"
                    else -> "${item.name} · ${daysLeft}d"
                }
                ExpiringAlert(item = item, daysLeft = daysLeft, shortLabel = lbl)
            } else null
        }.sortedBy { it.daysLeft }
    }

    fun computePrepAheadNudges(plan: MealPlanBundle?, todayIso: String): List<String> {
        if (plan == null || plan.days.isEmpty()) return emptyList()
        val today = try { LocalDate.parse(todayIso) } catch (ignored: Exception) { LocalDate.now() }
        val tomorrowIso = today.plusDays(1).toString()
        val nudges = mutableListOf<String>()
        for (d in plan.days) {
            if (d.date == todayIso || d.date == tomorrowIso) {
                for (m in d.meals) {
                    val p = m.prepAhead.trim()
                    if (p.isNotBlank() && nudges.none { it.equals(p, ignoreCase = true) }) {
                        nudges.add(p)
                    }
                }
            }
        }
        return nudges.take(3)
    }

    fun shouldShowQuickFridgeCheck(
        lastCheckDate: String,
        dismissedDate: String,
        items: List<PantryItem>,
        today: LocalDate = LocalDate.now()
    ): Boolean {
        val todayStr = today.toString()
        if (dismissedDate == todayStr) return false
        val perishables = items.filter { it.fillLevel != "EMPTY" && it.isPerishable }
        if (perishables.isEmpty()) return false
        if (lastCheckDate.isBlank()) return true
        return try {
            ChronoUnit.DAYS.between(LocalDate.parse(lastCheckDate), today) >= 3
        } catch (ignored: Exception) {
            true
        }
    }

    /**
     * Detects durations like "12 min", "5 mins", "2-3 min", "45 sec" in a Cook Mode step.
     * Returns durations in seconds (clamped between 15s and 90m).
     */
    fun extractStepTimers(stepText: String): List<Int> {
        val found = mutableListOf<Int>()
        for (m in TIMER_REGEX.findAll(stepText)) {
            val num = m.groupValues[1].toIntOrNull() ?: continue
            val unit = m.groupValues[2].lowercase(Locale.US)
            val secs = if (unit.startsWith("s")) num else num * 60
            if (secs in 15..5400 && secs !in found) {
                found.add(secs)
            }
        }
        return found.take(2)
    }

    fun formatDurationChip(totalSeconds: Int): String {
        val s = totalSeconds.coerceAtLeast(0)
        val mins = s / 60
        val rem = s % 60
        return if (rem == 0) "${mins}m" else "%d:%02d".format(Locale.US, mins, rem)
    }

    /**
     * Auto-surfaces Low/Empty non-backed-up Active items + missing high-protein essentials
     * from Chef Upgrade ideas that aren't already stocked or on the Buy List.
     */
    fun computeSuggestedRestocks(blob: KitchenStateBlob): List<ShopItem> {
        val suggestions = mutableListOf<ShopItem>()
        val existingShopKeys = blob.shopItems
            .filter { !it.checked }
            .map { normalizeBaseItemKey(it.name) }
            .toMutableSet()

        // 1) Low/Empty active items without a stocked backup
        for (item in blob.items) {
            if (item.fillLevel !in listOf("LOW", "EMPTY")) continue
            if (isStapleItem(item)) continue
            if (detectBackupMatch(item, blob.items, blob.zones) != null) continue
            val key = normalizeBaseItemKey(item.name)
            if (key.isBlank() || key in existingShopKeys) continue
            existingShopKeys.add(key)
            suggestions.add(
                ShopItem(
                    id = "sug_low_${item.id}",
                    name = item.name,
                    category = item.category,
                    quantityHint = if (item.fillLevel == "EMPTY") "Out of stock" else "Running low",
                    reason = if (item.fillLevel == "EMPTY") "Empty" else "Low",
                    targetZoneId = item.zoneId
                )
            )
        }

        // 2) Missing essentials from Chef Upgrade ideas
        blob.mealPlan?.upgradeIdeas.orEmpty().forEach { idea ->
            for (raw in idea.missingIngredients) {
                val nm = raw.trim()
                if (nm.isBlank()) continue
                val key = normalizeBaseItemKey(nm)
                if (key.isBlank() || key in existingShopKeys) continue
                val alreadyStocked = blob.items.any {
                    it.fillLevel != "EMPTY" && it.fillLevel != "LOW" && normalizeBaseItemKey(it.name) == key
                }
                if (alreadyStocked) continue
                existingShopKeys.add(key)
                suggestions.add(
                    ShopItem(
                        id = "sug_up_${key.hashCode()}",
                        name = nm,
                        category = FoodEconomyEngine.guessKitchenCategory(nm),
                        quantityHint = "For ${idea.title.take(18)}",
                        reason = "Recipe"
                    )
                )
            }
        }

        // 3) High-protein essentials fallback if Buy List + suggestions are completely empty
        if (blob.shopItems.isEmpty() && suggestions.isEmpty()) {
            val essentials = listOf(
                Triple("Chicken Breast", "Meat & Eggs", "500g"),
                Triple("Eggs", "Meat & Eggs", "12 eggs"),
                Triple("Curd (Dahi)", "Dairy & Other", "500g"),
                Triple("Onions", "Produce", "1 kg")
            )
            for ((nm, cat, qty) in essentials) {
                val key = normalizeBaseItemKey(nm)
                val stocked = blob.items.any {
                    it.fillLevel !in listOf("EMPTY", "LOW") && normalizeBaseItemKey(it.name).contains(key.split(" ").first())
                }
                if (!stocked && key !in existingShopKeys) {
                    suggestions.add(ShopItem(id = "sug_ess_$key", name = nm, category = cat, quantityHint = qty, reason = "Protein staple"))
                }
            }
        }

        return suggestions.take(12)
    }

    /**
     * Crash-proof parser for Kitchen Chat AI responses (strips Markdown fences, handles missing fields).
     */
    fun parseKitchenChatResponse(
        raw: String,
        modelLabel: String,
        nowMs: Long = System.currentTimeMillis()
    ): KitchenChatMessage {
        val cleaned = KitchenInventoryCodec.stripMarkdownFences(raw).trim()
        val jsonObj: JsonObject? = try {
            val el = JsonParser.parseString(cleaned)
            if (el.isJsonObject) el.asJsonObject else null
        } catch (ignored: Exception) {
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) {
                try { JsonParser.parseString(cleaned.substring(start, end + 1)).asJsonObject } catch (ignored2: Exception) { null }
            } else null
        }

        if (jsonObj == null) {
            return KitchenChatMessage(
                id = "kmsg_$nowMs",
                role = "assistant",
                text = cleaned.take(600).ifBlank { "I couldn't parse that response — try asking again." },
                timestampMs = nowMs,
                modelUsed = modelLabel
            )
        }

        val reply = str(jsonObj, "reply").ifBlank { str(jsonObj, "message") }.ifBlank { "Done — review the action below." }
        val actions = mutableListOf<KitchenChatAction>()
        val rawActions = if (jsonObj.has("actions") && jsonObj.get("actions").isJsonArray) {
            jsonObj.getAsJsonArray("actions")
        } else null

        rawActions?.forEachIndexed { idx, el ->
            if (!el.isJsonObject) return@forEachIndexed
            val o = el.asJsonObject
            val type = str(o, "type").uppercase(Locale.US)
            if (type !in setOf("LOG_MEAL", "UPDATE_PANTRY", "ADD_SHOP_ITEMS", "SWAP_MEAL")) return@forEachIndexed
            val actionId = str(o, "id").ifBlank { "kact_${nowMs}_$idx" }

            when (type) {
                "LOG_MEAL" -> {
                    val title = str(o, "mealTitle").ifBlank { str(o, "title") }.ifBlank { "Meal" }
                    val slot = normalizeSlot(str(o, "mealSlot").ifBlank { str(o, "slot") })
                    val kcal = intVal(o, "kcal", 0).coerceIn(0, 3000)
                    val prot = intVal(o, "proteinG", 0).coerceIn(0, 250)
                    val carbs = intVal(o, "carbsG", 0).coerceIn(0, 400)
                    val fat = intVal(o, "fatG", 0).coerceIn(0, 200)
                    val fiber = intVal(o, "fiberG", 0).coerceIn(0, 80)
                    val outside = boolVal(o, "ateOutside", false)
                    val sum = str(o, "summary").ifBlank { "$title · $kcal kcal · ${prot}g P" }
                    actions.add(
                        KitchenChatAction(
                            id = actionId,
                            type = type,
                            summary = sum,
                            mealTitle = title,
                            mealSlot = slot,
                            kcal = kcal,
                            proteinG = prot,
                            carbsG = carbs,
                            fatG = fat,
                            fiberG = fiber,
                            ateOutside = outside
                        )
                    )
                }

                "UPDATE_PANTRY" -> {
                    val updates = mutableListOf<KitchenPantryUpdate>()
                    val arr = optArray(o, "pantryUpdates") ?: optArray(o, "items")
                    arr?.forEach { uel ->
                        if (!uel.isJsonObject) return@forEach
                        val uo = uel.asJsonObject
                        val nm = str(uo, "name")
                        if (nm.isBlank()) return@forEach
                        val rawAct = str(uo, "action").uppercase(Locale.US)
                        val fill = KitchenInventoryCodec.normalizeFillLevel(str(uo, "fillLevel").ifBlank { if (rawAct == "MARK_EMPTY") "EMPTY" else "FULL" })
                        val act = when {
                            rawAct in setOf("SET_FILL", "ADD_OR_RESTOCK", "MARK_EMPTY") -> rawAct
                            fill == "EMPTY" -> "MARK_EMPTY"
                            else -> "ADD_OR_RESTOCK"
                        }
                        updates.add(
                            KitchenPantryUpdate(
                                name = nm,
                                action = act,
                                fillLevel = if (act == "MARK_EMPTY") "EMPTY" else fill,
                                category = str(uo, "category"),
                                zoneHint = str(uo, "zoneHint").ifBlank { str(uo, "zone") },
                                portions = intVal(uo, "portions", 4).coerceIn(0, 60)
                            )
                        )
                    }
                    if (updates.isNotEmpty()) {
                        val sum = str(o, "summary").ifBlank {
                            updates.joinToString(", ") { u ->
                                if (u.action == "MARK_EMPTY") "${u.name} → Empty" else "${u.name} (${KitchenDefaults.fillLabel(u.fillLevel)})"
                            }
                        }
                        actions.add(KitchenChatAction(id = actionId, type = type, summary = sum, pantryUpdates = updates))
                    }
                }

                "ADD_SHOP_ITEMS" -> {
                    val list = mutableListOf<ShopItem>()
                    val arr = optArray(o, "shopItems") ?: optArray(o, "items")
                    arr?.forEachIndexed { sIdx, sel ->
                        if (sel.isJsonPrimitive) {
                            val nm = try { sel.asString.trim() } catch (ignored: Exception) { "" }
                            if (nm.isNotBlank()) {
                                list.add(ShopItem(id = "shop_c_${nowMs}_$sIdx", name = nm, category = FoodEconomyEngine.guessKitchenCategory(nm), quantityHint = "1 pack", reason = "Chat"))
                            }
                        } else if (sel.isJsonObject) {
                            val so = sel.asJsonObject
                            val nm = str(so, "name")
                            if (nm.isNotBlank()) {
                                val cat = str(so, "category").takeIf { it.isNotBlank() }?.let { KitchenInventoryCodec.normalizeCategory(it) }
                                    ?: FoodEconomyEngine.guessKitchenCategory(nm)
                                list.add(
                                    ShopItem(
                                        id = "shop_c_${nowMs}_$sIdx",
                                        name = nm,
                                        category = cat,
                                        quantityHint = str(so, "quantityHint").ifBlank { "1 pack" },
                                        reason = str(so, "reason").ifBlank { "Chat" }
                                    )
                                )
                            }
                        }
                    }
                    if (list.isNotEmpty()) {
                        val sum = str(o, "summary").ifBlank { "Add ${list.joinToString(", ") { it.name }} to Buy List" }
                        actions.add(KitchenChatAction(id = actionId, type = type, summary = sum, shopItems = list))
                    }
                }

                "SWAP_MEAL" -> {
                    val mo = if (o.has("swapMeal") && o.get("swapMeal").isJsonObject) o.getAsJsonObject("swapMeal") else o
                    val title = str(mo, "title").ifBlank { str(o, "mealTitle") }
                    if (title.isNotBlank()) {
                        val slot = normalizeSlot(str(mo, "slot").ifBlank { str(o, "mealSlot").ifBlank { SLOT_DINNER } })
                        val legacyGear = str(mo, "gear").ifBlank { "Air Fryer" }
                        val rawBadges = readStrList(mo, "gearBadge")
                        val rawVessels = readStrList(mo, "vesselsUsed")
                        val cleanBadges = sanitizeGearBadge(rawBadges, legacyGear)
                        val meal = MealSlotPlan(
                            slot = slot,
                            title = title,
                            cookMinutes = intVal(mo, "cookMinutes", 15).coerceIn(1, 90),
                            gear = cleanBadges.joinToString(", "),
                            gearBadge = cleanBadges,
                            vesselsUsed = rawVessels.ifEmpty { legacyGear.split(",", "+").map { it.trim() }.filter { it.isNotBlank() } },
                            prepAhead = str(mo, "prepAhead"),
                            kcal = intVal(mo, "kcal", 460).coerceIn(50, 1500),
                            proteinG = intVal(mo, "proteinG", 36).coerceIn(0, 180),
                            carbsG = intVal(mo, "carbsG", 34).coerceIn(0, 220),
                            fatG = intVal(mo, "fatG", 14).coerceIn(0, 100),
                            fiberG = intVal(mo, "fiberG", 6).coerceIn(0, 60),
                            visceralFatWhy = str(mo, "visceralFatWhy"),
                            expiryRescue = str(mo, "expiryRescue"),
                            ingredients = readStrList(mo, "ingredients"),
                            steps = readStrList(mo, "steps"),
                            usesPantryNames = readStrList(mo, "usesPantryNames")
                        )
                        val sum = str(o, "summary").ifBlank { "Swap $slot → $title (${meal.cookMinutes}m)" }
                        actions.add(KitchenChatAction(id = actionId, type = type, summary = sum, mealSlot = slot, swapMeal = meal))
                    }
                }
            }
        }

        return KitchenChatMessage(
            id = "kmsg_$nowMs",
            role = "assistant",
            text = reply,
            timestampMs = nowMs,
            actions = actions,
            modelUsed = modelLabel
        )
    }

    /**
     * Pure immutable state reducer applying any confirmable Kitchen Chat action card.
     *  - Respects 2-tier tracking & backup-aware restocking.
     *  - Clears matched Buy List items when UPDATE_PANTRY adds/restocks.
     */
    fun applyChatAction(
        blob: KitchenStateBlob,
        action: KitchenChatAction,
        todayIso: String = todayIso(),
        nowMs: Long = System.currentTimeMillis()
    ): KitchenStateBlob {
        return when (action.type) {
            "LOG_MEAL" -> {
                val meal = MealLog(
                    id = "meal_$nowMs",
                    date = todayIso,
                    slot = normalizeSlot(action.mealSlot),
                    title = action.mealTitle.ifBlank { "Logged Meal" },
                    kcal = action.kcal,
                    proteinG = action.proteinG,
                    carbsG = action.carbsG,
                    fatG = action.fatG,
                    fiberG = action.fiberG,
                    ateOutside = action.ateOutside,
                    feedback = "Logged via Kitchen Chat"
                )
                blob.copy(mealLogs = listOf(meal) + blob.mealLogs.take(120))
            }

            "UPDATE_PANTRY" -> {
                val itemsMut = blob.items.toMutableList()
                val emptyMut = blob.emptyDabbas.toMutableList()
                val shopMut = blob.shopItems.toMutableList()
                val fallbackZone = blob.zones.firstOrNull()?.id ?: "z_fridge"

                action.pantryUpdates.forEachIndexed { idx, u ->
                    val cleanName = u.name.trim()
                    if (cleanName.isBlank()) return@forEachIndexed
                    val key = normalizeBaseItemKey(cleanName)
                    val matchIdx = itemsMut.indexOfFirst {
                        it.name.equals(cleanName, ignoreCase = true) ||
                            (key.length >= 3 && normalizeBaseItemKey(it.name) == key)
                    }
                    when (u.action) {
                        "MARK_EMPTY" -> {
                            if (matchIdx >= 0) {
                                val prev = itemsMut[matchIdx]
                                itemsMut[matchIdx] = prev.copy(fillLevel = "EMPTY", estimatedPortions = 0)
                                val hasBackup = detectBackupMatch(prev, itemsMut, blob.zones) != null
                                if (prev.dabbaSize != "Packet" && prev.fillLevel != "EMPTY") {
                                    emptyMut.add(
                                        0,
                                        EmptyDabba(
                                            id = "ed_${nowMs}_$idx",
                                            zoneId = prev.zoneId,
                                            size = prev.dabbaSize.ifBlank { "Medium" },
                                            label = "Was ${prev.name}",
                                            lastHeld = prev.name
                                        )
                                    )
                                }
                                if (!hasBackup && !isStapleItem(prev) && shopMut.none { normalizeBaseItemKey(it.name) == key }) {
                                    shopMut.add(
                                        0,
                                        ShopItem(
                                            id = "shop_${nowMs}_$idx",
                                            name = prev.name,
                                            category = prev.category,
                                            quantityHint = "Refill",
                                            reason = "Empty",
                                            targetZoneId = prev.zoneId
                                        )
                                    )
                                }
                            }
                        }

                        "SET_FILL" -> {
                            if (matchIdx >= 0) {
                                val prev = itemsMut[matchIdx]
                                val nf = KitchenInventoryCodec.normalizeFillLevel(u.fillLevel)
                                val np = if (nf == "EMPTY") 0 else max(1, u.portions)
                                itemsMut[matchIdx] = prev.copy(fillLevel = nf, estimatedPortions = np)
                                if (nf in listOf("FULL", "THREE_QUARTER")) {
                                    shopMut.removeAll { normalizeBaseItemKey(it.name) == key }
                                }
                            }
                        }

                        else -> { // ADD_OR_RESTOCK
                            val cat = u.category.takeIf { it.isNotBlank() }?.let { KitchenInventoryCodec.normalizeCategory(it) }
                                ?: FoodEconomyEngine.guessKitchenCategory(cleanName)
                            if (matchIdx >= 0) {
                                val prev = itemsMut[matchIdx]
                                itemsMut[matchIdx] = prev.copy(
                                    fillLevel = KitchenInventoryCodec.normalizeFillLevel(u.fillLevel.ifBlank { "FULL" }),
                                    estimatedPortions = max(4, u.portions),
                                    addedDate = todayIso
                                )
                            } else {
                                val zMatch = blob.zones.firstOrNull {
                                    u.zoneHint.isNotBlank() && it.name.contains(u.zoneHint, ignoreCase = true)
                                }?.id ?: if (cat in listOf("Produce", "Meat & Eggs", "Dairy & Other")) {
                                    blob.zones.firstOrNull { it.kind == "FRIDGE" }?.id ?: fallbackZone
                                } else {
                                    blob.zones.firstOrNull { it.kind == "DRY" }?.id ?: fallbackZone
                                }
                                itemsMut.add(
                                    0,
                                    PantryItem(
                                        id = "pi_${nowMs}_$idx",
                                        zoneId = zMatch,
                                        name = cleanName,
                                        category = cat,
                                        fillLevel = "FULL",
                                        estimatedPortions = max(1, u.portions),
                                        isPerishable = cat in listOf("Produce", "Meat & Eggs", "Dairy & Other"),
                                        addedDate = todayIso,
                                        freshDays = if (cat == "Meat & Eggs") 3 else if (cat == "Produce") 5 else 30
                                    )
                                )
                            }
                            shopMut.removeAll {
                                it.name.equals(cleanName, ignoreCase = true) ||
                                    (key.length >= 3 && normalizeBaseItemKey(it.name) == key)
                            }
                        }
                    }
                }
                blob.copy(items = itemsMut, emptyDabbas = emptyMut, shopItems = shopMut)
            }

            "ADD_SHOP_ITEMS" -> {
                val shopMut = blob.shopItems.toMutableList()
                action.shopItems.forEachIndexed { idx, s ->
                    val key = normalizeBaseItemKey(s.name)
                    if (shopMut.none { !it.checked && normalizeBaseItemKey(it.name) == key }) {
                        shopMut.add(0, s.copy(id = s.id.ifBlank { "shop_${nowMs}_$idx" }, checked = false))
                    }
                }
                blob.copy(shopItems = shopMut)
            }

            "SWAP_MEAL" -> {
                val replacement = action.swapMeal ?: return blob
                val slotKey = normalizeSlot(replacement.slot.ifBlank { action.mealSlot })
                val curPlan = blob.mealPlan
                if (curPlan == null || curPlan.days.isEmpty()) {
                    val newDay = DayMealPlan(date = todayIso, dayLabel = "Today", meals = listOf(replacement.copy(slot = slotKey)))
                    blob.copy(mealPlan = MealPlanBundle(generatedAt = todayIso, startDate = todayIso, model = "Kitchen Chat", days = listOf(newDay)))
                } else {
                    val targetDay = selectDayPlan(curPlan, todayIso) ?: curPlan.days.first()
                    val updatedDays = curPlan.days.map { d ->
                        if (d.date == targetDay.date) {
                            val hadSlot = d.meals.any { normalizeSlot(it.slot) == slotKey }
                            val nextMeals = if (hadSlot) {
                                d.meals.map { if (normalizeSlot(it.slot) == slotKey) replacement.copy(slot = slotKey) else it }
                            } else {
                                d.meals + replacement.copy(slot = slotKey)
                            }
                            d.copy(meals = nextMeals)
                        } else d
                    }
                    blob.copy(mealPlan = curPlan.copy(days = updatedDays))
                }
            }

            else -> blob
        }
    }

    /**
     * Pure-JVM display-state mapper for the 4x2 resizable Kitchen Glance Widget.
     * Ensures concise title, accurate remaining macros, urgent alert priority, and safe empty fallback.
     */
    fun mapKitchenWidgetState(
        blob: KitchenStateBlob,
        todayIso: String,
        hour: Int,
        minute: Int = 0
    ): WidgetDisplayState {
        val todayLogs = blob.mealLogs.filter { it.date == todayIso }
        val kcalEaten = todayLogs.sumOf { it.kcal }
        val protEaten = todayLogs.sumOf { it.proteinG }
        val kcalTarget = blob.profile.dailyKcalTarget.coerceAtLeast(1000)
        val protTarget = blob.profile.dailyProteinTarget.coerceAtLeast(50)
        val kcalLeft = (kcalTarget - kcalEaten).coerceAtLeast(0)
        val protPct = ((protEaten * 100f) / protTarget).toInt().coerceIn(0, 100)

        val todayDate = try { LocalDate.parse(todayIso) } catch (ignored: Exception) { LocalDate.now() }
        val expiring = computeExpiringSoon(blob.items, todayDate).firstOrNull()
        val prepNudge = computePrepAheadNudges(blob.mealPlan, todayIso).firstOrNull()

        val (alertBadge, urgent) = when {
            prepNudge != null -> prepNudge.take(22) to false
            expiring != null -> "Use ${expiring.shortLabel}".take(22) to (expiring.daysLeft <= 2)
            else -> "" to false
        }

        val upNext = selectUpNextMeal(blob.mealPlan, todayIso, hour, minute)
        return if (upNext != null) {
            val (_, meal) = upNext
            val badges = sanitizeGearBadge(meal.gearBadge, meal.gear)
            WidgetDisplayState(
                kcalLeft = kcalLeft,
                kcalEaten = kcalEaten,
                kcalTarget = kcalTarget,
                proteinEaten = protEaten,
                proteinTarget = protTarget,
                proteinPct = protPct,
                alertBadge = alertBadge,
                alertIsUrgent = urgent,
                hasPlan = true,
                upNextSlot = shortSlotLabel(meal.slot),
                upNextSlotKey = normalizeSlot(meal.slot),
                upNextTitle = meal.title.ifBlank { "Planned Meal" }.take(38),
                upNextMeta = "${meal.cookMinutes}m · ${meal.proteinG}g P · ${meal.kcal} kcal",
                gearBadges = badges,
                footerHint = ""
            )
        } else {
            val slot = timeWindowSlot(hour, minute)
            WidgetDisplayState(
                kcalLeft = kcalLeft,
                kcalEaten = kcalEaten,
                kcalTarget = kcalTarget,
                proteinEaten = protEaten,
                proteinTarget = protTarget,
                proteinPct = protPct,
                alertBadge = alertBadge,
                alertIsUrgent = urgent,
                hasPlan = false,
                upNextSlot = shortSlotLabel(slot),
                upNextSlotKey = slot,
                upNextTitle = if (blob.profile.mappingCompleted) "Tap Chef to generate your 4-day plan" else "Open Kitchen to set up your pantry",
                upNextMeta = "${kcalLeft} kcal left · ${(protTarget - protEaten).coerceAtLeast(0)}g P to go",
                gearBadges = emptyList(),
                footerHint = "No plan cached"
            )
        }
    }

    /**
     * Next local epoch-ms boundary where the Up Next meal window flips:
     * 00:00, 05:00, 10:30, or 16:30.
     */
    fun nextWidgetBoundaryMillis(now: LocalDateTime = LocalDateTime.now(), zoneId: ZoneId = ZoneId.systemDefault()): Long {
        val boundaries = listOf(
            now.toLocalDate().atTime(5, 0),
            now.toLocalDate().atTime(10, 30),
            now.toLocalDate().atTime(16, 30),
            now.toLocalDate().plusDays(1).atTime(0, 1),
            now.toLocalDate().plusDays(1).atTime(5, 0)
        )
        val next = boundaries.firstOrNull { it.isAfter(now.plusSeconds(30)) } ?: now.plusHours(4)
        return next.atZone(zoneId).toInstant().toEpochMilli()
    }

    /**
     * Null-guards every field deserialized by raw Gson from older v2.x saved kitchen blobs
     * (Gson bypasses Kotlin non-null defaults for newly added fields).
     */
    @Suppress("USELESS_ELVIS")
    fun sanitizeLegacyBlob(parsed: KitchenStateBlob): KitchenStateBlob {
        val rawProfile = parsed.profile ?: KitchenProfile()
        val safeAvoided = ((rawProfile.avoidedFoods ?: emptyList())
            .ifEmpty { listOf("Buff", "Pork", "Seafood / Fish") })
            .toMutableList()
            .apply {
                for (b in KitchenDefaults.STRICT_BANNED_FOODS) {
                    if (none { it.equals(b, ignoreCase = true) }) add(0, b)
                }
            }
        val safeProfile = rawProfile.copy(
            householdSize = rawProfile.householdSize.coerceAtLeast(1),
            allowedProteins = (rawProfile.allowedProteins ?: emptyList()).ifEmpty { KitchenProfile().allowedProteins },
            favoriteProteins = (rawProfile.favoriteProteins ?: emptyList()).ifEmpty { KitchenProfile().favoriteProteins },
            avoidedFoods = safeAvoided,
            scheduleNote = (rawProfile.scheduleNote ?: "").ifBlank { KitchenDefaults.DEFAULT_SCHEDULE_NOTE },
            tasteProfile = (rawProfile.tasteProfile ?: "").ifBlank { KitchenDefaults.DEFAULT_TASTE_PROFILE },
            favoriteDishes = (rawProfile.favoriteDishes ?: emptyList()).ifEmpty { KitchenDefaults.DEFAULT_FAVORITE_DISHES },
            equipment = (rawProfile.equipment ?: emptyList()).ifEmpty { KitchenProfile().equipment },
            weightHistory = rawProfile.weightHistory ?: emptyList()
        )
        val safePlan = parsed.mealPlan?.let { bundle ->
            bundle.copy(
                days = (bundle.days ?: emptyList()).map { day ->
                    day.copy(
                        meals = (day.meals ?: emptyList()).map { m ->
                            val rawGear = m.gear ?: ""
                            val badges = sanitizeGearBadge(m.gearBadge ?: emptyList(), rawGear)
                            val vessels = (m.vesselsUsed ?: emptyList()).ifEmpty {
                                rawGear.split(",", "+", ";", "|").map { it.trim() }.filter { it.isNotBlank() }.distinct()
                            }
                            m.copy(
                                gear = rawGear,
                                gearBadge = badges,
                                vesselsUsed = vessels,
                                prepAhead = m.prepAhead ?: "",
                                ingredients = m.ingredients ?: emptyList(),
                                steps = m.steps ?: emptyList(),
                                usesPantryNames = m.usesPantryNames ?: emptyList()
                            )
                        }
                    )
                },
                upgradeIdeas = (bundle.upgradeIdeas ?: emptyList()).map { u ->
                    val rawGear = u.gear ?: ""
                    u.copy(
                        gear = rawGear,
                        gearBadge = sanitizeGearBadge(u.gearBadge ?: emptyList(), rawGear),
                        haveIngredients = u.haveIngredients ?: emptyList(),
                        missingIngredients = u.missingIngredients ?: emptyList(),
                        steps = u.steps ?: emptyList()
                    )
                }
            )
        }
        val safeChat = (parsed.chatHistory ?: emptyList()).map { msg ->
            msg.copy(
                text = msg.text ?: "",
                imagePath = msg.imagePath ?: "",
                modelUsed = msg.modelUsed ?: "",
                appliedActionIds = msg.appliedActionIds ?: emptyList(),
                actions = (msg.actions ?: emptyList()).map { act ->
                    act.copy(
                        pantryUpdates = act.pantryUpdates ?: emptyList(),
                        shopItems = act.shopItems ?: emptyList()
                    )
                }
            )
        }
        return parsed.copy(
            profile = safeProfile,
            zones = (parsed.zones ?: emptyList()).ifEmpty { KitchenDefaults.defaultZones() },
            items = parsed.items ?: emptyList(),
            emptyDabbas = parsed.emptyDabbas ?: emptyList(),
            utensils = parsed.utensils ?: emptyList(),
            mealPlan = safePlan,
            mealLogs = parsed.mealLogs ?: emptyList(),
            shopItems = parsed.shopItems ?: emptyList(),
            priceHistory = parsed.priceHistory ?: emptyList(),
            usualMeals = (parsed.usualMeals ?: emptyList()).ifEmpty { KitchenDefaults.DEFAULT_USUAL_MEALS },
            chatHistory = safeChat,
            lastFridgeCheckDate = parsed.lastFridgeCheckDate ?: "",
            dismissedFridgeCheckDate = parsed.dismissedFridgeCheckDate ?: "",
            updatedAt = parsed.updatedAt ?: ""
        )
    }

    private fun str(o: JsonObject, key: String): String {
        val el = o.get(key) ?: return ""
        return if (el.isJsonNull) "" else try { el.asString.trim() } catch (ignored: Exception) { "" }
    }

    private fun intVal(o: JsonObject, key: String, def: Int): Int {
        val el = o.get(key) ?: return def
        if (el.isJsonNull) return def
        return try { el.asDouble.toInt() } catch (ignored: Exception) {
            try { el.asString.trim().toDoubleOrNull()?.toInt() ?: def } catch (ignored2: Exception) { def }
        }
    }

    private fun boolVal(o: JsonObject, key: String, def: Boolean): Boolean {
        val el = o.get(key) ?: return def
        if (el.isJsonNull) return def
        return try { el.asBoolean } catch (ignored: Exception) {
            str(o, key).lowercase(Locale.US) in setOf("true", "1", "yes")
        }
    }

    private fun optArray(o: JsonObject, key: String): JsonArray? {
        val el = o.get(key) ?: return null
        return if (el.isJsonArray) el.asJsonArray else null
    }

    private fun readStrList(o: JsonObject, key: String): List<String> {
        val arr = optArray(o, key) ?: return emptyList()
        return arr.mapNotNull { el: JsonElement ->
            if (el.isJsonNull) null else try { el.asString.trim().takeIf { it.isNotBlank() } } catch (ignored: Exception) { null }
        }
    }
}
