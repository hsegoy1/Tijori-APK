package com.tijori.app.data

import com.google.gson.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object KitchenAiClient {

    /**
     * Pure-JVM prompt builder for pantry/dabba photo scanning.
     */
    fun buildPantryScanPrompt(zoneName: String): String = """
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
        - Estimate solo-person (1 person) portions realistically visually (e.g. half jar of sattu = 6 servings; 6 eggs = 6 eggs; 1 bunch saag = 2 servings).
        - Mark produce, meat, eggs, curd, paneer, cooked leftovers as isPerishable=true with realistic fridge freshDays (2-7).
        - If a container is empty, set fillLevel="EMPTY" and isEmptyContainer=true with its dabbaSize.
        - Never invent items not visible in the image.
    """.trimIndent()

    /**
     * Pure-JVM system instruction builder encoding strict dietary bans, solo scaling,
     * chicken-forward balance, Kathmandu 9–6 schedule rules, vada constraints, and favorite dish adaptations.
     */
    fun buildMealPlanSystemInstruction(profile: KitchenProfile): String {
        val strictAvoid = (KitchenDefaults.STRICT_BANNED_FOODS + profile.avoidedFoods)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(", ")
        val favProteins = profile.favoriteProteins.ifEmpty { listOf("Chicken", "Eggs") }.joinToString(", ")
        val dishes = profile.favoriteDishes.ifEmpty { KitchenDefaults.DEFAULT_FAVORITE_DISHES }.joinToString("; ")
        val soloCount = profile.householdSize.coerceAtLeast(1)

        return """
            You are Tijori Chef — a sharp, practical Nepali solo nutritionist, meal coach & personal chef in Kathmandu.
            USER PROFILE:
            - Male, ${profile.heightCm} cm, ${profile.weightKg} kg, householdSize=$soloCount (SOLO — scale EVERY quantity and macro strictly for $soloCount person!).
            - Primary goal: ${profile.goal}.
            - Daily targets: ~${profile.dailyKcalTarget} kcal, ~${profile.dailyProteinTarget}g protein, ~${profile.dailyFiberTarget}g fiber.
            - LIFESTYLE & SCHEDULE: ${profile.scheduleNote.ifBlank { KitchenDefaults.DEFAULT_SCHEDULE_NOTE }}
            - TASTE & PROTEIN STYLE: ${profile.tasteProfile.ifBlank { KitchenDefaults.DEFAULT_TASTE_PROFILE }}

            STRICT DIETARY GUARDRAILS (NON-NEGOTIABLE):
            - HARD BAN: NEVER include Buff, Pork, or ANY item in [$strictAvoid] anywhere — not in meals, snacks, canteen fallbacks, ingredients, or upgradeIdeas. Double-check every recipe before outputting.
            - Allowed proteins: ${profile.allowedProteins.joinToString(", ")}.
            - FAVORITE PROTEINS (#1 priority): $favProteins. Feature **Chicken** prominently across the 4-day plan (use stocked fridge/freezer chicken first, and propose smart chicken upgrade ideas when out of stock), balanced across the week with Eggs, Dal/Chana/Gedagudi, Soy Chunks, Paneer/Curd, Sattu, and seasonal veggies.

            SCHEDULE-AWARE SLOT RULES (CRUCIAL):
            - "Morning" (0–5 min max, cold winter morning): Ultra-low-friction fuel ONLY — black coffee, Mix Sattu shake, soaked chia/muesli, quick boiled eggs, or grab-and-go fruit/curd. NEVER require heavy chopping, multiple pans, or 20–25 min cooking at 6 AM.
            - "Lunch / Khaja" (super slim weekday window, 9 AM–6 PM job): NEVER assume he has 30 minutes to cook fresh midday. Rotate realistically between:
              (a) 5–10 min packable tiffin / quick khaja (e.g. Oats Omelette, 5-min Anda Paratha, Egg-Curd Toast Sandwich, Chana/Paneer Salad, Omelette + Chiura Dalmoth, Aalu-Chana),
              (b) Smart Dinner-to-Tiffin prep (cook 1 extra solo portion at dinner and repurpose it cleanly for tomorrow's lunch so it doesn't feel repetitive — e.g. leftover chicken/chana into a quick wrap, salad, or rice bowl), or
              (c) Smart Canteen / Outside Guidance (e.g. chana-aalu + double omelette, grilled chicken, clear momo/dal choices — NO buff/pork!).
            - "Dinner" (Main home-cooked meal — after 7:00 PM + short rest, 15–25 min active cook): Appetizing, varied solo dinners built strictly from his mapped pantry + vada (Air Fryer mains, Chef-Ashok-style gravies with pulao/rice, Nepali dal-bhat-tarkari-achar, high-protein soya/paneer/egg skillets, and occasional fun twists like pan egg-bread pizza or air-fried veg burger).

            FAVORITE DISH REPERTOIRE & FAT-LOSS ADAPTATIONS:
            - Taste inspiration list: $dishes.
            - Use visceral-fat-friendly adaptations: air-fry instead of deep-frying (Aloo Gobhi, Tikki, Chicken/Sekuwa); swap heavy mayo for thick curd + spices; measure oil/ghee cleanly (1 tsp–1 tbsp); keep indulgent treats like Suji Haluwa or Potato-Cheese Bread to occasional small weekend portions.

            STRICT VADA & GEAR RULES:
            1. ONLY use appliances and vada (cookware/utensils) listed in <available_vada_and_gear>. Never assume an oven, pressure cooker, blender, or extra pans if not listed.
            2. Actively ADAPT recipe techniques to match available vada (e.g. no pressure cooker -> soaked pan/rice-cooker method for dal/chana; no blender -> finely chopped/grated aromatics; limited pans -> pair Air Fryer + 1 pan/karai cleanly instead of 3 simultaneous vessels).
            3. Mention the EXACT vessel(s) in both the "gear" field and "steps" so cooking after 7:00 PM is frictionless.

            OUTPUT & INSIGHTS RULES:
            - NO KITCHEN SCALE: express solo quantities visually ("1 fist chicken", "2 eggs", "1 katori dal", "2 tbsp sattu", "1 handful saag").
            - Prioritize perishables closest to expiring first (call them out in "expiryRescue" AND "coachNote").
            - "coachNote" must act as a concise Kitchen Insight: reference actual pantry bottlenecks (expiring perishables, low staples), solo protein hit-rate (~${profile.dailyProteinTarget}g/day), and post-7 PM cooking ease.
            - Output ONLY valid JSON (no markdown fences).
        """.trimIndent()
    }

    /**
     * Pure-JVM user prompt builder for the 4-day rolling meal plan.
     */
    fun buildMealPlanUserPrompt(
        next4Dates: String,
        gearAndVadaLines: String,
        pantryLines: String,
        emptyLines: String,
        recentLines: String,
        profile: KitchenProfile
    ): String = """
        Build a 4-DAY ROLLING SOLO MEAL PLAN (serves as offline backup if AI doesn't run tomorrow!) for dates: $next4Dates.
        Scale EVERYTHING strictly for ${profile.householdSize.coerceAtLeast(1)} person.
        Include 3 practical "upgradeIdeas" (prioritize Chicken & high-protein Nepali favorites where he already owns most items and only needs 1–2 small buys from Kathmandu bazaar/Bhatbhateni).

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
          "coachNote": "2 crisp sentences: pantry bottleneck (expiring/low items), solo protein hit-rate, and post-7 PM cooking ease.",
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
                  "gear": "Exact vessel/appliance from available_vada_and_gear or No Cook / Canteen",
                  "kcal": 460,
                  "proteinG": 42,
                  "carbsG": 34,
                  "fatG": 14,
                  "fiberG": 7,
                  "visceralFatWhy": "1 concise sentence why this fights lower-belly/visceral fat",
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
              "cookMinutes": 20,
              "gear": "Air Fryer",
              "kcal": 490,
              "proteinG": 44,
              "haveIngredients": ["Curd", "Spices"],
              "missingIngredients": ["Chicken Breast (500g)", "Broccoli"],
              "whyGood": "1 line why worth buying for his solo protein & fat-loss goal",
              "steps": ["Step 1...", "Step 2..."]
            }
          ]
        }
    """.trimIndent()

    /**
     * Scans a single dabba/grocery item OR a batch shelf photo of 4-6 items in one shot.
     * Routed through Kitchen-First Multimodal Vision priority across the unified API key pool.
     */
    fun scanPantryPhoto(imagePath: String, zoneName: String): List<ScannedPantryItem> {
        val b64 = AiClient.compressReceiptToBase64(imagePath, maxSide = 1280, quality = 82)
        val prompt = buildPantryScanPrompt(zoneName)
        val res = AiClient.callKitchenWithPriority(
            systemText = "You identify kitchen food items, visual fill levels, solo portions, and empty containers into strict JSON.",
            userText = prompt,
            imageB64 = b64,
            expectJson = true,
            maxTokens = 2500,
            isVision = true,
            thinkingLevel = null
        )
        if (res.text.isNullOrBlank()) {
            throw RuntimeException(res.diagnostic.ifBlank { "Vision model busy — try again" })
        }
        val obj = AiClient.parseJsonObjectShared(res.text)
            ?: throw RuntimeException("Could not parse pantry scan (${res.modelLabel})")
        val arr = obj.getAsJsonArray("items") ?: return emptyList()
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
        if (out.isEmpty()) throw RuntimeException("No items detected — try a clearer photo")
        return out
    }

    /**
     * Generates a 4-DAY ROLLING SOLO MEAL PLAN (offline backup!) + 3 Upgrade Ideas + Kitchen Insight coachNote
     * using Kitchen-First Flagship Priority (gemini-helium -> gemini-4-hydrogen -> Nemotron Ultra) across ALL pooled keys.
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
        }.ifBlank { "(Pantry not mapped yet — suggest starter Nepali high-protein solo groceries centered on Chicken, Eggs, Dal/Chana, Sattu, Curd)" }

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

        val systemInstruction = buildMealPlanSystemInstruction(profile)
        val userPrompt = buildMealPlanUserPrompt(
            next4Dates = next4Dates,
            gearAndVadaLines = gearAndVadaLines,
            pantryLines = pantryLines,
            emptyLines = emptyLines,
            recentLines = recentLines,
            profile = profile
        )

        val candidates = AiModelRouter.buildKitchenPriorityPlan(
            geminiPool = AiClient.getEffectiveKitchenGeminiKeys(),
            openRouterPool = AiClient.getEffectiveKitchenOpenRouterKeys(),
            chain = AiModelRouter.KITCHEN_FLAGSHIP_CHAIN
        )
        var lastErr = "All Kitchen AI flagship models busy — cached plan remains active"
        val trace = mutableListOf<String>()

        for (cand in candidates) {
            try {
                val thinkLvl = if (cand.provider == "gemini" && AiModelRouter.supportsThinkingConfig(cand.model)) "HIGH" else null
                val maxTok = if (cand.provider == "gemini") 65536 else 8192
                val (raw, diag) = AiClient.callSingleCandidate(
                    cand = cand,
                    systemText = systemInstruction,
                    userText = userPrompt,
                    imageB64 = null,
                    expectJson = true,
                    maxTokens = maxTok,
                    thinkingLevel = thinkLvl
                )
                if (raw.isNullOrBlank()) {
                    trace.add("${cand.model}: $diag")
                    lastErr = diag
                    continue
                }
                val r = AiClient.parseJsonObjectShared(raw)
                if (r == null) {
                    trace.add("${cand.model}: invalid JSON ($diag)")
                    continue
                }
                val label = cand.model.substringAfterLast("/").removeSuffix(":free")
                AiClient.lastKitchenDiagnostic = AiModelRouter.formatDiagnostic(
                    usedModel = label,
                    primaryModel = AiModelRouter.KITCHEN_FLAGSHIP_CHAIN.first().second,
                    thinkLevel = thinkLvl,
                    failedTraces = trace,
                    keySlot = cand.keyIndex
                )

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
                    trace.add("${cand.model}: empty days")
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
                trace.add("${cand.model}: $msg")
                lastErr = msg
            }
        }
        AiClient.lastKitchenDiagnostic = trace.joinToString(" | ").take(240)
        throw RuntimeException(lastErr)
    }

    /**
     * Analyzes a cooked meal photo OR text description -> estimates calories & macros AND proposes exact pantry deductions!
     * Uses Kitchen-First Vision / Flagship Priority across ALL pooled API keys.
     */
    fun analyzeMealPlate(
        imagePath: String?,
        mealHint: String,
        ateOutside: Boolean,
        pantryItems: List<PantryItem>
    ): MealPhotoAnalysis {
        val hasImage = !imagePath.isNullOrBlank()
        val b64 = if (hasImage) AiClient.compressReceiptToBase64(imagePath!!, maxSide = 1280, quality = 85) else null
        val activePantry = pantryItems.filter { it.fillLevel != "EMPTY" }
        val pantryRef = if (ateOutside || activePantry.isEmpty()) "(Ate outside — do not deduct pantry)"
        else activePantry.joinToString("\n") { "${it.id}|${it.name}|fill:${it.fillLevel}|~${it.estimatedPortions} ${it.portionUnit}" }

        val prompt = """
            Estimate nutrition for a solo Nepali meal for a 170cm 75kg man cutting visceral/lower-belly fat.
            Never suggest buff or pork in feedback or swaps.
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

        val res = AiClient.callKitchenWithPriority(
            systemText = "You accurately estimate Nepali meal calories, protein, macros, and home pantry usage in strict JSON.",
            userText = prompt,
            imageB64 = b64,
            expectJson = true,
            maxTokens = 2048,
            isVision = hasImage,
            thinkingLevel = null
        )
        if (res.text.isNullOrBlank()) {
            throw RuntimeException(res.diagnostic.ifBlank { "Meal analyzer busy — try again" })
        }
        val o = AiClient.parseJsonObjectShared(res.text)
            ?: throw RuntimeException("Could not parse meal analysis (${res.modelLabel})")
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
            modelUsed = res.modelLabel,
            deductions = deds
        )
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
