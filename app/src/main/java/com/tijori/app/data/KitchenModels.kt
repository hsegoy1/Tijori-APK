package com.tijori.app.data

data class PreferenceRule(
    val id: String = "",
    val text: String = "",
    val updatedAt: String = todayIso()
)

data class KitchenProfile(
    val heightCm: Int = 170,
    val weightKg: Double = 75.0,
    val goal: String = "Lean solo eating & steady energy",
    val dailyKcalTarget: Int = 1800,
    val dailyProteinTarget: Int = 115,
    val dailyFiberTarget: Int = 28,
    val monthlyFoodBudgetRs: Double = KitchenDefaults.DEFAULT_MONTHLY_FOOD_BUDGET_RS,
    val householdSize: Int = 1,
    val allowedProteins: List<String> = listOf("Chicken", "Eggs", "Curd / Paneer", "Dal / Chana", "Sattu", "Soy Chunks", "Mutton (Weekend / Rare)"),
    val favoriteProteins: List<String> = listOf("Chicken", "Eggs"),
    val avoidedFoods: List<String> = listOf("Buff", "Pork", "Seafood / Fish"),
    val scheduleNote: String = KitchenDefaults.DEFAULT_SCHEDULE_NOTE,
    val tasteProfile: String = KitchenDefaults.DEFAULT_TASTE_PROFILE,
    val favoriteDishes: List<String> = KitchenDefaults.DEFAULT_FAVORITE_DISHES,
    val preferenceRules: List<PreferenceRule> = emptyList(),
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
    val kind: String = "DRY", // FREEZER | FRIDGE | DRY | SPICE | COUNTER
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
    val capacity: Int = 0, // Single-source-of-truth full capacity; 0 falls back to defaultQtyForItem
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
    val prepAhead: String = "",                  // Optional thaw/soak nudge
    val kcal: Int = 450,
    val proteinG: Int = 35,
    val carbsG: Int = 0,
    val fatG: Int = 0,
    val fiberG: Int = 0,
    val expiryRescue: String = "",
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val usesPantryNames: List<String> = emptyList()
)

data class SavedDish(
    val id: String = "",
    val title: String = "",
    val slot: String = "Dinner",
    val cookMinutes: Int = 15,
    val gearBadge: List<String> = emptyList(),
    val vesselsUsed: List<String> = emptyList(),
    val kcal: Int = 460,
    val proteinG: Int = 34,
    val rating: Int = 4, // 1..5 stars
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val usesPantryNames: List<String> = emptyList()
) {
    fun toMealSlotPlan(expiryRescue: String = "", prepAhead: String = ""): MealSlotPlan = MealSlotPlan(
        slot = slot,
        title = title,
        cookMinutes = cookMinutes,
        gear = gearBadge.joinToString(", "),
        gearBadge = KitchenEngine.sanitizeGearBadge(gearBadge),
        vesselsUsed = vesselsUsed,
        prepAhead = prepAhead,
        kcal = kcal,
        proteinG = proteinG,
        expiryRescue = expiryRescue,
        ingredients = ingredients,
        steps = steps,
        usesPantryNames = usesPantryNames
    )
}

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
    val carbsG: Int = 0,
    val fatG: Int = 0,
    val fiberG: Int = 0,
    val ateOutside: Boolean = false,
    val usesPantryNames: List<String> = emptyList()
)

data class KitchenPantryUpdate(
    val name: String = "",
    val action: String = "ADD_OR_RESTOCK", // ADD_OR_RESTOCK | SET_FILL | MARK_EMPTY
    val fillLevel: String = "FULL",
    val category: String = "",
    val zoneHint: String = "",
    val portions: Int = 0,
    val portionUnit: String = ""
)

