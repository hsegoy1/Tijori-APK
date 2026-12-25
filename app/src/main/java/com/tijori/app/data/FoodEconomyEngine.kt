package com.tijori.app.data

import java.time.LocalDate
import java.util.Locale
import kotlin.math.round

data class PriceStat(
    val itemKey: String,
    val displayName: String,
    val lastPriceRs: Double,
    val lastDate: String,
    val avgPriceRs: Double,
    val sampleCount: Int,
    val deltaPct: Int,
    val trend: String // FIRST | UP | DOWN | STEADY
)

data class ShopCartEstimate(
    val estimatedTotalRs: Double,
    val knownCount: Int,
    val totalCount: Int,
    val perItemEstimates: Map<String, PriceStat>,
    val priceHikeAlerts: List<String>
)

data class FoodRoiReport(
    val windowDays: Int,
    val grocerySpendRs: Double,
    val outsideSpendRs: Double,
    val totalFoodSpendRs: Double,
    val homeMealCount: Int,
    val outsideMealCount: Int,
    val totalProteinG: Int,
    val homeProteinG: Int,
    val avgDailyFoodRs: Double,
    val costPerHomeMealRs: Double?,
    val costPerOutsideMealRs: Double?,
    val costPer100gProteinRs: Double?,
    val upcomingGroceryReserveRs: Double,
    val smartInsight: String
)

/**
 * Pure-JVM Finance <-> Kitchen Bridge Engine:
 *  - Learns personal grocery prices over time from scanned receipts, restocks, and manual prices.
 *  - Estimates Smart Shop cart totals and flags price jumps (>= 10% above recent average).
 *  - Extracts candidate grocery items from Finance "Home food" expense notes for 1-tap restock.
 *  - Computes Food ROI (Home vs. Eating Out, Cost/Meal, Est. Rs./100g Protein, Grocery Reserve).
 */
object FoodEconomyEngine {
    const val MAX_PRICE_HISTORY = 240
    private const val TREND_THRESHOLD_PCT = 10

    private val UNIT_REGEX = Regex("""\b\d+(\.\d+)?\s*(kg|g|gm|gms|gram|grams|l|ltr|ml|pack|packs|pkt|tray|dozen|pcs|pc|piece|pieces|bottle|bag|box|rs|npr)?\b""")
    private val PUNCT_REGEX = Regex("""[^a-z0-9\s]+""")
    private val SPACES_REGEX = Regex("""\s+""")
    private val SPLIT_REGEX = Regex("""[,/+&;]+|\band\b""", RegexOption.IGNORE_CASE)

    private val FILLER_WORDS = setOf(
        "grocery", "groceries", "bazar", "bazaar", "supermarket", "mart", "bigmart",
        "salesberry", "bhatbhateni", "bb", "kirana", "store", "shop", "restock",
        "kitchen", "food", "home", "cash", "card", "bank", "esewa", "khalti",
        "fonepay", "paid", "bought", "bill", "receipt", "rs", "npr", "total", "items"
    )

    private val MEAT_EGG_WORDS = listOf(
        "chicken", "mutton", "egg", "eggs", "keema", "mince", "meat", "sausage", "bacon"
    )
    private val DAIRY_WORDS = listOf(
        "milk", "curd", "dahi", "yogurt", "paneer", "cheese", "butter", "ghee", "whey", "tofu"
    )
    private val SPICE_WORDS = listOf(
        "masala", "spice", "spices", "jeera", "turmeric", "besar", "cumin", "pepper",
        "salt", "garam", "coriander powder", "chili powder", "dhaniya powder", "hing"
    )
    private val DRY_WORDS = listOf(
        "dal", "lentil", "masoor", "moong", "rice", "chamal", "atta", "flour", "oats",
        "chana", "rajma", "soy", "soya", "sattu", "oil", "sugar", "chiura", "peanut",
        "almond", "nuts", "bread", "pasta", "noodle", "tea", "chiya", "coffee", "besan"
    )

