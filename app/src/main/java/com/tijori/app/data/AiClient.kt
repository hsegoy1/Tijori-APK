package com.tijori.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

data class ReceiptScanOutcome(
    val vendor: String,
    val totalAmount: Double,
    val category: String,
    val subcategory: String,
    val date: String,
    val items: List<QueuedReceiptItem>,
    val modelUsed: String
)

object AiClient {
    private const val OR_URL = "https://openrouter.ai/api/v1/chat/completions"
    private const val XAI_URL = "https://api.x.ai/v1/chat/completions"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val gson = Gson()
    private val chatHistory = mutableListOf<Pair<String, String>>()
    internal const val NO_KEYS_MSG = "No AI API key configured — add one in Settings → API Keys"

    @Volatile private var apiKeyEntries: List<ApiKeyEntry> = emptyList()
    @Volatile private var userGeminiKeys: List<String> = emptyList()
    @Volatile private var userOpenRouterKey: String = ""
    @Volatile var lastAnalysisDiagnostic: String = ""

    fun configureApiKeys(entries: List<ApiKeyEntry>) {
        apiKeyEntries = entries.filter { it.apiKey.isNotBlank() }
        userGeminiKeys = AiModelRouter.poolEnabledKeysByProvider(apiKeyEntries, ApiProvider.GEMINI)
        userOpenRouterKey = AiModelRouter.poolEnabledKeysByProvider(apiKeyEntries, ApiProvider.OPENROUTER).firstOrNull().orEmpty()
    }

    fun configureKeys(geminiKeys: List<String>, openRouterKey: String) {
        userGeminiKeys = geminiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        userOpenRouterKey = openRouterKey.trim()
    }

    fun getEffectiveGeminiKeys(): List<String> {
        val fromPool = AiModelRouter.poolEnabledKeysByProvider(apiKeyEntries, ApiProvider.GEMINI)
        return if (fromPool.isNotEmpty()) fromPool else userGeminiKeys
    }

    fun getEffectiveOpenRouterKeys(): List<String> {
        val fromPool = AiModelRouter.poolEnabledKeysByProvider(apiKeyEntries, ApiProvider.OPENROUTER)
        return if (fromPool.isNotEmpty()) fromPool else listOfNotNull(userOpenRouterKey.takeIf { it.isNotBlank() })
    }

    fun getEffectiveOpenRouterKey(): String =
        getEffectiveOpenRouterKeys().firstOrNull().orEmpty()

    fun getEffectiveXaiKeys(): List<String> =
        AiModelRouter.poolEnabledKeysByProvider(apiKeyEntries, ApiProvider.XAI)

    fun hasAnyApiKey(): Boolean =
        getEffectiveGeminiKeys().isNotEmpty() || getEffectiveOpenRouterKeys().isNotEmpty() || getEffectiveXaiKeys().isNotEmpty()

    fun getUnifiedKeyPoolSummary(): String {
        val g = getEffectiveGeminiKeys().size
        val o = getEffectiveOpenRouterKeys().size
        val x = getEffectiveXaiKeys().size
        if (g == 0 && o == 0 && x == 0) return "0 keys added"
        return buildList {
            if (g > 0) add("$g Gemini")
            if (o > 0) add("$o OpenRouter")
            if (x > 0) add("$x xAI")
        }.joinToString(" · ") + " enabled"
    }

