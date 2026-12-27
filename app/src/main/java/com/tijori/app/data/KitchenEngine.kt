package com.tijori.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.round

/**
 * Pure-JVM Kitchen Intelligence & State Engine (zero android.* imports).
 * Powers:
 *  - Safe food freshness defaults (FREEZER vs FRIDGE, raw chicken 2d/60d, eggs 21d)
 *  - Real quantity units (pieces, packs, g, cups, bunches) + receipt qty parser
 *  - Unit-aware auto-deduction for Chat LOG_MEAL, Tonight Cooked, Cook Mode, and Tonight widget
 *  - Time-aware slot helpers & max-2 short gearBadge sanitization
 *  - 2-tier pantry classification (Active vs Staples) & backup-aware restock matching
 *  - Tonight's 3 offline solo dinner options + 9 PM thaw/soak nudges
 *  - Crash-proof Kitchen Chat structured action parsing & atomic application
 *  - Strict Privacy-Mode-safe Money, Tonight, and Buy List widget display-state mappers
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
        "spice", "masala", "besar", "turmeric", "jeera", "cumin", "dhaniya powder", "coriander seed",
        "methi", "fenugreek", "jwano", "ajwain", "pepper", "marich", "chili powder", "chilli powder", "khursani",
        "hing", "asafoetida", "timur", "cardamom", "elaichi", "cinnamon", "dalchini", "clove", "lwang",
        "bay leaf", "tejpatta", "tea", "chiya", "coffee", "vinegar", "soy sauce", "soya sauce",
        "ketchup", "honey", "bheli", "jaggery", "baking", "oregano", "chilli flakes",
        "mustard seed", "tori", "rayo seed", "jimbu"
    )

    private val BACKUP_STRIP_WORDS = setOf(
        "backup", "extra", "refill", "reserve", "spare", "new", "sealed",
        "pack", "packet", "pkt", "pouch", "jar", "bottle", "dabba", "box", "stock",
        "small", "medium", "large", "big", "main", "primary", "counter", "stove", "solo",
        "dry", "fresh", "raw", "boiled", "cooked", "frozen"
    )

    private val NEPANGLISH_PHRASE_ALIASES = listOf(
        "tori ko tel" to "mustard oil",
        "kala chana" to "black chickpea",
        "rayo ko saag" to "greens",
        "rayo saag" to "greens",
        "gol bheda" to "tomato",
        "soya chunks" to "soy chunks",
        "soy chunk" to "soy chunks"
    )

    private val NEPANGLISH_TOKEN_ALIASES = mapOf(
        "aalu" to "potato",
        "alu" to "potato",
        "potatoes" to "potato",
        "pyaj" to "onion",
        "pyaaj" to "onion",
        "onions" to "onion",
        "lasun" to "garlic",
        "aduwa" to "ginger",
        "golbheda" to "tomato",
        "tamatar" to "tomato",
        "tomatoes" to "tomato",
        "dhaniya" to "coriander",
        "khursani" to "chili",
        "chillies" to "chili",
        "chilli" to "chili",
        "dahi" to "curd",
        "doodh" to "milk",
        "dudh" to "milk",
        "gheu" to "ghee",
        "anda" to "egg",
        "phul" to "egg",
        "eggs" to "egg",
        "kukhura" to "chicken",
        "masu" to "chicken",
        "chamal" to "rice",
        "bhat" to "rice",
        "chiura" to "beaten rice",
        "besar" to "turmeric",
        "haldi" to "turmeric",
        "nun" to "salt",
        "chini" to "sugar",
        "bheli" to "jaggery",
        "veli" to "jaggery",
        "saag" to "greens",
        "kerau" to "peas",
        "simi" to "beans",
        "chana" to "chickpea",
        "chickpeas" to "chickpea",
        "masyura" to "soy chunks",
        "soyabean" to "soy chunks",
        "soyabeans" to "soy chunks",
        "soya" to "soy",
        "okhar" to "walnut",
        "walnuts" to "walnut",
        "kurauni" to "bilauna",
        "marich" to "black pepper",
        "jeera" to "cumin",
        "methi" to "fenugreek",
        "jwano" to "carom seeds",
        "pitho" to "flour",
        "carrots" to "carrot",
        "apples" to "apple",
        "bananas" to "banana"
    )

    private val TIMER_REGEX = Regex(
        """(\d{1,2})\s*(?:-\s*\d{1,2}\s*)?(min(?:ute)?s?|mins?|m\b|sec(?:ond)?s?|secs?)""",
        RegexOption.IGNORE_CASE
    )

    private val RECEIPT_QTY_REGEX = Regex(
        """\b(\d+(?:\.\d+)?)\s*(kg|kgs|g|gm|gms|gram|grams|l|ltr|litre|liter|ml|pcs|pc|piece|pieces|egg|eggs|dozen|pack|packs|pkt|pkts|bunch|bunches|tray|trays|cup|cups)\b""",
        RegexOption.IGNORE_CASE
    )

    data class ExpiringAlert(
        val item: PantryItem,
        val daysLeft: Int,
        val shortLabel: String
    )

    data class MoneyWidgetState(
        val hidden: Boolean,
        val yoursAfterDuesText: String,
        val rentText: String,
        val cardText: String,
        val freeCash: Double,
        val unpaidRent: Double,
        val cardDue: Double,
        val privacyButtonLabel: String
    )

    data class TonightWidgetState(
        val dishTitle: String,
        val cookMinutes: Int,
        val headerLine: String,
        val useFirstLine: String,
        val useFirstUrgent: Boolean,
        val slot: String,
        val kcal: Int,
        val proteinG: Int,
        val gearBadges: List<String>,
        val usesPantryNames: List<String>,
        val ingredients: List<String>,
        val rotationIndex: Int,
        val rotationSize: Int
    )

    data class BuyListWidgetState(
        val headerLine: String,
        val uncheckedCount: Int,
        val checkedCount: Int,
        val doneButtonLabel: String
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

    /* ═══════════════════════════════════════════════════════════════════════
     * SAFE FOOD FRESHNESS & REAL QUANTITY UNITS
     * ═══════════════════════════════════════════════════════════════════════ */
    fun safeFreshnessDays(itemName: String, category: String, zoneKind: String): Int {
        val l = itemName.lowercase(Locale.US)
        val zk = zoneKind.uppercase(Locale.US)
        val isFreezer = zk == "FREEZER" || l.contains("frozen")

        // Eggs last ~21 days (counter or fridge)
        if (l.contains("egg") || l.contains("anda")) return 21

        // Freezer zone storage
        if (isFreezer) {
            return when {
                l.contains("chicken") || l.contains("mutton") || l.contains("meat") || l.contains("keema") || l.contains("momo") -> 60
                else -> 45
            }
        }

        // Raw poultry / meat in Fridge (strictly 2 days!)
        if (l.contains("chicken") || l.contains("mutton") || l.contains("meat") || l.contains("keema") || l.contains("liver") || l.contains("sausage")) {
            return 2
        }

        // Dairy
        if (l.contains("milk") || l.contains("dudh")) return 2
        if (l.contains("curd") || l.contains("dahi") || l.contains("yogurt")) return 4
        if (l.contains("paneer") || l.contains("tofu")) return 5
        if (l.contains("cheese")) return 14

        // Produce & greens
        if (l.contains("saag") || l.contains("spinach") || l.contains("coriander") || l.contains("dhaniya") || l.contains("lettuce") || l.contains("mint") || l.contains("pudina") || l.contains("rayo")) {
            return 4
        }
        if (l.contains("onion") || l.contains("pyaj") || l.contains("potato") || l.contains("aalu") || l.contains("aloo") || l.contains("garlic") || l.contains("lasun") || l.contains("ginger") || l.contains("aduwa")) {
            return 21
        }
        if (l.contains("tomato") || l.contains("carrot") || l.contains("gobhi") || l.contains("cauliflower") || l.contains("broccoli") || l.contains("cabbage") || l.contains("beans") || l.contains("cucumber") || l.contains("capsicum") || l.contains("pepper") || l.contains("mushroom")) {
            return 6
        }

        return when {
            category.equals("Produce", ignoreCase = true) -> 6
            category.equals("Meat & Eggs", ignoreCase = true) -> 2
            category.equals("Dairy & Other", ignoreCase = true) -> 5
            else -> 90
        }
    }

    fun defaultQtyForItem(itemName: String, category: String, zoneKind: String): Pair<Int, String> {
        val l = itemName.lowercase(Locale.US)
        val zk = zoneKind.uppercase(Locale.US)
        return when {
            l.contains("egg") || l.contains("anda") -> 12 to "pieces"
            l.contains("chicken") || l.contains("mutton") || l.contains("meat") || l.contains("keema") -> {
                if (zk == "FREEZER" || l.contains("pack")) 4 to "packs"
                else 400 to "g"
            }
            l.contains("milk") || l.contains("dudh") -> 4 to "cups"
            l.contains("curd") || l.contains("dahi") -> 3 to "cups"
            l.contains("paneer") || l.contains("tofu") -> 200 to "g"
            l.contains("saag") || l.contains("coriander") || l.contains("dhaniya") || l.contains("spinach") -> 1 to "bunch"
            l.contains("tomato") || l.contains("onion") || l.contains("potato") || l.contains("aalu") || l.contains("aloo") || l.contains("banana") || l.contains("apple") -> 6 to "pieces"
            l.contains("bread") -> 8 to "slices"
            category.equals("Produce", ignoreCase = true) -> 4 to "pieces"
            category.equals("Meat & Eggs", ignoreCase = true) -> 2 to "packs"
            category.equals("Dairy & Other", ignoreCase = true) -> 3 to "cups"
            else -> 8 to "kachaura"
        }
    }

    /**
     * Parses realistic quantity & unit from receipt lines or chat notes (e.g. "Eggs 12 pcs", "Chicken 500g", "Milk 1 ltr").
     */
    fun parseReceiptQuantityAndUnit(line: String, fallbackCategory: String = "Dry Dabba", zoneKind: String = "FRIDGE"): Pair<Int, String> {
        val m = RECEIPT_QTY_REGEX.find(line)
        if (m != null) {
            val rawNum = m.groupValues[1].toDoubleOrNull() ?: 1.0
            val rawUnit = m.groupValues[2].lowercase(Locale.US)
            return when (rawUnit) {
                "kg", "kgs" -> (rawNum * 1000.0).toInt().coerceAtLeast(100) to "g"
                "g", "gm", "gms", "gram", "grams" -> rawNum.toInt().coerceAtLeast(10) to "g"
                "l", "ltr", "litre", "liter" -> (rawNum * 1000.0).toInt().coerceAtLeast(100) to "ml"
                "ml" -> rawNum.toInt().coerceAtLeast(50) to "ml"
                "dozen" -> (rawNum * 12.0).toInt().coerceAtLeast(1) to "pieces"
                "egg", "eggs", "pc", "pcs", "piece", "pieces" -> rawNum.toInt().coerceAtLeast(1) to "pieces"
                "pack", "packs", "pkt", "pkts", "tray", "trays" -> rawNum.toInt().coerceAtLeast(1) to "packs"
                "bunch", "bunches" -> rawNum.toInt().coerceAtLeast(1) to "bunches"
                "cup", "cups" -> rawNum.toInt().coerceAtLeast(1) to "cups"
                else -> rawNum.toInt().coerceAtLeast(1) to rawUnit
            }
        }
        return defaultQtyForItem(line, fallbackCategory, zoneKind)
    }

    fun formatQty(qty: Int, unit: String): String {
        val u = unit.trim().ifBlank { "servings" }
        return if (u == "g" || u == "ml") "${qty}$u" else "$qty $u"
    }

    fun pickDefaultZoneId(itemName: String, category: String, zones: List<KitchenZone>, hint: String = ""): String {
        if (hint.isNotBlank()) {
            zones.firstOrNull { it.name.contains(hint, ignoreCase = true) || it.kind.equals(hint, ignoreCase = true) }
                ?.let { return it.id }
        }
        val l = itemName.lowercase(Locale.US)
        if (l.contains("frozen") || l.contains("freezer") || l.contains("ice") || (l.contains("chicken") && l.contains("pack"))) {
            zones.firstOrNull { it.kind == "FREEZER" }?.let { return it.id }
        }
        return when (category) {
            "Meat & Eggs" -> {
                if (l.contains("egg")) zones.firstOrNull { it.kind == "FRIDGE" }?.id
                else zones.firstOrNull { it.kind == "FREEZER" }?.id ?: zones.firstOrNull { it.kind == "FRIDGE" }?.id
            }
            "Produce", "Dairy & Other" -> zones.firstOrNull { it.kind == "FRIDGE" }?.id
            "Spice" -> zones.firstOrNull { it.kind == "SPICE" }?.id
            else -> zones.firstOrNull { it.kind == "DRY" }?.id
        } ?: zones.firstOrNull()?.id ?: "z_fridge"
    }

    /* ═══════════════════════════════════════════════════════════════════════
     * SINGLE SOURCE OF TRUTH: NUMERIC QUANTITY <-> FILL BAND
     * ═══════════════════════════════════════════════════════════════════════ */
    fun deriveFillBand(rem: Int, cap: Int): String = when {
        rem <= 0 -> "EMPTY"
        cap <= 0 -> "FULL"
        rem * 4 <= cap -> "LOW"
        rem * 2 <= cap -> "HALF"
        rem * 4 <= cap * 3 -> "THREE_QUARTER"
        else -> "FULL"
    }

    fun effectiveCapacity(item: PantryItem, zoneKind: String = "DRY"): Int {
        if (item.capacity > 0) return max(item.capacity, item.estimatedPortions)
        val (defQty, _) = defaultQtyForItem(item.name, item.category, zoneKind)
        val inferred = when (item.fillLevel) {
            "LOW" -> max(defQty, item.estimatedPortions * 4)
            "HALF" -> max(defQty, item.estimatedPortions * 2)
            "THREE_QUARTER" -> max(defQty, ((item.estimatedPortions * 4) + 2) / 3)
            else -> max(defQty, item.estimatedPortions)
        }
        return inferred.coerceAtLeast(1)
    }

    fun portionsForFillBand(fillLevel: String, cap: Int): Int {
        val safeCap = cap.coerceAtLeast(1)
        return when (fillLevel.uppercase(Locale.US)) {
            "EMPTY" -> 0
            "LOW" -> ((safeCap + 3) / 4).coerceAtLeast(1)
            "HALF" -> ((safeCap + 1) / 2).coerceAtLeast(1)
            "THREE_QUARTER" -> ((safeCap * 3 + 2) / 4).coerceAtLeast(1)
            else -> safeCap
        }
    }

    /**
     * Strict word-boundary matcher:
     * - Short keys (< 4 chars, e.g. "dal", "egg", "oil") require exact token equality so "Dalmoth" != "Dal" and "Eggplant" != "Eggs".
     * - Longer keys (>= 4 chars) require whole-word / token boundary matching.
     */
    fun matchesPantryToken(needle: String, itemKey: String): Boolean {
        val nClean = needle.trim()
        val kClean = itemKey.trim()
        if (nClean.isBlank() || kClean.isBlank()) return false
        if (nClean == kClean) return true
        val nTokens = nClean.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (kClean.length < 4) {
            return nTokens.any { it == kClean }
        }
        val n = " $nClean "
        val k = " $kClean "
        return n.contains(k) || Regex("""\b${Regex.escape(kClean)}\b""").containsMatchIn(nClean)
    }

    fun findUnmatchedPantryNames(blob: KitchenStateBlob, rawNames: List<String>): List<String> {
        val clean = rawNames.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return emptyList()
        val stockedKeys = blob.items
            .filter { it.fillLevel != "EMPTY" }
            .flatMap { allItemKeys(it.name) }
            .filter { it.length >= 2 }
        return clean.filter { req ->
            val reqKeys = allItemKeys(req)
            reqKeys.none { rk ->
                stockedKeys.any { sk ->
                    matchesPantryToken(rk, sk) || matchesPantryToken(sk, rk)
                }
            }
        }
    }

    /* ═══════════════════════════════════════════════════════════════════════
     * UNIT-AWARE AUTO-DEDUCTION (Active items only — NEVER touches Staples!)
     * ═══════════════════════════════════════════════════════════════════════ */
    fun defaultDeductionStep(item: PantryItem, dishHint: String = ""): Int {
        val u = item.portionUnit.lowercase(Locale.US)
        val n = item.name.lowercase(Locale.US)
        val h = dishHint.lowercase(Locale.US)
        return when {
            n.contains("egg") && (u.startsWith("pc") || u.startsWith("piece") || u.startsWith("egg")) -> {
                when {
                    h.contains("3 egg") || h.contains("3x") -> 3
                    h.contains("1 egg") -> 1
                    else -> 2
                }
            }
            u == "g" -> if (n.contains("chicken") || n.contains("mutton") || n.contains("meat")) 200 else 100
            u == "ml" -> 200
            u.startsWith("pack") -> 1
            u.startsWith("cup") -> 1
            u.startsWith("slice") -> 2
            u.startsWith("piece") || u.startsWith("pc") -> 1
            u.startsWith("bunch") -> 1
            else -> 1
        }
    }

    fun computeAutoDeductions(
        blob: KitchenStateBlob,
        dishTitle: String,
        usesPantryNames: List<String> = emptyList(),
        ingredients: List<String> = emptyList()
    ): List<PantryDeductionProposal> {
        val explicitKeys = usesPantryNames.flatMap { allItemKeys(it) }.filter { it.length >= 2 }.distinct()
        val textNeedles = (listOf(dishTitle) + ingredients)
            .flatMap { allItemKeys(it) }
            .filter { it.length >= 2 }
            .distinct()
        val allNeedles = (explicitKeys + textNeedles).distinct()
        if (allNeedles.isEmpty()) return emptyList()

        val zonesById = blob.zones.associateBy { it.id }
        val proposals = mutableListOf<PantryDeductionProposal>()
        val usedIds = HashSet<String>()

        for (item in blob.items) {
            if (item.fillLevel == "EMPTY") continue
            if (isStapleItem(item)) continue
            val itemKeys = allItemKeys(item.name).filter { it.length >= 2 }
            if (itemKeys.isEmpty()) continue

            val matched = itemKeys.any { ik ->
                explicitKeys.any { ek -> matchesPantryToken(ek, ik) || matchesPantryToken(ik, ek) } ||
                    textNeedles.any { tn -> matchesPantryToken(tn, ik) }
            }
            if (!matched || !usedIds.add(item.id)) continue

            val used = defaultDeductionStep(item, dishTitle)
            val prevQty = item.estimatedPortions.coerceAtLeast(0)
            val zKind = zonesById[item.zoneId]?.kind ?: "DRY"
            val cap = effectiveCapacity(item, zKind)
            val remQty = max(0, prevQty - used)
            val nextFill = if (prevQty > 0) deriveFillBand(remQty, cap) else KitchenDefaults.stepDownFill(item.fillLevel)
            proposals.add(
                PantryDeductionProposal(
                    pantryItemId = item.id,
                    pantryItemName = item.name,
                    currentFill = item.fillLevel,
                    nextFill = nextFill,
                    portionsUsed = used,
                    selected = true
                )
            )
        }
        return proposals.take(6)
    }

    /**
     * Pure immutable deduction helper applying proposals strictly to Active (non-staple) items.
     * Single source of truth: numeric remaining quantity vs capacity ALWAYS determines fillLevel.
     */
    fun applyDeductionsToBlob(
        blob: KitchenStateBlob,
        deductions: List<PantryDeductionProposal>,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<KitchenStateBlob, List<String>> {
        val selectedIds = deductions.filter { it.selected }.associateBy { it.pantryItemId }
        if (selectedIds.isEmpty()) return blob to emptyList()
        val zonesById = blob.zones.associateBy { it.id }
        val nextShop = blob.shopItems.toMutableList()
        val appliedNames = mutableListOf<String>()

        val nextItems = blob.items.map { item ->
            val prop = selectedIds[item.id]
            if (prop != null && !isStapleItem(item)) {
                appliedNames.add(item.name)
                val zKind = zonesById[item.zoneId]?.kind ?: "DRY"
                val cap = effectiveCapacity(item, zKind)
                val hadNumericQty = item.estimatedPortions > 0
                val remQty = max(0, item.estimatedPortions - prop.portionsUsed)
                val nf = if (hadNumericQty) deriveFillBand(remQty, cap) else prop.nextFill.ifBlank { deriveFillBand(remQty, cap) }
                val hasBackup = detectBackupMatch(item, blob.items, blob.zones) != null
                if (nf in listOf("EMPTY", "LOW") && !hasBackup && nextShop.none { normalizeBaseItemKey(it.name) == normalizeBaseItemKey(item.name) }) {
                    val (_, unit) = defaultQtyForItem(item.name, item.category, zKind)
                    nextShop.add(
                        0,
                        ShopItem(
                            id = "shop_${nowMs}_${item.id.hashCode()}",
                            name = item.name,
                            category = item.category,
                            quantityHint = if (unit == "pieces") "12 pieces" else "Restock",
                            reason = if (nf == "EMPTY") "Empty" else "Low",
                            targetZoneId = item.zoneId
                        )
                    )
                }
                item.copy(fillLevel = nf, estimatedPortions = remQty, capacity = cap)
            } else item
        }
        return blob.copy(items = nextItems, shopItems = nextShop) to appliedNames
    }

    /* ═══════════════════════════════════════════════════════════════════════
     * TIME WINDOWS, PRE-5AM DATE ATTRIBUTION, GEAR BADGES & TONIGHT'S OPTIONS
     * ═══════════════════════════════════════════════════════════════════════ */
    fun effectiveMealDateIso(dateTime: LocalDateTime = LocalDateTime.now()): String {
        return if (dateTime.hour < 5) {
            dateTime.toLocalDate().minusDays(1).toString()
        } else {
            dateTime.toLocalDate().toString()
        }
    }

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
     * Returns 3 ready-to-cook solo dinner options (<20 min active work),
     * preferring AI-cached options for today or smart offline picks from SavedDishes
     * (prioritizing expiring perishables & freezer chicken packs; never weekday Mutton!).
     */
    fun computeTonightOptions(blob: KitchenStateBlob, todayIso: String = todayIso()): List<MealSlotPlan> {
        if (blob.tonightOptionsDate == todayIso && blob.tonightOptions.isNotEmpty()) {
            return blob.tonightOptions.take(3)
        }
        val today = try { LocalDate.parse(todayIso) } catch (ignored: Exception) { LocalDate.now() }
        val isWeekend = today.dayOfWeek == DayOfWeek.SATURDAY || today.dayOfWeek == DayOfWeek.SUNDAY
        val expiring = computeExpiringSoon(blob.items, today)
        val stockedKeys = blob.items.filter { it.fillLevel != "EMPTY" }.map { normalizeBaseItemKey(it.name) }
        val expiringKeys = expiring.map { normalizeBaseItemKey(it.item.name) }

        val candidates = (blob.savedDishes.ifEmpty { KitchenDefaults.DEFAULT_SAVED_DISHES })
            .filter { isWeekend || !it.title.contains("mutton", ignoreCase = true) }

        val ranked = candidates.map { dish ->
            val dishKeys = dish.usesPantryNames.map { normalizeBaseItemKey(it) }
            val expHit = expiring.firstOrNull { ex ->
                val ek = normalizeBaseItemKey(ex.item.name)
                dishKeys.any { it.contains(ek) || ek.contains(it) }
            }
            val stockMatches = dishKeys.count { dk -> stockedKeys.any { sk -> sk.contains(dk) || dk.contains(sk) } }
            val dinnerBonus = if (normalizeSlot(dish.slot) == SLOT_DINNER) 10 else 0
            val quickBonus = if (dish.cookMinutes <= 18) 4 else 0
            val expBonus = if (expHit != null) 25 else 0
            val ratingBonus = dish.rating * 2
            val score = expBonus + dinnerBonus + stockMatches * 5 + quickBonus + ratingBonus
            val useLabel = expHit?.shortLabel.orEmpty()
            Triple(score, dish, useLabel)
        }.sortedByDescending { it.first }

        return ranked.take(3).map { (_, dish, expLbl) ->
            dish.toMealSlotPlan(expiryRescue = expLbl)
        }
    }

    /**
     * Strictly max 2 short appliance/cookware tags for cards & widgets.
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

        for (b in rawBadges) {
            addIfClean(b)
            if (result.size >= 2) return result
        }

        if (result.isEmpty() && legacyGear.isNotBlank()) {
            val parts = legacyGear.split(",", "+", "/", "&", "·", "|", ";")
            for (p in parts) {
                addIfClean(p)
                if (result.size >= 2) return result
            }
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

    /* ═══════════════════════════════════════════════════════════════════════
     * 2-TIER TRACKING (Active vs Staples) & BACKUP-AWARE RESTOCK
     * ═══════════════════════════════════════════════════════════════════════ */
    fun isStapleItem(item: PantryItem): Boolean {
        if (item.category.equals("Spice", ignoreCase = true)) return true
        val l = item.name.lowercase(Locale.US)
        if (item.isPerishable) return false
        return STAPLE_KEYWORDS.any { kw ->
            if (kw.contains(" ")) l.contains(kw)
            else Regex("""\b${Regex.escape(kw)}s?\b""").containsMatchIn(l)
        }
    }

    private fun canonicalizeText(raw: String): String {
        var text = raw.lowercase(Locale.US)
            .replace(Regex("""[^a-z0-9\s]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (text.isBlank()) return ""
        for ((phrase, canon) in NEPANGLISH_PHRASE_ALIASES) {
            if (text.contains(phrase)) {
                text = text.replace(phrase, canon)
            }
        }
        val mapped = text.split(Regex("""\s+"""))
            .filter { it.isNotBlank() && it !in BACKUP_STRIP_WORDS }
            .map { tok ->
                NEPANGLISH_TOKEN_ALIASES[tok]
                    ?: if (tok.length > 4 && tok.endsWith("es") && !tok.endsWith("ss")) {
                        val base = tok.dropLast(2)
                        NEPANGLISH_TOKEN_ALIASES[base] ?: tok
                    } else if (tok.length > 3 && tok.endsWith("s") && !tok.endsWith("ss")) {
                        val base = tok.dropLast(1)
                        NEPANGLISH_TOKEN_ALIASES[base] ?: base
                    } else tok
            }
        return mapped.joinToString(" ").ifBlank { text }
    }

    fun normalizeBaseItemKey(name: String): String {
        val withoutParens = name.replace(Regex("""\(.*?\)"""), " ")
        return canonicalizeText(withoutParens).ifBlank { canonicalizeText(name) }
    }

    /**
     * Extracts canonical keys from both the main label AND any parenthetical Nepanglish/English alias
     * (e.g. "Potatoes (Aalu)" -> ["potato"], "Milk (Doodh)" -> ["milk"], "Dry Chana (Kala Chana)" -> ["chickpea", "black chickpea"]).
     */
    fun allItemKeys(name: String): List<String> {
        val out = mutableListOf<String>()
        val mainKey = normalizeBaseItemKey(name)
        if (mainKey.isNotBlank()) out.add(mainKey)
        val parenMatches = Regex("""\(([^)]+)\)""").findAll(name)
        for (m in parenMatches) {
            val pk = canonicalizeText(m.groupValues[1])
            if (pk.isNotBlank() && pk !in out) out.add(pk)
        }
        return out.ifEmpty { listOfNotNull(canonicalizeText(name).takeIf { it.isNotBlank() }) }
    }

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

    /**
     * Lightweight 9 PM night-before thaw / soak nudges based on real Freezer packs & plan.
     */
    fun computeThawAndPrepNudges(blob: KitchenStateBlob, todayIso: String): List<String> {
        val out = mutableListOf<String>()
        val freezerZones = blob.zones.filter { it.kind == "FREEZER" }.map { it.id }.toSet()
        val hasFrozenChicken = blob.items.any {
            it.fillLevel != "EMPTY" &&
                (it.zoneId in freezerZones || it.note.contains("freezer", ignoreCase = true)) &&
                it.name.contains("chicken", ignoreCase = true)
        }
        val fridgeZones = blob.zones.filter { it.kind == "FRIDGE" }.map { it.id }.toSet()
        val hasFridgeChicken = blob.items.any {
            it.fillLevel != "EMPTY" && it.zoneId in fridgeZones && it.name.contains("chicken", ignoreCase = true)
        }
        if (hasFrozenChicken && !hasFridgeChicken) {
            out.add("9 PM: Move 1 chicken freezer pack to fridge for tomorrow")
        }
        out.addAll(computePrepAheadNudges(blob.mealPlan, todayIso))
        return out.distinct().take(2)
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
            val stat = FoodEconomyEngine.matchPriceStat(item.name, blob.priceHistory)
            val (dq, du) = defaultQtyForItem(item.name, item.category, blob.zones.firstOrNull { it.id == item.zoneId }?.kind ?: "DRY")
            suggestions.add(
                ShopItem(
                    id = "sug_low_${item.id}",
                    name = item.name,
                    category = item.category,
                    quantityHint = formatQty(dq, du),
                    estPriceRs = stat?.lastPriceRs ?: defaultEstPriceRs(item.name),
                    reason = if (item.fillLevel == "EMPTY") "Empty" else "Low",
                    targetZoneId = item.zoneId
                )
            )
        }

        // 2) Missing essentials from upgrade ideas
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
                val stat = FoodEconomyEngine.matchPriceStat(nm, blob.priceHistory)
                suggestions.add(
                    ShopItem(
                        id = "sug_up_${key.hashCode()}",
                        name = nm,
                        category = FoodEconomyEngine.guessKitchenCategory(nm),
                        quantityHint = "1 pack",
                        estPriceRs = stat?.lastPriceRs ?: defaultEstPriceRs(nm),
                        reason = "Recipe"
                    )
                )
            }
        }

        // 3) Solo Kathmandu protein staples fallback if completely empty
        if (blob.shopItems.isEmpty() && suggestions.isEmpty()) {
            val essentials = listOf(
                Triple("Chicken Breast", "Meat & Eggs", "500g"),
                Triple("Eggs", "Meat & Eggs", "12 pieces"),
                Triple("Curd (Dahi)", "Dairy & Other", "500g"),
                Triple("Onions", "Produce", "1 kg")
            )
            for ((nm, cat, qty) in essentials) {
                val key = normalizeBaseItemKey(nm)
                val stocked = blob.items.any {
                    it.fillLevel !in listOf("EMPTY", "LOW") && normalizeBaseItemKey(it.name).contains(key.split(" ").first())
                }
                if (!stocked && key !in existingShopKeys) {
                    val stat = FoodEconomyEngine.matchPriceStat(nm, blob.priceHistory)
                    suggestions.add(
                        ShopItem(
                            id = "sug_ess_$key",
                            name = nm,
                            category = cat,
                            quantityHint = qty,
                            estPriceRs = stat?.lastPriceRs ?: defaultEstPriceRs(nm),
                            reason = "Staple"
                        )
                    )
                }
            }
        }
        return suggestions.take(12)
    }

    fun defaultEstPriceRs(itemName: String): Double {
        val l = itemName.lowercase(Locale.US)
        return when {
            l.contains("chicken") -> 280.0
            l.contains("mutton") -> 750.0
            l.contains("egg") -> 210.0
            l.contains("paneer") -> 220.0
            l.contains("milk") -> 110.0
            l.contains("curd") || l.contains("dahi") -> 120.0
            l.contains("onion") || l.contains("tomato") -> 90.0
            l.contains("saag") || l.contains("coriander") -> 40.0
            l.contains("sattu") || l.contains("soy") -> 160.0
            l.contains("rice") -> 250.0
            else -> 0.0
        }
    }

    /* ═══════════════════════════════════════════════════════════════════════
     * KITCHEN CHAT PARSER & ATOMIC REDUCER (WITH REAL AUTO-DEDUCTION!)
     * ═══════════════════════════════════════════════════════════════════════ */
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
        val rawActions = optArray(jsonObj, "actions")

        rawActions?.forEachIndexed { idx, el ->
            if (!el.isJsonObject) return@forEachIndexed
            val o = el.asJsonObject
            val type = str(o, "type").uppercase(Locale.US)
            if (type !in setOf("LOG_MEAL", "UPDATE_PANTRY", "ADD_SHOP_ITEMS", "SWAP_TONIGHT", "SWAP_MEAL", "SAVE_RULE")) return@forEachIndexed
            val actionId = str(o, "id").ifBlank { "kact_${nowMs}_$idx" }

            when (type) {
                "SAVE_RULE" -> {
                    val ruleTxt = str(o, "ruleText").ifBlank { str(o, "rule") }.ifBlank { str(o, "summary") }
                    if (ruleTxt.isNotBlank()) {
                        actions.add(
                            KitchenChatAction(
                                id = actionId,
                                type = "SAVE_RULE",
                                summary = str(o, "summary").ifBlank { "Remember: $ruleTxt" },
                                ruleText = ruleTxt
                            )
                        )
                    }
                }

                "LOG_MEAL" -> {
                    val title = str(o, "mealTitle").ifBlank { str(o, "title") }.ifBlank { "Meal" }
                    val slot = normalizeSlot(str(o, "mealSlot").ifBlank { str(o, "slot") })
                    val kcal = intVal(o, "kcal", 0).coerceIn(0, 3000)
                    val prot = intVal(o, "proteinG", 0).coerceIn(0, 250)
                    val outside = boolVal(o, "ateOutside", false)
                    val uses = readStrList(o, "usesPantryNames")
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
                            ateOutside = outside,
                            usesPantryNames = uses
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
                                portions = intVal(uo, "portions", 0).coerceIn(0, 5000),
                                portionUnit = str(uo, "portionUnit").ifBlank { str(uo, "unit") }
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
                                list.add(
                                    ShopItem(
                                        id = "shop_c_${nowMs}_$sIdx",
                                        name = nm,
                                        category = FoodEconomyEngine.guessKitchenCategory(nm),
                                        quantityHint = "1 pack",
                                        estPriceRs = defaultEstPriceRs(nm),
                                        reason = "Chat"
                                    )
                                )
                            }
                        } else if (sel.isJsonObject) {
                            val so = sel.asJsonObject
                            val nm = str(so, "name")
                            if (nm.isNotBlank()) {
                                val cat = str(so, "category").takeIf { it.isNotBlank() }?.let { KitchenInventoryCodec.normalizeCategory(it) }
                                    ?: FoodEconomyEngine.guessKitchenCategory(nm)
                                val est = doubleVal(so, "estPriceRs", 0.0).takeIf { it > 0.0 } ?: defaultEstPriceRs(nm)
                                list.add(
                                    ShopItem(
                                        id = "shop_c_${nowMs}_$sIdx",
                                        name = nm,
                                        category = cat,
                                        quantityHint = str(so, "quantityHint").ifBlank { "1 pack" },
                                        estPriceRs = est,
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

                "SWAP_TONIGHT", "SWAP_MEAL" -> {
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
                            proteinG = intVal(mo, "proteinG", 34).coerceIn(0, 180),
                            expiryRescue = str(mo, "expiryRescue"),
                            ingredients = readStrList(mo, "ingredients"),
                            steps = readStrList(mo, "steps"),
                            usesPantryNames = readStrList(mo, "usesPantryNames")
                        )
                        val swapIdx = intVal(o, "swapIndex", 0).coerceIn(0, 2)
                        val tDate = str(o, "targetDate").ifBlank { str(mo, "date") }
                        val sum = str(o, "summary").ifBlank {
                            if (slot == SLOT_DINNER && (tDate.isBlank())) "Swap Tonight → $title (${meal.cookMinutes}m)"
                            else "Swap ${shortSlotLabel(slot)}${if (tDate.isNotBlank()) " ($tDate)" else ""} → $title"
                        }
                        actions.add(KitchenChatAction(id = actionId, type = type, summary = sum, mealSlot = slot, targetDate = tDate, swapIndex = swapIdx, swapMeal = meal))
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
     * - LOG_MEAL logs the meal AND auto-deducts matching Active pantry items (when !ateOutside)!
     * - UPDATE_PANTRY uses real quantity units, FREEZER-aware zone routing, safe freshness defaults, and single-source-of-truth capacity/fill band.
     * - SWAP_TONIGHT / SWAP_MEAL ONLY overwrites tonightOptions when slot == SLOT_DINNER && targetDate == todayIso.
     * - SAVE_RULE persists standing preferences in profile.preferenceRules.
     */
    fun applyChatAction(
        blob: KitchenStateBlob,
        action: KitchenChatAction,
        todayIso: String = effectiveMealDateIso(),
        nowMs: Long = System.currentTimeMillis()
    ): KitchenStateBlob {
        return when (action.type) {
            "SAVE_RULE" -> {
                val txt = action.ruleText.trim()
                if (txt.isBlank()) return blob
                val existing = blob.profile.preferenceRules
                if (existing.any { it.text.equals(txt, ignoreCase = true) }) return blob
                val rule = PreferenceRule(id = "rule_$nowMs", text = txt, updatedAt = todayIso)
                blob.copy(profile = blob.profile.copy(preferenceRules = existing + rule))
            }

            "LOG_MEAL" -> {
                val props = if (action.ateOutside) emptyList() else {
                    computeAutoDeductions(blob, action.mealTitle, usesPantryNames = action.usesPantryNames)
                }
                val (afterDeduct, appliedNames) = applyDeductionsToBlob(blob, props, nowMs)
                val meal = MealLog(
                    id = "meal_$nowMs",
                    date = todayIso,
                    slot = normalizeSlot(action.mealSlot),
                    title = action.mealTitle.ifBlank { "Logged Meal" },
                    kcal = action.kcal,
                    proteinG = action.proteinG,
                    ateOutside = action.ateOutside,
                    feedback = if (appliedNames.isNotEmpty()) "Auto-deducted: ${appliedNames.joinToString(", ")}" else "Logged via Kitchen Chat",
                    deductedItems = appliedNames
                )
                afterDeduct.copy(mealLogs = listOf(meal) + afterDeduct.mealLogs.take(120))
            }

            "UPDATE_PANTRY" -> {
                val itemsMut = blob.items.toMutableList()
                val shopMut = blob.shopItems.toMutableList()

                action.pantryUpdates.forEachIndexed { idx, u ->
                    val cleanName = u.name.trim()
                    if (cleanName.isBlank()) return@forEachIndexed
                    val reqKeys = allItemKeys(cleanName)
                    val primaryKey = normalizeBaseItemKey(cleanName)
                    val matchIdx = itemsMut.indexOfFirst { cand ->
                        cand.name.equals(cleanName, ignoreCase = true) ||
                            reqKeys.any { rk -> allItemKeys(cand.name).any { ck -> matchesPantryToken(ck, rk) && matchesPantryToken(rk, ck) } }
                    }
                    when (u.action) {
                        "MARK_EMPTY" -> {
                            if (matchIdx >= 0) {
                                val prev = itemsMut[matchIdx]
                                val zKind = blob.zones.firstOrNull { it.id == prev.zoneId }?.kind ?: "DRY"
                                val cap = effectiveCapacity(prev, zKind)
                                itemsMut[matchIdx] = prev.copy(fillLevel = "EMPTY", estimatedPortions = 0, capacity = cap)
                                val hasBackup = detectBackupMatch(prev, itemsMut, blob.zones) != null
                                if (!hasBackup && !isStapleItem(prev) && shopMut.none { normalizeBaseItemKey(it.name) == primaryKey }) {
                                    shopMut.add(
                                        0,
                                        ShopItem(
                                            id = "shop_${nowMs}_$idx",
                                            name = prev.name,
                                            category = prev.category,
                                            quantityHint = "Refill",
                                            estPriceRs = defaultEstPriceRs(prev.name),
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
                                val zKind = blob.zones.firstOrNull { it.id == prev.zoneId }?.kind ?: "DRY"
                                val cap = effectiveCapacity(prev, zKind)
                                val requestedFill = KitchenInventoryCodec.normalizeFillLevel(u.fillLevel)
                                val np = when {
                                    requestedFill == "EMPTY" -> 0
                                    u.portions > 0 -> u.portions
                                    else -> portionsForFillBand(requestedFill, cap)
                                }
                                val finalCap = max(cap, np)
                                val finalFill = if (u.portions > 0) deriveFillBand(np, finalCap) else requestedFill
                                itemsMut[matchIdx] = prev.copy(
                                    fillLevel = finalFill,
                                    estimatedPortions = np,
                                    capacity = finalCap,
                                    portionUnit = u.portionUnit.ifBlank { prev.portionUnit }
                                )
                                if (finalFill in listOf("FULL", "THREE_QUARTER")) {
                                    shopMut.removeAll { normalizeBaseItemKey(it.name) == primaryKey }
                                }
                            }
                        }

                        else -> { // ADD_OR_RESTOCK
                            val cat = u.category.takeIf { it.isNotBlank() }?.let { KitchenInventoryCodec.normalizeCategory(it) }
                                ?: FoodEconomyEngine.guessKitchenCategory(cleanName)
                            if (matchIdx >= 0) {
                                val prev = itemsMut[matchIdx]
                                val zKind = blob.zones.firstOrNull { it.id == prev.zoneId }?.kind ?: "DRY"
                                val (defQty, defUnit) = defaultQtyForItem(cleanName, cat, zKind)
                                val requestedFill = KitchenInventoryCodec.normalizeFillLevel(u.fillLevel.ifBlank { "FULL" })
                                val qty = if (u.portions > 0) u.portions else defQty
                                val cap = when {
                                    u.portions > 0 && requestedFill == "FULL" -> qty.coerceAtLeast(1)
                                    else -> max(effectiveCapacity(prev, zKind), qty)
                                }
                                val finalQty = if (u.portions > 0) u.portions else portionsForFillBand(requestedFill, cap)
                                val finalFill = if (finalQty <= 0) "EMPTY" else deriveFillBand(finalQty, cap)
                                itemsMut[matchIdx] = prev.copy(
                                    fillLevel = finalFill,
                                    estimatedPortions = finalQty,
                                    capacity = cap,
                                    portionUnit = u.portionUnit.ifBlank { prev.portionUnit.ifBlank { defUnit } },
                                    addedDate = todayIso,
                                    freshDays = safeFreshnessDays(cleanName, cat, zKind)
                                )
                            } else {
                                val zId = pickDefaultZoneId(cleanName, cat, blob.zones, u.zoneHint)
                                val zKind = blob.zones.firstOrNull { it.id == zId }?.kind ?: "DRY"
                                val (defQty, defUnit) = defaultQtyForItem(cleanName, cat, zKind)
                                val requestedFill = KitchenInventoryCodec.normalizeFillLevel(u.fillLevel.ifBlank { "FULL" })
                                val qty = if (u.portions > 0) u.portions else defQty
                                val unit = u.portionUnit.ifBlank { defUnit }
                                val cap = if (u.portions > 0) qty.coerceAtLeast(1) else defQty.coerceAtLeast(1)
                                val finalQty = if (u.portions > 0) qty else portionsForFillBand(requestedFill, cap)
                                itemsMut.add(
                                    0,
                                    PantryItem(
                                        id = "pi_${nowMs}_$idx",
                                        zoneId = zId,
                                        name = cleanName,
                                        category = cat,
                                        fillLevel = deriveFillBand(finalQty, cap),
                                        estimatedPortions = finalQty,
                                        capacity = cap,
                                        portionUnit = unit,
                                        isPerishable = cat in listOf("Produce", "Meat & Eggs", "Dairy & Other") || zKind == "FREEZER",
                                        addedDate = todayIso,
                                        freshDays = safeFreshnessDays(cleanName, cat, zKind)
                                    )
                                )
                            }
                            shopMut.removeAll {
                                it.name.equals(cleanName, ignoreCase = true) ||
                                    (primaryKey.length >= 2 && normalizeBaseItemKey(it.name) == primaryKey)
                            }
                        }
                    }
                }
                blob.copy(items = itemsMut, shopItems = shopMut)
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

            "SWAP_TONIGHT", "SWAP_MEAL" -> {
                val replacement = action.swapMeal ?: return blob
                val slotKey = normalizeSlot(replacement.slot.ifBlank { action.mealSlot })
                val effectiveDate = action.targetDate.trim().ifBlank { todayIso }
                val shouldTouchTonight = slotKey == SLOT_DINNER && effectiveDate == todayIso

                val nextTonight = if (shouldTouchTonight) {
                    val curTonight = computeTonightOptions(blob, todayIso).toMutableList()
                    val idx = action.swapIndex.coerceIn(0, max(0, curTonight.size - 1))
                    if (curTonight.isEmpty()) curTonight.add(replacement.copy(slot = SLOT_DINNER))
                    else curTonight[idx] = replacement.copy(slot = SLOT_DINNER)
                    curTonight.take(3)
                } else {
                    blob.tonightOptions
                }
                val nextTonightDate = if (shouldTouchTonight) todayIso else blob.tonightOptionsDate

                val curPlan = blob.mealPlan
                val nextPlan = if (curPlan == null || curPlan.days.isEmpty()) curPlan else {
                    val targetDay = curPlan.days.find { it.date == effectiveDate }
                        ?: if (action.targetDate.isBlank()) selectDayPlan(curPlan, todayIso) else null
                    if (targetDay == null) {
                        curPlan
                    } else {
                        val updatedDays = curPlan.days.map { d ->
                            if (d.date == targetDay.date) {
                                val hadSlot = d.meals.any { normalizeSlot(it.slot) == slotKey }
                                val nextMeals = if (hadSlot) {
                                    d.meals.map { if (normalizeSlot(it.slot) == slotKey) replacement.copy(slot = slotKey) else it }
                                } else d.meals + replacement.copy(slot = slotKey)
                                d.copy(meals = nextMeals)
                            } else d
                        }
                        curPlan.copy(days = updatedDays)
                    }
                }
                blob.copy(tonightOptions = nextTonight, tonightOptionsDate = nextTonightDate, mealPlan = nextPlan)
            }

            else -> blob
        }
    }

    /* ═══════════════════════════════════════════════════════════════════════
     * STRICT PRIVACY-SAFE WIDGET DISPLAY-STATE MAPPERS (4 ACTION-FIRST WIDGETS)
     * ═══════════════════════════════════════════════════════════════════════ */
    fun mapMoneyWidgetState(
        entries: List<Entry>,
        rentLedger: RentLedger,
        hidden: Boolean
    ): MoneyWidgetState {
        val summary = FinanceEngine.computeSummary(entries, rentLedger)
        val unpaidRent = max(0.0, summary.unpaidRent)
        val cardDue = max(0.0, summary.ccDue)
        val freeCash = summary.freeCash
        return if (hidden) {
            MoneyWidgetState(
                hidden = true,
                yoursAfterDuesText = "••••••",
                rentText = "Rent ••••",
                cardText = "Card ••••",
                freeCash = 0.0,
                unpaidRent = 0.0,
                cardDue = 0.0,
                privacyButtonLabel = "Show"
            )
        } else {
            MoneyWidgetState(
                hidden = false,
                yoursAfterDuesText = fmtRs(freeCash, false),
                rentText = "Rent ${fmtRs(unpaidRent, false)}",
                cardText = "Card ${fmtRs(cardDue, false)}",
                freeCash = freeCash,
                unpaidRent = unpaidRent,
                cardDue = cardDue,
                privacyButtonLabel = "Hide"
            )
        }
    }

    fun mapTonightWidgetState(
        blob: KitchenStateBlob,
        todayIso: String = todayIso()
    ): TonightWidgetState {
        val today = try { LocalDate.parse(todayIso) } catch (ignored: Exception) { LocalDate.now() }
        val planDinner = selectDayPlan(blob.mealPlan, todayIso)?.meals?.firstOrNull { normalizeSlot(it.slot) == SLOT_DINNER }
        val tonightPicks = computeTonightOptions(blob, todayIso)
        val savedPool = blob.savedDishes.ifEmpty { KitchenDefaults.DEFAULT_SAVED_DISHES }.map { it.toMealSlotPlan() }
        val rotation = (listOfNotNull(planDinner) + tonightPicks + savedPool).distinctBy { normalizeBaseItemKey(it.title) }
            .ifEmpty { listOf(MealSlotPlan(slot = SLOT_DINNER, title = "Air Fryer Chicken Sekuwa", cookMinutes = 16, gearBadge = listOf("Air Fryer"), kcal = 460, proteinG = 42, usesPantryNames = listOf("Chicken"))) }

        val idx = ((blob.widgetDishIndex % rotation.size) + rotation.size) % rotation.size
        val pick = rotation[idx]

        // STRICT RULE: Expiring real perishables ALWAYS outrank prep reminders!
        val expiring = computeExpiringSoon(blob.items, today).firstOrNull()
        val prep = computeThawAndPrepNudges(blob, todayIso).firstOrNull()
        val (useFirst, urgent) = when {
            expiring != null -> "Use first: ${expiring.shortLabel}" to (expiring.daysLeft <= 2)
            prep != null -> prep.take(36) to false
            else -> "" to false
        }

        return TonightWidgetState(
            dishTitle = pick.title.ifBlank { "Tonight's Pick" }.take(34),
            cookMinutes = pick.cookMinutes.coerceAtLeast(1),
            headerLine = "${pick.title.take(28)} · ${pick.cookMinutes}m",
            useFirstLine = useFirst,
            useFirstUrgent = urgent,
            slot = SLOT_DINNER,
            kcal = pick.kcal,
            proteinG = pick.proteinG,
            gearBadges = sanitizeGearBadge(pick.gearBadge, pick.gear),
            usesPantryNames = pick.usesPantryNames,
            ingredients = pick.ingredients,
            rotationIndex = idx,
            rotationSize = rotation.size
        )
    }

    fun mapBuyListWidgetState(blob: KitchenStateBlob): BuyListWidgetState {
        val unchecked = blob.shopItems.count { !it.checked }
        val checked = blob.shopItems.count { it.checked }
        val estTotal = blob.shopItems.filter { !it.checked }.sumOf {
            if (it.estPriceRs > 0.0) it.estPriceRs
            else FoodEconomyEngine.matchPriceStat(it.name, blob.priceHistory)?.lastPriceRs ?: 0.0
        }
        val header = when {
            unchecked == 0 && checked == 0 -> "Buy List · All stocked"
            estTotal > 0.0 -> "Buy List · $unchecked left · ~Rs. ${round(estTotal).toInt()}"
            else -> "Buy List · $unchecked item${if (unchecked == 1) "" else "s"} left"
        }
        val doneLbl = if (checked > 0) "Done ($checked)" else "Done Shopping"
        return BuyListWidgetState(headerLine = header, uncheckedCount = unchecked, checkedCount = checked, doneButtonLabel = doneLbl)
    }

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
        val tw = mapTonightWidgetState(blob, todayIso)

        return WidgetDisplayState(
            kcalLeft = kcalLeft,
            kcalEaten = kcalEaten,
            kcalTarget = kcalTarget,
            proteinEaten = protEaten,
            proteinTarget = protTarget,
            proteinPct = protPct,
            alertBadge = tw.useFirstLine.take(24),
            alertIsUrgent = tw.useFirstUrgent,
            hasPlan = true,
            upNextSlot = "Dinner",
            upNextSlotKey = SLOT_DINNER,
            upNextTitle = tw.dishTitle,
            upNextMeta = "${tw.cookMinutes}m · ${tw.proteinG}g P · ${tw.kcal} kcal",
            gearBadges = tw.gearBadges,
            footerHint = ""
        )
    }

    fun nextWidgetBoundaryMillis(now: LocalDateTime = LocalDateTime.now(), zoneId: ZoneId = ZoneId.systemDefault()): Long {
        val boundaries = listOf(
            now.toLocalDate().atTime(5, 0),
            now.toLocalDate().atTime(10, 30),
            now.toLocalDate().atTime(16, 30),
            now.toLocalDate().atTime(21, 0), // 9 PM thaw/soak nudge refresh!
            now.toLocalDate().plusDays(1).atTime(0, 1),
            now.toLocalDate().plusDays(1).atTime(5, 0)
        )
        val next = boundaries.firstOrNull { it.isAfter(now.plusSeconds(30)) } ?: now.plusHours(4)
        return next.atZone(zoneId).toInstant().toEpochMilli()
    }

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
            dailyProteinTarget = if (rawProfile.dailyProteinTarget <= 0) 115 else rawProfile.dailyProteinTarget,
            monthlyFoodBudgetRs = if (rawProfile.monthlyFoodBudgetRs <= 0.0) KitchenDefaults.DEFAULT_MONTHLY_FOOD_BUDGET_RS else rawProfile.monthlyFoodBudgetRs,
            allowedProteins = (rawProfile.allowedProteins ?: emptyList()).ifEmpty { KitchenProfile().allowedProteins },
            favoriteProteins = (rawProfile.favoriteProteins ?: emptyList()).ifEmpty { KitchenProfile().favoriteProteins },
            avoidedFoods = safeAvoided,
            scheduleNote = (rawProfile.scheduleNote ?: "").ifBlank { KitchenDefaults.DEFAULT_SCHEDULE_NOTE },
            tasteProfile = (rawProfile.tasteProfile ?: "").ifBlank { KitchenDefaults.DEFAULT_TASTE_PROFILE },
            favoriteDishes = (rawProfile.favoriteDishes ?: emptyList()).ifEmpty { KitchenDefaults.DEFAULT_FAVORITE_DISHES },
            preferenceRules = (rawProfile.preferenceRules ?: emptyList()).filter { it.text.isNotBlank() },
            equipment = (rawProfile.equipment ?: emptyList()).ifEmpty { KitchenProfile().equipment },
            weightHistory = rawProfile.weightHistory ?: emptyList()
        )
        val safeZones = (parsed.zones ?: emptyList()).ifEmpty { KitchenDefaults.defaultZones() }.map { z ->
            val upgradedKind = if (z.kind == "FRIDGE" && z.name.contains("freezer", ignoreCase = true)) "FREEZER" else z.kind
            z.copy(kind = upgradedKind)
        }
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
                imagePaths = msg.imagePaths ?: emptyList(),
                modelUsed = msg.modelUsed ?: "",
                appliedActionIds = msg.appliedActionIds ?: emptyList(),
                actions = (msg.actions ?: emptyList()).map { act ->
                    act.copy(
                        targetDate = act.targetDate ?: "",
                        ruleText = act.ruleText ?: "",
                        usesPantryNames = act.usesPantryNames ?: emptyList(),
                        pantryUpdates = act.pantryUpdates ?: emptyList(),
                        shopItems = act.shopItems ?: emptyList()
                    )
                }
            )
        }
        val safeTonight = (parsed.tonightOptions ?: emptyList()).map { m ->
            m.copy(
                gearBadge = sanitizeGearBadge(m.gearBadge ?: emptyList(), m.gear ?: ""),
                vesselsUsed = m.vesselsUsed ?: emptyList(),
                ingredients = m.ingredients ?: emptyList(),
                steps = m.steps ?: emptyList(),
                usesPantryNames = m.usesPantryNames ?: emptyList()
            )
        }
        val safeUsuals = (parsed.usualMeals ?: emptyList()).ifEmpty { KitchenDefaults.DEFAULT_USUAL_MEALS }.map { u ->
            u.copy(usesPantryNames = u.usesPantryNames ?: emptyList())
        }
        return parsed.copy(
            profile = safeProfile,
            zones = safeZones,
            items = parsed.items ?: emptyList(),
            emptyDabbas = parsed.emptyDabbas ?: emptyList(),
            utensils = parsed.utensils ?: emptyList(),
            mealPlan = safePlan,
            mealLogs = parsed.mealLogs ?: emptyList(),
            shopItems = parsed.shopItems ?: emptyList(),
            priceHistory = parsed.priceHistory ?: emptyList(),
            usualMeals = safeUsuals,
            savedDishes = (parsed.savedDishes ?: emptyList()).ifEmpty { KitchenDefaults.DEFAULT_SAVED_DISHES },
            tonightOptions = safeTonight,
            tonightOptionsDate = parsed.tonightOptionsDate ?: "",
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

    private fun doubleVal(o: JsonObject, key: String, def: Double): Double {
        val el = o.get(key) ?: return def
        if (el.isJsonNull) return def
        return try { el.asDouble } catch (ignored: Exception) {
            try { el.asString.trim().toDoubleOrNull() ?: def } catch (ignored2: Exception) { def }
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
