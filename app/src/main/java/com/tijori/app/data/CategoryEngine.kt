package com.tijori.app.data

import java.util.Locale

data class CategoryDef(
    val id: String,
    val group: String,
    val sub: String
) {
    val shortLabel: String get() = if (id == "unsorted") "Unsorted" else "$group · $sub"
}

enum class CatSource(val rank: Int) {
    USER(5),
    USER_RULE(4),
    HISTORY(3),
    WORDLIST(2),
    LLM(1),
    LEGACY(0),
    PENDING_LLM(-1);

    companion object {
        fun fromString(raw: String?): CatSource {
            return values().firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: LEGACY
        }
    }
}

enum class QuantityHint {
    GROCERY,
    EAT_OUT,
    NONE
}

data class NormalizedPhrase(
    val key: String,
    val tokens: Set<String>,
    val clauses: List<String>,
    val quantityHint: QuantityHint
)

data class OfflineClassification(
    val categoryId: String,
    val group: String,
    val sub: String,
    val source: CatSource,
    val sure: Boolean,
    val tags: List<String>,
    val isMixed: Boolean,
    val phraseKey: String,
    val matchedRuleKey: String? = null
)

data class ResortPreviewItem(
    val entryId: String,
    val date: String,
    val amount: Double,
    val note: String,
    val oldCategoryId: String,
    val oldLabel: String,
    val newCategoryId: String,
    val newGroup: String,
    val newSub: String,
    val newSource: CatSource,
    val newSure: Boolean,
    val newTags: List<String>,
    val isMixed: Boolean
)

/**
 * Pure-Kotlin offline categorization engine (Stage 3).
 *
 * Precedence (strictly enforced — lower source NEVER overwrites higher):
 *   USER > USER_RULE > HISTORY > WORDLIST > LLM > LEGACY > PENDING_LLM
 *
 * Never mutates entry amount, date, or description.
 */
object CategoryEngine {
    const val TAXONOMY_VERSION = 2

    val ALLOWED_CLASSIFIER_TAGS: Set<String> = setOf(
        "protein", "sweet_drink", "fried", "social", "durable", "seasonal"
    )

    val TAXONOMY: List<CategoryDef> = listOf(
        CategoryDef("home_food.protein", "Home food", "Protein"),
        CategoryDef("home_food.staples", "Home food", "Dal and staples"),
        CategoryDef("home_food.produce", "Home food", "Vegetables and fruit"),
        CategoryDef("home_food.other", "Home food", "Other"),

        CategoryDef("eat_out.meal", "Eating out", "Meal"),
        CategoryDef("eat_out.khaja", "Eating out", "Khaja"),
        CategoryDef("eat_out.chiya_coffee", "Eating out", "Chiya and coffee"),
        CategoryDef("eat_out.delivery", "Eating out", "Delivery"),

        CategoryDef("transport.ride_hail", "Transport", "Ride-hail and taxi"),
        CategoryDef("transport.public", "Transport", "Public"),
        CategoryDef("transport.fuel", "Transport", "Scooter fuel"),
        CategoryDef("transport.service", "Transport", "Scooter service"),

        CategoryDef("home_bills.rent", "Home and bills", "Rent"),
        CategoryDef("home_bills.utilities", "Home and bills", "Utilities"),
        CategoryDef("home_bills.internet_mobile", "Home and bills", "Internet and mobile"),
        CategoryDef("home_bills.household", "Home and bills", "Household"),

        CategoryDef("shopping.clothing", "Shopping", "Clothing"),
        CategoryDef("shopping.electronics", "Shopping", "Electronics"),
        CategoryDef("shopping.home_items", "Shopping", "Home items"),

        CategoryDef("health.fitness", "Health", "Fitness"),
        CategoryDef("health.medical", "Health", "Medical"),
        CategoryDef("health.personal_care", "Health", "Personal care"),

        CategoryDef("social_fun.outings", "Social and fun", "Outings"),
        CategoryDef("social_fun.movies", "Social and fun", "Movies"),
        CategoryDef("social_fun.gifts", "Social and fun", "Gifts"),

        CategoryDef("admin_learning.fees_docs", "Admin and learning", "Fees and documents"),
        CategoryDef("admin_learning.courses", "Admin and learning", "Courses"),
        CategoryDef("admin_learning.subscriptions", "Admin and learning", "Subscriptions"),

        CategoryDef("unsorted", "Unsorted", "Unsorted")
    )