    fun clearChatHistory() { chatHistory.clear() }

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(240, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    // Fast interactive client with bounded deadlines so dead/stalled models fail over quickly
    private val chatHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val DEEP_ANALYSIS_CHAIN get() = AiModelRouter.DEEP_ANALYSIS_CHAIN
    private val FAST_VISION_CHAIN get() = AiModelRouter.FAST_VISION_CHAIN
    private val FAST_ENTRY_CHAIN get() = AiModelRouter.FAST_ENTRY_CHAIN

    fun compressReceiptToBase64(imagePath: String, maxSide: Int = 2200, quality: Int = 92): String {
        val file = File(imagePath)
        if (!file.exists()) throw IllegalStateException("Receipt image missing")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imagePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = BitmapFactory.decodeFile(imagePath, opts)
            ?: throw IllegalStateException("Could not decode receipt image")

        val exif = try { ExifInterface(imagePath) } catch (ignored: Exception) { null }
        val rot = when (exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (rot != 0f) {
            val m = Matrix().apply { postRotate(rot) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated != bmp) bmp.recycle()
            bmp = rotated
        }

        val w = bmp.width
        val h = bmp.height
        if (w > maxSide || h > maxSide) {
            val scale = maxSide.toFloat() / maxOf(w, h).toFloat()
            val nw = (w * scale).toInt().coerceAtLeast(1)
            val nh = (h * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
            if (scaled != bmp) bmp.recycle()
            bmp = scaled
        }

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        bmp.recycle()
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    fun scanReceiptImage(imagePath: String): ReceiptScanOutcome {
        val b64 = compressReceiptToBase64(imagePath, maxSide = 2200, quality = 92)
        val today = todayIso()
        val prompt = """
            You are scanning a bill, light-shaded thermal mart receipt, restaurant bill, OR online order screenshot (e.g. Daraz "My Orders" / cart) for Tijori in Kathmandu, Nepal.
            Extract the main store/platform name AND **EVERY** visible purchased item/order in the image — NEVER stop at just the first item!
            Respond ONLY with valid JSON (no markdown):
            {
              "vendor": "Store/mart/platform name (e.g. Bhatbhateni, Big Mart, Daraz Orders)",
              "totalAmount": 1250,
              "date": "$today",
              "category": "Home food|Eating out|Transport|Home and bills|Shopping|Health|Social and fun|Admin and learning|Unsorted",
              "subcategory": "best matching subcategory",
              "items": [
                {"note": "Concise item name", "amount": 450, "category": "Home food", "subcategory": "Vegetables and fruit", "date": "$today"}
              ]
            }
            Critical pricing & multi-item rules:
            1. EXTRACT EVERY ROW/ORDER: Read faint/light thermal text carefully top-to-bottom. On multi-seller screenshots like Daraz "My Orders", include ALL visible orders (even if an order's bottom total is cropped, use its item price).
            2. NO SEPARATE DISCOUNT LINE: NEVER include "Discount", "Voucher", "Coupon", or negative rows in "items".
            3. FINAL PRICE AFTER DISCOUNT:
               - If an order card shows both an item price and a final "Total(1 Item): Rs. X" (post-voucher/shipping), ALWAYS use the final "Total" amount X!
               - If a paper mart bill shows gross item prices above and a bill-level discount/VAT at the bottom, put the final net grand total paid in "totalAmount" and return each item's price so it reflects the final price paid.
            4. Currency is NPR / Rs. Strip "Rs", "Rs.", "NPR", and commas. Use numbers only.
            5. Categorize EACH item individually (e.g., Eggs -> Home food, Soap -> Home and bills, Massage Gun -> Health, Car Cushion -> Transport, Gloves -> Shopping).
            6. If a clear AD date (YYYY-MM-DD) is visible, use it; otherwise use "$today".
        """.trimIndent()

        var lastErr = "All AI vision models busy — tap Retry when online"
        for ((provider, model) in FAST_VISION_CHAIN) {
            try {
                val raw = callModelWithRotation(
                    provider = provider,
                    model = model,
                    systemText = "You accurately OCR faint thermal mart bills and multi-order app screenshots into strict JSON containing EVERY visible item at its final post-discount price.",
                    userText = prompt,
                    imageB64 = b64,
                    expectJson = true,
                    maxTokens = 4096
                ).first ?: continue
                val obj = parseJsonObject(raw) ?: continue
                val vendor = obj.get("vendor")?.asString?.trim().orEmpty().ifBlank { "Scanned receipt" }
                val date = obj.get("date")?.asString?.trim()?.takeIf { it.length == 10 } ?: today
                val cat = obj.get("category")?.asString?.trim().orEmpty().ifBlank { "Shopping" }
                val sub = obj.get("subcategory")?.asString?.trim().orEmpty().ifBlank {
                    TijoriCategories.EXPENSE[cat]?.firstOrNull() ?: "Uncategorized"
                }
                val parsedItems = mutableListOf<QueuedReceiptItem>()
                val arr = obj.getAsJsonArray("items")
                if (arr != null) {
                    for (el in arr) {
                        val io = el.asJsonObject
                        val amt = try { io.get("amount")?.asDouble ?: 0.0 } catch (ignored: Exception) {
                            try { io.get("amount")?.asString?.replace(",", "")?.trim()?.toDoubleOrNull() ?: 0.0 } catch (ignored2: Exception) { 0.0 }
                        }
                        if (amt != 0.0) {
                            val icat = io.get("category")?.asString?.trim()?.takeIf { TijoriCategories.EXPENSE.containsKey(it) } ?: cat
                            val isub = io.get("subcategory")?.asString?.trim()?.takeIf { it.isNotBlank() }
                                ?: (TijoriCategories.EXPENSE[icat]?.firstOrNull() ?: sub)
                            parsedItems.add(
                                QueuedReceiptItem(
                                    note = io.get("note")?.asString?.trim().orEmpty().ifBlank { vendor },
                                    amount = amt,
                                    category = icat,
                                    subcategory = isub,
                                    date = io.get("date")?.asString?.trim()?.takeIf { it.length == 10 } ?: date
                                )
                            )
                        }
                    }
                }
                val printedTotal = try { obj.get("totalAmount")?.asDouble ?: 0.0 } catch (ignored: Exception) {
                    try { obj.get("totalAmount")?.asString?.replace(",", "")?.trim()?.toDoubleOrNull() ?: 0.0 } catch (ignored2: Exception) { 0.0 }
                }
                // Deterministically strip discount rows & proportionally adjust items to match printed final grand total
                val reconciledItems = ReceiptMath.reconcileFinalItemPrices(parsedItems, printedTotal)
                val finalTotal = if (reconciledItems.isNotEmpty()) reconciledItems.sumOf { it.amount } else printedTotal
                if (finalTotal <= 0.0 && reconciledItems.isEmpty()) continue
                val finalItems = if (reconciledItems.isEmpty()) {
                    listOf(QueuedReceiptItem(vendor, finalTotal, cat, sub, date))
                } else reconciledItems

                return ReceiptScanOutcome(
                    vendor = vendor,
                    totalAmount = finalItems.sumOf { it.amount },
                    category = cat,
                    subcategory = sub,
                    date = date,
                    items = finalItems,
                    modelUsed = model.substringAfterLast("/").removeSuffix(":free")
                )
            } catch (e: Exception) {
                lastErr = e.message ?: "Scan error"
            }
        }
        throw RuntimeException(lastErr)
    }

    fun generatePeriodInsight(
        periodType: String,
        entries: List<Entry>,
        rentLedger: RentLedger?,
        confirmedNoSpendToday: Boolean = false,
        priorReport: AiInsightDoc? = null
    ): AiInsightDoc {
        val today = LocalDate.now()
        val todayStr = today.toString()
        val startDate = when (periodType) {
            "weekly" -> today.minusDays(6).toString()
            "monthly" -> today.withDayOfMonth(1).toString()
            else -> todayStr
        }
        val periodLabel = when (periodType) {
            "weekly" -> "Last 7 days ($startDate to $todayStr)"
            "monthly" -> "${today.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${today.year}"
            else -> "Today ($todayStr)"
        }
        val deduped = FinanceEngine.dedupeSplitGroups(entries)
        val periodEntries = deduped.filter { it.date >= startDate && it.date <= todayStr }
        val periodSpend = periodEntries.filter { it.type == "expense" || it.type == "split" }.sumOf { it.amount }
        val periodIncome = periodEntries.filter { it.type == "income" }.sumOf { it.amount }

        val correctness = FinanceEngine.computePeriodCorrectness(periodType, entries, rentLedger, today)
        val dossier = FinanceEngine.buildAnalysisDossier(
            periodType = periodType,
            entries = entries,
            rentLedger = rentLedger,
            confirmedNoSpendToday = confirmedNoSpendToday,
            priorReport = priorReport,
            today = today
        )

        val systemInstruction = """
            You are Tijori's flagship personal financial analyst for a single working professional living in Kathmandu, Nepal (currency: Rs. / NPR).
            Tone: candid, calm, specific, zero fluff, zero generic budget lecturing.

            STRICT GROUNDING RULES:
            1. Every claim MUST cite an exact Rs. figure, repeat count, or verbatim transaction description from <transactions> or <precomputed_stats>.
            2. NEVER re-sum totals or invent numbers; trust <precomputed_stats> and <snapshot>.
            3. NEVER write vague filler ("cook more", "track expenses", "exercise regularly"). If no health/gym spend exists in the data, do not invent gym commentary.
            4. Check <prior_report>: if present, briefly evaluate whether the user followed the prior tip in "followUpCheck".
            5. Use this exact 100-point scoring rubric for "healthScore":
               - Spending pace vs comparable baseline (0-30 pts)
               - Food & habit quality from actual descriptions: home groceries/protein vs khaja/tea/delivery (0-25 pts)
               - Liquidity, Credit Card carry & BS Rent readiness (0-25 pts)
               - Split collection & logging discipline (0-20 pts; reward confirmed_no_spend)
            6. Output ONLY a single valid JSON object matching the exact requested keys. No markdown fences.
        """.trimIndent()

        val lensInstruction = when (periodType) {
            "weekly" -> """
                LENS: WEEKLY BEHAVIORAL AUDIT (7 days vs prior 7 days).
                - Audit actual descriptions in <transactions>: home groceries & protein vs khaja/tea/eating out/delivery.
                - Highlight weekday vs weekend patterns and top 2-3 repeated description leaks with counts & Rs.
                - Give 2-3 realistic, costed smartSwaps referencing exact items from the user's own descriptions.
            """.trimIndent()
            "monthly" -> """
                LENS: MONTHLY STRATEGIC CASHFLOW & FORECAST.
                - Evaluate full-month inflow vs outflow, True Liquid shift, BS Rent & Credit Card carry, and overdue splits.
                - Identify the top 3 recurring description drains across the full month and give realistic monthly savings swaps.
                - Produce a grounded next-month expectedTotal forecast, upcoming fixed bills, and 2-3 sharp watchlist caps.
            """.trimIndent()
            else -> """
                LENS: DAILY TACTICAL CHECK-IN (15-second evening brief).
                - Inspect today's exact descriptions against the 7-day rhythm and 30-day daily average.
                - Call out 1 real win or 1 real leak from today (or praise confirmed_no_spend / note if nothing logged yet).
                - Flag any unpaid BS Rent, unpaid CC items, or overdue splits (>7 days) if actionable.
                - Give 1 sharp, costed action for tomorrow in "tip" and a crisp <=110 char "widgetBrief" for the home-screen widget.
            """.trimIndent()
        }

        val userPrompt = """
            $lensInstruction

            $dossier

            Respond ONLY with valid JSON:
            {
              "healthScore": 0-100,
              "healthSummary": "1 sharp sentence citing exact Rs. numbers and pace delta",
              "widgetBrief": "Ultra-concise <=105 char insight + Rs. number for the 4x4 home-screen widget",
              "tip": "1 concrete highest-leverage action with exact Rs. impact",
              "followUpCheck": "1 short line checking progress vs prior_report tip, or empty string if none",
              "findings": [
                {"type":"win|leak|alert|pattern","title":"short title","desc":"specific description/Rs. evidence under 22 words","suggestion":"concrete costed action"}
              ],
              "foodAndHabits": {
                "foodAudit": "specific readout comparing home groceries vs eating out/khaja using actual descriptions",
                "spendingHabits": "micro-leaks, payment split, or weekday/weekend pattern with exact Rs.",
                "smartSwaps": [
                  {"insteadOf":"exact item/habit + Rs.","tryThis":"realistic Kathmandu swap","monthlySavingRs":600,"lifeBenefit":"concise benefit"}
                ]
              },
              "forecast": {"expectedTotal": 0, "rationale": "pace + upcoming rent/CC bills", "upcomingFixed": "exact rent or CC due", "riskDays": "spike weekdays"},
              "trajectory": {"direction": "improving|stable|declining", "evidence": "1 sentence with exact numbers"},
              "watchlist": [{"what": "specific item/description to watch", "threshold": "Rs. cap"}]
            }
        """.trimIndent()

        var lastErr = "All AI analyst models busy — try again shortly"
        val trace = mutableListOf<String>()
        for ((provider, model) in DEEP_ANALYSIS_CHAIN) {
            try {
                val thinkLvl = if (provider == "gemini" && model.startsWith("gemini-4")) "HIGH" else null
                val maxTok = if (provider == "gemini") 65536 else 8192
                val outcome = callModelWithRotation(
                    provider = provider,
                    model = model,
                    systemText = systemInstruction,
                    userText = userPrompt,
                    imageB64 = null,
                    expectJson = true,
                    maxTokens = maxTok,
                    thinkingLevel = thinkLvl
                )
                val raw = outcome.first
                if (raw.isNullOrBlank()) {
                    trace.add("$model: ${outcome.second}")
                    lastErr = outcome.second
                    continue
                }
                val r = parseJsonObject(raw)
                if (r == null) {
                    trace.add("$model: invalid JSON (${outcome.second})")
                    lastErr = "$model returned invalid JSON"
                    continue
                }
                val label = model.substringAfterLast("/").removeSuffix(":free")
                lastAnalysisDiagnostic = AiModelRouter.formatDiagnostic(label, AiModelRouter.PRIMARY_ANALYST_MODEL, thinkLvl, trace)

                val findingsArr = r.getAsJsonArray("findings") ?: r.getAsJsonArray("insights")
                val insights = findingsArr?.mapNotNull { el ->
                    val o = el.asJsonObject
                    val rawType = o.get("type")?.asString ?: "info"
                    val mappedType = when (rawType.lowercase()) {
                        "win" -> "success"
                        "leak", "alert" -> "warning"
                        else -> rawType
                    }
                    InsightItem(
                        type = mappedType,
                        title = o.get("title")?.asString ?: "",
                        desc = o.get("desc")?.asString ?: "",
                        suggestion = o.get("suggestion")?.asString ?: ""
                    )
                }.orEmpty()

                val patterns = r.getAsJsonArray("patterns")?.mapNotNull { el ->
                    val o = el.asJsonObject
                    PatternItem(o.get("title")?.asString ?: "", o.get("desc")?.asString ?: "")
                }.orEmpty()

                val lcObj = r.getAsJsonObject("foodAndHabits") ?: r.getAsJsonObject("lifestyleCoach")
                val lc = if (lcObj != null) {
                    val swaps = lcObj.getAsJsonArray("smartSwaps")?.mapNotNull { el ->
                        val so = el.asJsonObject
                        SmartSwapItem(
                            insteadOf = so.get("insteadOf")?.asString ?: "",
                            tryThis = so.get("tryThis")?.asString ?: "",
                            monthlySavingRs = so.get("monthlySavingRs")?.asDouble ?: 0.0,
                            lifeBenefit = so.get("lifeBenefit")?.asString ?: ""
                        )
                    }.orEmpty()
                    val gatedSwaps = if (correctness.repeatCandidates3Plus.isEmpty()) emptyList() else swaps
                    LifestyleCoach(
                        foodAudit = lcObj.get("foodAudit")?.asString ?: "",
                        healthAndFitness = lcObj.get("healthAndFitness")?.asString ?: "",
                        spendingHabits = lcObj.get("spendingHabits")?.asString ?: "",
                        smartSwaps = gatedSwaps
                    )
                } else null

                val fcObj = r.getAsJsonObject("forecast")
                val cashToLeaveStr = if (correctness.cashStillToLeave > 0.5) {
                    "Cash still to leave: ${fmtRs(correctness.cashStillToLeave)} (card ${fmtRs(correctness.cardOutstanding)} + rent ${fmtRs(correctness.unpaidRent)}; not added to spend)"
                } else {
                    "No unpaid rent or card balance"
                }
                val fc = ForecastInfo(
                    expectedTotal = correctness.forecast.expectedMonthSpend,
                    rationale = correctness.forecast.rationale,
                    upcomingFixed = cashToLeaveStr,
                    riskDays = correctness.peakWeekday?.dayOfWeek ?: (fcObj?.get("riskDays")?.asString ?: "")
                )

                val trObj = r.getAsJsonObject("trajectory")
                val tr = if (trObj != null) TrajectoryInfo(
                    direction = trObj.get("direction")?.asString ?: "stable",
                    evidence = trObj.get("evidence")?.asString ?: ""
                ) else null

                val wl = r.getAsJsonArray("watchlist")?.mapNotNull { el ->
                    val wo = el.asJsonObject
                    WatchlistItem(wo.get("what")?.asString ?: "", wo.get("threshold")?.asString ?: "")
                }.orEmpty()

                val tipText = r.get("tip")?.asString ?: ""
                val briefText = r.get("widgetBrief")?.asString?.trim().orEmpty().ifBlank { tipText.take(110) }

                return AiInsightDoc(
                    periodType = periodType,
                    periodLabel = periodLabel,
                    day = todayStr,
                    generatedAt = Instant.now().toString(),
                    model = label,
                    healthScore = (r.get("healthScore")?.asInt ?: 65).coerceIn(0, 100),
                    healthSummary = r.get("healthSummary")?.asString ?: "",
                    periodSpend = periodSpend,
                    periodIncome = periodIncome,
                    tip = tipText,
                    widgetBrief = briefText,
                    followUpCheck = r.get("followUpCheck")?.asString?.trim().orEmpty(),
                    insights = insights,
                    patterns = patterns,
                    lifestyleCoach = lc,
                    forecast = fc,
                    trajectory = tr,
                    watchlist = wl
                )
            } catch (e: Exception) {
                val msg = e.message ?: "AI error"
                trace.add("$model: $msg")
                lastErr = msg
            }
        }
        lastAnalysisDiagnostic = trace.joinToString(" | ").take(260)
        throw RuntimeException(lastErr)
    }

    fun handleAiCommand(
        text: String,
        entries: List<Entry>,
        rentLedger: RentLedger?
    ): AiChatActionResult {
        val today = todayIso()
        val summary = FinanceEngine.computeSummary(entries)
        val people = FinanceEngine.computePeopleSummaries(entries)
            .filter { kotlin.math.abs(it.balance) > 0.5 }
            .map { mapOf("person" to it.name, "balance" to it.balance.toInt()) }
        val rentRem = rentLedger?.let { NepaliCalendar.rentRemainingMonths(it, entries) }.orEmpty()
        val rentTill = rentLedger?.let { NepaliCalendar.rentPaidTill(it, entries)?.let { k -> NepaliCalendar.absToLabel(k) } } ?: "unknown"
        val deduped = FinanceEngine.dedupeSplitGroups(entries)
        val curYm = today.take(7)
        val catSpend = deduped
            .filter { (it.type == "expense" || it.type == "split") && it.date.startsWith(curYm) }
            .groupBy { it.category }
            .mapValues { (_, list) -> list.sumOf { it.amount }.toInt() }
            .entries.sortedByDescending { it.value }.take(6)
            .map { mapOf("category" to it.key, "amount" to it.value) }

        val recent = deduped
            .sortedWith(compareByDescending<Entry> { it.date }.thenByDescending { it.id.toLongOrNull() ?: 0L })
            .take(12)
            .map { mapOf("id" to it.id, "date" to it.date, "type" to it.type, "amount" to it.amount.toInt(), "category" to it.category, "note" to it.note, "person" to it.person) }

        val ctx = mapOf(
            "today" to today,
            "bankBalance" to summary.bank.toInt(),
            "ccDue" to summary.ccDue.toInt(),
            "trueLiquid" to summary.trueLiquid.toInt(),
            "monthSpendSoFar" to summary.monthSpend.toInt(),
            "monthIncomeSoFar" to summary.monthIncome.toInt(),
            "topCategoriesThisMonth" to catSpend,
            "peopleBalances" to people,
            "rentPaidTill" to rentTill,
            "rentRemainingMonths" to rentRem.size,
            "rentRemainingRs" to rentRem.sumOf { it.remaining }.toInt(),
            "recentTransactions" to recent
        )

        val allTime = FinanceEngine.searchAllTimeLedger(entries, text)
        val allTimeBlock = if (allTime.matchedCount > 0) {
            val rows = allTime.topMatches.joinToString("; ") { "${it.date} ${it.note.take(28)} Rs.${it.amount.toInt()} (${it.account})" }
            "ALL-TIME LEDGER SEARCH (${allTime.queryTokens.joinToString(", ")}): ${allTime.matchedCount} matches from ${allTime.firstDate} to ${allTime.lastDate}, EXACT TOTAL = Rs.${allTime.totalAmount.toInt()}. Sample rows: $rows"
        } else "ALL-TIME LEDGER SEARCH: 0 keyword matches"

        val historyText = chatHistory.takeLast(8).joinToString("\n") { (role, msg) ->
            if (role == "user") "User: $msg" else "AI: $msg"
        }.ifBlank { "(No prior conversation)" }

        val systemPrompt = """
            You are Tijori AI — a sharp, concise financial assistant for someone in Kathmandu, Nepal. Use exact Rs. numbers from REAL DATA.

            === REAL DATA ===
            ${gson.toJson(ctx)}

            === CATEGORIES ===
            EXPENSE: Home food (Protein, Dal and staples, Vegetables and fruit, Other), Eating out (Meal, Khaja, Chiya and coffee, Delivery), Transport (Ride-hail and taxi, Public, Scooter fuel, Scooter service), Home and bills (Rent, Utilities, Internet and mobile, Household), Shopping (Clothing, Electronics, Home items), Health (Fitness, Medical, Personal care), Social and fun (Outings, Movies, Gifts), Admin and learning (Fees and documents, Courses, Subscriptions), Unsorted
            INCOME: Salary, Gift Received, Found / Refund, Loan Repayment Received, Other Income
            ACCOUNTS: Bank (default), Credit Card (ONLY these two accounts exist)

            === RESPOND WITH ONLY ONE VALID JSON OBJECT (no markdown) ===
            A) Log ONE transaction: {"type":"complete","message":"short confirm","data":{"type":"expense|income|collect|lending","amount":number,"account":"Bank|Credit Card","category":"...","subcategory":"...","date":"YYYY-MM-DD","note":"...","person":"only for lending/collect"}}
            B) Need info: {"type":"clarify","message":"short","question":"ONE short question","suggestions":["opt1","opt2"]}
            C) Multiple transactions: {"type":"multi","message":"summary","entries":[{"type":"expense","amount":50,"date":"$today","note":"...","category":"...","subcategory":"...","account":"Bank"}]}
            D) Question/analysis: {"type":"chat","message":"answer using exact REAL DATA numbers"}
            E) Delete request: {"type":"action","action":"delete_last","targetId":"id from recentTransactions","message":"confirm what will be deleted"}

            RULES: default account=Bank unless user says "card"/"credit card"/"cc"; default date=$today; "spent/bought/paid/ate/had"->expense; "got back/collected/received from [person]"->collect; "lent/gave [person]"->lending; "salary/bonus"->income; 2+ items with prices -> "multi".
        """.trimIndent()

        val userPrompt = "=== HISTORY ===\n$historyText\n\n=== CURRENT MESSAGE ===\n\"$text\"\n\nRespond ONLY with the JSON object."

        chatHistory.add("user" to text)
        var lastErr = "AI is offline or busy — try again in a minute"
        for ((provider, model) in FAST_ENTRY_CHAIN) {
            try {
                val raw = callModelWithRotation(
                    provider = provider,
                    model = model,
                    systemText = systemPrompt,
                    userText = userPrompt,
                    imageB64 = null,
                    expectJson = true,
                    maxTokens = 1500
                ).first ?: continue
                val obj = parseJsonObject(raw) ?: continue
                val modelLabel = model.substringAfterLast("/").removeSuffix(":free")
                val rType = obj.get("type")?.asString?.trim().orEmpty().ifBlank { "chat" }
                val message = obj.get("message")?.asString?.trim().orEmpty()
                val question = obj.get("question")?.asString?.trim().orEmpty()
                val suggestions = obj.getAsJsonArray("suggestions")?.mapNotNull {
                    try { it.asString } catch (ignored: Exception) { null }
                }.orEmpty()

                fun parseOne(o: JsonObject): AiParsedEntry {
                    val t = o.get("type")?.asString?.trim().orEmpty().ifBlank { "expense" }
                    val amt = o.get("amount")?.asDouble ?: 0.0
                    val accRaw = o.get("account")?.asString?.trim().orEmpty()
                    val acc = if (accRaw.equals("Credit Card", ignoreCase = true) || accRaw.equals("CC", ignoreCase = true)) "Credit Card" else "Bank"
                    val catMap = if (t == "income") TijoriCategories.INCOME else TijoriCategories.EXPENSE
                    val rawCat = o.get("category")?.asString?.trim().orEmpty()
                    val cat = if (catMap.containsKey(rawCat)) rawCat else catMap.keys.first()
                    val rawSub = o.get("subcategory")?.asString?.trim().orEmpty()
                    val sub = if (rawSub.isNotBlank() && (catMap[cat]?.contains(rawSub) == true)) rawSub else (catMap[cat]?.firstOrNull() ?: "Uncategorized")
                    val d = o.get("date")?.asString?.trim()?.takeIf { it.length == 10 } ?: today
                    val n = o.get("note")?.asString?.trim().orEmpty()
                    val p = o.get("person")?.asString?.trim().orEmpty()
                    return AiParsedEntry(t, amt, acc, cat, sub, d, n, p)
                }

                val dataObj = obj.getAsJsonObject("data")?.let { parseOne(it) }
                val multiList = obj.getAsJsonArray("entries")?.mapNotNull { el ->
                    try { parseOne(el.asJsonObject).takeIf { it.amount > 0.0 } } catch (ignored: Exception) { null }
                }.orEmpty()

                val actionName = obj.get("action")?.asString?.trim().orEmpty()
                val targetId = obj.get("targetId")?.asString?.trim().orEmpty()

                chatHistory.add("ai" to message.ifBlank { question })
                if (chatHistory.size > 16) {
                    repeat(chatHistory.size - 16) { chatHistory.removeAt(0) }
                }

                return AiChatActionResult(
                    type = rType,
                    message = message,
                    question = question,
                    suggestions = suggestions,
                    data = dataObj,
                    entries = multiList,
                    action = actionName,
                    targetId = targetId,
                    model = modelLabel
                )
            } catch (e: Exception) {
                lastErr = e.message ?: "AI error"
            }
        }
        throw RuntimeException(lastErr)
    }

    private fun callModelWithRotation(
        provider: String,
        model: String,
        systemText: String?,
        userText: String,
        imageB64: String?,
        expectJson: Boolean,
        maxTokens: Int,
        thinkingLevel: String? = null
    ): Pair<String?, String> {
        if (provider == "gemini") {
            val ordered = AiModelRouter.orderKeysLeastUsed(getEffectiveGeminiKeys(), model)
            var lastDiag = "no Gemini keys"
            for ((idx, apiKey) in ordered) {
                val (text, diag) = callGemini(apiKey, model, systemText, userText, imageB64, expectJson, maxTokens, thinkingLevel)
                if (!text.isNullOrBlank()) {
                    AiModelRouter.recordCallSuccess(idx, model)
                    return text to diag
                }
                if (diag.startsWith("HTTP 429")) AiModelRouter.recordServerRateLimit(idx, model, 429)
                else if (diag.startsWith("HTTP 503")) AiModelRouter.recordServerRateLimit(idx, model, 503)
                lastDiag = "key#${idx + 1}: $diag"
            }
            return null to lastDiag
        } else {
            return callOpenRouter(getEffectiveOpenRouterKey(), model, systemText, userText, imageB64, expectJson, maxTokens)
        }
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        systemText: String?,
        userText: String,
        imageB64: String?,
        expectJson: Boolean = true,
        maxTokens: Int = 4096,
        thinkingLevel: String? = null,
        responseSchema: JsonObject? = null,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4",
        imageB64List: List<String> = emptyList(),
        useFastTimeout: Boolean = false,
        clientOverride: OkHttpClient? = null
    ): Pair<String?, String> {
        val endpoints = AiModelRouter.endpointsForGeminiKey(apiKey, model)
        var lastDiag = "Gemini error"
        val allowSampling = AiModelRouter.isSamplingParamsAllowed(model)

        for (url in endpoints) {
            val firstTry = executeGeminiOnce(
                url = url,
                apiKey = apiKey,
                model = model,
                systemText = systemText,
                userText = userText,
                imageB64 = imageB64,
                expectJson = expectJson,
                maxTokens = maxTokens,
                thinkingLevel = thinkingLevel,
                includeTemperature = allowSampling,
                responseSchema = responseSchema,
                audioB64 = audioB64,
                audioMimeType = audioMimeType,
                imageB64List = imageB64List,
                useFastTimeout = useFastTimeout,
                clientOverride = clientOverride
            )
            if (!firstTry.first.isNullOrBlank()) {
                AiModelRouter.rememberWorkingGateway(apiKey, url)
                return firstTry.first to firstTry.second
            }

            val code = firstTry.third
            lastDiag = firstTry.second

            // If thinkingConfig or responseSchema triggered HTTP 400, retry the SAME model once cleanly
            if (AiModelRouter.shouldRetryWithoutThinkingConfig(code, thinkingLevel) || (code == 400 && responseSchema != null)) {
                val retry = executeGeminiOnce(
                    url = url,
                    apiKey = apiKey,
                    model = model,
                    systemText = systemText,
                    userText = userText,
                    imageB64 = imageB64,
                    expectJson = expectJson,
                    maxTokens = maxTokens,
                    thinkingLevel = null,
                    includeTemperature = false,
                    responseSchema = null,
                    audioB64 = audioB64,
                    audioMimeType = audioMimeType,
                    imageB64List = imageB64List,
                    useFastTimeout = useFastTimeout,
                    clientOverride = clientOverride
                )
                if (!retry.first.isNullOrBlank()) {
                    AiModelRouter.rememberWorkingGateway(apiKey, url)
                    return retry.first to "${retry.second} (compat retry)"
                }
                lastDiag = retry.second
            }

            // Only try the second gateway (aiplatform.googleapis.com) if this key got 401/403 gateway mismatch
            if (code != 401 && code != 403) break
        }
        return null to lastDiag
    }

    private fun executeGeminiOnce(
        url: String,
        apiKey: String,
        model: String,
        systemText: String?,
        userText: String,
        imageB64: String?,
        expectJson: Boolean,
        maxTokens: Int,
        thinkingLevel: String?,
        includeTemperature: Boolean,
        responseSchema: JsonObject? = null,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4",
        imageB64List: List<String> = emptyList(),
        useFastTimeout: Boolean = false,
        clientOverride: OkHttpClient? = null
    ): Triple<String?, String, Int> {
        val allImages = (imageB64List + listOfNotNull(imageB64)).filter { it.isNotBlank() }
        val parts = JsonArray().apply {
            add(JsonObject().apply { addProperty("text", userText) })
            for (img in allImages) {
                add(JsonObject().apply {
                    add("inline_data", JsonObject().apply {
                        addProperty("mime_type", "image/jpeg")
                        addProperty("data", img)
                    })
                })
            }
            if (!audioB64.isNullOrBlank()) {
                add(JsonObject().apply {
                    add("inline_data", JsonObject().apply {
                        addProperty("mime_type", audioMimeType)
                        addProperty("data", audioB64)
                    })
                })
            }
        }
        val content = JsonObject().apply {
            addProperty("role", "user")
            add("parts", parts)
        }
        val genCfg = JsonObject().apply {
            if (includeTemperature && AiModelRouter.isSamplingParamsAllowed(model)) {
                addProperty("temperature", 0.2)
            }
            addProperty("maxOutputTokens", maxTokens)
            if (expectJson) {
                addProperty("responseMimeType", "application/json")
                if (responseSchema != null) add("responseSchema", responseSchema)
            }
            if (!thinkingLevel.isNullOrBlank() && AiModelRouter.supportsThinkingConfig(model)) {
                add("thinkingConfig", JsonObject().apply {
                    addProperty("thinkingLevel", thinkingLevel)
                })
            }
        }
        val payload = JsonObject().apply {
            add("contents", JsonArray().apply { add(content) })
            add("generationConfig", genCfg)
            if (!systemText.isNullOrBlank()) {
                add("systemInstruction", JsonObject().apply {
                    add("parts", JsonArray().apply { add(JsonObject().apply { addProperty("text", systemText) }) })
                })
            }
        }
        val req = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        val client = clientOverride ?: if (useFastTimeout) chatHttp else http
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val errDetail = try {
                    JsonParser.parseString(body).asJsonObject
                        .getAsJsonObject("error")?.get("message")?.asString?.take(90)
                } catch (ignored: Exception) { null }
                return Triple(null, "HTTP ${res.code}${if (!errDetail.isNullOrBlank()) " ($errDetail)" else ""}", res.code)
            }
            val root = JsonParser.parseString(body).asJsonObject
            val cand = root.getAsJsonArray("candidates")?.firstOrNull()?.asJsonObject
                ?: return Triple(null, "empty candidates", res.code)
            val finishReason = cand.get("finishReason")?.asString ?: "OK"
            val textParts = cand.getAsJsonObject("content")?.getAsJsonArray("parts")
                ?: return Triple(null, "empty parts ($finishReason)", res.code)

            val nonThought = textParts.mapNotNull { el ->
                val po = el.asJsonObject
                val isThought = try { po.get("thought")?.asBoolean == true } catch (ignored: Exception) { false }
                if (isThought) null else po.get("text")?.asString
            }.joinToString("")

            val finalTxt = nonThought.ifBlank {
                textParts.mapNotNull { it.asJsonObject.get("text")?.asString }.joinToString("")
            }
            return Triple(finalTxt, finishReason, res.code)
        }
    }

    private fun callOpenRouter(
        apiKey: String,
        model: String,
        systemText: String?,
        userText: String,
        imageB64: String?,
        expectJson: Boolean = true,
        maxTokens: Int = 4000,
        useFastTimeout: Boolean = false,
        clientOverride: OkHttpClient? = null
    ): Pair<String?, String> {
        val messages = JsonArray()
        if (!systemText.isNullOrBlank()) {
            messages.add(JsonObject().apply {
                addProperty("role", "system")
                addProperty("content", systemText)
            })
        }
        val userMsg = JsonObject().apply {
            addProperty("role", "user")
            if (imageB64.isNullOrBlank()) {
                addProperty("content", userText)
            } else {
                val arr = JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("type", "text")
                        addProperty("text", userText)
                    })
                    add(JsonObject().apply {
                        addProperty("type", "image_url")
                        add("image_url", JsonObject().apply {
                            addProperty("url", "data:image/jpeg;base64,$imageB64")
                        })
                    })
                }
                add("content", arr)
            }
        }
        messages.add(userMsg)
        val payload = JsonObject().apply {
            addProperty("model", model)
            add("messages", messages)
            addProperty("temperature", 0.2)
            addProperty("max_tokens", maxTokens)
            if (expectJson && imageB64 == null) {
                add("response_format", JsonObject().apply { addProperty("type", "json_object") })
            }
        }
        val req = Request.Builder()
            .url(OR_URL)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("HTTP-Referer", "https://tijori-11a51.web.app")
            .addHeader("X-Title", "Tijori")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val client = clientOverride ?: if (useFastTimeout) chatHttp else http
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) return null to "OR HTTP ${res.code}"
            val root = JsonParser.parseString(body).asJsonObject
            val txt = root.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("message")?.get("content")?.asString
            return txt to "OK"
        }
    }

    private fun parseJsonObject(raw: String): JsonObject? {
        val cleaned = raw.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "").trim()
        try { return JsonParser.parseString(cleaned).asJsonObject } catch (ignored: Exception) {}
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try { return JsonParser.parseString(cleaned.substring(start, end + 1)).asJsonObject } catch (ignored: Exception) {}
        }
        return null
    }

    private fun callXai(
        apiKey: String,
        model: String,
        systemText: String?,
        userText: String,
        expectJson: Boolean = true,
        maxTokens: Int = 4000,
        useFastTimeout: Boolean = false,
        clientOverride: OkHttpClient? = null
    ): Pair<String?, String> {
        val messages = JsonArray()
        if (!systemText.isNullOrBlank()) {
            messages.add(JsonObject().apply {
                addProperty("role", "system")
                addProperty("content", systemText)
            })
        }
        messages.add(JsonObject().apply {
            addProperty("role", "user")
            addProperty("content", userText)
        })
        val payload = JsonObject().apply {
            addProperty("model", model)
            add("messages", messages)
            addProperty("temperature", 0.2)
            addProperty("max_tokens", maxTokens)
            if (expectJson) {
                add("response_format", JsonObject().apply { addProperty("type", "json_object") })
            }
        }
        val req = Request.Builder()
            .url(XAI_URL)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val client = clientOverride ?: if (useFastTimeout) chatHttp else http
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) return null to "xAI HTTP ${res.code}"
            val root = JsonParser.parseString(body).asJsonObject
            val txt = root.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("message")?.get("content")?.asString
            return txt to "OK"
        }
    }

    internal fun callSingleCandidate(
        cand: KeyModelCandidate,
        systemText: String?,
        userText: String,
        imageB64: String?,
        expectJson: Boolean,
        maxTokens: Int,
        thinkingLevel: String? = null,
        audioB64: String? = null,
        audioMimeType: String = "audio/mp4",
        imageB64List: List<String> = emptyList(),
        useFastTimeout: Boolean = false,
        responseSchema: JsonObject? = null,
        clientOverride: OkHttpClient? = null
    ): Pair<String?, String> {
        val hasMedia = !imageB64.isNullOrBlank() || imageB64List.any { it.isNotBlank() } || !audioB64.isNullOrBlank()
        return try {
            when (cand.provider) {
                "gemini" -> {
                    val (text, diag) = callGemini(
                        apiKey = cand.apiKey,
                        model = cand.model,
                        systemText = systemText,
                        userText = userText,
                        imageB64 = imageB64,
                        expectJson = expectJson,
                        maxTokens = maxTokens,
                        thinkingLevel = thinkingLevel,
                        responseSchema = responseSchema,
                        audioB64 = audioB64,
                        audioMimeType = audioMimeType,
                        imageB64List = imageB64List,
                        useFastTimeout = useFastTimeout,
                        clientOverride = clientOverride
                    )
                    if (!text.isNullOrBlank()) {
                        AiModelRouter.recordCallSuccess(cand.keyIndex, cand.model)
                        text to diag
                    } else {
                        when {
                            diag.startsWith("HTTP 429") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 429)
                            diag.startsWith("HTTP 503") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 503)
                            diag.startsWith("HTTP 404") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 404)
                            diag.startsWith("HTTP 401") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 401)
                            diag.startsWith("HTTP 403") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 403)
                        }
                        null to "uKey#${cand.keyIndex + 1}: $diag"
                    }
                }
                "xai" -> {
                    if (hasMedia) return null to "Media skipped on text-only xAI provider"
                    val (text, diag) = callXai(
                        apiKey = cand.apiKey,
                        model = cand.model,
                        systemText = systemText,
                        userText = userText,
                        expectJson = expectJson,
                        maxTokens = maxTokens,
                        useFastTimeout = useFastTimeout,
                        clientOverride = clientOverride
                    )
                    if (!text.isNullOrBlank()) {
                        AiModelRouter.recordCallSuccess(cand.keyIndex, cand.model)
                        text to diag
                    } else {
                        when {
                            diag.contains("429") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 429)
                            diag.contains("503") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 503)
                            diag.contains("404") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 404)
                            diag.contains("401") || diag.contains("403") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 401)
                        }
                        null to "xAI#${(-cand.keyIndex - 199)}: $diag"
                    }
                }
                else -> {
                    if (hasMedia) return null to "Media skipped on non-Gemini provider"
                    val (text, diag) = callOpenRouter(
                        apiKey = cand.apiKey,
                        model = cand.model,
                        systemText = systemText,
                        userText = userText,
                        imageB64 = null,
                        expectJson = expectJson,
                        maxTokens = maxTokens,
                        useFastTimeout = useFastTimeout,
                        clientOverride = clientOverride
                    )
                    if (!text.isNullOrBlank()) {
                        AiModelRouter.recordCallSuccess(cand.keyIndex, cand.model)
                        text to diag
                    } else {
                        when {
                            diag.startsWith("HTTP 429") || diag.contains("429") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 429)
                            diag.startsWith("HTTP 503") || diag.contains("503") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 503)
                            diag.contains("404") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 404)
                            diag.contains("401") || diag.contains("403") -> AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 401)
                        }
                        null to "OR#${(-cand.keyIndex - 99)}: $diag"
                    }
                }
            }
        } catch (e: Exception) {
            AiModelRouter.recordServerRateLimit(cand.keyIndex, cand.model, 0)
            val shortTag = when {
                e.javaClass.simpleName.contains("Timeout") || e.message?.contains("timeout", ignoreCase = true) == true || e.message?.contains("Canceled", ignoreCase = true) == true -> "timeout"
                else -> e.javaClass.simpleName
            }
            null to shortTag
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // STAGE 4: BATCHED LLM CATEGORY CLASSIFIER (gemini-3.5-flash-lite)
    // ═══════════════════════════════════════════════════════════════
    fun classifyPendingPhrasesBatch(batch: List<BatchClassifyItem>): List<BatchClassifyOutcome> {
        if (batch.isEmpty() || !hasAnyApiKey()) return emptyList()
        val userPrompt = CategoryBatchClassifier.buildUserPrompt(batch)
        for ((provider, model) in FAST_ENTRY_CHAIN) {
            try {
                val (raw, _) = callModelWithRotation(
                    provider = provider,
                    model = model,
                    systemText = CategoryBatchClassifier.SYSTEM_PROMPT,
                    userText = userPrompt,
                    imageB64 = null,
                    expectJson = true,
                    maxTokens = 2500
                )
                if (raw.isNullOrBlank()) continue
                val parsed = CategoryBatchClassifier.parseAndValidateResponse(raw, batch)
                if (parsed.isNotEmpty()) return parsed
            } catch (ignored: Exception) {}
        }
        return emptyList()
    }

    // ═══════════════════════════════════════════════════════════════
    // STAGE 5: ANALYST V2 (gemini-4-hydrogen + Strict Validator + Retry + Template Fallback)
    // ═══════════════════════════════════════════════════════════════
    fun generateAnalystV2(
        bundle: FactsBundle,
        entries: List<Entry>,
        dismissedKinds: Set<FactKind> = emptySet()
    ): AnalystV2Doc {
        if (bundle.isQuietDay) {
            lastAnalysisDiagnostic = "Quiet day · skipped AI (offline summary)"
            return AnalystV2.buildTemplateFallback(bundle)
        }
        if (!hasAnyApiKey()) {
            lastAnalysisDiagnostic = NO_KEYS_MSG
            return AnalystV2.buildTemplateFallback(bundle)
        }

        val trace = mutableListOf<String>()
        for ((provider, model) in DEEP_ANALYSIS_CHAIN) {
            val label = model.substringAfterLast("/").removeSuffix(":free")
            val thinkLvl = if (provider == "gemini" && AiModelRouter.supportsThinkingConfig(model)) "LOW" else null
            val maxTok = if (provider == "gemini") 4096 else 4096

            var retryFeedback: String? = null
            for (attempt in 0..1) {
                try {
                    val userPrompt = AnalystV2.buildUserPrompt(
                        bundle = bundle,
                        entries = entries,
                        dismissedKinds = dismissedKinds,
                        retryFeedback = retryFeedback
                    )
                    val (raw, diag) = callModelWithRotation(
                        provider = provider,
                        model = model,
                        systemText = AnalystV2.SYSTEM_PROMPT,
                        userText = userPrompt,
                        imageB64 = null,
                        expectJson = true,
                        maxTokens = maxTok,
                        thinkingLevel = thinkLvl
                    )
                    if (raw.isNullOrBlank()) {
                        trace.add("$label: $diag")
                        break
                    }
                    val validation = AnalystV2.parseAndValidate(raw, bundle, label)
                    if (validation.valid && validation.doc != null) {
                        lastAnalysisDiagnostic = AiModelRouter.formatDiagnostic(label, AiModelRouter.PRIMARY_ANALYST_MODEL, thinkLvl, trace)
                        return validation.doc
                    } else {
                        val errStr = validation.errors.joinToString("; ").take(180)
                        if (attempt == 0) {
                            retryFeedback = errStr
                        } else {
                            trace.add("$label: validation failed ($errStr)")
                        }
                    }
                } catch (e: Exception) {
                    trace.add("$label: ${e.message ?: "error"}")
                    break
                }
            }
        }

        lastAnalysisDiagnostic = "offline fallback · ${trace.joinToString(" | ")}".take(320)
        return AnalystV2.buildTemplateFallback(bundle)
    }

    // ═══════════════════════════════════════════════════════════════
    // MONTHLY TALLY DETECTIVE (Runs ONLY on unresolved leftovers, masked, 30s deadline!)
    // ═══════════════════════════════════════════════════════════════
    fun runTallyDetective(session: TallySessionResult): List<AiDetectiveProposal>? {
        if (session.missingInTijori.isEmpty() && session.missingOnStatement.isEmpty() && session.amountMismatches.isEmpty()) {
            return emptyList()
        }
        if (!hasAnyApiKey()) return null

        val stmtLines = session.missingInTijori.take(20).joinToString("\n") { r ->
            val masked = SmsBankParser.maskSensitiveDigits(r.description)
            "${r.id}|${r.sourceName}|${r.date}|${r.timeLabel}|${r.direction}|Rs.${r.amount}|$masked"
        }.ifBlank { "(none)" }

        val entryLines = session.missingOnStatement.take(20).joinToString("\n") { e ->
            "${e.id}|${e.date}|${e.type}|Rs.${e.totalAmount ?: e.amount}|${e.category}|${e.note.take(40)}"
        }.ifBlank { "(none)" }

        val mismatchLines = session.amountMismatches.take(15).joinToString("\n") { m ->
            val masked = SmsBankParser.maskSensitiveDigits(m.statementRow.description)
            "row=${m.statementRow.id} Rs.${m.statementRow.amount} ($masked) vs entry=${m.entry.id} Rs.${m.entry.totalAmount ?: m.entry.amount} (${m.entry.note.take(36)}) delta=Rs.${m.delta} hint=${m.hint}"
        }.ifBlank { "(none)" }

        val prompt = """
            You are Tijori's reconciliation helper inspecting ONLY the unresolved leftovers from a monthly bank/wallet statement check in Nepal.
            Use plain everyday English. Never invent transactions. Look one by one for:
            - LINK_PAIR: a statement row that likely matches a Tijori entry despite a small fee/rounding/date difference
            - MISSING_IN_TIJORI: a real statement expense/fee the user forgot to log
            - LIKELY_DUPLICATE: an entry logged twice in Tijori when bank debited once
            - WRONG_ACCOUNT: an entry in Tijori Bank that might actually be Credit Card or another wallet
            - WALLET_FLOAT: an internal wallet/bank transfer between own accounts

            UNMATCHED STATEMENT ROWS:
            $stmtLines

            UNMATCHED TIJORI BANK ENTRIES:
            $entryLines

            AMOUNT MISMATCHES:
            $mismatchLines

            Respond ONLY with valid JSON:
            {"proposals":[{"kind":"LINK_PAIR|MISSING_IN_TIJORI|LIKELY_DUPLICATE|WRONG_ACCOUNT|WALLET_FLOAT","statementRowId":"id or null","entryId":"id or null","title":"short <=45 chars","detail":"1 concise plain-English sentence","suggestedAmount":null}]}
        """.trimIndent()

        val heavyPlan = AiModelRouter.buildHeavyPlan(getEffectiveGeminiKeys(), getEffectiveOpenRouterKey())
        val deadline = System.currentTimeMillis() + 30_000L
        for (cand in heavyPlan) {
            val left = deadline - System.currentTimeMillis()
            if (left < 3_000L) break
            val attemptClient = chatHttp.newBuilder()
                .callTimeout(minOf(left, 16_000L), TimeUnit.MILLISECONDS)
                .build()
            try {
                val isGem = cand.provider == "gemini"
                val thinkLvl = if (isGem && AiModelRouter.supportsThinkingConfig(cand.model)) "LOW" else null
                val maxTok = if (isGem) 4096 else 4096
                val (raw, diag) = callSingleCandidate(
                    cand = cand,
                    systemText = "You match unmatched Nepali bank and wallet statement lines against ledger entries into strict JSON using plain English.",
                    userText = prompt,
                    imageB64 = null,
                    expectJson = true,
                    maxTokens = maxTok,
                    thinkingLevel = thinkLvl,
                    useFastTimeout = true,
                    clientOverride = attemptClient
                )
                if (raw.isNullOrBlank()) continue
                val obj = parseJsonObject(raw) ?: continue
                val arr = obj.getAsJsonArray("proposals") ?: continue
                AiModelRouter.recordLastWorking(false, cand.provider, cand.apiKey, cand.model)
                lastAnalysisDiagnostic = "${cand.model.substringAfterLast("/").removeSuffix(":free")}${if (cand.keyIndex >= 0) " [Key #${cand.keyIndex + 1}]" else ""} · tally OK ($diag)"
                return arr.mapNotNull { el ->
                    val o = try { el.asJsonObject } catch (ignored: Exception) { return@mapNotNull null }
                    val kind = o.get("kind")?.asString?.trim()?.uppercase().orEmpty()
                    val title = o.get("title")?.asString?.trim().orEmpty()
                    if (kind.isBlank() || title.isBlank()) return@mapNotNull null
                    AiDetectiveProposal(
                        kind = kind,
                        statementRowId = o.get("statementRowId")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() },
                        entryId = o.get("entryId")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() },
                        title = title,
                        detail = o.get("detail")?.asString?.trim().orEmpty(),
                        suggestedAmount = o.get("suggestedAmount")?.takeIf { !it.isJsonNull }?.asDouble
                    )
                }
            } catch (ignored: Exception) {}
        }
        return null
    }


    // ═══════════════════════════════════════════════════════════════
    // PLAIN-ENGLISH MONEY COACH REPORT (Heavy Tier, thinkingLevel=LOW, 30s deadline)
    // ═══════════════════════════════════════════════════════════════
    fun generateCaReport(
        bundle: FactsBundle,
        entries: List<Entry>,
        unmatchedSmsCount: Int,
        bankFeesInWindow: Double,
        archivedHistory: List<CaReportDoc> = emptyList(),
        upcomingRadarLine: String = ""
    ): CaReportDoc? {
        if (!hasAnyApiKey()) {
            lastAnalysisDiagnostic = NO_KEYS_MSG
            return null
        }
        val userPrompt = CaAnalystEngine.buildUserPrompt(bundle, entries, unmatchedSmsCount, bankFeesInWindow, archivedHistory, upcomingRadarLine)
        val plan = AiModelRouter.buildHeavyPlan(getEffectiveGeminiKeys(), getEffectiveOpenRouterKey())
        val trace = mutableListOf<String>()
        val deadline = System.currentTimeMillis() + 30_000L

        for (cand in plan) {
            val left = deadline - System.currentTimeMillis()
            if (left < 3_000L) {
                trace.add("deadline reached")
                break
            }
            val attemptClient = chatHttp.newBuilder()
                .callTimeout(minOf(left, 15_000L), TimeUnit.MILLISECONDS)
                .build()
            val label = cand.model.substringAfterLast("/").removeSuffix(":free")
            val isGem = cand.provider == "gemini"
            val thinkLvl = if (isGem && AiModelRouter.supportsThinkingConfig(cand.model)) "LOW" else null
            val maxTok = if (isGem) 4096 else 8192
            try {
                val (raw, diag) = callSingleCandidate(
                    cand = cand,
                    systemText = CaAnalystEngine.SYSTEM_PROMPT,
                    userText = userPrompt,
                    imageB64 = null,
                    expectJson = true,
                    maxTokens = maxTok,
                    thinkingLevel = thinkLvl,
                    useFastTimeout = true,
                    responseSchema = if (isGem) CaAnalystEngine.buildGeminiResponseSchema() else null,
                    clientOverride = attemptClient
                )
                if (raw.isNullOrBlank()) {
                    trace.add("$label${if (cand.keyIndex >= 0) "#${cand.keyIndex + 1}" else ""}: $diag")
                    continue
                }
                val parsed = CaAnalystEngine.parseResponse(raw, bundle, label, cand.keyIndex)
                if (parsed != null) {
                    AiModelRouter.recordLastWorking(false, cand.provider, cand.apiKey, cand.model)
                    lastAnalysisDiagnostic = AiModelRouter.formatDiagnostic(
                        usedModel = label,
                        primaryModel = AiModelRouter.PRIMARY_ANALYST_MODEL,
                        thinkLevel = thinkLvl,
                        failedTraces = trace,
                        keySlot = cand.keyIndex
                    )
                    return parsed
                } else {
                    trace.add("$label: invalid JSON")
                }
            } catch (e: Exception) {
                trace.add("$label: ${e.message ?: "error"}")
            }
        }
        lastAnalysisDiagnostic = "AI busy · ${trace.joinToString(" | ")}".take(320)
        return null
    }

    // ═══════════════════════════════════════════════════════════════
    // AUTONOMOUS DAILY SMS CHECK (Heavy Tier, thinkingLevel=LOW, 30s deadline)
    // ═══════════════════════════════════════════════════════════════
    fun runDailySmsDetective(
        unmatchedAlerts: List<ParsedSmsAlert>,
        recentEntries: List<Entry>
    ): List<AiDetectiveProposal>? {
        if (unmatchedAlerts.isEmpty()) return emptyList()
        if (!hasAnyApiKey()) return null
        val smsLines = unmatchedAlerts.take(15).joinToString("\n") { a ->
            "${a.id}|${a.sender}|${a.account}|${a.date} ${a.timeLabel}|${a.direction}|Rs.${a.amount}|${a.merchant}"
        }
        val entryLines = FinanceEngine.dedupeSplitGroups(recentEntries)
            .sortedByDescending { it.date }
            .take(25)
            .joinToString("\n") { e ->
                "${e.id}|${e.date}|${e.account}|${e.type}|Rs.${e.totalAmount ?: e.amount}|${e.note.take(40)}"
            }.ifBlank { "(none)" }

        val prompt = """
            You are Tijori's plain-English helper reviewing today's UNMATCHED Bank & Credit Card SMS alerts against recent ledger entries.
            Check each SMS alert one by one:
            - MISSING_IN_TIJORI: real unlogged card swipe, QR payment, or direct eSewa payment that needs logging
            - LINK_PAIR: SMS likely matches an existing entry with a small fee/rounding/account difference
            - LIKELY_DUPLICATE: alert already covered or duplicated

            UNMATCHED SMS ALERTS:
            $smsLines

            RECENT LEDGER ENTRIES:
            $entryLines

            Respond ONLY with valid JSON:
            {"proposals":[{"kind":"MISSING_IN_TIJORI|LINK_PAIR|LIKELY_DUPLICATE","statementRowId":"sms_id","entryId":"entry_id or null","title":"short <=45 chars","detail":"1 concise plain-English sentence explaining what needs action","suggestedAmount":null}]}
        """.trimIndent()

        val plan = AiModelRouter.buildHeavyPlan(getEffectiveGeminiKeys(), getEffectiveOpenRouterKey())
        val deadline = System.currentTimeMillis() + 30_000L
        for (cand in plan) {
            val left = deadline - System.currentTimeMillis()
            if (left < 3_000L) break
            val attemptClient = chatHttp.newBuilder()
                .callTimeout(minOf(left, 15_000L), TimeUnit.MILLISECONDS)
                .build()
            val isGem = cand.provider == "gemini"
            val thinkLvl = if (isGem && AiModelRouter.supportsThinkingConfig(cand.model)) "LOW" else null
            val maxTok = if (isGem) 4096 else 4096
            try {
                val (raw, _) = callSingleCandidate(
                    cand = cand,
                    systemText = "You check unmatched Nepali bank & credit card SMS alerts into strict JSON using plain English.",
                    userText = prompt,
                    imageB64 = null,
                    expectJson = true,
                    maxTokens = maxTok,
                    thinkingLevel = thinkLvl,
                    useFastTimeout = true,
                    clientOverride = attemptClient
                )
                if (raw.isNullOrBlank()) continue
                val obj = parseJsonObject(raw) ?: continue
                val arr = obj.getAsJsonArray("proposals") ?: continue
                return arr.mapNotNull { el ->
                    val o = try { el.asJsonObject } catch (ignored: Exception) { return@mapNotNull null }
                    val kind = o.get("kind")?.asString?.trim()?.uppercase().orEmpty()
                    val title = o.get("title")?.asString?.trim().orEmpty()
                    if (kind.isBlank() || title.isBlank()) return@mapNotNull null
                    AiDetectiveProposal(
                        kind = kind,
                        statementRowId = o.get("statementRowId")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() },
                        entryId = o.get("entryId")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() },
                        title = title,
                        detail = o.get("detail")?.asString?.trim().orEmpty(),
                        suggestedAmount = o.get("suggestedAmount")?.takeIf { !it.isJsonNull }?.asDouble
                    )
                }
            } catch (ignored: Exception) {}
        }
        return null
    }


    /**
     * Parses a Nabil Credit Card statement image/screenshot into a ParsedStatement using fast vision.
     */
    fun parseNabilCcImage(imagePath: String, fileName: String): ParsedStatement? {
        if (!hasAnyApiKey()) return null
        val b64 = compressReceiptToBase64(imagePath, maxSide = 1600, quality = 85)
        val prompt = """
            Extract this Nabil Bank Credit Card Statement into strict JSON.
            Use TRANSACTION DATE (not Posted Date!) in YYYY-MM-DD format for every row.
            Respond ONLY with valid JSON:
            {
              "statementDate": "YYYY-MM-DD",
              "dueDate": "YYYY-MM-DD",
              "totalOutstanding": 9755.0,
              "minimumPayment": 1951.0,
              "previousBalance": 5187.0,
              "purchasesTotal": 9755.0,
              "paymentsTotal": 5187.0,
              "interestCharges": 0.0,
              "feesCharges": 0.0,
              "rows": [
                {"date": "YYYY-MM-DD", "description": "Merchant name or Payment Credit", "amount": 1485.0, "isCredit": false, "reference": "ACT_..."}
              ]
            }
        """.trimIndent()

        for ((provider, model) in FAST_VISION_CHAIN) {
            try {
                val (raw, _) = callModelWithRotation(
                    provider = provider,
                    model = model,
                    systemText = "You extract Nabil Credit Card statements with 100% numeric precision into JSON.",
                    userText = prompt,
                    imageB64 = b64,
                    expectJson = true,
                    maxTokens = 3000
                )
                if (raw.isNullOrBlank()) continue
                val o = parseJsonObject(raw) ?: continue
                val rows = o.getAsJsonArray("rows")?.mapIndexedNotNull { idx, el ->
                    val r = try { el.asJsonObject } catch (ignored: Exception) { return@mapIndexedNotNull null }
                    val dt = r.get("date")?.asString?.trim().orEmpty()
                    val desc = r.get("description")?.asString?.trim().orEmpty()
                    val amt = r.get("amount")?.asDouble ?: 0.0
                    val isCr = try { r.get("isCredit")?.asBoolean == true } catch (ignored: Exception) { false }
                    val ref = r.get("reference")?.asString?.trim().orEmpty()
                    if (dt.length != 10 || amt <= 0.0) return@mapIndexedNotNull null
                    StatementRow(
                        id = "nabilcc_img_${dt}_${idx}_${amt.toInt()}",
                        sourceName = "Nabil Credit Card",
                        date = dt,
                        description = desc.ifBlank { if (isCr) "Payment Credit" else "Card Purchase" },
                        debit = if (!isCr) amt else 0.0,
                        credit = if (isCr) amt else 0.0,
                        referenceId = ref,
                        isBankFee = StatementParser.isFeeDescription(desc)
                    )
                }.orEmpty()
                val totalOut = o.get("totalOutstanding")?.asDouble ?: 0.0
                return ParsedStatement(
                    sourceName = "Nabil Credit Card",
                    fileName = fileName,
                    openingBalance = o.get("previousBalance")?.asDouble,
                    closingBalance = totalOut,
                    rows = rows,
                    isCreditCardStatement = true,
                    ccStatementDate = o.get("statementDate")?.asString.orEmpty(),
                    ccDueDate = o.get("dueDate")?.asString.orEmpty(),
                    ccMinimumPayment = o.get("minimumPayment")?.asDouble ?: 0.0,
                    ccPreviousBalance = o.get("previousBalance")?.asDouble ?: 0.0,
                    ccPurchasesTotal = o.get("purchasesTotal")?.asDouble ?: 0.0,
                    ccPaymentsTotal = o.get("paymentsTotal")?.asDouble ?: 0.0,
                    ccInterestCharges = o.get("interestCharges")?.asDouble ?: 0.0,
                    ccFeesCharges = o.get("feesCharges")?.asDouble ?: 0.0,
                    ccTotalOutstanding = totalOut
                )
            } catch (ignored: Exception) {}
        }
        return null
    }

    data class CategoryAiSummary(
        val overview: String,
        val suggestions: List<String>,
        val model: String
    )

    /**
     * Manual, concise, plain-English AI review for a single spending category and date range.
     */
    fun analyzeCategorySpend(
        category: String,
        rangeLabel: String,
        totalAmount: Double,
        items: List<FinanceEngine.CategorySpendItem>
    ): Result<CategoryAiSummary> {
        if (items.isEmpty()) return Result.failure(IllegalArgumentException("No transactions in this category."))
        if (!hasAnyApiKey()) return Result.failure(IllegalStateException(NO_KEYS_MSG))
        val txLines = items.take(40).joinToString("\n") { it ->
            val sub = it.subcategory.takeIf { s -> s.isNotBlank() && s != category }?.let { s -> " [$s]" } ?: ""
            val src = if (it.isBranch && it.parentNote.isNotBlank()) " (${it.parentNote.take(24)})" else ""
            "- ${it.date} | ${it.note.take(48)}$src$sub | Rs. ${it.amount.toInt()}"
        }
        val extraLine = if (items.size > 40) "\n(${items.size - 40} older transactions omitted)" else ""
        val systemText = "You are a concise, formal personal finance analyst for a user in Kathmandu, Nepal (currency NPR). Respond strictly in valid JSON with no markdown, emojis, or conversational filler."
        val userText = """
            Analyze spending in category "$category" for $rangeLabel.
            Total spent: Rs. ${"%.0f".format(totalAmount)} across ${items.size} transaction${if (items.size == 1) "" else "s"}.
            Transactions:
            $txLines$extraLine

            Respond ONLY with valid JSON:
            {
              "overview": "1-2 short, formal sentences summarizing the primary spending drivers and frequency.",
              "suggestions": ["Concise practical suggestion 1.", "Concise practical suggestion 2."]
            }
            Rules:
            - Keep total response under 85 words.
            - Use a calm, formal, objective tone.
            - Base observations strictly on the listed transactions. Provide 2-3 short suggestions max.
        """.trimIndent()

        var lastDiag = "All AI models busy — try again shortly"
        for ((provider, model) in FAST_ENTRY_CHAIN) {
            try {
                val (raw, diag) = callModelWithRotation(
                    provider = provider,
                    model = model,
                    systemText = systemText,
                    userText = userText,
                    imageB64 = null,
                    expectJson = true,
                    maxTokens = 1024
                )
                if (raw.isNullOrBlank()) {
                    lastDiag = diag
                    continue
                }
                val obj = parseJsonObject(raw) ?: continue
                val overview = obj.get("overview")?.asString?.trim().orEmpty()
                val suggestions = obj.getAsJsonArray("suggestions")
                    ?.mapNotNull { el ->
                        try { el.asString?.trim()?.takeIf { it.isNotBlank() } } catch (ignored: Exception) { null }
                    }
                    ?.take(3)
                    .orEmpty()
                if (overview.isBlank()) continue
                val modelLabel = model.substringAfterLast("/").removeSuffix(":free")
                return Result.success(CategoryAiSummary(overview = overview, suggestions = suggestions, model = modelLabel))
            } catch (e: Exception) {
                lastDiag = e.message ?: lastDiag
            }
        }
        return Result.failure(IllegalStateException(lastDiag))
    }

    // ═══════════════════════════════════════════════════════════════
    // AI TAKEOVER: INSTANT CLASSIFY, MULTI-EXPENSE, MERCHANT DECODE,
    // PAYMENT SCREENSHOTS, AND ASK MY MONEY
    // ═══════════════════════════════════════════════════════════════

    fun classifySingleEntry(
        entryId: String,
        note: String,
        amount: Double,
        account: String,
        date: String
    ): SingleClassifyResult? {
        if (note.isBlank() || !hasAnyApiKey()) return null
        val userPrompt = """
            Entry context:
            - id: $entryId
            - note: ${note.trim().take(120)}
            - amount: Rs. ${kotlin.math.round(amount).toLong()}
            - account: $account
            - date: $date
            Pick the single best categoryId and optional tags. Set sure=false only if truly ambiguous.
        """.trimIndent()
        val sys = "Classify one Kathmandu personal expense (English/Nepanglish/Nepali) into strict JSON using only allowed categoryIds."
        val plan = AiModelRouter.buildPriorityPlan(
            geminiPool = getEffectiveGeminiKeys(),
            openRouterPool = getEffectiveOpenRouterKeys(),
            chain = FAST_ENTRY_CHAIN,
            xaiPool = getEffectiveXaiKeys(),
            hasMedia = false
        )
        val deadline = System.currentTimeMillis() + 15_000L
        val validCatIds = CategoryEngine.TAXONOMY.map { it.id }.toSet()
        for (cand in plan) {
            val left = deadline - System.currentTimeMillis()
            if (left < 2_500L) break
            val attemptClient = chatHttp.newBuilder().callTimeout(minOf(left, 10_000L), TimeUnit.MILLISECONDS).build()
            val isGem = cand.provider == "gemini"
            val (raw, _) = callSingleCandidate(
                cand = cand,
                systemText = sys,
                userText = userPrompt,
                imageB64 = null,
                expectJson = true,
                maxTokens = 320,
                useFastTimeout = true,
                responseSchema = if (isGem) AiTakeoverEngine.buildSingleClassifySchema() else null,
                clientOverride = attemptClient
            )
            if (raw.isNullOrBlank()) continue
            val obj = AiTakeoverEngine.parseJsonObjSafe(raw) ?: continue
            val rawCid = obj.get("categoryId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val cid = if (rawCid in validCatIds) rawCid else "unsorted"
            val sure = try { obj.get("sure")?.asBoolean ?: false } catch (ignored: Exception) { false } && cid != "unsorted"
            val tags = obj.getAsJsonArray("tags")?.mapNotNull { t ->
                try { t.asString.trim().lowercase().takeIf { it in CategoryEngine.ALLOWED_CLASSIFIER_TAGS } }
                catch (ignored: Exception) { null }
            }?.distinct().orEmpty()
            AiModelRouter.recordLastWorking(false, cand.provider, cand.apiKey, cand.model)
            return SingleClassifyResult(categoryId = cid, tags = tags, sure = sure)
        }
        return null
    }

    fun parseMultiExpenseText(
        rawText: String,
        todayIso: String = todayIso()
    ): List<AiParsedEntry>? {
        if (rawText.isBlank() || !hasAnyApiKey()) return null
        val yesterdayIso = try { LocalDate.parse(todayIso).minusDays(1).toString() } catch (ignored: Exception) { todayIso }
        val sys = """
            Parse messy English/Nepanglish expense dumps from Kathmandu, Nepal into clean JSON entries.
            Rules:
            - Default date = $todayIso ("aaja"/"today" -> $todayIso, "hijo"/"yesterday" -> $yesterdayIso).
            - Account mapping: "cash"/"pocket"/"atm" -> "ATM Cash"; "card"/"cc"/"credit card" -> "Credit Card"; default -> "Bank".
            - Split cues ("sanga", "split", "maile tireko"): type="split", amount=TOTAL bill, person=friend's name, personShare=friend's owed portion (half of total if unspecified).
            - Lending/collecting: "lent/gave X" -> "lending", "got back/collected from X" -> "collect", "salary/refund" -> "income".
            - Extract EVERY item mentioned. Clean concise note labels.
        """.trimIndent()
        val plan = AiModelRouter.buildPriorityPlan(
            geminiPool = getEffectiveGeminiKeys(),
            openRouterPool = getEffectiveOpenRouterKeys(),
            chain = FAST_ENTRY_CHAIN,
            xaiPool = getEffectiveXaiKeys(),
            hasMedia = false
        )
        val deadline = System.currentTimeMillis() + 15_000L
        for (cand in plan) {
            val left = deadline - System.currentTimeMillis()
            if (left < 2_500L) break
            val attemptClient = chatHttp.newBuilder().callTimeout(minOf(left, 12_000L), TimeUnit.MILLISECONDS).build()
            val isGem = cand.provider == "gemini"
            val (raw, _) = callSingleCandidate(
                cand = cand,
                systemText = sys,
                userText = "Input: \"${rawText.trim()}\"",
                imageB64 = null,
                expectJson = true,
                maxTokens = 1400,
                useFastTimeout = true,
                responseSchema = if (isGem) AiTakeoverEngine.buildMultiExpenseSchema() else null,
                clientOverride = attemptClient
            )
            if (raw.isNullOrBlank()) continue
            val parsed = AiTakeoverEngine.parseMultiExpenseJson(raw, todayIso)
            if (parsed.isNotEmpty()) {
                AiModelRouter.recordLastWorking(false, cand.provider, cand.apiKey, cand.model)
                return parsed
            }
        }
        return null
    }

    fun decodeMerchantCode(rawCode: String, snippet: String = ""): DecodedMerchantResult? {
        if (rawCode.isBlank() || !hasAnyApiKey()) return null
        val maskedSnippet = SmsBankParser.maskSensitiveDigits(snippet.take(160))
        val sys = "Decode cryptic Nepali bank/eSewa/Khalti/Fonepay merchant strings into a clean short display name (<=32 chars) and best categoryId."
        val user = "Raw merchant: \"${rawCode.trim()}\"\nSMS snippet: \"$maskedSnippet\""
        val plan = AiModelRouter.buildPriorityPlan(
            geminiPool = getEffectiveGeminiKeys(),
            openRouterPool = getEffectiveOpenRouterKeys(),
            chain = FAST_ENTRY_CHAIN,
            xaiPool = getEffectiveXaiKeys(),
            hasMedia = false
        )
        val deadline = System.currentTimeMillis() + 12_000L
        val validCatIds = CategoryEngine.TAXONOMY.map { it.id }.toSet()
        for (cand in plan) {
            val left = deadline - System.currentTimeMillis()
            if (left < 2_000L) break
            val attemptClient = chatHttp.newBuilder().callTimeout(minOf(left, 8_000L), TimeUnit.MILLISECONDS).build()
            val isGem = cand.provider == "gemini"
            val (raw, _) = callSingleCandidate(
                cand = cand,
                systemText = sys,
                userText = user,
                imageB64 = null,
                expectJson = true,
                maxTokens = 240,
                useFastTimeout = true,
                responseSchema = if (isGem) AiTakeoverEngine.buildMerchantDecodeSchema() else null,
                clientOverride = attemptClient
            )
            if (raw.isNullOrBlank()) continue
            val obj = AiTakeoverEngine.parseJsonObjSafe(raw) ?: continue
            val name = obj.get("displayName")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty().take(36)
            val rawCid = obj.get("categoryId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val cid = if (rawCid in validCatIds) rawCid else "unsorted"
            if (name.length >= 2) {
                AiModelRouter.recordLastWorking(false, cand.provider, cand.apiKey, cand.model)
                return DecodedMerchantResult(displayName = name, categoryId = cid)
            }
        }
        return null
    }

    fun parsePaymentScreenshot(imagePath: String, todayIso: String = todayIso()): ParsedPaymentScreenshot? {
        if (!hasAnyApiKey() || getEffectiveGeminiKeys().isEmpty()) return null
        val b64 = try { compressReceiptToBase64(imagePath, maxSide = 1800, quality = 90) } catch (ignored: Exception) { return null }
        val sys = """
            You read Nepal payment screenshots (eSewa, Khalti, Fonepay, Sanima/NMB/Laxmi/Nabil mobile banking, Pathao, Foodmandu, Bhatbhateni/supermarket bills) OR credit card statements.
            Rules:
            - Extract vendor/recipient name, exact paid Rs. amount (final net total after discounts), account ("Credit Card" if Nabil/bank credit card payment/purchase, else "Bank"), AD date YYYY-MM-DD (default $todayIso), and best categoryId.
            - If the image shows multiple distinct purchased items (supermarket/mart bill or order list), include them in lineItems using final post-discount prices (never emit discount rows).
            - Set isStatement=true ONLY if this image is a multi-row monthly bank or credit card statement table (not a single receipt/payment screenshot).
        """.trimIndent()
        val plan = AiModelRouter.buildPriorityPlan(
            geminiPool = getEffectiveGeminiKeys(),
            openRouterPool = emptyList(),
            chain = FAST_VISION_CHAIN,
            hasMedia = true
        )
        val deadline = System.currentTimeMillis() + 25_000L
        for (cand in plan) {
            if (cand.provider != "gemini") continue
            val left = deadline - System.currentTimeMillis()
            if (left < 3_000L) break
            val attemptClient = chatHttp.newBuilder().callTimeout(minOf(left, 18_000L), TimeUnit.MILLISECONDS).build()
            val (raw, _) = callSingleCandidate(
                cand = cand,
                systemText = sys,
                userText = "Extract payment details into strict JSON.",
                imageB64 = b64,
                expectJson = true,
                maxTokens = 1600,
                useFastTimeout = true,
                responseSchema = AiTakeoverEngine.buildScreenshotSchema(),
                clientOverride = attemptClient
            )
            if (raw.isNullOrBlank()) continue
            val parsed = AiTakeoverEngine.parseScreenshotOutcome(raw, todayIso)
            if (parsed != null) {
                AiModelRouter.recordLastWorking(true, cand.provider, cand.apiKey, cand.model)
                return parsed
            }
        }
        return null
    }

    fun askMyMoney(contextBlock: String, question: String): Result<String> {
        if (question.isBlank()) return Result.failure(IllegalArgumentException("Type a question first."))
        if (!hasAnyApiKey()) return Result.failure(IllegalStateException(NO_KEYS_MSG))
        val sys = """
            You are Tijori's friendly personal money helper for a single working person in Kathmandu, Nepal.
            Answer in 2 to 4 crisp, plain-English sentences using ONLY the exact verified numbers in SNAPSHOT.
            STRICT RULES:
            - Never invent, estimate, or re-sum figures missing from SNAPSHOT.
            - Never use accounting or finance jargon (banned words: liquidity, cashflow retention, opportunity cost, float discipline, receivable ageing, discretionary burn, category concentration).
            - Speak directly like a sharp friend ("You have...", "Food is...").
            - If SNAPSHOT marks balances as [hidden], respect that and answer qualitatively without guessing numbers.
        """.trimIndent()
        val user = "SNAPSHOT:\n$contextBlock\n\nQUESTION: ${question.trim()}"
        val plan = AiModelRouter.buildHeavyPlan(getEffectiveGeminiKeys(), getEffectiveOpenRouterKey())
        val deadline = System.currentTimeMillis() + 25_000L
        var lastErr = "AI busy — try again in a moment"
        for (cand in plan) {
            val left = deadline - System.currentTimeMillis()
            if (left < 3_000L) break
            val attemptClient = chatHttp.newBuilder().callTimeout(minOf(left, 15_000L), TimeUnit.MILLISECONDS).build()
            val isGem = cand.provider == "gemini"
            val thinkLvl = if (isGem && AiModelRouter.supportsThinkingConfig(cand.model)) "LOW" else null
            val (raw, diag) = callSingleCandidate(
                cand = cand,
                systemText = sys,
                userText = user,
                imageB64 = null,
                expectJson = false,
                maxTokens = 450,
                thinkingLevel = thinkLvl,
                useFastTimeout = true,
                clientOverride = attemptClient
            )
            val cleaned = raw?.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")?.trim().orEmpty()
            if (cleaned.isNotBlank()) {
                AiModelRouter.recordLastWorking(false, cand.provider, cand.apiKey, cand.model)
                return Result.success(cleaned)
            }
            lastErr = diag
        }
        return Result.failure(IllegalStateException(lastErr))
    }

    fun generateChartAnnotations(data: ChartsDashboardData): ChartAiAnnotations? {
        if (!hasAnyApiKey()) return null
        val snapshotJson = FinanceChartsEngine.toAiSummaryJson(data)
        val sys = """
            You write ultra-short, plain-English chart captions for a personal money app in Kathmandu, Nepal (currency Rs.).
            STRICT RULES:
            - Cite ONLY exact Rs. or % numbers from SNAPSHOT. Never invent or re-sum figures.
            - Keep spotlight <=110 chars and EVERY caption <=95 chars (1 crisp sentence each).
            - Ban all finance/CA jargon: liquidity, cashflow retention, opportunity cost, float discipline, receivable ageing, discretionary burn, category concentration.
            - Keys required in captions: mix, rings, trend, rhythm, waterfall, pulse, budget, heatmap.
        """.trimIndent()
        val user = "SNAPSHOT:\n$snapshotJson\n\nReturn strict JSON matching the schema."
        val chartChain = listOf(
            "gemini" to "gemini-3.5-flash-lite",
            "gemini" to "gemini-4-hydrogen"
        )
        val plan = AiModelRouter.buildPriorityPlan(
            geminiPool = getEffectiveGeminiKeys(),
            openRouterPool = getEffectiveOpenRouterKeys(),
            chain = chartChain,
            hasMedia = false
        )
        val deadline = System.currentTimeMillis() + 20_000L
        for (cand in plan) {
            val left = deadline - System.currentTimeMillis()
            if (left < 2_500L) break
            val attemptClient = chatHttp.newBuilder().callTimeout(minOf(left, 14_000L), TimeUnit.MILLISECONDS).build()
            val isGem = cand.provider == "gemini"
            val thinkLvl = if (isGem && AiModelRouter.supportsThinkingConfig(cand.model)) "LOW" else null
            val (raw, _) = callSingleCandidate(
                cand = cand,
                systemText = sys,
                userText = user,
                imageB64 = null,
                expectJson = true,
                maxTokens = 700,
                thinkingLevel = thinkLvl,
                useFastTimeout = true,
                responseSchema = if (isGem) FinanceChartsEngine.buildGeminiResponseSchema() else null,
                clientOverride = attemptClient
            )
            if (raw.isNullOrBlank()) continue
            val label = cand.model.substringAfterLast("/").removeSuffix(":free")
            val parsed = FinanceChartsEngine.parseChartAiResponse(raw, data, label)
            if (parsed != null) {
                AiModelRouter.recordLastWorking(false, cand.provider, cand.apiKey, cand.model)
                return parsed
            }
        }
        return null
    }

}