    fun normalizeItemKey(raw: String): String {
        val lower = raw.lowercase(Locale.US)
        val noUnits = UNIT_REGEX.replace(lower, " ")
        val noPunct = PUNCT_REGEX.replace(noUnits, " ")
        val tokens = SPACES_REGEX.replace(noPunct, " ")
            .trim()
            .split(" ")
            .filter { it.isNotBlank() && it !in setOf("fresh", "organic", "local", "large", "small", "medium", "big") }
        return tokens.joinToString(" ").ifBlank {
            SPACES_REGEX.replace(PUNCT_REGEX.replace(lower, " "), " ").trim()
        }
    }

    fun guessKitchenCategory(itemName: String): String {
        val lower = itemName.lowercase(Locale.US)
        return when {
            MEAT_EGG_WORDS.any { Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(lower) } -> "Meat & Eggs"
            DAIRY_WORDS.any { Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(lower) } -> "Dairy & Other"
            SPICE_WORDS.any { lower.contains(it) } -> "Spice"
            DRY_WORDS.any { Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(lower) } -> "Dry Dabba"
            else -> "Produce"
        }
    }

    fun appendPriceRecords(
        existing: List<GroceryPriceRecord>,
        additions: List<GroceryPriceRecord>,
        maxRecords: Int = MAX_PRICE_HISTORY
    ): List<GroceryPriceRecord> {
        val valid = additions.filter { it.itemName.isNotBlank() && it.priceRs > 0.0 }
            .map { rec ->
                rec.copy(
                    itemName = rec.itemName.trim(),
                    normalizedKey = rec.normalizedKey.ifBlank { normalizeItemKey(rec.itemName) },
                    priceRs = round(rec.priceRs * 100.0) / 100.0
                )
            }
        if (valid.isEmpty()) return existing
        return (valid + existing)
            .sortedByDescending { it.date }
            .take(maxRecords)
    }

    fun matchPriceStat(itemName: String, history: List<GroceryPriceRecord>): PriceStat? {
        if (history.isEmpty()) return null
        val targetKey = normalizeItemKey(itemName)
        if (targetKey.isBlank()) return null
        val targetTokens = targetKey.split(" ").filter { it.length >= 2 }.toSet()

        // 1. Exact normalized match
        var matched = history.filter {
            val k = it.normalizedKey.ifBlank { normalizeItemKey(it.itemName) }
            k == targetKey && it.priceRs > 0.0
        }

        // 2. Fallback: token overlap / substring match (handles "Eggs" vs "Farm Eggs 1 tray")
        if (matched.isEmpty() && targetTokens.isNotEmpty()) {
            matched = history.filter { rec ->
                if (rec.priceRs <= 0.0) return@filter false
                val k = rec.normalizedKey.ifBlank { normalizeItemKey(rec.itemName) }
                if (k.isBlank()) return@filter false
                val recTokens = k.split(" ").filter { it.length >= 2 }.toSet()
                val overlap = targetTokens.intersect(recTokens)
                overlap.isNotEmpty() && (
                    overlap.size == targetTokens.size ||
                        overlap.size == recTokens.size ||
                        k.contains(targetKey) ||
                        targetKey.contains(k)
                    )
            }
        }

        if (matched.isEmpty()) return null

        val sorted = matched.sortedByDescending { it.date }
        val latest = sorted.first()
        val sample = sorted.take(5)
        val avg = sample.map { it.priceRs }.average()
        val baseline = if (sorted.size > 1) sorted.drop(1).take(4).map { it.priceRs }.average() else avg
        val deltaPct = if (sorted.size > 1 && baseline > 0.0) {
            round(((latest.priceRs - baseline) / baseline) * 100.0).toInt()
        } else 0
        val trend = when {
            sorted.size <= 1 -> "FIRST"
            deltaPct >= TREND_THRESHOLD_PCT -> "UP"
            deltaPct <= -TREND_THRESHOLD_PCT -> "DOWN"
            else -> "STEADY"
        }

        return PriceStat(
            itemKey = targetKey,
            displayName = latest.itemName,
            lastPriceRs = latest.priceRs,
            lastDate = latest.date,
            avgPriceRs = round(avg * 100.0) / 100.0,
            sampleCount = sorted.size,
            deltaPct = deltaPct,
            trend = trend
        )
    }

