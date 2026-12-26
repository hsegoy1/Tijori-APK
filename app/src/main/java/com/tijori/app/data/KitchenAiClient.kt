package com.tijori.app.data

import com.google.gson.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object KitchenAiClient {
    private val DEEP_CHEF_CHAIN = listOf(
        "gemini" to "gemini-helium",
        "gemini" to "gemini-4-hydrogen",
        "openrouter" to "nvidia/nemotron-3-ultra-550b-a55b:free",
        "openrouter" to "google/gemma-4-31b-it:free"
    )

    private val FAST_KITCHEN_VISION = listOf(
        "gemini" to "gemini-3.5-flash-lite",
        "gemini" to "gemini-3.1-flash-lite",
        "openrouter" to "google/gemma-4-31b-it:free"
    )

    /**
     * Scans a single dabba/grocery item OR a batch shelf photo of 4-6 items in one shot.
     * Uses fast gemini-3.5-flash-lite via Kitchen API keys so Hydrogen stays reserved for meal planning.
     */
    fun scanPantryPhoto(imagePath: String, zoneName: String): List<ScannedPantryItem> {
        val b64 = AiClient.compressReceiptToBase64(imagePath, maxSide = 1280, quality = 82)
        val prompt = """
            You are mapping kitchen inventory for a solo professional living in Kathmandu, Nepal (no kitchen weighing scale).
            Zone being mapped: "$zoneName".
            Inspect the photo carefully. It may show ONE container/item OR MULTIPLE dabbas/items lined up on a shelf or inside a fridge.
            Also detect any visibly EMPTY dabbas/containers!

            Respond ONLY with valid JSON (no markdown):
            {
              "items": [
                {
                  "name": "Concise item name (e.g. Sattu, Masoor Dal, Eggs, Rayo ko Saag, Chicken Breast, Empty Medium Dabba)",
                  "category": "Produce|Meat & Eggs|Dry Dabba|Spice|Dairy & Other",
                  "fillLevel": "FULL|THREE_QUARTER|HALF|LOW|EMPTY",
                  "estimatedPortions": 5,
                  "portionUnit": "servings|eggs|meals|days",
                  "isPerishable": false,
                  "freshDays": 5,
                  "dabbaSize": "Small|Medium|Large|Packet",
                  "isEmptyContainer": false
                }
              ]
            }
            Rules:
            - Estimate solo-person portions realistically visually (e.g. half jar of sattu = 6 servings; 6 eggs = 6 eggs; 1 bunch saag = 2 servings).
            - Mark produce, meat, eggs, curd, paneer, cooked leftovers as isPerishable=true with realistic fridge freshDays (2-7).
            - If a container is empty, set fillLevel="EMPTY" and isEmptyContainer=true with its dabbaSize.
            - Never invent items not visible in the image.
        """.trimIndent()

        var lastErr = "Vision model busy — try again"
        for ((provider, model) in FAST_KITCHEN_VISION) {
            try {
                val (raw, diag) = AiClient.callKitchenModel(
                    provider = provider,
                    model = model,
                    systemText = "You identify kitchen food items, visual fill levels, solo portions, and empty containers into strict JSON.",
                    userText = prompt,
                    imageB64 = b64,
                    expectJson = true,
                    maxTokens = 2500
                )
                if (raw.isNullOrBlank()) { lastErr = diag; continue }
                val obj = AiClient.parseJsonObjectShared(raw) ?: continue
                val arr = obj.getAsJsonArray("items") ?: continue
                val out = arr.mapNotNull { el ->
                    val o = el.asJsonObject
                    val nm = o.get("name")?.asString?.trim().orEmpty()
                    if (nm.isBlank()) return@mapNotNull null
                    val rawFill = o.get("fillLevel")?.asString?.uppercase(Locale.US) ?: "FULL"
                    val fill = if (rawFill in KitchenDefaults.FILL_LEVELS) rawFill else "HALF"
                    val rawCat = o.get("category")?.asString?.trim().orEmpty()
                    val cat = if (rawCat in KitchenDefaults.ITEM_CATEGORIES) rawCat else "Dry Dabba"
                    val isEmpty = try { o.get("isEmptyContainer")?.asBoolean == true } catch (ignored: Exception) { false }
                    ScannedPantryItem(
                        name = nm,
                        category = cat,
                        fillLevel = if (isEmpty) "EMPTY" else fill,
                        estimatedPortions = (o.get("estimatedPortions")?.asInt ?: 4).coerceIn(0, 60),
                        portionUnit = o.get("portionUnit")?.asString?.trim().orEmpty().ifBlank { "servings" },
                        isPerishable = try { o.get("isPerishable")?.asBoolean == true } catch (ignored: Exception) { false },
                        freshDays = (o.get("freshDays")?.asInt ?: 5).coerceIn(1, 30),
                        dabbaSize = o.get("dabbaSize")?.asString?.trim().orEmpty().ifBlank { "Medium" },
                        isEmptyContainer = isEmpty || fill == "EMPTY"
                    )
                }
                if (out.isNotEmpty()) return out
            } catch (e: Exception) {
                lastErr = e.message ?: "Scan error"
            }
        }
        throw RuntimeException(lastErr)
    }

    /**
     * Generates a 4-DAY ROLLING SOLO MEAL PLAN (offline backup!) + 1-2 buy Upgrade Ideas
     * using gemini-4-hydrogen (HIGH, 65k output) via dedicated Kitchen API keys.
     */
    fun generateFourDayMealPlan(
        profile: KitchenProfile,
        zones: List<KitchenZone>,
        items: List<PantryItem>,
        emptyDabbas: List<EmptyDabba>,
        recentMeals: List<MealLog>,
        utensils: List<KitchenUtensil> = emptyList()
    ): MealPlanBundle {
        val today = LocalDate.now()
        val zoneNameById = zones.associate { it.id to it.name }
        val activeItems = items.filter { it.fillLevel != "EMPTY" }

        val pantryLines = activeItems.joinToString("\n") { it ->
            val zName = zoneNameById[it.zoneId] ?: "Kitchen"
            val ageDays = try {
                java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(it.addedDate), today)
            } catch (ignored: Exception) { 0L }
            val perishTag = if (it.isPerishable) "PERISHABLE(day ${ageDays}/${it.freshDays})" else "shelf-stable"
            "${it.name}|${it.category}|zone:$zName|fill:${it.fillLevel}|~${it.estimatedPortions} ${it.portionUnit}|$perishTag"
        }.ifBlank { "(Pantry not mapped yet — suggest starter Nepali high-protein solo groceries)" }

        val emptyLines = emptyDabbas.groupBy { it.size }.entries.joinToString(", ") { (sz, l) -> "${l.size}x $sz" }.ifBlank { "none" }
        val recentLines = recentMeals.take(8).joinToString("; ") { "${it.date} ${it.slot}: ${it.title} (${it.kcal}kcal, ${it.proteinG}g P)" }.ifBlank { "none" }

        val gearAndVadaLines = buildList {
            if (profile.equipment.isNotEmpty()) {
                add("Appliances / Equipment: ${profile.equipment.joinToString(", ")}")
            }
            if (utensils.isNotEmpty()) {
                utensils.forEach { u ->
                    val zoneTag = zoneNameById[u.zoneId]?.let { ", in $it" }.orEmpty()
                    val noteTag = u.note.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()
                    add("${u.name} (${u.size} x${u.count}, ${u.kind}$zoneTag$noteTag)")
                }
            }
        }.joinToString("\n").ifBlank { profile.equipment.joinToString(", ").ifBlank { "Standard stovetop pan" } }

        val next4Dates = (0..3).map { offset ->
            val d = today.plusDays(offset.toLong())
            val lbl = when (offset) {
                0 -> "Today"
                1 -> "Tomorrow"
                else -> d.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.US))
            }
            "${d}|$lbl"
        }.joinToString(", ")

        val systemInstruction = """
            You are Tijori Chef — a sharp, motivating Nepali solo nutritionist & personal chef in Kathmandu.
            USER PROFILE:
            - Male, ${profile.heightCm} cm, ${profile.weightKg} kg, living ALONE, works 9 AM–6 PM (home after 7:30 PM).
            - Primary goal: ${profile.goal}.
            - Daily targets: ~${profile.dailyKcalTarget} kcal, ~${profile.dailyProteinTarget}g protein, ~${profile.dailyFiberTarget}g fiber.
            - STRICT DIETARY RULES: Allowed meats/proteins: ${profile.allowedProteins.joinToString(", ")}. NEVER include: ${profile.avoidedFoods.joinToString(", ")}.
            - STRICT VADA & GEAR RULES:
              1. ONLY use appliances and vada (cookware/utensils) listed in <available_vada_and_gear>. Never assume an oven, pressure cooker, blender, or extra pans if not listed.
              2. Actively ADAPT recipe techniques to match available vada (e.g. no pressure cooker -> use soaked pan/rice-cooker method for dal/chana; no blender -> finely chopped/grated aromatics; limited pans -> pair Air Fryer + 1 pan/karai cleanly instead of 3 simultaneous vessels).
              3. Mention the EXACT vessel(s) in both the "gear" field and "steps" so cooking after 7:30 PM is frictionless.

            COOKING PHILOSOPHY:
            1. NO KITCHEN SCALE — express ingredient quantities in Nepali solo visual terms (e.g. "1 fist chicken", "2 eggs", "1 katori dal", "2 tbsp sattu", "1 handful saag").
            2. DO NOT make every dinner a boring 1-pot dish! Rotate techniques across your available gear & vada: crispy Air Fryer mains, pan-seared stir-fries, Steamer combos, separate protein + saag/curd side plates, quick 15–20 min post-7:30 PM dinners.
            3. PRIORITIZE PERISHABLES close to expiring first (mention them in expiryRescue).
            4. Keep every day's 3 slots realistic for his real schedule:
               - "Morning": quick 5–10 min high-protein fuel (or black coffee + protein add-on)
               - "Lunch / Khaja": smart office/canteen or quick packable high-protein choice that protects his deficit
               - "Dinner": satisfying, appetizing, low-oil, high-protein home meal cooked after 7:30 PM (15–25 min max)
            5. Output ONLY valid JSON (no markdown fences).
        """.trimIndent()

        val userPrompt = """
            Build a 4-DAY ROLLING MEAL PLAN (serves as offline backup if AI doesn't run tomorrow!) for dates: $next4Dates.
            Also include 3 motivating "upgradeIdeas" (recipes where he already owns most items and only needs 1–2 small buys from Kathmandu bazaar/Bhatbhateni).

            <available_vada_and_gear>
            $gearAndVadaLines
            </available_vada_and_gear>
            <pantry_inventory>
            $pantryLines
            </pantry_inventory>
            <empty_dabbas>$emptyLines</empty_dabbas>
            <recent_meals_logged>$recentLines</recent_meals_logged>

            Respond ONLY with valid JSON:
            {
              "coachNote": "1 sharp motivating sentence tailored to his 75kg visceral fat goal and current pantry",
              "days": [
                {
                  "date": "YYYY-MM-DD",
                  "dayLabel": "Today",
                  "motivation": "short 1-line daily nudge",
                  "meals": [
                    {
                      "slot": "Morning|Lunch / Khaja|Dinner",
                      "title": "Appetizing dish name",
                      "cookMinutes": 15,
                      "gear": "Air Fryer|Frying Pan|Steamer|Rice Cooker|Momo Maker|No Cook",
                      "kcal": 460,
                      "proteinG": 42,
                      "carbsG": 34,
                      "fatG": 14,
                      "fiberG": 7,
                      "visceralFatWhy": "1 concise sentence why this fights belly fat",
                      "expiryRescue": "item rescued if perishable, else empty string",
                      "ingredients": ["1 fist chicken breast (~150g)", "1 handful rayo ko saag", "1 tsp mustard oil"],
                      "steps": ["Step 1...", "Step 2...", "Step 3..."],
                      "usesPantryNames": ["Chicken Breast", "Rayo ko Saag"]
                    }
                  ]
                }
              ],
              "upgradeIdeas": [
                {
                  "title": "Recipe title",
                  "slot": "Dinner",
                  "cookMinutes": 18,
                  "gear": "Air Fryer",
                  "kcal": 490,
                  "proteinG": 44,
                  "haveIngredients": ["Curd", "Spices"],
                  "missingIngredients": ["Chicken Breast (500g)", "Broccoli"],
                  "whyGood": "1 line why worth buying",
                  "steps": ["Step 1...", "Step 2..."]
                }
              ]
            }
        """.trimIndent()

        var lastErr = "All Kitchen AI models busy — cached plan remains active"
        val trace = mutableListOf<String>()
        for ((provider, model) in DEEP_CHEF_CHAIN) {
            try {
                val thinkLvl = if (provider == "gemini" && AiModelRouter.supportsThinkingConfig(model)) "HIGH" else null
                val maxTok = if (provider == "gemini") 65536 else 8192
                val (raw, diag) = AiClient.callKitchenModel(
                    provider = provider,
                    model = model,
                    systemText = systemInstruction,
                    userText = userPrompt,
                    imageB64 = null,
                    expectJson = true,
                    maxTokens = maxTok,
                    thinkingLevel = thinkLvl
                )
                if (raw.isNullOrBlank()) {
                    trace.add("$model: $diag")
                    lastErr = diag
                    continue
                }
                val r = AiClient.parseJsonObjectShared(raw)
                if (r == null) {
                    trace.add("$model: invalid JSON ($diag)")
                    continue
                }
                val label = model.substringAfterLast("/").removeSuffix(":free")
                AiClient.lastKitchenDiagnostic = AiModelRouter.formatDiagnostic(label, AiModelRouter.PRIMARY_ANALYST_MODEL, thinkLvl, trace)

                val daysList = r.getAsJsonArray("days")?.mapNotNull { del ->
                    val dObj = del.asJsonObject
                    val meals = dObj.getAsJsonArray("meals")?.mapNotNull { mel ->
                        val m = mel.asJsonObject
                        val title = m.get("title")?.asString?.trim().orEmpty()
                        if (title.isBlank()) return@mapNotNull null
                        MealSlotPlan(
                            slot = m.get("slot")?.asString?.trim().orEmpty().ifBlank { "Dinner" },
                            title = title,
                            cookMinutes = (m.get("cookMinutes")?.asInt ?: 15).coerceIn(1, 90),
                            gear = m.get("gear")?.asString?.trim().orEmpty().ifBlank { "Frying Pan" },
                            kcal = (m.get("kcal")?.asInt ?: 450).coerceIn(50, 1500),
                            proteinG = (m.get("proteinG")?.asInt ?: 30).coerceIn(0, 150),
                            carbsG = (m.get("carbsG")?.asInt ?: 35).coerceIn(0, 200),
                            fatG = (m.get("fatG")?.asInt ?: 14).coerceIn(0, 100),
                            fiberG = (m.get("fiberG")?.asInt ?: 6).coerceIn(0, 50),
                            visceralFatWhy = m.get("visceralFatWhy")?.asString?.trim().orEmpty(),
                            expiryRescue = m.get("expiryRescue")?.asString?.trim().orEmpty(),
                            ingredients = readStrList(m, "ingredients"),
                            steps = readStrList(m, "steps"),
                            usesPantryNames = readStrList(m, "usesPantryNames")
                        )
                    }.orEmpty()
                    if (meals.isEmpty()) return@mapNotNull null
                    DayMealPlan(
                        date = dObj.get("date")?.asString?.trim().orEmpty().ifBlank { today.toString() },
                        dayLabel = dObj.get("dayLabel")?.asString?.trim().orEmpty().ifBlank { "Day" },
                        motivation = dObj.get("motivation")?.asString?.trim().orEmpty(),
                        meals = meals
                    )
                }.orEmpty()

                if (daysList.isEmpty()) {
                    trace.add("$model: empty days")
                    continue
                }

                val upgrades = r.getAsJsonArray("upgradeIdeas")?.mapNotNull { uel ->
                    val u = uel.asJsonObject
                    val title = u.get("title")?.asString?.trim().orEmpty()
                    if (title.isBlank()) return@mapNotNull null
                    UpgradeRecipeIdea(
                        title = title,
                        slot = u.get("slot")?.asString?.trim().orEmpty().ifBlank { "Dinner" },
                        cookMinutes = (u.get("cookMinutes")?.asInt ?: 20).coerceIn(5, 90),
                        gear = u.get("gear")?.asString?.trim().orEmpty().ifBlank { "Air Fryer" },
                        kcal = (u.get("kcal")?.asInt ?: 480).coerceIn(100, 1500),
                        proteinG = (u.get("proteinG")?.asInt ?: 38).coerceIn(0, 150),
                        haveIngredients = readStrList(u, "haveIngredients"),
                        missingIngredients = readStrList(u, "missingIngredients"),
                        whyGood = u.get("whyGood")?.asString?.trim().orEmpty(),
                        steps = readStrList(u, "steps")
                    )
                }.orEmpty()

                return MealPlanBundle(
                    generatedAt = Instant.now().toString(),
                    startDate = today.toString(),
                    model = label,
                    coachNote = r.get("coachNote")?.asString?.trim().orEmpty(),
                    days = daysList,
                    upgradeIdeas = upgrades
                )
            } catch (e: Exception) {
                val msg = e.message ?: "Chef AI error"
                trace.add("$model: $msg")
                lastErr = msg
            }
        }
        AiClient.lastKitchenDiagnostic = trace.joinToString(" | ").take(240)
        throw RuntimeException(lastErr)
    }

    /**
     * Analyzes a cooked meal photo OR text description -> estimates calories & macros AND proposes exact pantry deductions!
     */
    fun analyzeMealPlate(
        imagePath: String?,
        mealHint: String,
        ateOutside: Boolean,
        pantryItems: List<PantryItem>
    ): MealPhotoAnalysis {
        val b64 = if (!imagePath.isNullOrBlank()) AiClient.compressReceiptToBase64(imagePath, maxSide = 1024, quality = 80) else null
        val activePantry = pantryItems.filter { it.fillLevel != "EMPTY" }
        val pantryRef = if (ateOutside || activePantry.isEmpty()) "(Ate outside — do not deduct pantry)"
        else activePantry.joinToString("\n") { "${it.id}|${it.name}|fill:${it.fillLevel}|~${it.estimatedPortions} ${it.portionUnit}" }

        val prompt = """
            Estimate nutrition for a solo Nepali meal for a 170cm 75kg man cutting visceral/lower-belly fat.
            User note / dish hint: "${mealHint.ifBlank { "See photo" }}".
            Ate outside (restaurant/canteen): $ateOutside.

            CURRENT HOME PANTRY (only propose deductions if ateOutside=false and item clearly used):
            $pantryRef

            Respond ONLY with valid JSON (no markdown):
            {
              "title": "Short meal title (e.g. Air-Fried Chicken & Rayo ko Saag)",
              "slot": "Morning|Lunch / Khaja|Dinner",
              "kcal": 480,
              "proteinG": 42,
              "carbsG": 30,
              "fatG": 16,
              "fiberG": 6,
              "feedback": "1 concise encouraging/honest sentence on protein, oil & visceral fat impact",
              "deductions": [
                {"pantryItemId": "exact_id_from_list", "pantryItemName": "Name", "portionsUsed": 1, "nextFill": "FULL|THREE_QUARTER|HALF|LOW|EMPTY"}
              ]
            }
            Rules:
            - Be realistic with Nepali restaurant/canteen oil & calories (e.g. momo/chowmein/biryani have higher oil/carbs).
            - If ateOutside=true, return "deductions": [].
            - Only use exact pantryItemId values from CURRENT HOME PANTRY.
        """.trimIndent()

        var lastErr = "Meal analyzer busy — try again"
        for ((provider, model) in FAST_KITCHEN_VISION) {
            try {
                val (raw, diag) = AiClient.callKitchenModel(
                    provider = provider,
                    model = model,
                    systemText = "You accurately estimate Nepali meal calories, protein, macros, and home pantry usage in strict JSON.",
                    userText = prompt,
                    imageB64 = b64,
                    expectJson = true,
                    maxTokens = 1800
                )
                if (raw.isNullOrBlank()) { lastErr = diag; continue }
                val o = AiClient.parseJsonObjectShared(raw) ?: continue
                val byId = activePantry.associateBy { it.id }
                val deds = if (ateOutside) emptyList() else {
                    o.getAsJsonArray("deductions")?.mapNotNull { del ->
                        val d = del.asJsonObject
                        val pid = d.get("pantryItemId")?.asString?.trim().orEmpty()
                        val matched = byId[pid] ?: activePantry.firstOrNull {
                            it.name.equals(d.get("pantryItemName")?.asString?.trim(), ignoreCase = true)
                        } ?: return@mapNotNull null
                        val rawNext = d.get("nextFill")?.asString?.uppercase(Locale.US) ?: KitchenDefaults.stepDownFill(matched.fillLevel)
                        val nextFill = if (rawNext in KitchenDefaults.FILL_LEVELS) rawNext else KitchenDefaults.stepDownFill(matched.fillLevel)
                        PantryDeductionProposal(
                            pantryItemId = matched.id,
                            pantryItemName = matched.name,
                            currentFill = matched.fillLevel,
                            nextFill = nextFill,
                            portionsUsed = (d.get("portionsUsed")?.asInt ?: 1).coerceIn(1, 10),
                            selected = true
                        )
                    }.orEmpty()
                }
                return MealPhotoAnalysis(
                    title = o.get("title")?.asString?.trim().orEmpty().ifBlank { mealHint.ifBlank { "Logged Meal" } },
                    slot = o.get("slot")?.asString?.trim().orEmpty().ifBlank { defaultSlotForClock() },
                    kcal = (o.get("kcal")?.asInt ?: 400).coerceIn(10, 2500),
                    proteinG = (o.get("proteinG")?.asInt ?: 20).coerceIn(0, 180),
                    carbsG = (o.get("carbsG")?.asInt ?: 35).coerceIn(0, 300),
                    fatG = (o.get("fatG")?.asInt ?: 14).coerceIn(0, 150),
                    fiberG = (o.get("fiberG")?.asInt ?: 5).coerceIn(0, 60),
                    feedback = o.get("feedback")?.asString?.trim().orEmpty(),
                    modelUsed = model.substringAfterLast("/").removeSuffix(":free"),
                    deductions = deds
                )
            } catch (e: Exception) {
                lastErr = e.message ?: "Meal analysis error"
            }
        }
        throw RuntimeException(lastErr)
    }

    fun defaultSlotForClock(): String {
        val h = java.time.LocalTime.now().hour
        return when {
            h < 11 -> "Morning"
            h < 17 -> "Lunch / Khaja"
            else -> "Dinner"
        }
    }

    private fun readStrList(o: JsonObject, key: String): List<String> {
        return o.getAsJsonArray(key)?.mapNotNull {
            try { it.asString.trim().takeIf { s -> s.isNotBlank() } } catch (ignored: Exception) { null }
        }.orEmpty()
    }
}