    private val BY_ID: Map<String, CategoryDef> = TAXONOMY.associateBy { it.id }

    fun defById(id: String?): CategoryDef = BY_ID[id] ?: BY_ID.getValue("unsorted")

    fun findIdByDisplay(group: String, sub: String): String {
        val g = group.trim()
        val s = sub.trim()
        TAXONOMY.firstOrNull { it.group.equals(g, ignoreCase = true) && it.sub.equals(s, ignoreCase = true) }
            ?.let { return it.id }
        TAXONOMY.firstOrNull { it.group.equals(g, ignoreCase = true) }
            ?.let { return it.id }
        return mapLegacyToCategoryId(g, s)
    }

    fun isHomeFood(e: Entry): Boolean {
        val cid = e.categoryId
        if (!cid.isNullOrBlank()) return cid.startsWith("home_food.")
        return e.category.equals("Home food", ignoreCase = true) || e.category.equals("Groceries", ignoreCase = true)
    }

    fun isEatingOut(e: Entry): Boolean {
        val cid = e.categoryId
        if (!cid.isNullOrBlank()) return cid.startsWith("eat_out.")
        return e.category.equals("Eating out", ignoreCase = true) || e.category.equals("Food & Dining", ignoreCase = true)
    }

    fun isRentEntry(e: Entry): Boolean {
        if (e.categoryId == "home_bills.rent") return true
        if (e.subcategory.equals("Rent", ignoreCase = true)) return true
        return (e.category.equals("Housing & Utilities", ignoreCase = true) || e.category.equals("Home and bills", ignoreCase = true)) &&
            e.note.contains("rent", ignoreCase = true)
    }

    fun canOverwrite(existingSource: String?, incoming: CatSource, isExplicitUserAction: Boolean = false): Boolean {
        if (isExplicitUserAction && incoming == CatSource.USER) return true
        val existing = CatSource.fromString(existingSource)
        return incoming.rank > existing.rank
    }

    /**
     * Maps legacy v1 categories/subcategories to Section 6 v2 category_id cleanly during migration.
     */
    fun mapLegacyToCategoryId(legacyCategory: String, legacySubcategory: String): String {
        val c = legacyCategory.trim().lowercase(Locale.US)
        val s = legacySubcategory.trim().lowercase(Locale.US)
        return when {
            c == "home food" -> when {
                s.contains("protein") -> "home_food.protein"
                s.contains("dal") || s.contains("staple") -> "home_food.staples"
                s.contains("veg") || s.contains("fruit") -> "home_food.produce"
                else -> "home_food.other"
            }
            c == "groceries" -> when {
                s.contains("meat") || s.contains("protein") || s.contains("dairy") -> "home_food.protein"
                s.contains("veg") || s.contains("fruit") -> "home_food.produce"
                s.contains("rice") || s.contains("staple") || s.contains("spice") -> "home_food.staples"
                else -> "home_food.other"
            }
            c == "eating out" || c == "food & dining" -> when {
                s.contains("tea") || s.contains("chiya") || s.contains("coffee") -> "eat_out.chiya_coffee"
                s.contains("khaja") || s.contains("snack") -> "eat_out.khaja"
                s.contains("online") || s.contains("delivery") -> "eat_out.delivery"
                else -> "eat_out.meal"
            }
            c == "transport" -> when {
                s.contains("ride") || s.contains("taxi") -> "transport.ride_hail"
                s.contains("bus") || s.contains("public") -> "transport.public"
                s.contains("fuel") || s.contains("petrol") -> "transport.fuel"
                s.contains("repair") || s.contains("service") || s.contains("maint") -> "transport.service"
                else -> "transport.ride_hail"
            }
            c == "housing & utilities" || c == "home and bills" -> when {
                s.contains("rent") -> "home_bills.rent"
                s.contains("internet") || s.contains("mobile") -> "home_bills.internet_mobile"
                s.contains("household") -> "home_bills.household"
                else -> "home_bills.utilities"
            }
            c == "home & kitchen" -> when {
                s.contains("clean") -> "home_bills.household"
                else -> "shopping.home_items"
            }
            c == "shopping" -> when {
                s.contains("elec") -> "shopping.electronics"
                s.contains("home") -> "shopping.home_items"
                else -> "shopping.clothing"
            }
            c == "health & fitness" || c == "health" -> when {
                s.contains("med") -> "health.medical"
                s.contains("personal") || s.contains("groom") || s.contains("hygiene") -> "health.personal_care"
                else -> "health.fitness"
            }
            c == "personal care" -> "health.personal_care"
            c == "family & social" || c == "social and fun" -> when {
                s.contains("gift") -> "social_fun.gifts"
                s.contains("movie") -> "social_fun.movies"
                else -> "social_fun.outings"
            }
            c == "finance & fees" || c == "admin and learning" -> when {
                s.contains("course") -> "admin_learning.courses"
                s.contains("sub") -> "admin_learning.subscriptions"
                else -> "admin_learning.fees_docs"
            }
            else -> "unsorted"
        }
    }

