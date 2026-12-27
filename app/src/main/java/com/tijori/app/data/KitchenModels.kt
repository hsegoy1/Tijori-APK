package com.tijori.app.data

data class KitchenProfile(
    val heightCm: Int = 170,
    val weightKg: Double = 75.0,
    val goal: String = "Reduce lower belly / visceral fat while preserving lean muscle",
    val dailyKcalTarget: Int = 1800,
    val dailyProteinTarget: Int = 130,
    val dailyFiberTarget: Int = 28,
    val householdSize: Int = 1,
    val allowedProteins: List<String> = listOf("Chicken", "Mutton", "Eggs", "Curd / Paneer", "Dal / Chana", "Sattu", "Soy Chunks"),
    val favoriteProteins: List<String> = listOf("Chicken", "Eggs"),
    val avoidedFoods: List<String> = listOf("Buff", "Pork", "Seafood / Fish"),
    val scheduleNote: String = KitchenDefaults.DEFAULT_SCHEDULE_NOTE,
    val tasteProfile: String = KitchenDefaults.DEFAULT_TASTE_PROFILE,
    val favoriteDishes: List<String> = KitchenDefaults.DEFAULT_FAVORITE_DISHES,
    val equipment: List<String> = listOf("Air Fryer", "Frying Pan", "Steamer", "Rice Cooker", "Momo Maker", "Gas / Induction Stove"),
    val mappingCompleted: Boolean = false,
    val weightHistory: List<WeightEntry> = emptyList()
)

data class WeightEntry(
    val date: String = todayIso(),
    val weightKg: Double = 75.0
)

data class KitchenZone(
    val id: String = "",
    val name: String = "",
    val kind: String = "DRY", // FRIDGE | DRY | SPICE | COUNTER
    val photoPath: String = ""
)

/**
 * fillLevel: FULL (100%), THREE_QUARTER (75%), HALF (50%), LOW (25%), EMPTY (0%)
 */
data class PantryItem(
    val id: String = "",
    val zoneId: String = "",
    val name: String = "",
    val category: String = "Dry Dabba", // Produce | Meat & Eggs | Dry Dabba | Spice | Dairy & Other
    val fillLevel: String = "FULL",
    val estimatedPortions: Int = 4,
    val portionUnit: String = "servings",
    val isPerishable: Boolean = false,
    val addedDate: String = todayIso(),
    val freshDays: Int = 5,
    val dabbaSize: String = "Medium", // Small | Medium | Large | Packet
    val photoPath: String = "",
    val note: String = ""
)

data class EmptyDabba(
    val id: String = "",
    val zoneId: String = "",
    val size: String = "Medium", // Small | Medium | Large
    val label: String = "",
    val lastHeld: String = ""
)

data class KitchenUtensil(
    val id: String = "",
    val name: String = "",
    val kind: String = "COOKWARE", // COOKWARE | APPLIANCE | PREP_TOOL | SERVING
    val size: String = "Medium", // Small | Medium | Large | Standard
    val count: Int = 1,
    val zoneId: String = "",
    val note: String = ""
)

data class MealSlotPlan(
    val slot: String = "Dinner", // Morning | Lunch / Khaja | Dinner
    val title: String = "",
    val cookMinutes: Int = 15,
    val gear: String = "Air Fryer",
    val gearBadge: List<String> = emptyList(),   // Max 2 short tags shown on cards & widgets
    val vesselsUsed: List<String> = emptyList(), // Full vessel list shown ONLY inside Cook Mode
    val prepAhead: String = "",                  // Optional soak/thaw nudge
    val kcal: Int = 450,
    val proteinG: Int = 35,
    val carbsG: Int = 35,
    val fatG: Int = 14,
    val fiberG: Int = 7,
    val visceralFatWhy: String = "",
    val expiryRescue: String = "",
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val usesPantryNames: List<String> = emptyList()
)

data class DayMealPlan(
    val date: String = todayIso(),
    val dayLabel: String = "Today",
    val motivation: String = "",
    val meals: List<MealSlotPlan> = emptyList()
)

