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
            - "Morning" (0–5 min max, cold winter morning): HARD CAP to **1 mug or 1 bowl max**, zero chopping, max 1 vessel (e.g. black coffee, Mix Sattu shake, soaked chia/muesli, quick boiled eggs, or grab-and-go fruit/curd). NEVER require multi-pan cooking at 6 AM.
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
            3. SPLIT gear cleanly into TWO fields:
               - "gearBadge": STRICTLY max 2 short appliance/cookware tags (e.g. ["Air Fryer", "Rice Cooker"]). NEVER list stoves, gas, induction, ladles, serving bowls, spoons, knives, boards, or long descriptions here!
               - "vesselsUsed": full exact vessel list shown only in Cook Mode (include warnings like "Dal Rakhne Vado: serving only").

            OUTPUT & INSIGHTS RULES:
            - NO KITCHEN SCALE: express ALL solo portions in practical Nepali/eyeball measures ("1 kachaura", "1 mutthi/handful", "1 rice-cooker cup", "1 tsp", "2 eggs", "1 fist chicken") while keeping kcal/protein/fiber estimates accurate behind the scenes.
            - Add "prepAhead" if soaking/thawing is needed (e.g. "Soak 1 mutthi Kala Chana tonight" or "Thaw chicken in fridge morning"); else "".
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
                  "gearBadge": ["Air Fryer", "Rice Cooker"],
                  "vesselsUsed": ["Air Fryer basket", "Rice Cooker inner pot", "Dal Rakhne Vado (serving only)"],
                  "prepAhead": "Optional soak/thaw nudge or empty string",
                  "kcal": 460,
                  "proteinG": 42,
                  "carbsG": 34,
                  "fatG": 14,
                  "fiberG": 7,
                  "visceralFatWhy": "1 concise sentence why this fights lower-belly/visceral fat",
                  "expiryRescue": "item rescued if perishable, else empty string",
                  "ingredients": ["1 fist chicken breast", "1 mutthi rayo ko saag", "1 tsp mustard oil"],
                  "steps": ["Step 1...", "Step 2 (include exact minutes like 'Air fry 12 min')...", "Step 3..."],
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
              "gearBadge": ["Air Fryer"],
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
                        val legacyGear = m.get("gear")?.asString?.trim().orEmpty()
                        val rawBadges = readStrList(m, "gearBadge")
                        val rawVessels = readStrList(m, "vesselsUsed")
                        val cleanBadges = KitchenEngine.sanitizeGearBadge(rawBadges, legacyGear)
                        val vessels = rawVessels.ifEmpty {
                            legacyGear.split(",", "+").map { it.trim() }.filter { it.isNotBlank() }
                        }
                        MealSlotPlan(
                            slot = m.get("slot")?.asString?.trim().orEmpty().ifBlank { "Dinner" },
                            title = title,
                            cookMinutes = (m.get("cookMinutes")?.asInt ?: 15).coerceIn(1, 90),
                            gear = cleanBadges.joinToString(", "),
                            gearBadge = cleanBadges,
                            vesselsUsed = vessels,
                            prepAhead = m.get("prepAhead")?.asString?.trim().orEmpty(),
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
                    val legacyGear = u.get("gear")?.asString?.trim().orEmpty()
                    val cleanBadges = KitchenEngine.sanitizeGearBadge(readStrList(u, "gearBadge"), legacyGear)
                    UpgradeRecipeIdea(
                        title = title,
                        slot = u.get("slot")?.asString?.trim().orEmpty().ifBlank { "Dinner" },
                        cookMinutes = (u.get("cookMinutes")?.asInt ?: 20).coerceIn(5, 90),
                        gear = cleanBadges.joinToString(", "),
                        gearBadge = cleanBadges,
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

    /**
     * Rebalances / swaps ONLY one meal slot (e.g. "Adjust Tonight" or Panic Swap preset)
     * without regenerating all 4 days.
     */
    fun adjustSingleMeal(
        blob: KitchenStateBlob,
        targetSlot: String,
        reason: String,
        targetKcal: Int,
        targetProteinG: Int
    ): MealSlotPlan {
        val today = LocalDate.now()
        val zoneNameById = blob.zones.associate { it.id to it.name }
        val activeItems = blob.items.filter { it.fillLevel != "EMPTY" }.take(35)
        val pantryLines = activeItems.joinToString("\n") {
            val z = zoneNameById[it.zoneId] ?: "Kitchen"
            "${it.name}|$z|${it.fillLevel}|~${it.estimatedPortions} ${it.portionUnit}"
        }.ifBlank { "(Starter pantry)" }
        val gearLines = buildList {
            if (blob.profile.equipment.isNotEmpty()) add("Appliances: ${blob.profile.equipment.joinToString(", ")}")
            blob.utensils.forEach { add("${it.name} (${it.size} x${it.count}${if (it.note.isNotBlank()) ", ${it.note}" else ""})") }
        }.joinToString("\n").ifBlank { "Air Fryer, Frying Pan" }
        val strictAvoid = (KitchenDefaults.STRICT_BANNED_FOODS + blob.profile.avoidedFoods).distinct().joinToString(", ")

        val systemText = """
            You are Tijori Chef — solo Nepali nutritionist in Kathmandu.
            HARD BAN: NEVER include Buff, Pork, or anything in [$strictAvoid].
            Solo portions ONLY (1 person), NO kitchen scale — use Nepali/eyeball measures (1 kachaura, 1 mutthi, 1 tsp, 2 eggs).
            Use ONLY available vada & gear. Output strict JSON (no markdown fences).
        """.trimIndent()
        val userText = """
            Replace ONLY the "$targetSlot" meal for today ($today).
            Swap / rebalance reason: "$reason".
            Target macros for THIS meal: ~${targetKcal.coerceIn(150, 1200)} kcal, ~${targetProteinG.coerceIn(10, 100)}g protein.
            Available vada & gear:
            $gearLines
            Current pantry:
            $pantryLines

            Respond ONLY with valid JSON:
            {
              "slot": "$targetSlot",
              "title": "Appetizing dish name",
              "cookMinutes": 15,
              "gearBadge": ["Air Fryer"],
              "vesselsUsed": ["Air Fryer basket", "Mixing bowl"],
              "prepAhead": "",
              "kcal": $targetKcal,
              "proteinG": $targetProteinG,
              "carbsG": 32,
              "fatG": 14,
              "fiberG": 6,
              "visceralFatWhy": "1 concise sentence",
              "expiryRescue": "",
              "ingredients": ["1 fist chicken breast", "1 tsp mustard oil"],
              "steps": ["Step 1...", "Air fry 12 min at 190°C..."],
              "usesPantryNames": ["Chicken Breast"]
            }
        """.trimIndent()

        val res = AiClient.callKitchenWithPriority(
            systemText = systemText,
            userText = userText,
            imageB64 = null,
            expectJson = true,
            maxTokens = 2048,
            isVision = false,
            thinkingLevel = "HIGH"
        )
        if (res.text.isNullOrBlank()) throw RuntimeException(res.diagnostic.ifBlank { "AI busy — try again" })
        val m = AiClient.parseJsonObjectShared(res.text)
            ?: throw RuntimeException("Could not parse swapped meal (${res.modelLabel})")
        val legacyGear = m.get("gear")?.asString?.trim().orEmpty()
        val cleanBadges = KitchenEngine.sanitizeGearBadge(readStrList(m, "gearBadge"), legacyGear)
        val rawVessels = readStrList(m, "vesselsUsed")
        return MealSlotPlan(
            slot = KitchenEngine.normalizeSlot(m.get("slot")?.asString?.trim().orEmpty().ifBlank { targetSlot }),
            title = m.get("title")?.asString?.trim().orEmpty().ifBlank { "Quick High-Protein $targetSlot" },
            cookMinutes = (m.get("cookMinutes")?.asInt ?: 15).coerceIn(1, 90),
            gear = cleanBadges.joinToString(", "),
            gearBadge = cleanBadges,
            vesselsUsed = rawVessels.ifEmpty { legacyGear.split(",", "+").map { it.trim() }.filter { it.isNotBlank() } },
            prepAhead = m.get("prepAhead")?.asString?.trim().orEmpty(),
            kcal = (m.get("kcal")?.asInt ?: targetKcal).coerceIn(50, 1500),
            proteinG = (m.get("proteinG")?.asInt ?: targetProteinG).coerceIn(0, 150),
            carbsG = (m.get("carbsG")?.asInt ?: 32).coerceIn(0, 200),
            fatG = (m.get("fatG")?.asInt ?: 14).coerceIn(0, 100),
            fiberG = (m.get("fiberG")?.asInt ?: 6).coerceIn(0, 50),
            visceralFatWhy = m.get("visceralFatWhy")?.asString?.trim().orEmpty(),
            expiryRescue = m.get("expiryRescue")?.asString?.trim().orEmpty(),
            ingredients = readStrList(m, "ingredients"),
            steps = readStrList(m, "steps"),
            usesPantryNames = readStrList(m, "usesPantryNames")
        )
    }

    /**
     * Multimodal Actionable Kitchen Co-Pilot Chat (Text + Audio M4A/AAC + Plate/Receipt Photo).
     * Returns a concise reply + optional structured 1-tap action cards (LOG_MEAL, UPDATE_PANTRY, ADD_SHOP_ITEMS, SWAP_MEAL).
     */
    fun sendKitchenChat(
        blob: KitchenStateBlob,
        userText: String,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4",
        imagePath: String? = null,
        recentTurns: List<KitchenChatMessage> = emptyList()
    ): KitchenChatMessage {
        val today = LocalDate.now()
        val todayStr = today.toString()
        val todayLogs = blob.mealLogs.filter { it.date == todayStr }
        val eatenKcal = todayLogs.sumOf { it.kcal }
        val eatenProt = todayLogs.sumOf { it.proteinG }
        val remKcal = (blob.profile.dailyKcalTarget - eatenKcal).coerceAtLeast(0)
        val remProt = (blob.profile.dailyProteinTarget - eatenProt).coerceAtLeast(0)
        val zoneNames = blob.zones.associate { it.id to it.name }
        val activeItems = blob.items.filter { it.fillLevel != "EMPTY" }.take(45)
        val expiring = KitchenEngine.computeExpiringSoon(blob.items, today).take(8).joinToString(", ") { it.shortLabel }.ifBlank { "none" }
        val pantrySummary = activeItems.joinToString("; ") {
            "${it.name}(${zoneNames[it.zoneId] ?: "K"},${it.fillLevel},~${it.estimatedPortions})"
        }.ifBlank { "empty" }
        val vadaSummary = (blob.profile.equipment + blob.utensils.map { it.name }).distinct().take(18).joinToString(", ")
        val planDay = KitchenEngine.selectDayPlan(blob.mealPlan, todayStr)
        val planSummary = planDay?.meals?.joinToString(" | ") { "${it.slot}: ${it.title} (${it.kcal}kcal/${it.proteinG}gP)" } ?: "none"
        val logsSummary = todayLogs.joinToString("; ") { "${it.slot}: ${it.title} (${it.kcal}kcal/${it.proteinG}gP)" }.ifBlank { "none" }
        val strictAvoid = (KitchenDefaults.STRICT_BANNED_FOODS + blob.profile.avoidedFoods).distinct().joinToString(", ")
        val historyText = recentTurns.takeLast(6).joinToString("\n") { "${it.role.uppercase()}: ${it.text.take(180)}" }

        val imgB64 = if (!imagePath.isNullOrBlank()) AiClient.compressReceiptToBase64(imagePath, maxSide = 1400, quality = 86) else null

        val systemText = """
            You are Tijori Kitchen Chat — a concise, practical Nepali-English cooking & nutrition co-pilot for a solo man (170cm, ${blob.profile.weightKg}kg, 9 AM–6 PM job, home ~7 PM, cold winter mornings) in Kathmandu.
            You understand mixed Nepali-English words fluently (chiura, aalu, dalmoth, besar, kachaura, mutthi, momo, sattu, bheli, jwano, dahi, saag, vada).
            HARD BAN: NEVER suggest Buff, Pork, or anything in [$strictAvoid].
            Keep replies short (2–4 crisp sentences max, spoken-friendly, no markdown asterisks).
            Whenever the user mentions eating a meal, buying/finishing groceries, needing to buy something, or wanting to swap tonight's dinner, include the appropriate structured card(s) in "actions" so he can apply them in 1 tap!
            Respond ONLY with valid JSON.
        """.trimIndent()

        val prompt = """
            LIVE KITCHEN CONTEXT ($todayStr):
            - Remaining today: $remKcal kcal left (of ${blob.profile.dailyKcalTarget}), $remProt g P left (of ${blob.profile.dailyProteinTarget}).
            - Logged today: $logsSummary
            - Active plan today: $planSummary
            - Expiring soon: $expiring
            - Pantry: $pantrySummary
            - Gear & Vada: $vadaSummary
            - Recent conversation:
            $historyText

            USER INPUT: ${userText.ifBlank { if (audioB64 != null) "(Listen to the attached voice note in Nepali/English and respond accurately!)" else "(Inspect the attached plate or grocery photo and propose the right action card!)" }}

            Respond ONLY with valid JSON:
            {
              "reply": "Short helpful reply (2-4 crisp sentences, no markdown).",
              "actions": [
                // Include 0 or more of these action shapes as relevant:
                {
                  "type": "LOG_MEAL",
                  "summary": "Canteen Chana Aalu + 2x Omelette · 520 kcal · 24g P",
                  "mealTitle": "Canteen Chana Aalu + 2x Omelette",
                  "mealSlot": "Morning|Lunch / Khaja|Dinner",
                  "kcal": 520, "proteinG": 24, "carbsG": 46, "fatG": 24, "fiberG": 7,
                  "ateOutside": true
                },
                {
                  "type": "UPDATE_PANTRY",
                  "summary": "Add Chicken & Eggs; mark Milk Empty",
                  "pantryUpdates": [
                    {"name": "Chicken Breast", "action": "ADD_OR_RESTOCK", "fillLevel": "FULL", "category": "Meat & Eggs", "zoneHint": "Freezer", "portions": 4},
                    {"name": "Milk", "action": "MARK_EMPTY", "fillLevel": "EMPTY", "category": "Dairy & Other", "zoneHint": "Fridge", "portions": 0}
                  ]
                },
                {
                  "type": "ADD_SHOP_ITEMS",
                  "summary": "Add Curd & Onions to Buy List",
                  "shopItems": [
                    {"name": "Curd", "category": "Dairy & Other", "quantityHint": "500g", "reason": "Chat"}
                  ]
                },
                {
                  "type": "SWAP_MEAL",
                  "summary": "Swap Dinner → Air Fryer Chicken Sekuwa (15m)",
                  "mealSlot": "Dinner",
                  "swapMeal": {
                    "slot": "Dinner", "title": "Air Fryer Chicken Sekuwa", "cookMinutes": 15,
                    "gearBadge": ["Air Fryer"], "vesselsUsed": ["Air Fryer basket", "Mixing bowl"],
                    "prepAhead": "", "kcal": 460, "proteinG": 44, "carbsG": 14, "fatG": 22, "fiberG": 3,
                    "visceralFatWhy": "High protein, minimal oil.", "expiryRescue": "",
                    "ingredients": ["1 fist chicken", "1 tsp mustard oil"],
                    "steps": ["Toss chicken with spices and oil.", "Air fry 14 min at 190°C."],
                    "usesPantryNames": ["Chicken"]
                  }
                }
              ]
            }
        """.trimIndent()

        val res = AiClient.callKitchenWithPriority(
            systemText = systemText,
            userText = prompt,
            imageB64 = imgB64,
            expectJson = true,
            maxTokens = 3072,
            isVision = imgB64 != null,
            thinkingLevel = null,
            audioB64 = audioB64,
            audioMimeType = audioMimeType
        )
        if (res.text.isNullOrBlank()) {
            throw RuntimeException(res.diagnostic.ifBlank { "Kitchen Chat AI busy — try again" })
        }
        return KitchenEngine.parseKitchenChatResponse(res.text, res.modelLabel)
    }

    /**
     * Short hands-free spoken answer for Cook Mode voice Q&A.
     */
    fun askChefVoiceQuestion(
        meal: MealSlotPlan,
        question: String,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4"
    ): String {
        val systemText = "You are Tijori Chef helping a solo cook in Kathmandu with oily hands. Answer in 1 to 2 short spoken-friendly sentences max. No markdown, no Buff/Pork."
        val prompt = """
            Currently cooking: "${meal.title}" (${meal.cookMinutes} min).
            Ingredients: ${meal.ingredients.joinToString(", ")}
            Steps: ${meal.steps.joinToString(" | ")}
            Question: ${question.ifBlank { "Listen to the attached voice question and answer clearly." }}
            Respond ONLY with JSON: {"answer": "1-2 short spoken sentences."}
        """.trimIndent()

        val res = AiClient.callKitchenWithPriority(
            systemText = systemText,
            userText = prompt,
            imageB64 = null,
            expectJson = true,
            maxTokens = 512,
            isVision = false,
            thinkingLevel = null,
            audioB64 = audioB64,
            audioMimeType = audioMimeType
        )
        val raw = res.text ?: return "I couldn't reach the chef right now. Try checking the step timer or try again."
        val obj = AiClient.parseJsonObjectShared(raw)
        return obj?.get("answer")?.asString?.trim()?.takeIf { it.isNotBlank() }
            ?: raw.take(220)
    }

    fun defaultSlotForClock(): String {
        val now = java.time.LocalTime.now()
        return KitchenEngine.timeWindowSlot(now.hour, now.minute)
    }

    private fun readStrList(o: JsonObject, key: String): List<String> {
        return o.getAsJsonArray(key)?.mapNotNull {
            try { it.asString.trim().takeIf { s -> s.isNotBlank() } } catch (ignored: Exception) { null }
        }.orEmpty()
    }
}