    private val ALIASES: Map<String, String> = mapOf(
        "chiya" to "tea",
        "chya" to "tea",
        "chai" to "tea",
        "anda" to "egg",
        "aanda" to "egg",
        "eggs" to "egg",
        "kukhura" to "chicken",
        "khasi" to "mutton",
        "dahi" to "curd",
        "dudh" to "milk",
        "doodh" to "milk",
        "tarkari" to "vegetables",
        "sabji" to "vegetables",
        "chamal" to "rice",
        "bhat" to "rice",
        "daal" to "dal",
        "masu" to "meat",
        "petrol" to "fuel",
        "diesel" to "fuel",
        "momos" to "momo",
        "samosas" to "samosa",
        "omelet" to "omelette",
        "omlette" to "omelette",
        "pyaj" to "onion",
        "golbheda" to "tomato",
        "aalu" to "potato",
        "alu" to "potato",
        "bhatbhateni" to "supermarket",
        "bbSM".lowercase(Locale.US) to "supermarket"
    )

    private val GROCERY_UNITS = setOf("kg", "kgs", "kilo", "g", "gm", "gms", "gram", "grams", "litre", "liter", "ltr", "l", "crate", "dozen", "packet", "pack", "pouch", "carton", "tray")
    private val EAT_OUT_UNITS = setOf("plate", "plates", "cup", "cups", "bowl", "glass", "thali", "combo", "portion", "piece", "pcs")
    private val STOP_WORDS = setOf("for", "the", "to", "at", "from", "in", "on", "of", "with", "my", "me", "a", "an", "ko", "ma", "le", "ra")