    fun estimateShopCart(
        shopItems: List<ShopItem>,
        history: List<GroceryPriceRecord>
    ): ShopCartEstimate {
        val pending = shopItems.filterNot { it.checked }
        val estimates = mutableMapOf<String, PriceStat>()
        val alerts = mutableListOf<String>()
        var total = 0.0

        for (item in pending) {
            val stat = matchPriceStat(item.name, history)
            if (stat != null) {
                estimates[item.id] = stat
                total += stat.lastPriceRs
                if (stat.trend == "UP") {
                    alerts.add("${item.name} (+${stat.deltaPct}%)")
                }
            }
        }

        return ShopCartEstimate(
            estimatedTotalRs = round(total),
            knownCount = estimates.size,
            totalCount = pending.size,
            perItemEstimates = estimates,
            priceHikeAlerts = alerts
        )
    }

    fun extractCandidateGroceryItems(
        note: String,
        knownPantryNames: List<String> = emptyList(),
        openShopNames: List<String> = emptyList()
    ): List<String> {
        val clean = note.trim()
        if (clean.isBlank()) return emptyList()
        val lower = clean.lowercase(Locale.US)
        val out = linkedSetOf<String>()

        // 1. Direct match against existing Kitchen Pantry & Smart Shop items
        val known = (openShopNames + knownPantryNames)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase(Locale.US) }

        for (nm in known) {
            val key = normalizeItemKey(nm)
            if (key.length >= 3 && Regex("""\b${Regex.escape(key)}\b""").containsMatchIn(lower)) {
                out.add(nm)
            }
        }