data class KitchenChatAction(
    val id: String = "",
    val type: String = "", // LOG_MEAL | UPDATE_PANTRY | ADD_SHOP_ITEMS | SWAP_TONIGHT | SWAP_MEAL | SAVE_RULE
    val summary: String = "",
    val mealTitle: String = "",
    val mealSlot: String = "Dinner",
    val targetDate: String = "",
    val ruleText: String = "",
    val kcal: Int = 0,
    val proteinG: Int = 0,
    val carbsG: Int = 0,
    val fatG: Int = 0,
    val fiberG: Int = 0,
    val ateOutside: Boolean = false,
    val usesPantryNames: List<String> = emptyList(),
    val pantryUpdates: List<KitchenPantryUpdate> = emptyList(),
    val shopItems: List<ShopItem> = emptyList(),
    val swapIndex: Int = 0,
    val swapMeal: MealSlotPlan? = null
)

data class QueuedMealSnap(
    val id: String = "",
    val imagePath: String = "",
    val hint: String = "",
    val ateOutside: Boolean = false,
    val date: String = todayIso(),
    val status: String = "PENDING", // PENDING | SCANNING | READY | FAILED
    val errorMsg: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class CookTimerState(
    val key: String = "",
    val mealTitle: String = "",
    val stepLabel: String = "",
    val durationSec: Int = 0,
    val endAtElapsedMs: Long = 0L,
    val endAtWallMs: Long = 0L,
    val pausedRemainingSec: Int = 0,
    val isRunning: Boolean = false
)

data class KitchenChatMessage(
    val id: String = "",
    val role: String = "user", // user | assistant
    val text: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
    val hasAudio: Boolean = false,
    val imagePath: String = "",
    val imagePaths: List<String> = emptyList(),
    val actions: List<KitchenChatAction> = emptyList(),
    val appliedActionIds: List<String> = emptyList(),
    val modelUsed: String = ""
) {
    fun allImagePaths(): List<String> =
        (imagePaths + listOfNotNull(imagePath.takeIf { it.isNotBlank() })).filter { it.isNotBlank() }.distinct()
}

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
    val estPriceRs: Double = 0.0,
    val reason: String = "Low", // Low | Empty | Recipe | Manual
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
    val savedDishes: List<SavedDish> = KitchenDefaults.DEFAULT_SAVED_DISHES,
    val tonightOptions: List<MealSlotPlan> = emptyList(),
    val tonightOptionsDate: String = "",
    val widgetDishIndex: Int = 0,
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
    const val DEFAULT_MONTHLY_FOOD_BUDGET_RS = 9000.0
    val ZONE_KINDS = listOf("FREEZER", "FRIDGE", "DRY", "SPICE", "COUNTER")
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

    fun zoneKindLabel(kind: String): String = when (kind.uppercase()) {
        "FREEZER" -> "Freezer"
        "FRIDGE" -> "Fridge"
        "SPICE" -> "Spice"
        "COUNTER" -> "Counter"
        else -> "Dry"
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
        "Lives alone. Works 9 AM–6 PM, gets home around 7:00 PM and needs rest before cooking. Wakes ~6 AM; cold winter mornings (0–5 min, 1 mug or 1 bowl max). Lunch/khaja window is super slim; dinner is the main home-cooked meal (<20 min active work)."

    const val DEFAULT_TASTE_PROFILE =
        "Nepali daily comfort + high-protein twists. Prioritize chicken frequently, balanced with eggs, dal/chana, soy chunks, paneer, curd, sattu, and veggies. Mutton is Weekend / Rare only."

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
        "Air Fryer Garlic Toast / Sattu Litti",
        "Light Veg Burger (Air-Fried Tikki)",
        "Occasional Light Suji Haluwa"
    )

    val DEFAULT_SAVED_DISHES = listOf(
        SavedDish(
            id = "sd_af_chicken_sekuwa",
            title = "Air Fryer Chicken Sekuwa",
            slot = "Dinner",
            cookMinutes = 16,
            gearBadge = listOf("Air Fryer"),
            vesselsUsed = listOf("Air Fryer basket", "Mixing bowl"),
            kcal = 460,
            proteinG = 42,
            rating = 5,
            ingredients = listOf("1 solo pack chicken (~200g)", "1 tbsp thick curd", "1 tsp mustard oil", "ginger-garlic, besar, jeera, timbur, salt"),
            steps = listOf("Toss chicken with curd, mustard oil, and spices.", "Air fry 12 min at 190°C, shaking once halfway.", "Rest 2 min and serve with sliced onion or cucumber."),
            usesPantryNames = listOf("Chicken", "Curd", "Onion")
        ),
        SavedDish(
            id = "sd_nepali_chicken_curry",
            title = "Quick Nepali Chicken Curry + Rice",
            slot = "Dinner",
            cookMinutes = 20,
            gearBadge = listOf("Frying Pan", "Rice Cooker"),
            vesselsUsed = listOf("Frying pan / karai with lid", "Rice cooker pot"),
            kcal = 580,
            proteinG = 40,
            rating = 5,
            ingredients = listOf("1 solo pack chicken (~200g)", "1 rice-cooker cup rice", "1 onion & 1 tomato chopped", "1 tsp mustard oil, spices"),
            steps = listOf("Start rice in the Rice Cooker.", "Saute onion 3 min in oil, add spices & tomato 3 min.", "Add chicken, cover and simmer 12 min until cooked through."),
            usesPantryNames = listOf("Chicken", "Rice", "Onion", "Tomato")
        ),
        SavedDish(
            id = "sd_egg_bhurji_pulao",
            title = "Pulao + Egg Bhurji Gravy",
            slot = "Dinner",
            cookMinutes = 15,
            gearBadge = listOf("Frying Pan", "Rice Cooker"),
            vesselsUsed = listOf("Frying pan", "Rice cooker pot"),
            kcal = 540,
            proteinG = 28,
            rating = 5,
            ingredients = listOf("3 eggs", "1 rice-cooker cup rice", "1 tomato, 1 onion", "1 tsp oil, jeera, besar, salt"),
            steps = listOf("Cook rice in Rice Cooker.", "Saute onion and tomato 4 min with spices.", "Scramble 3 eggs in with a splash of water for gravy, simmer 3 min."),
            usesPantryNames = listOf("Eggs", "Rice", "Tomato", "Onion")
        ),
        SavedDish(
            id = "sd_curd_aloo_soyabean",
            title = "Curd Aloo Soyabean + Rice",
            slot = "Dinner",
            cookMinutes = 18,
            gearBadge = listOf("Karai", "Rice Cooker"),
            vesselsUsed = listOf("Karai with lid", "Rice cooker pot"),
            kcal = 530,
            proteinG = 30,
            rating = 4,
            ingredients = listOf("1 mutthi soy chunks (soaked)", "1 potato diced", "2 tbsp thick curd", "1 tsp oil, spices"),
            steps = listOf("Soak soy chunks in hot water 5 min, squeeze dry.", "Saute potato & soy chunks 6 min in oil and spices.", "Lower heat, stir in curd + splash water, simmer 6 min."),
            usesPantryNames = listOf("Soy", "Soya", "Potato", "Curd", "Rice")
        ),
        SavedDish(
            id = "sd_paneer_bhurji_pulao",
            title = "Besan-Curd Paneer Bhurji",
            slot = "Dinner",
            cookMinutes = 14,
            gearBadge = listOf("Frying Pan"),
            vesselsUsed = listOf("Frying pan", "Mixing bowl"),
            kcal = 470,
            proteinG = 29,
            rating = 5,
            ingredients = listOf("100g paneer crumbled", "1 tbsp curd + 1 tsp besan", "1 onion, 1 tomato", "1 tsp oil, besar, jeera"),
            steps = listOf("Saute onion & tomato 3 min.", "Stir in curd-besan paste and cook 2 min.", "Fold in crumbled paneer, cook 4 min until glossy."),
            usesPantryNames = listOf("Paneer", "Curd", "Onion", "Tomato", "Besan")
        ),
        SavedDish(
            id = "sd_af_aloo_gobhi",
            title = "Air-Fried Aloo Gobhi Matar + Dal",
            slot = "Dinner",
            cookMinutes = 18,
            gearBadge = listOf("Air Fryer", "Dekchi"),
            vesselsUsed = listOf("Air Fryer basket", "Dekchi (dal)"),
            kcal = 480,
            proteinG = 20,
            rating = 4,
            ingredients = listOf("1 potato, 1 fist cauliflower, 1 mutthi peas", "1 kachaura cooked/soaked dal", "1 tsp oil, besar, jeera"),
            steps = listOf("Toss veggies with oil & spices; air fry 14 min at 190°C.", "Warm or simmer dal 6 min with salt & turmeric.", "Serve hot together."),
            usesPantryNames = listOf("Potato", "Cauliflower", "Dal", "Peas")
        ),
        SavedDish(
            id = "sd_soya_paneer_stirfry",
            title = "Soya & Paneer Veggie Stir-Fry",
            slot = "Dinner",
            cookMinutes = 15,
            gearBadge = listOf("Frying Pan"),
            vesselsUsed = listOf("Frying pan"),
            kcal = 490,
            proteinG = 38,
            rating = 4,
            ingredients = listOf("1 mutthi soy chunks", "80g paneer", "1 mutthi veggies (carrot/beans/saag)", "1 tsp soy sauce, garlic"),
            steps = listOf("Soak soy chunks 5 min and squeeze dry.", "Toss garlic & veggies in hot pan 3 min.", "Add soy chunks, paneer, soy sauce; sear 5 min."),
            usesPantryNames = listOf("Soy", "Soya", "Paneer", "Carrot", "Saag")
        ),
        SavedDish(
            id = "sd_oats_omelette",
            title = "Oats Omelette",
            slot = "Lunch / Khaja",
            cookMinutes = 8,
            gearBadge = listOf("Frying Pan"),
            vesselsUsed = listOf("Frying pan", "Mixing bowl"),
            kcal = 360,
            proteinG = 22,
            rating = 4,
            ingredients = listOf("2 eggs", "3 tbsp rolled oats", "splash milk/water, chopped onion & chili"),
            steps = listOf("Whisk eggs, oats, salt, and onion together; rest 2 min.", "Pour onto greased pan, cook 3 min per side."),
            usesPantryNames = listOf("Eggs", "Oats", "Milk", "Onion")
        ),
        SavedDish(
            id = "sd_anda_paratha",
            title = "5-Min Liquid-Batter Anda Paratha",
            slot = "Lunch / Khaja",
            cookMinutes = 7,
            gearBadge = listOf("Tawa"),
            vesselsUsed = listOf("Tawa / Frying pan", "Mixing bowl"),
            kcal = 390,
            proteinG = 20,
            rating = 5,
            ingredients = listOf("2 eggs", "3 tbsp atta", "splash water, salt, onion, coriander"),
            steps = listOf("Whisk egg, atta, water & salt into a pourable batter.", "Cook on hot pan 3 min per side until golden."),
            usesPantryNames = listOf("Eggs", "Atta", "Onion")
        ),
        SavedDish(
            id = "sd_kala_chana_bowl",
            title = "Kala Chana Curry (Soaked)",
            slot = "Dinner",
            cookMinutes = 20,
            gearBadge = listOf("Pressure Cooker"),
            vesselsUsed = listOf("Pressure cooker", "Frying pan (tadka)"),
            kcal = 430,
            proteinG = 21,
            rating = 4,
            ingredients = listOf("1 mutthi soaked kala chana", "1 tomato, 1 onion", "1 tsp oil, spices"),
            steps = listOf("Pressure cook soaked chana 4 whistles (~15 min).", "Simmer with sautéed onion-tomato masala 4 min."),
            usesPantryNames = listOf("Chana", "Tomato", "Onion")
        ),
        SavedDish(
            id = "sd_omelette_chiura",
            title = "Masala Omelette + Chiura Dalmoth",
            slot = "Lunch / Khaja",
            cookMinutes = 7,
            gearBadge = listOf("Frying Pan"),
            vesselsUsed = listOf("Frying pan", "Plate"),
            kcal = 420,
            proteinG = 21,
            rating = 4,
            ingredients = listOf("3 eggs", "1 mutthi chiura + 1 spoon dalmoth", "1 small onion, chili, salt"),
            steps = listOf("Cook fluffy 3-egg masala omelette 4 min.", "Serve with crisp chiura & dalmoth mix."),
            usesPantryNames = listOf("Eggs", "Chiura", "Onion")
        ),
        SavedDish(
            id = "sd_egg_curd_sandwich",
            title = "Egg-Curd Toast Sandwich",
            slot = "Lunch / Khaja",
            cookMinutes = 8,
            gearBadge = listOf("Air Fryer"),
            vesselsUsed = listOf("Air Fryer / Tawa", "Bowl"),
            kcal = 380,
            proteinG = 22,
            rating = 4,
            ingredients = listOf("2 boiled eggs", "2 tbsp thick curd", "2 bread slices", "black pepper, salt"),
            steps = listOf("Mash boiled eggs with curd, pepper, and salt.", "Toast bread 4 min in Air Fryer or tawa and fill."),
            usesPantryNames = listOf("Eggs", "Curd", "Bread")
        ),
        SavedDish(
            id = "sd_af_chicken_eggs_plate",
            title = "15m Zero-Prep Chicken & Boiled Eggs",
            slot = "Dinner",
            cookMinutes = 15,
            gearBadge = listOf("Air Fryer", "Dekchi"),
            vesselsUsed = listOf("Air Fryer basket", "Small dekchi"),
            kcal = 450,
            proteinG = 46,
            rating = 4,
            ingredients = listOf("1 solo pack chicken (~200g)", "2 eggs", "salt, pepper, besar, lemon"),
            steps = listOf("Start boiling 2 eggs (10 min).", "Rub thawed chicken with spices; air fry 13 min at 190°C."),
            usesPantryNames = listOf("Chicken", "Eggs")
        ),
        SavedDish(
            id = "sd_noodle_soup_protein",
            title = "High-Protein Noodle Soup Upgrade",
            slot = "Dinner",
            cookMinutes = 12,
            gearBadge = listOf("Dekchi"),
            vesselsUsed = listOf("Dekchi / Saucepan"),
            kcal = 470,
            proteinG = 25,
            rating = 4,
            ingredients = listOf("1 pack noodles", "2 eggs", "1 mutthi saag/spinach + soy chunks"),
            steps = listOf("Boil water with soaked soy chunks & noodles 5 min.", "Crack 2 eggs directly into simmering broth, stir in saag 3 min."),
            usesPantryNames = listOf("Eggs", "Saag", "Soy", "Noodles")
        )
    )

    val DEFAULT_USUAL_MEALS = listOf(
        UsualMeal(id = "u_black_coffee", label = "Black Coffee", slot = "Morning", kcal = 5, proteinG = 0, usesPantryNames = listOf("Instant Coffee")),
        UsualMeal(id = "u_sattu_shake", label = "Mix Sattu Shake", slot = "Morning", kcal = 220, proteinG = 13, usesPantryNames = listOf("Mix Sattu")),
        UsualMeal(id = "u_canteen_chana", label = "Canteen Chana Aalu + 2x Omelette", slot = "Lunch / Khaja", kcal = 520, proteinG = 24, ateOutside = true),
        UsualMeal(id = "u_boiled_eggs", label = "2 Boiled Eggs", slot = "Morning", kcal = 155, proteinG = 13, usesPantryNames = listOf("Eggs")),
        UsualMeal(id = "u_chiya", label = "Chiya", slot = "Lunch / Khaja", kcal = 90, proteinG = 2, ateOutside = true)
    )

    fun defaultZones(): List<KitchenZone> = listOf(
        KitchenZone(id = "z_freezer", name = "Freezer", kind = "FREEZER"),
        KitchenZone(id = "z_fridge", name = "Fridge", kind = "FRIDGE"),
        KitchenZone(id = "z_upper", name = "Upper Shelf", kind = "DRY"),
        KitchenZone(id = "z_dabba", name = "Dabba Shelf", kind = "DRY"),
        KitchenZone(id = "z_spice", name = "Spice Rack", kind = "SPICE"),
        KitchenZone(id = "z_counter", name = "Countertop", kind = "COUNTER")
    )
}