data class UpgradeRecipeIdea(
    val title: String = "",
    val slot: String = "Dinner",
    val cookMinutes: Int = 20,
    val gear: String = "Air Fryer",
    val gearBadge: List<String> = emptyList(),
    val kcal: Int = 480,
    val proteinG: Int = 40,
    val haveIngredients: List<String> = emptyList(),
    val missingIngredients: List<String> = emptyList(),
    val whyGood: String = "",
    val steps: List<String> = emptyList()
)

data class MealPlanBundle(
    val generatedAt: String = "",
    val startDate: String = todayIso(),
    val model: String = "",
    val coachNote: String = "",
    val days: List<DayMealPlan> = emptyList(),
    val upgradeIdeas: List<UpgradeRecipeIdea> = emptyList()
)

data class UsualMeal(
    val id: String = "",
    val label: String = "",
    val slot: String = "Morning",
    val kcal: Int = 100,
    val proteinG: Int = 5,
    val carbsG: Int = 10,
    val fatG: Int = 3,
    val fiberG: Int = 1,
    val ateOutside: Boolean = false
)

data class KitchenPantryUpdate(
    val name: String = "",
    val action: String = "ADD_OR_RESTOCK", // ADD_OR_RESTOCK | SET_FILL | MARK_EMPTY
    val fillLevel: String = "FULL",
    val category: String = "",
    val zoneHint: String = "",
    val portions: Int = 4
)

data class KitchenChatAction(
    val id: String = "",
    val type: String = "", // LOG_MEAL | UPDATE_PANTRY | ADD_SHOP_ITEMS | SWAP_MEAL
    val summary: String = "",
    val mealTitle: String = "",
    val mealSlot: String = "Dinner",
    val kcal: Int = 0,
    val proteinG: Int = 0,
    val carbsG: Int = 0,
    val fatG: Int = 0,
    val fiberG: Int = 0,
    val ateOutside: Boolean = false,
    val pantryUpdates: List<KitchenPantryUpdate> = emptyList(),
    val shopItems: List<ShopItem> = emptyList(),
    val swapMeal: MealSlotPlan? = null
)

data class KitchenChatMessage(
    val id: String = "",
    val role: String = "user", // user | assistant
    val text: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
    val hasAudio: Boolean = false,
    val imagePath: String = "",
    val actions: List<KitchenChatAction> = emptyList(),
    val appliedActionIds: List<String> = emptyList(),
    val modelUsed: String = ""
)

data class PlateDraft(
    val id: String = "",
    val entryId: String = "",
    val date: String = todayIso(),
    val title: String = "",
    val amountRs: Double = 0.0
)

data class GroceryRestockDraft(
    val id: String = "",
    val entryId: String = "",
    val date: String = todayIso(),
    val note: String = "",
    val amountRs: Double = 0.0,
    val candidateItems: List<String> = emptyList()
)

data class GroceryPriceRecord(
    val id: String = "",
    val itemName: String = "",
    val normalizedKey: String = "",
    val priceRs: Double = 0.0,
    val source: String = "manual", // receipt | shop | expense | manual
    val date: String = todayIso(),
    val category: String = "Produce"
)

data class MealLog(
    val id: String = "",
    val date: String = todayIso(),
    val slot: String = "Dinner",
    val title: String = "",
    val kcal: Int = 0,
    val proteinG: Int = 0,
    val carbsG: Int = 0,
    val fatG: Int = 0,
    val fiberG: Int = 0,
    val ateOutside: Boolean = false,
    val photoPath: String = "",
    val feedback: String = "",
    val deductedItems: List<String> = emptyList()
)

data class ShopItem(
    val id: String = "",
    val name: String = "",
    val category: String = "Produce", // Produce | Meat & Eggs | Dry Dabba | Dairy & Other
    val quantityHint: String = "1 pack",
    val reason: String = "Low", // Empty dabba | Low | Recipe | Manual
    val checked: Boolean = false,
    val targetZoneId: String = ""
)