        // 2. Parse comma/plus/and-separated items from freeform note
        val segments = SPLIT_REGEX.split(clean)
        for (seg in segments) {
            val stripped = UNIT_REGEX.replace(seg, " ")
                .let { PUNCT_REGEX.replace(it, " ") }
                .let { SPACES_REGEX.replace(it, " ") }
                .trim()
            if (stripped.length < 2) continue
            val words = stripped.split(" ").filter { w ->
                w.isNotBlank() && w.lowercase(Locale.US) !in FILLER_WORDS
            }
            if (words.isEmpty()) continue
            val candidate = words.joinToString(" ") { w ->
                w.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString() }
            }
            if (candidate.length in 2..36 && out.none { normalizeItemKey(it) == normalizeItemKey(candidate) }) {
                out.add(candidate)
            }
        }

        return out.take(8)
    }

    fun computeFoodRoi(
        entries: List<Entry>,
        kitchen: KitchenStateBlob,
        windowDays: Int = 30,
        asOfDate: String = todayIso()
    ): FoodRoiReport {
        val end = runCatching { LocalDate.parse(asOfDate) }.getOrElse { LocalDate.now() }
        val start = end.minusDays((windowDays - 1).coerceAtLeast(1).toLong())

        val inWindowEntries = entries.filter { e ->
            if (e.type != "expense" && e.type != "split") return@filter false
            val d = runCatching { LocalDate.parse(e.date) }.getOrNull() ?: return@filter false
            !d.isBefore(start) && !d.isAfter(end)
        }

        val groceryEntries = inWindowEntries.filter { CategoryEngine.isHomeFood(it) }
        val outsideEntries = inWindowEntries.filter { CategoryEngine.isEatingOut(it) }
        val grocerySpend = groceryEntries.sumOf { it.amount }
        val outsideSpend = outsideEntries.sumOf { it.amount }
        val totalFood = grocerySpend + outsideSpend

        val inWindowMeals = kitchen.mealLogs.filter { m ->
            val d = runCatching { LocalDate.parse(m.date) }.getOrNull() ?: return@filter false
            !d.isBefore(start) && !d.isAfter(end)
        }

        val homeMeals = inWindowMeals.filterNot { it.ateOutside }
        val outsideMeals = inWindowMeals.filter { it.ateOutside }
        val totalProtein = inWindowMeals.sumOf { it.proteinG }
        val homeProtein = homeMeals.sumOf { it.proteinG }

        val costPerHomeMeal = if (homeMeals.isNotEmpty() && grocerySpend > 0.0) {
            round(grocerySpend / homeMeals.size)
        } else null

        val costPerOutsideMeal = when {
            outsideMeals.isNotEmpty() && outsideSpend > 0.0 -> round(outsideSpend / outsideMeals.size)
            outsideEntries.isNotEmpty() && outsideSpend > 0.0 -> round(outsideSpend / outsideEntries.size)
            else -> null
        }

        val costPer100gProtein = if (totalProtein >= 50 && totalFood > 0.0) {
            round((totalFood / totalProtein) * 100.0)
        } else null

        val cartEstimate = estimateShopCart(kitchen.shopItems, kitchen.priceHistory)
        val upcomingReserve = when {
            cartEstimate.estimatedTotalRs > 0.0 -> cartEstimate.estimatedTotalRs
            groceryEntries.isNotEmpty() && kitchen.shopItems.any { !it.checked } ->
                round(groceryEntries.map { it.amount }.average())
            else -> 0.0
        }

        val activeDays = (inWindowEntries.map { it.date } + inWindowMeals.map { it.date })
            .distinct().size.coerceAtLeast(1)
        val avgDailyFood = round(totalFood / activeDays)

        val insight = buildInsight(
            grocerySpend = grocerySpend,
            outsideSpend = outsideSpend,
            costPerHomeMeal = costPerHomeMeal,
            costPerOutsideMeal = costPerOutsideMeal,
            costPer100gProtein = costPer100gProtein,
            hikeAlerts = cartEstimate.priceHikeAlerts
        )

        return FoodRoiReport(
            windowDays = windowDays,
            grocerySpendRs = round(grocerySpend),
            outsideSpendRs = round(outsideSpend),
            totalFoodSpendRs = round(totalFood),
            homeMealCount = homeMeals.size,
            outsideMealCount = outsideMeals.size,
            totalProteinG = totalProtein,
            homeProteinG = homeProtein,
            avgDailyFoodRs = avgDailyFood,
            costPerHomeMealRs = costPerHomeMeal,
            costPerOutsideMealRs = costPerOutsideMeal,
            costPer100gProteinRs = costPer100gProtein,
            upcomingGroceryReserveRs = upcomingReserve,
            smartInsight = insight
        )
    }

    private fun buildInsight(
        grocerySpend: Double,
        outsideSpend: Double,
        costPerHomeMeal: Double?,
        costPerOutsideMeal: Double?,
        costPer100gProtein: Double?,
        hikeAlerts: List<String>
    ): String {
        if (grocerySpend <= 0.0 && outsideSpend <= 0.0) {
            return "Log a grocery bill or meal to unlock your personal Food ROI and Rs./100g protein."
        }
        if (costPerHomeMeal != null && costPerOutsideMeal != null && costPerOutsideMeal > costPerHomeMeal) {
            val saved = (costPerOutsideMeal - costPerHomeMeal).toInt()
            return "Home meals saved ~Rs. $saved/meal vs eating out in the last 30 days."
        }
        if (hikeAlerts.isNotEmpty()) {
            return "Price alert: ${hikeAlerts.first()} is running higher than your usual average."
        }
        if (outsideSpend > grocerySpend && grocerySpend > 0.0) {
            val ratio = round((outsideSpend / grocerySpend) * 10.0) / 10.0
            return "Eating out is ${ratio}x your grocery spend — cooking 2 more meals/week saves fast."
        }
        if (costPer100gProtein != null) {
            return "Your food averaged ~Rs. ${costPer100gProtein.toInt()} per 100g of logged protein."
        }
        return "Keep logging meals & receipts — price memory sharpens automatically with every shop."
    }
}