    /**
     * Normalizes a user description:
     * - Lowercase, trim, remove currency markers & standalone amounts
     * - Preserve quantity hints (kg/g/litre/crate -> GROCERY; plate/cup/bowl -> EAT_OUT)
     * - Apply Nepali aliases (chiya=tea, anda=egg, kukhura=chicken, khasi=mutton, ...)
     * - Split on +, ,, &, "and" into clauses for tag collection & mixed-entry detection
     */
    fun normalizePhrase(raw: String): NormalizedPhrase {
        val lower = raw.trim().lowercase(Locale.US)
        if (lower.isBlank()) {
            return NormalizedPhrase("", emptySet(), emptyList(), QuantityHint.NONE)
        }

        // Remove currency tokens and standalone prices (while keeping units attached like "500g", "1kg")
        val withoutCurrency = lower
            .replace(Regex("\\b(rs\\.?|npr|inr)\\s*[0-9,]+(\\.[0-9]+)?\\b"), " ")
            .replace(Regex("₹\\s*[0-9,]+(\\.[0-9]+)?"), " ")
            // Separate attached unit suffixes like "500g" -> "500 g", "1kg" -> "1 kg"
            .replace(Regex("(\\d+(?:\\.\\d+)?)(kg|kgs|gm|gms|g|ltr|litre|liter|ml)\\b"), "$1 $2")

        // Detect quantity hints before stripping numbers
        val rawWords = withoutCurrency.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        var hint = QuantityHint.NONE
        if (rawWords.any { it in GROCERY_UNITS }) hint = QuantityHint.GROCERY
        else if (rawWords.any { it in EAT_OUT_UNITS }) hint = QuantityHint.EAT_OUT

        // Split clauses on '+', ',', '&', or ' and '
        val rawClauses = withoutCurrency
            .split(Regex("[+,&]|\\band\\b"))
            .map { normalizeClauseText(it) }
            .filter { it.isNotBlank() }

        val fullKey = rawClauses.joinToString(" + ")
        val tokens = rawClauses
            .flatMap { it.split(" ") }
            .filter { it.length >= 2 && it !in STOP_WORDS && it !in GROCERY_UNITS && it !in EAT_OUT_UNITS }
            .toSet()

        return NormalizedPhrase(
            key = fullKey,
            tokens = tokens,
            clauses = rawClauses,
            quantityHint = hint
        )
    }

    private fun normalizeClauseText(clause: String): String {
        val parts = clause.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        val cleaned = mutableListOf<String>()
        for (p in parts) {
            // Strip pure numbers (amounts, counts)
            if (p.all { it.isDigit() }) continue
            val mapped = ALIASES[p] ?: p
            if (mapped in STOP_WORDS) continue
            cleaned.add(mapped)
        }
        return cleaned.joinToString(" ").trim()
    }

    private data class WordRule(
        val keywords: List<String>,
        val categoryId: String,
        val tags: List<String> = emptyList(),
        val requireGroceryHint: Boolean = false,
        val forbidGroceryHint: Boolean = false
    )