data class KitchenStateBlob(
    val profile: KitchenProfile = KitchenProfile(),
    val zones: List<KitchenZone> = emptyList(),
    val items: List<PantryItem> = emptyList(),
    val emptyDabbas: List<EmptyDabba> = emptyList(),
    val utensils: List<KitchenUtensil> = emptyList(),
    val mealPlan: MealPlanBundle? = null,
    val mealLogs: List<MealLog> = emptyList(),
    val shopItems: List<ShopItem> = emptyList(),
    val priceHistory: List<GroceryPriceRecord> = emptyList(),
    val usualMeals: List<UsualMeal> = KitchenDefaults.DEFAULT_USUAL_MEALS,
    val chatHistory: List<KitchenChatMessage> = emptyList(),
    val lastFridgeCheckDate: String = "",
    val dismissedFridgeCheckDate: String = "",
    val updatedAt: String = ""
)

data class ScannedPantryItem(
    val name: String = "",
    val category: String = "Dry Dabba",
    val fillLevel: String = "FULL",
    val estimatedPortions: Int = 4,
    val portionUnit: String = "servings",
    val isPerishable: Boolean = false,
    val freshDays: Int = 5,
    val dabbaSize: String = "Medium",
    val isEmptyContainer: Boolean = false
)

data class PantryDeductionProposal(
    val pantryItemId: String = "",
    val pantryItemName: String = "",
    val currentFill: String = "HALF",
    val nextFill: String = "LOW",
    val portionsUsed: Int = 1,
    val selected: Boolean = true
)

data class MealPhotoAnalysis(
    val title: String = "",
    val slot: String = "Dinner",
    val kcal: Int = 0,
    val proteinG: Int = 0,
    val carbsG: Int = 0,
    val fatG: Int = 0,
    val fiberG: Int = 0,
    val feedback: String = "",
    val modelUsed: String = "",
    val deductions: List<PantryDeductionProposal> = emptyList()
)

object KitchenDefaults {
    val FILL_LEVELS = listOf("FULL", "THREE_QUARTER", "HALF", "LOW", "EMPTY")

    fun fillLabel(level: String): String = when (level) {
        "FULL" -> "Full"
        "THREE_QUARTER" -> "3/4"
        "HALF" -> "Half"
        "LOW" -> "Low"
        "EMPTY" -> "Empty"
        else -> level
    }

    fun fillFraction(level: String): Float = when (level) {
        "FULL" -> 1.0f
        "THREE_QUARTER" -> 0.75f
        "HALF" -> 0.50f
        "LOW" -> 0.25f
        else -> 0.0f
    }

    fun stepDownFill(level: String): String = when (level) {
        "FULL" -> "THREE_QUARTER"
        "THREE_QUARTER" -> "HALF"
        "HALF" -> "LOW"
        else -> "EMPTY"
    }

    val GEAR_CATALOG = listOf(
        "Air Fryer",
        "Frying Pan",
        "Steamer",
        "Rice Cooker",
        "Momo Maker",
        "Gas / Induction Stove",
        "Pressure Cooker",
        "Blender / Mixer",
        "Kettle"
    )

    val ITEM_CATEGORIES = listOf("Produce", "Meat & Eggs", "Dry Dabba", "Spice", "Dairy & Other")

    val UTENSIL_KINDS = listOf("COOKWARE", "APPLIANCE", "PREP_TOOL", "SERVING")

    val UTENSIL_SIZES = listOf("Small", "Medium", "Large", "Standard")

    val UTENSIL_STARTER_CATALOG = listOf(
        "Karai",
        "Frying Pan",
        "Pressure Cooker",
        "Dekchi / Saucepan",
        "Tawa",
        "Steamer",
        "Rice Cooker",
        "Air Fryer",
        "Momo Maker",
        "Kettle",
        "Blender / Mixer",
        "Knife & Board",
        "Mixing Bowl",
        "Strainer / Chalni"
    )

