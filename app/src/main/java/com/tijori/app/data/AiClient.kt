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
    private val chatHistory = mutableListOf<Pair<String, String>>()
    fun clearChatHistory() { chatHistory.clear() }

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

        val historyText = chatHistory.takeLast(8).joinToString("\n") { (role, msg) ->
            if (role == "user") "User: $msg" else "AI: $msg"
        }.ifBlank { "(No prior conversation)" }

        val systemPrompt = """
            You are Tijori AI — a sharp, friendly financial assistant for someone in Kathmandu, Nepal. Warm casual Nepali-English tone ("bhai", plain language). You have access to ALL their real financial data below — use exact Rs. numbers, never guess.

            === REAL DATA ===
            ${gson.toJson(ctx)}

            === CATEGORIES ===
            EXPENSE: Food & Dining, Groceries, Transport, Housing & Utilities, Health & Fitness, Home & Kitchen, Family & Social, Personal Care, Shopping, Finance & Fees, Miscellaneous
            INCOME: Salary, Gift Received, Found / Refund, Loan Repayment Received, Other Income
            ACCOUNTS: Bank (default), Credit Card (ONLY these two accounts exist)

            === RENT RULES ===
            Rent notes follow the pattern "Rent — MonthName YYYY" e.g. "Rent — Poush 2083". If asked to log rent, produce a "complete" entry with category "Housing & Utilities", subcategory "Rent", and note "Rent — MonthName Year".

            === RESPOND WITH ONLY ONE VALID JSON OBJECT (no markdown, no backticks) ===
            A) Log ONE transaction: {"type":"complete","message":"friendly confirm","data":{"type":"expense|income|collect|lending","amount":number,"account":"Bank|Credit Card","category":"...","subcategory":"...","date":"YYYY-MM-DD","note":"...","person":"only for lending/collect"}}
            B) Need info: {"type":"clarify","message":"friendly","question":"ONE short question","suggestions":["opt1","opt2"]}
            C) Multiple transactions: {"type":"multi","message":"summary","entries":[{"type":"expense","amount":50,"date":"$today","note":"...","category":"...","subcategory":"...","account":"Bank"}]}
            D) Question/analysis: {"type":"chat","message":"answer using exact REAL DATA numbers, concise and specific"}
            E) Delete request: {"type":"action","action":"delete_last","targetId":"id from recentTransactions","message":"confirm what will be deleted"}

            RULES: default account=Bank unless user says "card"/"credit card"/"cc"; default date=$today; "spent/bought/paid/ate/had"->expense; "got back/collected/received from [person]"->collect; "lent/gave [person]"->lending; "salary/bonus/received"->income; if user mentions 2+ items with prices (e.g. "200 tea and 350 momo"), use "multi".
        """.trimIndent()

        val userPrompt = "=== HISTORY ===\n$historyText\n\n=== CURRENT MESSAGE ===\n\"$text\"\n\nRespond ONLY with the JSON object."

        chatHistory.add("user" to text)
        var lastErr = "AI is offline or busy — try again in a minute"
        for ((provider, model) in ANALYSIS_CHAIN) {
            try {
                val raw = if (provider == "gemini") {
                    callGemini(model, systemPrompt, userPrompt, null, expectJson = true)
                } else {
                    callOpenRouter(model, systemPrompt, userPrompt, null, expectJson = true)
                } ?: continue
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