    // Ordered from most specific (multi-word / disambiguated) to general
    private val KATHMANDU_WORDLIST: List<WordRule> = listOf(
        // Eating out delivery
        WordRule(listOf("pathao food", "foodmandu", "bhoj", "food delivery", "delivery"), "eat_out.delivery", emptyList()),

        // Eating out specific cooked dishes (checked BEFORE raw meat/protein!)
        WordRule(listOf("momo", "chowmein", "samosa", "kachori", "chatpate", "panipuri", "pakoda", "selroti", "jalebi", "puff", "bakery", "khaja", "snack"), "eat_out.khaja", listOf("fried")),
        WordRule(listOf("sekuwa", "omelette", "boiled egg", "egg roll", "chicken roll", "chana potato", "chana"), "eat_out.khaja", listOf("protein"), forbidGroceryHint = true),
        WordRule(listOf("milk tea", "masala tea", "iced tea", "lassi", "coke", "pepsi", "fanta", "sprite", "soda", "milkshake", "boba"), "eat_out.chiya_coffee", listOf("sweet_drink")),
        WordRule(listOf("black coffee", "americano", "espresso", "cappuccino", "latte", "coffee", "tea"), "eat_out.chiya_coffee", emptyList(), forbidGroceryHint = true),
        WordRule(listOf("biryani", "thali", "khana", "canteen", "restaurant", "cafe", "pizza", "burger", "kfc", "kkfc", "wings", "tandoori", "tikka", "lunch", "dinner", "breakfast", "buffet", "noodles", "thukpa", "keema"), "eat_out.meal", emptyList()),

        // Home food — Protein (raw / grocery / solo protein staples)
        WordRule(listOf("chicken", "mutton", "egg", "curd", "paneer", "sattu", "soy", "soya", "whey", "protein", "milk", "meat", "tofu"), "home_food.protein", listOf("protein")),
        // Home food — Produce
        WordRule(listOf("vegetables", "saag", "rayo", "palungo", "spinach", "onion", "tomato", "potato", "banana", "apple", "fruit", "fruits", "ginger", "garlic", "coriander", "broccoli", "cabbage", "cauliflower", "carrot", "cucumber", "lemon", "avocado", "mushroom", "peas", "beans", "chili"), "home_food.produce", emptyList()),
        // Home food — Dal and staples
        WordRule(listOf("dal", "lentil", "masoor", "moong", "rice", "atta", "flour", "oats", "oil", "ghee", "butter", "masala", "spice", "spices", "salt", "sugar", "jeera", "turmeric", "besan", "rajma", "chana", "chiura", "beaten rice", "peanut", "almond", "nuts", "bread"), "home_food.staples", emptyList()),
        // Home food — Other / Supermarket
        WordRule(listOf("supermarket", "mart", "grocery", "groceries", "bigmart", "salesberry", "kirana"), "home_food.other", emptyList()),

        // Transport
        WordRule(listOf("pathao", "indrive", "tootle", "taxi", "cab", "uber", "ride"), "transport.ride_hail", emptyList()),
        WordRule(listOf("bus", "micro", "tempo", "sajha", "public"), "transport.public", emptyList()),
        WordRule(listOf("fuel", "pump", "noc", "refuel"), "transport.fuel", emptyList()),
        WordRule(listOf("servicing", "scooter", "bike wash", "wash", "puncture", "tyre", "tire", "mobil", "engine oil", "workshop", "brake", "helmet", "parking"), "transport.service", emptyList()),

        // Home and bills
        WordRule(listOf("rent", "room rent", "flat rent"), "home_bills.rent", emptyList()),
        WordRule(listOf("worldlink", "vianet", "classic tech", "subisu", "ntc", "ncell", "topup", "recharge", "data pack", "internet", "wifi", "mobile bill", "sim"), "home_bills.internet_mobile", emptyList()),
        WordRule(listOf("electricity", "nea", "water", "jar", "khanepani", "gas", "cylinder", "lpg", "garbage", "waste"), "home_bills.utilities", emptyList()),
        WordRule(listOf("detergent", "surf", "harpic", "dishwash", "vim", "cleaning", "broom", "mop", "tissue", "trash bag", "laundry"), "home_bills.household", emptyList()),

        // Shopping
        WordRule(listOf("winter jacket", "jacket", "coat", "sweater", "hoodie", "raincoat", "umbrella", "thermal"), "shopping.clothing", listOf("durable", "seasonal")),
        WordRule(listOf("pant", "pants", "jeans", "trouser", "shirt", "tshirt", "shoes", "shoe", "sneaker", "socks", "underwear", "belt", "clothing", "clothes", "kurta", "cap"), "shopping.clothing", listOf("durable")),
        WordRule(listOf("charger", "cable", "earbuds", "headphone", "mouse", "keyboard", "ssd", "adapter", "powerbank", "phone case", "tempered glass", "electronics", "usb"), "shopping.electronics", listOf("durable")),
        WordRule(listOf("dabba", "container", "pan", "cookware", "utensil", "flask", "bottle", "pillow", "bedsheet", "curtain", "towel", "hanger", "lamp", "bulb", "extension"), "shopping.home_items", listOf("durable")),

        // Health
        WordRule(listOf("gym", "fitness", "creatine", "dumbbell", "workout", "yoga"), "health.fitness", emptyList()),
        WordRule(listOf("pharmacy", "medicine", "tablet", "clinic", "hospital", "doctor", "checkup", "lab test", "dental", "dentist", "paracetamol", "vitamin", "bandage", "eye drop"), "health.medical", emptyList()),
        WordRule(listOf("haircut", "barber", "salon", "facewash", "shampoo", "soap", "toothpaste", "toothbrush", "sunscreen", "moisturizer", "deodorant", "perfume", "razor", "trimmer", "grooming"), "health.personal_care", emptyList()),

        // Social and fun
        WordRule(listOf("movie", "cinema", "qfx", "one cinemas", "cineroyale", "infinity movies", "ck cinemas", "film"), "social_fun.movies", listOf("social")),
        WordRule(listOf("gift", "birthday", "present", "bouquet", "flowers", "dashain", "tihar", "dakshina"), "social_fun.gifts", listOf("social")),
        WordRule(listOf("futsal", "turf", "bowling", "concert", "outing", "hangout", "treat", "party", "drinks", "beer", "bar", "club", "pool", "cricket ticket", "npl"), "social_fun.outings", listOf("social")),

        // Admin and learning
        WordRule(listOf("course", "udemy", "coursera", "book", "ebook", "tuition", "exam", "gre", "ielts", "toefl"), "admin_learning.courses", emptyList()),
        WordRule(listOf("spotify", "netflix", "youtube premium", "icloud", "google one", "chatgpt", "claude", "subscription", "github", "domain"), "admin_learning.subscriptions", emptyList()),
        WordRule(listOf("degree", "certificate", "transcript", "passport", "license", "citizenship", "notary", "photocopy", "print", "tax", "bank charge", "bank fee", "asba", "ipo", "meroshare", "connectips", "renew", "fee"), "admin_learning.fees_docs", emptyList())
    )