    fun utensilKindLabel(kind: String): String = when (kind) {
        "COOKWARE" -> "Cookware"
        "APPLIANCE" -> "Appliance"
        "PREP_TOOL" -> "Prep tool"
        "SERVING" -> "Serving"
        else -> kind
    }

    val STRICT_BANNED_FOODS = listOf("Buff", "Pork")

    const val DEFAULT_SCHEDULE_NOTE =
        "Lives alone. Works 9 AM–6 PM, gets home around 7:00 PM and needs rest before cooking. Wakes ~6 AM but winter mornings are cold/slow (0–5 min max). Lunch/khaja cooking window is super slim; dinner is the main home-cooked meal."

    const val DEFAULT_TASTE_PROFILE =
        "Nepali daily platter comfort + healthy high-protein twists, with occasional easy non-Nepali dishes. Prioritize chicken frequently, balanced with eggs, dal/chana, soy chunks, paneer, curd, sattu, and veggies."

    val DEFAULT_FAVORITE_DISHES = listOf(
        "Air Fryer Chicken / Sekuwa",
        "Nepali Chicken Curry",
        "Pulao + Egg Bhurji Gravy",
        "Pulao + Curd Aloo Soyabean",
        "Pulao + Besan-Curd Paneer Bhurji",
        "Pulao + Air-Fried Aloo Gobhi Matar",
        "Pulao + Kala Chana Curry",
        "High-Protein Soya & Paneer Veggie Stir-Fry",
        "Omelette + Chiura Dalmoth",
        "Aalu Jeera + Chiura Dalmoth",
        "Aalu Chana / Chana Bhuja",
        "5-Min Liquid-Batter Anda Paratha",
        "Oats Omelette",
        "High-Protein Chana/Paneer Salad",
        "Egg-Curd Toast Sandwich",
        "Folded Cheese-Tomato Omelette Toast",
        "5-Min Pan Egg-Bread Pizza",
        "Noodle Soup (High-Protein Upgrade)",
        "Fried Rice / Masala Pasta",
        "Nepali Tiffin Box Combos",
        "Air Fryer Garlic Toast / Sattu Litti",
        "Light Veg Burger (Air-Fried Tikki)",
        "Occasional Light Suji Haluwa"
    )

    val DEFAULT_USUAL_MEALS = listOf(
        UsualMeal(id = "u_black_coffee", label = "Black Coffee", slot = "Morning", kcal = 5, proteinG = 0, carbsG = 1, fatG = 0, fiberG = 0),
        UsualMeal(id = "u_sattu_shake", label = "Mix Sattu Shake", slot = "Morning", kcal = 220, proteinG = 13, carbsG = 32, fatG = 4, fiberG = 5),
        UsualMeal(id = "u_canteen_chana", label = "Canteen Chana Aalu + 2x Omelette", slot = "Lunch / Khaja", kcal = 520, proteinG = 24, carbsG = 46, fatG = 24, fiberG = 7, ateOutside = true),
        UsualMeal(id = "u_boiled_eggs", label = "2 Boiled Eggs", slot = "Morning", kcal = 155, proteinG = 13, carbsG = 1, fatG = 11, fiberG = 0),
        UsualMeal(id = "u_chiya", label = "Chiya", slot = "Lunch / Khaja", kcal = 90, proteinG = 2, carbsG = 14, fatG = 3, fiberG = 0, ateOutside = true)
    )

    fun defaultZones(): List<KitchenZone> = listOf(
        KitchenZone(id = "z_fridge", name = "Fridge", kind = "FRIDGE"),
        KitchenZone(id = "z_upper", name = "Upper Shelf", kind = "DRY"),
        KitchenZone(id = "z_dabba", name = "Dabba Shelf", kind = "DRY"),
        KitchenZone(id = "z_spice", name = "Spice Rack", kind = "SPICE"),
        KitchenZone(id = "z_counter", name = "Countertop", kind = "COUNTER")
    )
}
