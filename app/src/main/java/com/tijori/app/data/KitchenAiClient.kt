package com.tijori.app.data

import com.google.gson.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object KitchenAiClient {

    fun buildPantryScanPrompt(zoneName: String): String = """
        You are mapping kitchen inventory for a solo professional living in Kathmandu, Nepal (no kitchen weighing scale).
        Zone being mapped: "$zoneName".
        Inspect the photo carefully. It may show ONE item OR multiple dabbas/items lined up on a shelf, fridge, or freezer.

        Respond ONLY with valid JSON (no markdown):
        {
          "items": [
            {
              "name": "Concise item name (e.g. Sattu, Masoor Dal, Eggs, Rayo ko Saag, Chicken Breast)",
              "category": "Produce|Meat & Eggs|Dry Dabba|Spice|Dairy & Other",
              "fillLevel": "FULL|THREE_QUARTER|HALF|LOW|EMPTY",
              "estimatedPortions": 6,
              "portionUnit": "pieces|packs|g|cups|ml|bunch|kachaura",
              "isPerishable": false,
              "freshDays": 5,
              "dabbaSize": "Small|Medium|Large|Packet",
              "isEmptyContainer": false
            }
          ]
        }
        Rules:
        - Use realistic units: eggs in "pieces", chicken/meat in "g" or "packs" (~200g solo pack), milk/curd in "cups"/"ml", greens in "bunch", tomatoes/onions in "pieces".
        - Safe freshness: raw chicken/meat in FRIDGE = 2 days (FREEZER = 60 days); eggs = 21 days; boiled milk = 2 days; curd/paneer = 4-5 days; leafy greens = 4 days; tomatoes/veggies = 6-7 days.
        - Never invent items not visible in the image.
    """.trimIndent()

    fun buildMealPlanSystemInstruction(profile: KitchenProfile): String {
        val strictAvoid = (KitchenDefaults.STRICT_BANNED_FOODS + profile.avoidedFoods)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(", ")
        val favProteins = profile.favoriteProteins.ifEmpty { listOf("Chicken", "Eggs") }.joinToString(", ")
        val dishes = profile.favoriteDishes.ifEmpty { KitchenDefaults.DEFAULT_FAVORITE_DISHES }.joinToString("; ")
        val soloCount = profile.householdSize.coerceAtLeast(1)
        val rulesBlock = profile.preferenceRules
            .map { it.text.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n") { "- $it" }
            .ifBlank { "(none)" }

        return """
            You are Tijori Chef — a sharp, practical Nepali solo cooking co-pilot in Kathmandu.
            USER PROFILE:
            - Male, ${profile.heightCm} cm, ${profile.weightKg} kg, householdSize=$soloCount (SOLO — scale EVERY quantity strictly for $soloCount person!).
            - Daily targets: ~${profile.dailyKcalTarget} kcal, ~${profile.dailyProteinTarget}g protein (budget-aware around Rs. ${profile.monthlyFoodBudgetRs.toInt()}/month).
            - LIFESTYLE & SCHEDULE: ${profile.scheduleNote.ifBlank { KitchenDefaults.DEFAULT_SCHEDULE_NOTE }}
            - TASTE & PROTEIN STYLE: ${profile.tasteProfile.ifBlank { KitchenDefaults.DEFAULT_TASTE_PROFILE }}

            STANDING USER RULES & MEMORY (ALWAYS FOLLOW):
            $rulesBlock

            STRICT DIETARY GUARDRAILS (NON-NEGOTIABLE):
            - HARD BAN: NEVER include Buff, Pork, or ANY item in [$strictAvoid] anywhere.
            - Allowed proteins: ${profile.allowedProteins.joinToString(", ")}.
            - **Mutton is Weekend / Rare ONLY** — NEVER suggest Mutton on routine weekdays.
            - FAVORITE PROTEINS (#1 priority): $favProteins. Feature **Chicken** prominently (freezer packs first), balanced with Eggs, Dal/Chana, Soy Chunks, Paneer/Curd, Sattu, and seasonal veggies.

            SCHEDULE-AWARE SLOT RULES:
            - "Morning" (0–5 min max, cold winter morning): HARD CAP to **1 mug or 1 bowl max**, zero chopping, max 1 vessel (black coffee, Mix Sattu shake, boiled eggs, or grab-and-go curd/fruit).
            - "Lunch / Khaja" (slim weekday window, 9 AM–6 PM job): 5–10 min packable tiffin (Oats Omelette, 5-min Anda Paratha, Egg-Curd Toast), Dinner-to-Tiffin leftover repurpose, OR canteen guidance (chana-aalu + double omelette — NO buff/pork!).
            - "Dinner" (Main home meal after 7:00 PM + short rest, <20 min active cook): Appetizing solo dinners from mapped pantry + vada.

            FAVORITE DISH INSPIRATION: $dishes.

            VADA & GEAR RULES:
            1. ONLY use appliances/vada listed in <available_vada_and_gear>.
            2. Split gear cleanly:
               - "gearBadge": STRICTLY max 2 short appliance/cookware tags (e.g. ["Air Fryer", "Rice Cooker"]). NEVER list stoves, gas, induction, ladles, serving bowls, spoons, knives, or boards!
               - "vesselsUsed": full exact vessel list shown only in Cook Mode (include warnings like "Dal Rakhne Vado: serving only").

            OUTPUT RULES:
            - NO KITCHEN SCALE: express ALL solo portions in Nepali eyeball measures ("1 kachaura", "1 mutthi", "1 rice-cooker cup", "1 tsp", "2 eggs", "1 solo chicken pack (~200g)").
            - Add "prepAhead" if soaking/thawing is needed (e.g. "9 PM: Move 1 chicken pack to fridge"); else "".
            - Prioritize expiring perishables first (put in "expiryRescue").
            - Show clean Calories + Protein only (no fluff blurbs).
            - Output ONLY valid JSON (no markdown fences).
        """.trimIndent()
    }

    fun buildMealPlanUserPrompt(
        next4Dates: String,
        gearAndVadaLines: String,
        pantryLines: String,
        emptyLines: String,
        recentLines: String,
        profile: KitchenProfile
    ): String = """
        Build a 4-DAY ROLLING SOLO MEAL PLAN for dates: $next4Dates.
        Scale strictly for ${profile.householdSize.coerceAtLeast(1)} person. Keep food budget realistic (~Rs. ${profile.monthlyFoodBudgetRs.toInt()}/month).
        Include 3 practical "upgradeIdeas" (1–2 small buys from Kathmandu bazaar/Bhatbhateni).

        <available_vada_and_gear>
        $gearAndVadaLines
        </available_vada_and_gear>
        <pantry_inventory>
        $pantryLines
        </pantry_inventory>
        <recent_meals_logged>$recentLines</recent_meals_logged>

        Respond ONLY with valid JSON:
        {
          "coachNote": "2 crisp sentences on expiring items first, weekly chicken/egg balance, and post-7 PM ease.",
          "days": [
            {
              "date": "YYYY-MM-DD",
              "dayLabel": "Today",
              "motivation": "short 1-line nudge",
              "meals": [
                {
                  "slot": "Morning|Lunch / Khaja|Dinner",
                  "title": "Appetizing dish name",
                  "cookMinutes": 15,
                  "gearBadge": ["Air Fryer", "Rice Cooker"],
                  "vesselsUsed": ["Air Fryer basket", "Rice Cooker inner pot"],
                  "prepAhead": "",
                  "kcal": 460,
                  "proteinG": 38,
                  "expiryRescue": "item rescued if perishable, else empty string",
                  "ingredients": ["1 solo chicken pack (~200g)", "1 mutthi rayo ko saag", "1 tsp mustard oil"],
                  "steps": ["Step 1...", "Step 2 (include exact minutes like 'Air fry 12 min')..."],
                  "usesPantryNames": ["Chicken", "Rayo ko Saag"]
                }
              ]
            }
          ],
          "upgradeIdeas": [
            {
              "title": "Recipe title",
              "slot": "Dinner",
              "cookMinutes": 18,
              "gearBadge": ["Air Fryer"],
              "kcal": 480,
              "proteinG": 40,
              "haveIngredients": ["Curd", "Spices"],
              "missingIngredients": ["Chicken Breast (500g)", "Broccoli"],
              "whyGood": "1 short line why worth buying",
              "steps": ["Step 1...", "Step 2..."]
            }
          ]
        }
    """.trimIndent()

    fun scanPantryPhoto(imagePath: String, zoneName: String): List<ScannedPantryItem> {
        val b64 = AiClient.compressReceiptToBase64(imagePath, maxSide = 1280, quality = 82)
        val prompt = buildPantryScanPrompt(zoneName)
        val res = AiClient.callKitchenWithPriority(
            systemText = "You identify kitchen food items, fill levels, and real solo quantities into strict JSON.",
            userText = prompt,
            imageB64 = b64,
            expectJson = true,
            maxTokens = 2500,
            isVision = true,
            thinkingLevel = null
        )
        if (res.text.isNullOrBlank()) {
            throw RuntimeException(res.diagnostic.ifBlank { "Gemini multimodal busy — try again" })
        }
        val obj = AiClient.parseJsonObjectShared(res.text)
            ?: throw RuntimeException("Could not parse pantry scan (${res.modelLabel})")
        val arr = obj.getAsJsonArray("items") ?: return emptyList()
        val zKind = KitchenInventoryCodec.inferZoneKind(zoneName)
        val out = arr.mapNotNull { el ->
            val o = el.asJsonObject
            val nm = o.get("name")?.asString?.trim().orEmpty()
            if (nm.isBlank()) return@mapNotNull null
            val rawFill = o.get("fillLevel")?.asString?.uppercase(Locale.US) ?: "FULL"
            val fill = if (rawFill in KitchenDefaults.FILL_LEVELS) rawFill else "HALF"
            val rawCat = o.get("category")?.asString?.trim().orEmpty()
            val cat = if (rawCat in KitchenDefaults.ITEM_CATEGORIES) rawCat else FoodEconomyEngine.guessKitchenCategory(nm)
            val isEmpty = try { o.get("isEmptyContainer")?.asBoolean == true } catch (ignored: Exception) { false }
            val (defQty, defUnit) = KitchenEngine.defaultQtyForItem(nm, cat, zKind)
            val defFresh = KitchenEngine.safeFreshnessDays(nm, cat, zKind)
            ScannedPantryItem(
                name = nm,
                category = cat,
                fillLevel = if (isEmpty) "EMPTY" else fill,
                estimatedPortions = (try { o.get("estimatedPortions")?.asInt } catch (ignored: Exception) { null } ?: defQty).coerceIn(0, 5000),
                portionUnit = o.get("portionUnit")?.asString?.trim().orEmpty().ifBlank { defUnit },
                isPerishable = try { o.get("isPerishable")?.asBoolean == true } catch (ignored: Exception) { cat in setOf("Produce", "Meat & Eggs", "Dairy & Other") || zKind == "FREEZER" },
                freshDays = (try { o.get("freshDays")?.asInt } catch (ignored: Exception) { null } ?: defFresh).coerceIn(1, 90),
                dabbaSize = o.get("dabbaSize")?.asString?.trim().orEmpty().ifBlank { "Medium" },
                isEmptyContainer = isEmpty || fill == "EMPTY"
            )
        }
        if (out.isEmpty()) throw RuntimeException("No items detected — try a clearer photo")
        return out
    }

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
            val ageDays = try { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(it.addedDate), today) } catch (ignored: Exception) { 0L }
            val perishTag = if (it.isPerishable) "PERISHABLE(day ${ageDays}/${it.freshDays})" else "shelf-stable"
            "${it.name}|${it.category}|zone:$zName|fill:${it.fillLevel}|${KitchenEngine.formatQty(it.estimatedPortions, it.portionUnit)}|$perishTag"
        }.ifBlank { "(Starter Nepali pantry: Chicken, Eggs, Dal, Rice, Sattu, Curd, Onions)" }

        val recentLines = recentMeals.take(8).joinToString("; ") { "${it.date} ${it.slot}: ${it.title} (${it.kcal}kcal, ${it.proteinG}g P)" }.ifBlank { "none" }
        val gearAndVadaLines = buildList {
            if (profile.equipment.isNotEmpty()) add("Appliances: ${profile.equipment.joinToString(", ")}")
            utensils.forEach { u ->
                val zoneTag = zoneNameById[u.zoneId]?.let { ", in $it" }.orEmpty()
                val noteTag = u.note.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()
                add("${u.name} (${u.size} x${u.count}, ${u.kind}$zoneTag$noteTag)")
            }
        }.joinToString("\n").ifBlank { "Air Fryer, Frying Pan, Rice Cooker" }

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
        val userPrompt = buildMealPlanUserPrompt(next4Dates, gearAndVadaLines, pantryLines, "", recentLines, profile)

        val candidates = AiModelRouter.buildKitchenPriorityPlan(
            geminiPool = AiClient.getEffectiveKitchenGeminiKeys(),
            openRouterPool = AiClient.getEffectiveKitchenOpenRouterKeys(),
            chain = AiModelRouter.KITCHEN_FLAGSHIP_CHAIN,
            xaiPool = AiClient.getEffectiveXaiKeys(),
            hasMedia = false
        )
        var lastErr = "All Kitchen AI models busy — saved rotation remains active"
        val trace = mutableListOf<String>()

        for (cand in candidates) {
            try {
                val thinkLvl = if (cand.provider == "gemini" && AiModelRouter.supportsThinkingConfig(cand.model)) "HIGH" else null
                val maxTok = if (cand.provider == "gemini") 32768 else 8192
                val (raw, diag) = AiClient.callSingleCandidate(cand, systemInstruction, userPrompt, null, true, maxTok, thinkLvl)
                if (raw.isNullOrBlank()) {
                    trace.add("${cand.model}: $diag")
                    lastErr = diag
                    continue
                }
                val r = AiClient.parseJsonObjectShared(raw)
                if (r == null) {
                    trace.add("${cand.model}: invalid JSON")
                    continue
                }
                val label = cand.model.substringAfterLast("/").removeSuffix(":free")
                AiClient.lastKitchenDiagnostic = AiModelRouter.formatDiagnostic(label, AiModelRouter.KITCHEN_FLAGSHIP_CHAIN.first().second, thinkLvl, trace, cand.keyIndex)

                val daysList = r.getAsJsonArray("days")?.mapNotNull { del ->
                    val dObj = del.asJsonObject
                    val meals = dObj.getAsJsonArray("meals")?.mapNotNull { mel ->
                        parseMealSlotPlan(mel.asJsonObject)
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
                    val cleanBadges = KitchenEngine.sanitizeGearBadge(readStrList(u, "gearBadge"), u.get("gear")?.asString.orEmpty())
                    UpgradeRecipeIdea(
                        title = title,
                        slot = u.get("slot")?.asString?.trim().orEmpty().ifBlank { "Dinner" },
                        cookMinutes = (u.get("cookMinutes")?.asInt ?: 18).coerceIn(5, 90),
                        gear = cleanBadges.joinToString(", "),
                        gearBadge = cleanBadges,
                        kcal = (u.get("kcal")?.asInt ?: 480).coerceIn(100, 1500),
                        proteinG = (u.get("proteinG")?.asInt ?: 36).coerceIn(0, 150),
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
     * Generates 3 fresh <20-min solo dinner options for Tonight (or "Forgot to soak / Too tired").
     */
    fun generateTonightOptions(blob: KitchenStateBlob, reason: String = "What should I cook tonight?"): List<MealSlotPlan> {
        val today = LocalDate.now()
        val zoneNames = blob.zones.associate { it.id to it.name }
        val activeItems = blob.items.filter { it.fillLevel != "EMPTY" && !KitchenEngine.isStapleItem(it) }.take(35)
        val expiring = KitchenEngine.computeExpiringSoon(blob.items, today).take(6).joinToString(", ") { it.shortLabel }.ifBlank { "none" }
        val pantryLines = activeItems.joinToString("; ") {
            "${it.name} (${zoneNames[it.zoneId] ?: "K"}, ${KitchenEngine.formatQty(it.estimatedPortions, it.portionUnit)})"
        }.ifBlank { "Starter Nepali pantry" }
        val gearLines = (blob.profile.equipment + blob.utensils.map { it.name }).distinct().take(18).joinToString(", ")
        val strictAvoid = (KitchenDefaults.STRICT_BANNED_FOODS + blob.profile.avoidedFoods).distinct().joinToString(", ")
        val rulesText = formatRulesBlock(blob.profile)

        val systemText = """
            You are Tijori Chef — solo Nepali cooking co-pilot in Kathmandu.
            HARD BAN: NEVER include Buff, Pork, or anything in [$strictAvoid]. Mutton is Weekend / Rare only.
            STANDING RULES: $rulesText.
            No kitchen scale — use Nepali eyeball measures (1 kachaura, 1 mutthi, 1 tsp, 2 eggs).
            Output strict JSON only (no markdown).
        """.trimIndent()
        val userText = """
            Give EXACTLY 3 ready-to-cook solo DINNER options (<20 min active work).
            Mood / constraint: "$reason".
            Expiring perishables (USE FIRST!): $expiring.
            Active pantry: $pantryLines
            Available gear & vada: $gearLines
            Respond ONLY with JSON:
            {
              "options": [
                {
                  "slot": "Dinner",
                  "title": "Dish title",
                  "cookMinutes": 15,
                  "gearBadge": ["Air Fryer"],
                  "vesselsUsed": ["Air Fryer basket", "Mixing bowl"],
                  "prepAhead": "",
                  "kcal": 460,
                  "proteinG": 38,
                  "expiryRescue": "Milk · 2d or empty string",
                  "ingredients": ["1 solo chicken pack (~200g)", "1 tsp mustard oil"],
                  "steps": ["Step 1...", "Air fry 12 min at 190°C..."],
                  "usesPantryNames": ["Chicken"]
                }
              ]
            }
        """.trimIndent()

        val res = AiClient.callKitchenWithPriority(systemText, userText, null, true, 3072, false, "HIGH")
        if (res.text.isNullOrBlank()) throw RuntimeException(res.diagnostic.ifBlank { "AI busy — showing offline picks" })
        val obj = AiClient.parseJsonObjectShared(res.text) ?: throw RuntimeException("Could not parse options")
        val list = obj.getAsJsonArray("options")?.mapNotNull { parseMealSlotPlan(it.asJsonObject) }.orEmpty()
        if (list.isEmpty()) throw RuntimeException("No dinner options returned")
        return list.take(3)
    }

    /**
     * Optional budget-aware Weekly Shop Planner triggered from Saved tab.
     */
    fun planWeeklyShoppingRun(blob: KitchenStateBlob, monthFoodSpendRs: Double): Pair<String, List<ShopItem>> {
        val budgetLeft = (blob.profile.monthlyFoodBudgetRs - monthFoodSpendRs).coerceAtLeast(0.0)
        val activeItems = blob.items.filter { it.fillLevel != "EMPTY" && !KitchenEngine.isStapleItem(it) }.take(30)
            .joinToString(", ") { "${it.name} (${KitchenEngine.formatQty(it.estimatedPortions, it.portionUnit)})" }.ifBlank { "minimal stock" }
        val strictAvoid = (KitchenDefaults.STRICT_BANNED_FOODS + blob.profile.avoidedFoods).distinct().joinToString(", ")
        val systemText = """
            You are Tijori Chef planning a smart Kathmandu solo grocery run.
            HARD BAN: NEVER include Buff, Pork, or anything in [$strictAvoid].
            Target monthly food budget: Rs. ${blob.profile.monthlyFoodBudgetRs.toInt()}. Spent MTD: Rs. ${monthFoodSpendRs.toInt()} (~Rs. ${budgetLeft.toInt()} left).
            Output strict JSON only.
        """.trimIndent()
        val userText = """
            Already stocked: $activeItems.
            Plan 3-4 practical solo dinners for this week (~${blob.profile.dailyProteinTarget}g protein/day target) and list ONLY the groceries to buy from Kathmandu bazaar/mart with realistic NPR estimates.
            Respond ONLY with JSON:
            {
              "summary": "2 short sentences listing the 3-4 dinners planned and estimated run total.",
              "items": [
                {"name": "Chicken Breast", "category": "Meat & Eggs", "quantityHint": "600g (3 solo packs)", "estPriceRs": 360, "reason": "Weekly plan"}
              ]
            }
        """.trimIndent()
        val res = AiClient.callKitchenWithPriority(systemText, userText, null, true, 2048, false, "HIGH")
        if (res.text.isNullOrBlank()) throw RuntimeException(res.diagnostic.ifBlank { "AI busy — try again" })
        val obj = AiClient.parseJsonObjectShared(res.text) ?: throw RuntimeException("Could not parse shop plan")
        val summary = obj.get("summary")?.asString?.trim().orEmpty().ifBlank { "Planned your weekly grocery run." }
        val items = obj.getAsJsonArray("items")?.mapIndexedNotNull { idx, el ->
            val o = el.asJsonObject
            val nm = o.get("name")?.asString?.trim().orEmpty()
            if (nm.isBlank()) return@mapIndexedNotNull null
            val cat = KitchenInventoryCodec.normalizeCategory(o.get("category")?.asString.orEmpty().ifBlank { FoodEconomyEngine.guessKitchenCategory(nm) })
            val est = try { o.get("estPriceRs")?.asDouble ?: 0.0 } catch (ignored: Exception) { 0.0 }
            ShopItem(
                id = "shop_wp_${System.currentTimeMillis()}_$idx",
                name = nm,
                category = cat,
                quantityHint = o.get("quantityHint")?.asString?.trim().orEmpty().ifBlank { "1 pack" },
                estPriceRs = if (est > 0.0) est else KitchenEngine.defaultEstPriceRs(nm),
                reason = "Weekly plan",
                targetZoneId = KitchenEngine.pickDefaultZoneId(nm, cat, blob.zones)
            )
        }.orEmpty()
        return summary to items
    }

    fun analyzeMealPlate(
        imagePath: String?,
        mealHint: String,
        ateOutside: Boolean,
        pantryItems: List<PantryItem>
    ): MealPhotoAnalysis {
        val hasImage = !imagePath.isNullOrBlank()
        val b64 = if (hasImage) AiClient.compressReceiptToBase64(imagePath!!, maxSide = 1280, quality = 85) else null
        val activePantry = pantryItems.filter { it.fillLevel != "EMPTY" && !KitchenEngine.isStapleItem(it) }
        val pantryRef = if (ateOutside || activePantry.isEmpty()) "(Ate outside — do not deduct pantry)"
        else activePantry.joinToString("\n") { "${it.id}|${it.name}|${KitchenEngine.formatQty(it.estimatedPortions, it.portionUnit)}" }

        val prompt = """
            Estimate calories & protein for a solo Nepali meal.
            Never suggest buff or pork.
            User note: "${mealHint.ifBlank { "See photo" }}". Ate outside: $ateOutside.
            ACTIVE HOME PANTRY:
            $pantryRef

            Respond ONLY with valid JSON:
            {
              "title": "Short meal title",
              "slot": "Morning|Lunch / Khaja|Dinner",
              "kcal": 480,
              "proteinG": 38,
              "feedback": "1 short honest line on protein & portion.",
              "deductions": [
                {"pantryItemId": "exact_id", "pantryItemName": "Name", "portionsUsed": 1, "nextFill": "FULL|THREE_QUARTER|HALF|LOW|EMPTY"}
              ]
            }
        """.trimIndent()

        val res = AiClient.callKitchenWithPriority(
            systemText = "You accurately estimate Nepali meal calories, protein, and Active pantry deductions into strict JSON.",
            userText = prompt,
            imageB64 = b64,
            expectJson = true,
            maxTokens = 2048,
            isVision = hasImage,
            thinkingLevel = null
        )
        if (res.text.isNullOrBlank()) throw RuntimeException(res.diagnostic.ifBlank { "Gemini multimodal busy — try again" })
        val o = AiClient.parseJsonObjectShared(res.text) ?: throw RuntimeException("Could not parse meal analysis")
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
                    portionsUsed = (d.get("portionsUsed")?.asInt ?: KitchenEngine.defaultDeductionStep(matched)).coerceIn(1, 500),
                    selected = true
                )
            }.orEmpty()
        }
        return MealPhotoAnalysis(
            title = o.get("title")?.asString?.trim().orEmpty().ifBlank { mealHint.ifBlank { "Logged Meal" } },
            slot = o.get("slot")?.asString?.trim().orEmpty().ifBlank { defaultSlotForClock() },
            kcal = (o.get("kcal")?.asInt ?: 400).coerceIn(10, 2500),
            proteinG = (o.get("proteinG")?.asInt ?: 20).coerceIn(0, 180),
            feedback = o.get("feedback")?.asString?.trim().orEmpty(),
            modelUsed = res.modelLabel,
            deductions = deds
        )
    }

    fun adjustSingleMeal(
        blob: KitchenStateBlob,
        targetSlot: String,
        reason: String,
        targetKcal: Int,
        targetProteinG: Int
    ): MealSlotPlan {
        val today = KitchenEngine.effectiveMealDateIso()
        val zoneNameById = blob.zones.associate { it.id to it.name }
        val activeItems = blob.items.filter { it.fillLevel != "EMPTY" }.take(35)
        val pantryLines = activeItems.joinToString("\n") {
            "${it.name}|${zoneNameById[it.zoneId] ?: "Kitchen"}|${KitchenEngine.formatQty(it.estimatedPortions, it.portionUnit)}"
        }.ifBlank { "(Starter pantry)" }
        val gearLines = (blob.profile.equipment + blob.utensils.map { it.name }).distinct().joinToString(", ").ifBlank { "Air Fryer, Frying Pan" }
        val strictAvoid = (KitchenDefaults.STRICT_BANNED_FOODS + blob.profile.avoidedFoods).distinct().joinToString(", ")
        val rulesText = formatRulesBlock(blob.profile)

        val systemText = """
            You are Tijori Chef — solo Nepali cooking co-pilot in Kathmandu.
            HARD BAN: NEVER include Buff, Pork, or anything in [$strictAvoid]. Mutton is Weekend / Rare only.
            STANDING RULES: $rulesText.
            Solo eyeball measures only (no kitchen scale). Strict JSON only.
        """.trimIndent()
        val userText = """
            Replace the "$targetSlot" meal for today ($today). Reason: "$reason".
            Target: ~${targetKcal.coerceIn(150, 1200)} kcal, ~${targetProteinG.coerceIn(10, 100)}g protein.
            Gear & vada: $gearLines
            Pantry: $pantryLines
            Respond ONLY with JSON:
            {
              "slot": "$targetSlot", "title": "Dish name", "cookMinutes": 15,
              "gearBadge": ["Air Fryer"], "vesselsUsed": ["Air Fryer basket"], "prepAhead": "",
              "kcal": $targetKcal, "proteinG": $targetProteinG, "expiryRescue": "",
              "ingredients": ["1 solo chicken pack (~200g)", "1 tsp oil"],
              "steps": ["Step 1...", "Air fry 12 min at 190°C..."],
              "usesPantryNames": ["Chicken"]
            }
        """.trimIndent()
        val res = AiClient.callKitchenWithPriority(systemText, userText, null, true, 2048, false, "HIGH")
        if (res.text.isNullOrBlank()) throw RuntimeException(res.diagnostic.ifBlank { "AI busy — try again" })
        val m = AiClient.parseJsonObjectShared(res.text) ?: throw RuntimeException("Could not parse swapped meal")
        return parseMealSlotPlan(m, fallbackSlot = targetSlot, fallbackKcal = targetKcal, fallbackProt = targetProteinG)
            ?: throw RuntimeException("Empty meal returned")
    }

    private fun formatRulesBlock(profile: KitchenProfile): String = profile.preferenceRules
        .map { it.text.trim() }
        .filter { it.isNotBlank() }
        .joinToString("; ")
        .ifBlank { "none" }

    /**
     * Gemini structured-output responseSchema for Kitchen Chat action JSON.
     * Prevents malformed or truncated action cards when paired with generous maxOutputTokens.
     */
    fun buildKitchenChatResponseSchema(): JsonObject {
        fun prim(t: String) = JsonObject().apply { addProperty("type", t) }
        fun arr(items: JsonObject) = JsonObject().apply {
            addProperty("type", "ARRAY")
            add("items", items)
        }
        fun obj(props: Map<String, JsonObject>, req: List<String> = emptyList()) = JsonObject().apply {
            addProperty("type", "OBJECT")
            add("properties", JsonObject().apply { props.forEach { (k, v) -> add(k, v) } })
            if (req.isNotEmpty()) {
                add("required", com.google.gson.JsonArray().apply { req.forEach { add(it) } })
            }
        }
        val pantryUpdateSchema = obj(
            mapOf(
                "name" to prim("STRING"),
                "action" to prim("STRING"),
                "fillLevel" to prim("STRING"),
                "category" to prim("STRING"),
                "zoneHint" to prim("STRING"),
                "portions" to prim("INTEGER"),
                "portionUnit" to prim("STRING")
            ),
            req = listOf("name", "action")
        )
        val shopItemSchema = obj(
            mapOf(
                "name" to prim("STRING"),
                "category" to prim("STRING"),
                "quantityHint" to prim("STRING"),
                "estPriceRs" to prim("NUMBER"),
                "reason" to prim("STRING")
            ),
            req = listOf("name")
        )
        val swapMealSchema = obj(
            mapOf(
                "slot" to prim("STRING"),
                "title" to prim("STRING"),
                "cookMinutes" to prim("INTEGER"),
                "gearBadge" to arr(prim("STRING")),
                "vesselsUsed" to arr(prim("STRING")),
                "prepAhead" to prim("STRING"),
                "kcal" to prim("INTEGER"),
                "proteinG" to prim("INTEGER"),
                "expiryRescue" to prim("STRING"),
                "ingredients" to arr(prim("STRING")),
                "steps" to arr(prim("STRING")),
                "usesPantryNames" to arr(prim("STRING"))
            ),
            req = listOf("title", "kcal", "proteinG")
        )
        val actionSchema = obj(
            mapOf(
                "type" to prim("STRING"),
                "summary" to prim("STRING"),
                "mealTitle" to prim("STRING"),
                "mealSlot" to prim("STRING"),
                "kcal" to prim("INTEGER"),
                "proteinG" to prim("INTEGER"),
                "ateOutside" to prim("BOOLEAN"),
                "usesPantryNames" to arr(prim("STRING")),
                "pantryUpdates" to arr(pantryUpdateSchema),
                "shopItems" to arr(shopItemSchema),
                "swapIndex" to prim("INTEGER"),
                "targetDate" to prim("STRING"),
                "swapMeal" to swapMealSchema,
                "ruleText" to prim("STRING")
            ),
            req = listOf("type", "summary")
        )
        return obj(
            mapOf(
                "reply" to prim("STRING"),
                "actions" to arr(actionSchema)
            ),
            req = listOf("reply", "actions")
        )
    }

    fun sendKitchenChat(
        blob: KitchenStateBlob,
        userText: String,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4",
        imagePath: String? = null,
        imagePaths: List<String> = emptyList(),
        recentTurns: List<KitchenChatMessage> = emptyList()
    ): KitchenChatMessage {
        val todayStr = KitchenEngine.effectiveMealDateIso()
        val today = runCatching { LocalDate.parse(todayStr) }.getOrElse { LocalDate.now() }
        val todayLogs = blob.mealLogs.filter { it.date == todayStr }
        val eatenKcal = todayLogs.sumOf { it.kcal }
        val eatenProt = todayLogs.sumOf { it.proteinG }
        val remKcal = (blob.profile.dailyKcalTarget - eatenKcal).coerceAtLeast(0)
        val remProt = (blob.profile.dailyProteinTarget - eatenProt).coerceAtLeast(0)
        val activeItems = blob.items.filter { it.fillLevel != "EMPTY" && !KitchenEngine.isStapleItem(it) }.take(30)
        val stapleNames = blob.items.filter { it.fillLevel != "EMPTY" && KitchenEngine.isStapleItem(it) }.map { it.name }.take(15).joinToString(", ")
        val expiring = KitchenEngine.computeExpiringSoon(blob.items, today).take(6).joinToString(", ") { it.shortLabel }.ifBlank { "none" }
        val activeSummary = activeItems.joinToString(", ") {
            "${it.name}(${KitchenEngine.formatQty(it.estimatedPortions, it.portionUnit)})"
        }.ifBlank { "empty" }
        val vadaSummary = (blob.profile.equipment + blob.utensils.map { it.name }).distinct().take(16).joinToString(", ")
        val tonightSummary = KitchenEngine.computeTonightOptions(blob, todayStr).mapIndexed { i, m -> "#${i + 1} ${m.title}(${m.cookMinutes}m)" }.joinToString(" | ")
        val logsSummary = todayLogs.joinToString(", ") { "${it.title}(${it.kcal}k/${it.proteinG}P)" }.ifBlank { "none" }
        val strictAvoid = (KitchenDefaults.STRICT_BANNED_FOODS + blob.profile.avoidedFoods).distinct().joinToString(", ")
        val rulesText = formatRulesBlock(blob.profile)
        val historyText = recentTurns.takeLast(4).joinToString("\n") { "${it.role.take(1).uppercase()}: ${it.text.take(120)}" }

        val allPaths = (imagePaths + listOfNotNull(imagePath)).filter { it.isNotBlank() }.distinct().take(6)
        val imgB64List = allPaths.mapNotNull { path ->
            try { AiClient.compressReceiptToBase64(path, maxSide = 1024, quality = 80) } catch (ignored: Exception) { null }
        }

        // Static instructions first so implicit prefix caching works across turns
        val systemText = """
            Tijori Kitchen Chat — concise Nepanglish cooking co-pilot for a solo man in Kathmandu (9-6 job, home ~7 PM, cold mornings).
            Understand Nepanglish (chiura, aalu, dalmoth, besar, kachaura, mutthi, momo, sattu, bheli, jwano, dahi, doodh, saag, vada).
            HARD BAN: NEVER suggest Buff, Pork, or [$strictAvoid]. Mutton = Weekend/Rare only.
            Reply in 2-3 crisp sentences, no markdown.
            Include "actions" cards when user logs food, updates/buys groceries, requests buy list items, swaps a meal, or states a standing rule/preference to remember.
            If multiple photos are attached, inspect ALL of them together alongside the user's message so nothing is missed!
            LOG_MEAL: populate "usesPantryNames" with Active items eaten (when ateOutside=false) for auto-deduction.
            UPDATE_PANTRY: action is ADD_OR_RESTOCK | MARK_EMPTY | SET_FILL. Use real units (pieces for eggs, g/packs for chicken, cups/ml for milk/curd) and "Freezer" zone for frozen chicken.
            SWAP_TONIGHT / SWAP_MEAL: include "targetDate" (YYYY-MM-DD) when swapping a non-today day, and "slot" (Morning|Lunch / Khaja|Dinner).
            SAVE_RULE: when user states a lasting preference, correction, or habit ("remember I...", "always assume...", "my protein shake is..."), emit {"type":"SAVE_RULE","summary":"Remember: ...","ruleText":"..."}.
            JSON keys: {"reply":"...","actions":[{"type":"...","summary":"...","mealTitle":"","mealSlot":"","kcal":0,"proteinG":0,"ateOutside":false,"usesPantryNames":[],"pantryUpdates":[{"name":"","action":"","fillLevel":"","category":"","zoneHint":"","portions":0,"portionUnit":""}],"shopItems":[{"name":"","category":"","quantityHint":"","estPriceRs":0,"reason":""}],"swapIndex":0,"targetDate":"","swapMeal":{"slot":"","title":"","cookMinutes":15,"gearBadge":[],"vesselsUsed":[],"prepAhead":"","kcal":0,"proteinG":0,"expiryRescue":"","ingredients":[],"steps":[],"usesPantryNames":[]},"ruleText":""}]}.
            Strict JSON only.
        """.trimIndent()

        val attachmentTag = buildList {
            if (imgB64List.size == 1) add("1 photo attached")
            else if (imgB64List.size > 1) add("${imgB64List.size} photos attached")
            if (!audioB64.isNullOrBlank()) add("voice note attached")
        }.joinToString(", ")
        val defaultInput = when {
            !audioB64.isNullOrBlank() && imgB64List.isNotEmpty() -> "Listen to the voice note and inspect ALL ${imgB64List.size} attached photo(s) together."
            !audioB64.isNullOrBlank() -> "Listen to the attached voice note in Nepali/English and respond accurately."
            imgB64List.size > 1 -> "Inspect ALL ${imgB64List.size} attached photos together (plates/groceries/bills) and propose the right action card(s)."
            imgB64List.size == 1 -> "Inspect the attached photo and propose the right action card(s)."
            else -> ""
        }
        val effectiveUserInput = when {
            userText.isNotBlank() && attachmentTag.isNotBlank() -> "[$attachmentTag] $userText"
            userText.isNotBlank() -> userText
            else -> defaultInput
        }

        // Static pantry snapshot & schema prefix FIRST, dynamic conversation/input LAST for prefix caching
        val prompt = """
            STANDING RULES: $rulesText
            ACTIVE PANTRY: $activeSummary
            STAPLES: $stapleNames | GEAR: $vadaSummary
            SUPPORTED ACTION TYPES: LOG_MEAL, UPDATE_PANTRY, ADD_SHOP_ITEMS, SWAP_TONIGHT, SWAP_MEAL, SAVE_RULE.

            TODAY ($todayStr): Left ${remKcal}kcal, ${remProt}gP | Logged: $logsSummary
            TONIGHT: $tonightSummary | EXPIRING: $expiring
            HISTORY:
            $historyText

            USER: $effectiveUserInput
        """.trimIndent()

        val hasMedia = imgB64List.isNotEmpty() || !audioB64.isNullOrBlank()
        val fastChain = if (hasMedia) AiModelRouter.KITCHEN_CHAT_MULTIMODAL_CHAIN else AiModelRouter.KITCHEN_CHAT_TEXT_CHAIN
        val res = AiClient.callKitchenWithPriority(
            systemText = systemText,
            userText = prompt,
            imageB64 = null,
            expectJson = true,
            maxTokens = if (hasMedia) 3072 else 2560,
            isVision = hasMedia,
            thinkingLevel = if (hasMedia) "LOW" else "MINIMAL",
            audioB64 = audioB64,
            audioMimeType = audioMimeType,
            imageB64List = imgB64List,
            useFastTimeout = true,
            chainOverride = fastChain,
            responseSchema = buildKitchenChatResponseSchema(),
            totalDeadlineMs = if (hasMedia) 40_000L else 30_000L,
            maxAttempts = 4
        )
        if (res.text.isNullOrBlank()) throw RuntimeException(res.diagnostic.ifBlank { "Kitchen Chat AI busy — try again" })
        return KitchenEngine.parseKitchenChatResponse(res.text, res.modelLabel)
    }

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

        val hasAudio = !audioB64.isNullOrBlank()
        val res = AiClient.callKitchenWithPriority(
            systemText = systemText,
            userText = prompt,
            imageB64 = null,
            expectJson = true,
            maxTokens = if (hasAudio) 768 else 512,
            isVision = hasAudio,
            thinkingLevel = if (hasAudio) "LOW" else "MINIMAL",
            audioB64 = audioB64,
            audioMimeType = audioMimeType,
            useFastTimeout = true,
            chainOverride = if (hasAudio) AiModelRouter.KITCHEN_CHAT_MULTIMODAL_CHAIN else AiModelRouter.KITCHEN_CHAT_TEXT_CHAIN,
            totalDeadlineMs = if (hasAudio) 30_000L else 20_000L,
            maxAttempts = 3
        )
        val raw = res.text ?: return "Couldn't reach the chef right now — check the step timer or try again."
        val obj = AiClient.parseJsonObjectShared(raw)
        return obj?.get("answer")?.asString?.trim()?.takeIf { it.isNotBlank() } ?: raw.take(220)
    }

    fun defaultSlotForClock(): String {
        val now = java.time.LocalTime.now()
        return KitchenEngine.timeWindowSlot(now.hour, now.minute)
    }

    private fun parseMealSlotPlan(
        m: JsonObject,
        fallbackSlot: String = "Dinner",
        fallbackKcal: Int = 460,
        fallbackProt: Int = 34
    ): MealSlotPlan? {
        val title = m.get("title")?.asString?.trim().orEmpty()
        if (title.isBlank()) return null
        val legacyGear = m.get("gear")?.asString?.trim().orEmpty()
        val rawBadges = readStrList(m, "gearBadge")
        val rawVessels = readStrList(m, "vesselsUsed")
        val cleanBadges = KitchenEngine.sanitizeGearBadge(rawBadges, legacyGear)
        val vessels = rawVessels.ifEmpty {
            legacyGear.split(",", "+").map { it.trim() }.filter { it.isNotBlank() }
        }
        return MealSlotPlan(
            slot = KitchenEngine.normalizeSlot(m.get("slot")?.asString?.trim().orEmpty().ifBlank { fallbackSlot }),
            title = title,
            cookMinutes = (m.get("cookMinutes")?.asInt ?: 15).coerceIn(1, 90),
            gear = cleanBadges.joinToString(", "),
            gearBadge = cleanBadges,
            vesselsUsed = vessels,
            prepAhead = m.get("prepAhead")?.asString?.trim().orEmpty(),
            kcal = (m.get("kcal")?.asInt ?: fallbackKcal).coerceIn(50, 1500),
            proteinG = (m.get("proteinG")?.asInt ?: fallbackProt).coerceIn(0, 150),
            expiryRescue = m.get("expiryRescue")?.asString?.trim().orEmpty(),
            ingredients = readStrList(m, "ingredients"),
            steps = readStrList(m, "steps"),
            usesPantryNames = readStrList(m, "usesPantryNames")
        )
    }

    private fun readStrList(o: JsonObject, key: String): List<String> {
        return o.getAsJsonArray(key)?.mapNotNull {
            try { it.asString.trim().takeIf { s -> s.isNotBlank() } } catch (ignored: Exception) { null }
        }.orEmpty()
    }
}