    private fun matchSingleClauseWordList(clause: String, hint: QuantityHint): Pair<String, List<String>>? {
        if (clause.isBlank()) return null
        val words = clause.split(" ").toSet()

        // Explicit quantity hint disambiguation for raw protein / tea / food
        if (hint == QuantityHint.EAT_OUT && (words.contains("chicken") || words.contains("mutton") || words.contains("egg") || words.contains("rice"))) {
            val tags = if (words.any { it in setOf("chicken", "mutton", "egg", "meat") }) listOf("protein") else emptyList()
            return "eat_out.meal" to tags
        }
        if (hint == QuantityHint.GROCERY && words.contains("tea")) {
            return "home_food.staples" to emptyList()
        }

        for (rule in KATHMANDU_WORDLIST) {
            if (rule.requireGroceryHint && hint != QuantityHint.GROCERY) continue
            if (rule.forbidGroceryHint && hint == QuantityHint.GROCERY) continue
            val matched = rule.keywords.any { kw ->
                if (kw.contains(" ")) clause.contains(kw) else kw in words
            }
            if (matched) {
                return rule.categoryId to rule.tags.filter { it in ALLOWED_CLASSIFIER_TAGS }
            }
        }
        return null
    }

    private fun matchHistory(norm: NormalizedPhrase, confirmedHistory: List<Entry>): Pair<String, List<String>>? {
        if (norm.key.isBlank() || norm.tokens.isEmpty() || confirmedHistory.isEmpty()) return null

        val eligible = confirmedHistory.filter { e ->
            (e.type == "expense" || e.type == "split") &&
                e.note.isNotBlank() &&
                e.catSure &&
                !e.categoryId.isNullOrBlank() &&
                e.categoryId != "unsorted" &&
                CatSource.fromString(e.catSource).rank >= CatSource.LEGACY.rank &&
                CatSource.fromString(e.catSource) != CatSource.PENDING_LLM
        }
        if (eligible.isEmpty()) return null

        // Strong matches: exact normalized key OR Jaccard token overlap >= 0.65
        val strongMatches = eligible.mapNotNull { e ->
            val en = normalizePhrase(e.note)
            if (en.key.isBlank()) return@mapNotNull null
            val score = if (en.key == norm.key) {
                1.0
            } else {
                val inter = norm.tokens.intersect(en.tokens).size
                val union = norm.tokens.union(en.tokens).size
                if (union == 0) 0.0 else inter.toDouble() / union.toDouble()
            }
            if (score >= 0.65) e to score else null
        }
        if (strongMatches.isEmpty()) return null

        // Auto-apply ONLY on one consistent category across strong matches!
        val distinctCats = strongMatches.map { it.first.categoryId!! }.toSet()
        if (distinctCats.size != 1) return null

        val winningCat = distinctCats.first()
        val combinedTags = strongMatches.flatMap { it.first.tags }
            .filter { it in ALLOWED_CLASSIFIER_TAGS }
            .distinct()
        return winningCat to combinedTags
    }

