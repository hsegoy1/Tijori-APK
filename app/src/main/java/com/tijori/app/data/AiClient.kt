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
    private const val GEMINI_API_KEY = "AQ.Ab8RN6JmuqPFYWKL_lgMKXTka2j76dsdxlC03HR5o0okloP5Xg"
    private const val OPENROUTER_API_KEY = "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"
    private const val OR_URL = "https://openrouter.ai/api/v1/chat/completions"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val gson = Gson()

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val VISION_CHAIN = listOf(
        "gemini" to "gemini-2.5-flash",
        "gemini" to "gemini-2.5-pro",
        "openrouter" to "moonshotai/kimi-vl-a3b-thinking:free",
        "openrouter" to "qwen/qwen2.5-vl-72b-instruct:free",
        "openrouter" to "google/gemma-3-27b-it:free"
    )

    private val ANALYSIS_CHAIN = listOf(
        "gemini" to "gemini-2.5-flash",
        "openrouter" to "deepseek/deepseek-chat-v3-0324:free",
        "openrouter" to "moonshotai/kimi-k2:free",
        "openrouter" to "qwen/qwen3-235b-a22b:free",
        "openrouter" to "meta-llama/llama-3.3-70b-instruct:free"
    )

    fun compressReceiptToBase64(imagePath: String, maxSide: Int = 1280, quality: Int = 82): String {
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
        val b64 = compressReceiptToBase64(imagePath)
        val today = todayIso()
        val prompt = """
            You are scanning a receipt for Tijori, a personal finance app in Kathmandu, Nepal.
            Extract the store/vendor name and EVERY priced line item (or single total if one item).
            Respond ONLY with valid JSON (no markdown):
            {
              "vendor": "Store or restaurant name",
              "date": "$today",
              "total": 0,
              "category": "Food & Dining|Groceries|Transport|Housing & Utilities|Health & Fitness|Home & Kitchen|Family & Social|Personal Care|Shopping|Finance & Fees|Miscellaneous",
              "subcategory": "best fit",
              "items": [
                {"note": "item name", "amount": 0, "category": "Food & Dining", "subcategory": "Eating Out"}
              ]
            }
            Rules: amounts in Nepalese Rupees (Rs); if discount shown use final price; date = $today unless clearly visible on receipt.
        """.trimIndent()

        var lastErr = "All vision models busy"
        for ((provider, model) in VISION_CHAIN) {
            try {
                val raw = if (provider == "gemini") {
                    callGemini(model, null, prompt, b64)
                } else {
                    callOpenRouter(model, null, prompt, b64)
                } ?: continue
                val obj = parseJsonObject(raw) ?: continue
                val vendor = obj.get("vendor")?.asString?.trim().orEmpty().ifBlank { "Scanned receipt" }
                val date = obj.get("date")?.asString?.trim()?.takeIf { it.length == 10 } ?: today
                val cat = obj.get("category")?.asString?.trim().orEmpty().ifBlank { "Food & Dining" }
                val sub = obj.get("subcategory")?.asString?.trim().orEmpty().ifBlank {
                    TijoriCategories.EXPENSE[cat]?.firstOrNull() ?: "Uncategorized"
                }
                val parsedItems = mutableListOf<QueuedReceiptItem>()
                val arr = obj.getAsJsonArray("items")
                if (arr != null) {
                    for (el in arr) {
                        val io = el.asJsonObject
                        val amt = io.get("amount")?.asDouble ?: 0.0
                        if (amt > 0.0) {
                            val icat = io.get("category")?.asString?.takeIf { it.isNotBlank() } ?: cat
                            val isub = io.get("subcategory")?.asString?.takeIf { it.isNotBlank() } ?: sub
                            parsedItems.add(
                                QueuedReceiptItem(
                                    note = io.get("note")?.asString?.trim().orEmpty().ifBlank { vendor },
                                    amount = amt,
                                    category = icat,
                                    subcategory = isub,
                                    date = date
                                )
                            )
                        }
                    }
                }
                val total = obj.get("total")?.asDouble?.takeIf { it > 0.0 }
                    ?: parsedItems.sumOf { it.amount }
                if (total <= 0.0 && parsedItems.isEmpty()) continue
                val finalItems = if (parsedItems.isEmpty()) {
                    listOf(QueuedReceiptItem(vendor, total, cat, sub, date))
                } else parsedItems
                return ReceiptScanOutcome(
                    vendor = vendor,
                    totalAmount = if (total > 0) total else finalItems.sumOf { it.amount },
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
        rentLedger: RentLedger?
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
        val summary = FinanceEngine.computeSummary(entries)
        val rentRem = rentLedger?.let { NepaliCalendar.rentRemainingMonths(it, entries) }.orEmpty()

        val recent30 = deduped.filter { (it.type == "expense" || it.type == "split") && it.date >= today.minusDays(30).toString() }
            .sortedByDescending { it.date }
            .take(60)
            .map { mapOf("d" to it.date, "amt" to it.amount.toInt(), "cat" to it.category, "sub" to it.subcategory, "note" to it.note, "acc" to it.account) }

        val ctx = mapOf(
            "periodType" to periodType,
            "periodLabel" to periodLabel,
            "periodSpend" to periodSpend.toInt(),
            "periodIncome" to periodIncome.toInt(),
            "bank" to summary.bank.toInt(),
            "ccDue" to summary.ccDue.toInt(),
            "monthSpend" to summary.monthSpend.toInt(),
            "prevMonthSameDaySpend" to summary.prevMonthSameDaySpend.toInt(),
            "rentRemainingMonths" to rentRem.size,
            "rentRemainingRs" to rentRem.sumOf { it.remaining }.toInt(),
            "recent30DaysItems" to recent30
        )

        val prompt = """
            You are Tijori AI — a sharp, calm personal financial analyst for someone in Kathmandu, Nepal.
            Review their $periodType window ($periodLabel) using exact numbers from DATA. Do not nag about budgets.
            Focus on actual spending habits, food quality (whole/protein vs khaja/tea), CC usage, rent readiness, and actionable costed swaps.

            DATA: ${gson.toJson(ctx)}

            Respond ONLY with valid JSON (no markdown):
            {
              "healthScore": 0-100,
              "healthSummary": "1 concise sentence with real Rs. numbers comparing pace",
              "tip": "1 specific high-leverage action with a Rs. figure",
              "insights": [{"type":"success|warning|danger|info|health","title":"short title","desc":"specific item/Rs evidence under 25 words","suggestion":"costed action"}],
              "patterns": [{"title":"short","desc":"recurring pattern with count and Rs."}],
              "lifestyleCoach": {
                "foodAudit": "specific readout of whole/protein vs khaja/tea from descriptions",
                "healthAndFitness": "brief health/gym/recovery note",
                "spendingHabits": "micro-leaks or weekend patterns",
                "smartSwaps": [{"insteadOf":"habit + Rs","tryThis":"swap","monthlySavingRs":500,"lifeBenefit":"benefit"}]
              },
              "forecast": {"expectedTotal": 0, "rationale": "brief pace + upcoming rent/bills", "upcomingFixed": "rent or recurring due", "riskDays": "spike weekdays"},
              "trajectory": {"direction": "improving|stable|declining", "evidence": "1 sentence with numbers"},
              "watchlist": [{"what": "item to watch", "threshold": "Rs. cap"}]
            }
        """.trimIndent()

        var lastErr = "All AI models busy — try again shortly"
        for ((provider, model) in ANALYSIS_CHAIN) {
            try {
                val raw = if (provider == "gemini") {
                    callGemini(model, "You are a financial analyst. Output ONLY valid JSON.", prompt, null)
                } else {
                    callOpenRouter(model, "You are a financial analyst. Output ONLY valid JSON.", prompt, null)
                } ?: continue
                val r = parseJsonObject(raw) ?: continue
                val label = model.substringAfterLast("/").removeSuffix(":free")
                val insights = r.getAsJsonArray("insights")?.mapNotNull { el ->
                    val o = el.asJsonObject
                    InsightItem(
                        type = o.get("type")?.asString ?: "info",
                        title = o.get("title")?.asString ?: "",
                        desc = o.get("desc")?.asString ?: "",
                        suggestion = o.get("suggestion")?.asString ?: ""
                    )
                }.orEmpty()
                val patterns = r.getAsJsonArray("patterns")?.mapNotNull { el ->
                    val o = el.asJsonObject
                    PatternItem(o.get("title")?.asString ?: "", o.get("desc")?.asString ?: "")
                }.orEmpty()
                val lcObj = r.getAsJsonObject("lifestyleCoach")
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
                    LifestyleCoach(
                        foodAudit = lcObj.get("foodAudit")?.asString ?: "",
                        healthAndFitness = lcObj.get("healthAndFitness")?.asString ?: "",
                        spendingHabits = lcObj.get("spendingHabits")?.asString ?: "",
                        smartSwaps = swaps
                    )
                } else null
                val fcObj = r.getAsJsonObject("forecast")
                val fc = if (fcObj != null) ForecastInfo(
                    expectedTotal = fcObj.get("expectedTotal")?.asDouble ?: 0.0,
                    rationale = fcObj.get("rationale")?.asString ?: "",
                    upcomingFixed = fcObj.get("upcomingFixed")?.asString ?: "",
                    riskDays = fcObj.get("riskDays")?.asString ?: ""
                ) else null
                val trObj = r.getAsJsonObject("trajectory")
                val tr = if (trObj != null) TrajectoryInfo(
                    direction = trObj.get("direction")?.asString ?: "stable",
                    evidence = trObj.get("evidence")?.asString ?: ""
                ) else null
                val wl = r.getAsJsonArray("watchlist")?.mapNotNull { el ->
                    val wo = el.asJsonObject
                    WatchlistItem(wo.get("what")?.asString ?: "", wo.get("threshold")?.asString ?: "")
                }.orEmpty()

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
                    tip = r.get("tip")?.asString ?: "",
                    insights = insights,
                    patterns = patterns,
                    lifestyleCoach = lc,
                    forecast = fc,
                    trajectory = tr,
                    watchlist = wl
                )
            } catch (e: Exception) {
                lastErr = e.message ?: "AI error"
            }
        }
        throw RuntimeException(lastErr)
    }

    fun askAiQuestion(question: String, entries: List<Entry>, rentLedger: RentLedger?): String {
        val summary = FinanceEngine.computeSummary(entries)
        val people = FinanceEngine.computePeopleSummaries(entries).filter { kotlin.math.abs(it.balance) > 0.5 }
            .map { "${it.name}: Rs.${it.balance.toInt()}" }
        val rentRem = rentLedger?.let { NepaliCalendar.rentRemainingMonths(it, entries) }.orEmpty()
        val rentTill = rentLedger?.let { NepaliCalendar.rentPaidTill(it, entries)?.let { k -> NepaliCalendar.absToLabel(k) } } ?: "unknown"
        val recent = FinanceEngine.dedupeSplitGroups(entries).take(15)
            .map { "${it.date} ${it.type} Rs.${it.amount.toInt()} ${it.category} (${it.note})" }

        val prompt = """
            You are Tijori AI in Kathmandu, Nepal. Answer briefly (2-4 sentences max) with exact Rs. numbers from this real data:
            Bank: Rs.${summary.bank.toInt()} | CC Due: Rs.${summary.ccDue.toInt()} | True Liquid: Rs.${summary.trueLiquid.toInt()}
            This Month Spend: Rs.${summary.monthSpend.toInt()} | Rent Paid Till: $rentTill | Rent Due Months: ${rentRem.size}
            People Owed: ${people.joinToString(", ").ifBlank { "All settled" }}
            Recent: ${recent.joinToString(" ; ")}

            User question: "$question"
        """.trimIndent()

        for ((provider, model) in ANALYSIS_CHAIN) {
            try {
                val raw = if (provider == "gemini") {
                    callGemini(model, null, prompt, null, expectJson = false)
                } else {
                    callOpenRouter(model, null, prompt, null, expectJson = false)
                }
                if (!raw.isNullOrBlank()) return raw.trim()
            } catch (ignored: Exception) {}
        }
        throw RuntimeException("AI is offline or busy — try again in a minute")
    }

    private fun callGemini(
        model: String,
        systemText: String?,
        userText: String,
        imageB64: String?,
        expectJson: Boolean = true
    ): String? {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${URLEncoder.encode(model, "UTF-8")}:generateContent?key=${URLEncoder.encode(GEMINI_API_KEY, "UTF-8")}"
        val parts = JsonArray().apply {
            add(JsonObject().apply { addProperty("text", userText) })
            if (!imageB64.isNullOrBlank()) {
                add(JsonObject().apply {
                    add("inline_data", JsonObject().apply {
                        addProperty("mime_type", "image/jpeg")
                        addProperty("data", imageB64)
                    })
                })
            }
        }
        val content = JsonObject().apply {
            addProperty("role", "user")
            add("parts", parts)
        }
        val payload = JsonObject().apply {
            add("contents", JsonArray().apply { add(content) })
            add("generationConfig", JsonObject().apply {
                addProperty("temperature", 0.15)
                addProperty("maxOutputTokens", 4096)
                if (expectJson) addProperty("responseMimeType", "application/json")
            })
            if (!systemText.isNullOrBlank()) {
                add("systemInstruction", JsonObject().apply {
                    add("parts", JsonArray().apply { add(JsonObject().apply { addProperty("text", systemText) }) })
                })
            }
        }
        val req = Request.Builder().url(url).post(payload.toString().toRequestBody(JSON_MEDIA)).build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            val body = res.body?.string().orEmpty()
            val root = JsonParser.parseString(body).asJsonObject
            val cand = root.getAsJsonArray("candidates")?.firstOrNull()?.asJsonObject ?: return null
            val textParts = cand.getAsJsonObject("content")?.getAsJsonArray("parts") ?: return null
            return textParts.joinToString("") { it.asJsonObject.get("text")?.asString.orEmpty() }
        }
    }

    private fun callOpenRouter(
        model: String,
        systemText: String?,
        userText: String,
        imageB64: String?,
        expectJson: Boolean = true
    ): String? {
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
            addProperty("temperature", 0.15)
            addProperty("max_tokens", 4000)
            if (expectJson && imageB64 == null) {
                add("response_format", JsonObject().apply { addProperty("type", "json_object") })
            }
        }
        val req = Request.Builder()
            .url(OR_URL)
            .addHeader("Authorization", "Bearer $OPENROUTER_API_KEY")
            .addHeader("HTTP-Referer", "https://tijori-11a51.web.app")
            .addHeader("X-Title", "Tijori")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            val body = res.body?.string().orEmpty()
            val root = JsonParser.parseString(body).asJsonObject
            return root.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("message")?.get("content")?.asString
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
}