    /**
     * Full deterministic offline categorization pipeline:
     *   1. Exact USER_RULE (your correction rule)
     *   2. History match (confirmed rows with consistent category)
     *   3. Built-in Kathmandu word list (clause-aware, detects mixed entries)
     *   4. Cached LLM rule (if previously classified in Stage 4)
     *   5. Else unsorted / PENDING_LLM ("Sorting...")
     */
    fun classifyOffline(
        description: String,
        rules: Map<String, PhraseRule>,
        confirmedHistory: List<Entry>
    ): OfflineClassification {
        val norm = normalizePhrase(description)
        if (norm.key.isBlank()) {
            val def = defById("unsorted")
            return OfflineClassification(
                categoryId = def.id,
                group = def.group,
                sub = def.sub,
                source = CatSource.PENDING_LLM,
                sure = false,
                tags = emptyList(),
                isMixed = false,
                phraseKey = ""
            )
        }

        // Evaluate clause-level wordlist matches for tags & mixed-entry detection
        val clauseMatches = norm.clauses.mapNotNull { c -> matchSingleClauseWordList(c, norm.quantityHint) }
        val clauseGroups = clauseMatches.map { defById(it.first).group }.toSet()
        val isMixed = clauseGroups.size >= 2
        val clauseTags = clauseMatches.flatMap { it.second }.filter { it in ALLOWED_CLASSIFIER_TAGS }.distinct()

        // 1. Exact USER_RULE
        val exactRule = rules[norm.key]
        if (exactRule != null && CatSource.fromString(exactRule.source) == CatSource.USER_RULE) {
            val def = defById(exactRule.categoryId)
            val tags = (exactRule.tags + clauseTags).filter { it in ALLOWED_CLASSIFIER_TAGS }.distinct()
            return OfflineClassification(
                categoryId = def.id,
                group = def.group,
                sub = def.sub,
                source = CatSource.USER_RULE,
                sure = true,
                tags = tags,
                isMixed = isMixed,
                phraseKey = norm.key,
                matchedRuleKey = exactRule.phraseKey
            )
        }

        // 2. History match (consistent confirmed rows)
        val histMatch = matchHistory(norm, confirmedHistory)
        if (histMatch != null) {
            val def = defById(histMatch.first)
            val tags = (histMatch.second + clauseTags).filter { it in ALLOWED_CLASSIFIER_TAGS }.distinct()
            return OfflineClassification(
                categoryId = def.id,
                group = def.group,
                sub = def.sub,
                source = CatSource.HISTORY,
                sure = true,
                tags = tags,
                isMixed = isMixed,
                phraseKey = norm.key
            )
        }

        // 3. Built-in Kathmandu word list
        val fullWordMatch = matchSingleClauseWordList(norm.key, norm.quantityHint) ?: clauseMatches.firstOrNull()
        if (fullWordMatch != null) {
            val def = defById(fullWordMatch.first)
            val tags = (fullWordMatch.second + clauseTags).filter { it in ALLOWED_CLASSIFIER_TAGS }.distinct()
            return OfflineClassification(
                categoryId = def.id,
                group = def.group,
                sub = def.sub,
                source = CatSource.WORDLIST,
                sure = true,
                tags = tags,
                isMixed = isMixed,
                phraseKey = norm.key
            )
        }

        // 4. Cached LLM rule (lower precedence than USER_RULE, HISTORY, WORDLIST)
        if (exactRule != null && CatSource.fromString(exactRule.source) == CatSource.LLM) {
            val def = defById(exactRule.categoryId)
            val tags = exactRule.tags.filter { it in ALLOWED_CLASSIFIER_TAGS }.distinct()
            return OfflineClassification(
                categoryId = def.id,
                group = def.group,
                sub = def.sub,
                source = CatSource.LLM,
                sure = true,
                tags = tags,
                isMixed = isMixed,
                phraseKey = norm.key,
                matchedRuleKey = exactRule.phraseKey
            )
        }

        // 5. Unknown -> queue as PENDING_LLM ("Sorting...")
        val def = defById("unsorted")
        return OfflineClassification(
            categoryId = def.id,
            group = def.group,
            sub = def.sub,
            source = CatSource.PENDING_LLM,
            sure = false,
            tags = clauseTags,
            isMixed = isMixed,
            phraseKey = norm.key
        )
    }

    /**
     * Applies an OfflineClassification onto an Entry ONLY if precedence permits.
     * NEVER modifies amount, date, or note!
     */
    fun applyIfAllowed(entry: Entry, result: OfflineClassification): Entry {
        if (!canOverwrite(entry.catSource, result.source, isExplicitUserAction = false)) {
            return entry
        }
        val legacy = entry.legacyCategory ?: "${entry.category} / ${entry.subcategory}"
        return entry.copy(
            category = result.group,
            subcategory = result.sub,
            categoryId = result.categoryId,
            catSource = result.source.name,
            catSure = result.sure,
            tags = result.tags,
            legacyCategory = legacy,
            taxonomyVer = TAXONOMY_VERSION,
            isMixed = result.isMixed
        )
    }

    /**
     * Finds past expense/split entries similar to `targetEntry` that can safely receive `newCategoryId`
     * when the user confirms "Apply to N similar past entries?" (never touches USER-locked rows).
     */
    fun findSimilarPastEntries(
        targetEntry: Entry,
        allEntries: List<Entry>,
        newCategoryId: String
    ): List<Entry> {
        val targetNorm = normalizePhrase(targetEntry.note)
        if (targetNorm.key.isBlank()) return emptyList()

        return allEntries.filter { e ->
            if (e.id == targetEntry.id) return@filter false
            if (e.type != "expense" && e.type != "split") return@filter false
            if (e.note.isBlank()) return@filter false
            if (e.categoryId == newCategoryId && e.catSure) return@filter false
            // Never overwrite another row explicitly confirmed by USER
            if (CatSource.fromString(e.catSource) == CatSource.USER) return@filter false

            val en = normalizePhrase(e.note)
            if (en.key == targetNorm.key) return@filter true
            if (targetNorm.tokens.isEmpty() || en.tokens.isEmpty()) return@filter false
            val inter = targetNorm.tokens.intersect(en.tokens).size
            val union = targetNorm.tokens.union(en.tokens).size
            union > 0 && (inter.toDouble() / union.toDouble()) >= 0.75
        }
    }

    /**
     * Builds a preview list for the explicit "Re-sort history" action.
     * Respects precedence strictly: USER and USER_RULE entries ALWAYS survive untouched.
     * Never modifies amounts, dates, or descriptions.
     */
    fun planHistoryResort(
        entries: List<Entry>,
        rules: Map<String, PhraseRule>
    ): List<ResortPreviewItem> {
        val confirmedHistory = entries.filter { e ->
            val src = CatSource.fromString(e.catSource)
            (src == CatSource.USER || src == CatSource.USER_RULE) && e.catSure && !e.categoryId.isNullOrBlank()
        }

        val out = mutableListOf<ResortPreviewItem>()
        for (e in entries) {
            if (e.type != "expense" && e.type != "split") continue
            if (e.note.isBlank()) continue
            val curSource = CatSource.fromString(e.catSource)
            // User choices MUST survive a re-run!
            if (curSource == CatSource.USER || curSource == CatSource.USER_RULE) continue

            val classified = classifyOffline(e.note, rules, confirmedHistory)
            if (classified.source == CatSource.PENDING_LLM) continue
            if (!canOverwrite(e.catSource, classified.source)) continue

            val curId = e.categoryId ?: findIdByDisplay(e.category, e.subcategory)
            if (curId == classified.categoryId && e.category == classified.group && e.subcategory == classified.sub && e.catSure == classified.sure) {
                continue
            }

            out.add(
                ResortPreviewItem(
                    entryId = e.id,
                    date = e.date,
                    amount = e.amount,
                    note = e.note,
                    oldCategoryId = curId,
                    oldLabel = "${e.category} · ${e.subcategory}",
                    newCategoryId = classified.categoryId,
                    newGroup = classified.group,
                    newSub = classified.sub,
                    newSource = classified.source,
                    newSure = classified.sure,
                    newTags = classified.tags,
                    isMixed = classified.isMixed
                )
            )
        }
        return out
    }
}
