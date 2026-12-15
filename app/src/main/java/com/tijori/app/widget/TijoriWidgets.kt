package com.tijori.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.google.gson.Gson
import com.tijori.app.MainActivity
import com.tijori.app.QuickMealOverlayActivity
import com.tijori.app.QuickOverlayActivity
import com.tijori.app.R
import com.tijori.app.data.AiInsightDoc
import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.KitchenDefaults
import com.tijori.app.data.KitchenStateBlob
import com.tijori.app.data.LocalDb
import com.tijori.app.data.MealSlotPlan
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.QueuedReceipt
import com.tijori.app.data.RentLedger
import com.tijori.app.data.fmtRs
import com.tijori.app.data.todayIso
import java.time.LocalTime

class FloatingAddWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) WidgetUpdater.updateFloatingAdd(context, appWidgetManager, id)
    }
}

class FloatingMealWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) WidgetUpdater.updateFloatingMeal(context, appWidgetManager, id)
    }
}

class SmartRadarWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val db = LocalDb(context)
        val entries = db.getAllEntries()
        val rentLedger = db.loadRentLedger() ?: RentLedger()
        val pendingCount = db.getPendingSyncOps().size
        val receipts = db.getAllReceipts()
        val insights = mutableMapOf<String, AiInsightDoc>()
        for (p in listOf("daily", "weekly", "monthly")) db.loadInsight(p)?.let { insights[p] = it }
        for (id in appWidgetIds) {
            WidgetUpdater.updateSmartRadar(context, appWidgetManager, id, entries, rentLedger, pendingCount, receipts, insights)
        }
    }
}

class ChefRecipeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val k = WidgetUpdater.loadKitchenFromDb(context)
        for (id in appWidgetIds) WidgetUpdater.updateChefRecipe(context, appWidgetManager, id, k)
    }
}

class ShoppingListWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val k = WidgetUpdater.loadKitchenFromDb(context)
        for (id in appWidgetIds) WidgetUpdater.updateShoppingList(context, appWidgetManager, id, k)
    }
}

object WidgetUpdater {
    private val gson = Gson()

    fun loadKitchenFromDb(context: Context): KitchenStateBlob {
        val db = LocalDb(context)
        val raw = db.getKv("kitchen_state_blob")
        if (!raw.isNullOrBlank()) {
            try {
                gson.fromJson(raw, KitchenStateBlob::class.java)?.let { return it }
            } catch (ignored: Exception) {}
        }
        return KitchenStateBlob(zones = KitchenDefaults.defaultZones())
    }

    fun updateAll(
        context: Context,
        entries: List<Entry>,
        rentLedger: RentLedger,
        pendingSyncCount: Int,
        receipts: List<QueuedReceipt>,
        insights: Map<String, AiInsightDoc>,
        kitchen: KitchenStateBlob
    ) {
        val mgr = AppWidgetManager.getInstance(context)
        for (id in mgr.getAppWidgetIds(ComponentName(context, FloatingAddWidget::class.java))) {
            updateFloatingAdd(context, mgr, id)
        }
        for (id in mgr.getAppWidgetIds(ComponentName(context, FloatingMealWidget::class.java))) {
            updateFloatingMeal(context, mgr, id)
        }
        for (id in mgr.getAppWidgetIds(ComponentName(context, SmartRadarWidget::class.java))) {
            updateSmartRadar(context, mgr, id, entries, rentLedger, pendingSyncCount, receipts, insights)
        }
        for (id in mgr.getAppWidgetIds(ComponentName(context, ChefRecipeWidget::class.java))) {
            updateChefRecipe(context, mgr, id, kitchen)
        }
        for (id in mgr.getAppWidgetIds(ComponentName(context, ShoppingListWidget::class.java))) {
            updateShoppingList(context, mgr, id, kitchen)
        }
    }

    fun updateFloatingAdd(context: Context, mgr: AppWidgetManager, widgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_floating_add)
        val i = Intent(context, QuickOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(QuickOverlayActivity.EXTRA_MODE, QuickOverlayActivity.MODE_ENTRY)
        }
        val pi = PendingIntent.getActivity(context, 4001, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.fab_widget_root, pi)
        mgr.updateAppWidget(widgetId, views)
    }

    fun updateFloatingMeal(context: Context, mgr: AppWidgetManager, widgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_floating_meal)
        val i = Intent(context, QuickMealOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(context, 4002, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.fab_meal_root, pi)
        mgr.updateAppWidget(widgetId, views)
    }

    fun updateSmartRadar(
        context: Context,
        mgr: AppWidgetManager,
        widgetId: Int,
        entries: List<Entry>,
        rentLedger: RentLedger,
        pendingSyncCount: Int,
        receipts: List<QueuedReceipt>,
        insights: Map<String, AiInsightDoc>
    ) {
        val db = LocalDb(context)
        val hidden = db.getKv("privacy_hidden") == "1"
        val cycleIdx = db.getKv("widget_cycle_idx")?.toIntOrNull() ?: 0
        val noSpendDates = db.getKv("no_spend_dates").orEmpty()
            .split(",").map { it.trim() }.filter { it.length == 10 }.toSet()

        val summary = FinanceEngine.computeSummary(entries)
        val rentRem = NepaliCalendar.rentRemainingMonths(rentLedger, entries)
        val rentTill = NepaliCalendar.rentPaidTill(rentLedger, entries)
        val peopleOwed = FinanceEngine.computePeopleSummaries(entries).filter { it.balance > 0.5 }
        val readyReceipts = receipts.filter { it.status == "READY" }

        val views = RemoteViews(context.packageName, R.layout.widget_smart_radar)

        val statusTxt = when {
            readyReceipts.isNotEmpty() -> "${readyReceipts.size} receipt ready"
            pendingSyncCount > 0 -> "$pendingSyncCount offline"
            else -> "Synced"
        }
        views.setTextViewText(R.id.tv_radar_status, statusTxt)

        val alerts = mutableListOf<Pair<String, String>>()
        if (readyReceipts.isNotEmpty()) {
            val first = readyReceipts.first()
            alerts.add("• Receipt ready: ${first.vendor.take(16)} ${fmtRs(first.totalAmount, hidden)}" to MainActivity.ACTION_REVIEW_RECEIPT)
        }
        if (rentRem.isNotEmpty()) {
            val dueRs = rentRem.sumOf { it.remaining }
            val label = if (rentRem.size == 1) "${rentRem.first().label} rent due" else "${rentRem.size} BS rent mos due"
            alerts.add("• $label · ${fmtRs(dueRs, hidden)}" to MainActivity.ACTION_OPEN_RENT)
        }
        if (summary.ccDue > 0.5) {
            alerts.add("• Credit Card due · ${fmtRs(summary.ccDue, hidden)}" to MainActivity.ACTION_OPEN_PAY_CC)
        }
        if (peopleOwed.isNotEmpty()) {
            val totalOwed = peopleOwed.sumOf { it.balance }
            alerts.add("• ${peopleOwed.size} ${if (peopleOwed.size == 1) "person owes" else "people owe"} ${fmtRs(totalOwed, hidden)}" to MainActivity.ACTION_OPEN_PEOPLE)
        }

        val hasDue = alerts.isNotEmpty()
        views.setInt(R.id.box_alerts, "setBackgroundResource", if (hasDue) R.drawable.widget_card_alert else R.drawable.widget_card_inner)

        if (alerts.isEmpty()) {
            val tillStr = rentTill?.let { "All clear · Rent till ${NepaliCalendar.absToLabel(it)}" } ?: "All bills & splits clear"
            views.setTextViewText(R.id.tv_alert_1, tillStr)
            views.setViewVisibility(R.id.tv_alert_2, View.GONE)
            views.setOnClickPendingIntent(R.id.box_alerts, mainAppIntent(context, 4100, null))
        } else {
            views.setTextViewText(R.id.tv_alert_1, alerts[0].first)
            if (alerts.size > 1) {
                views.setTextViewText(R.id.tv_alert_2, alerts[1].first)
                views.setViewVisibility(R.id.tv_alert_2, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.tv_alert_2, View.GONE)
            }
            views.setOnClickPendingIntent(R.id.box_alerts, mainAppIntent(context, 4101, alerts[0].second))
        }

        val primaryDoc = insights["daily"] ?: insights["weekly"] ?: insights["monthly"]
        val cards = mutableListOf<Pair<String, String>>()
        if (primaryDoc != null) {
            val brief = primaryDoc.widgetBrief.ifBlank { primaryDoc.tip.ifBlank { primaryDoc.healthSummary } }
            if (brief.isNotBlank()) cards.add("AI ANALYST · ${primaryDoc.periodType.uppercase()}" to brief)
            if (primaryDoc.tip.isNotBlank() && primaryDoc.tip != brief) cards.add("AI NEXT ACTION" to primaryDoc.tip)
            val topSwap = primaryDoc.lifestyleCoach?.smartSwaps?.firstOrNull()
            if (topSwap != null) cards.add("AI HABIT SWAP" to "${topSwap.insteadOf} → ${topSwap.tryThis}")
        }
        val mirrors = FinanceEngine.computeLocalHabitMirrors(entries, hidden)
        cards.addAll(mirrors)

        if (cards.isEmpty()) {
            views.setTextViewText(R.id.tv_ai_kicker, "AI ANALYST · READY")
            views.setTextViewText(R.id.tv_ai_score, "--")
            views.setTextViewText(R.id.tv_ai_body, "Tap to run Gemini 4 Hydrogen analysis.")
        } else {
            val chosen = cards[cycleIdx % cards.size]
            views.setTextViewText(R.id.tv_ai_kicker, chosen.first)
            views.setTextViewText(R.id.tv_ai_score, primaryDoc?.let { "${it.healthScore}/100" } ?: "LIVE")
            views.setTextViewText(R.id.tv_ai_body, chosen.second)
        }
        views.setOnClickPendingIntent(R.id.box_ai_brief, mainAppIntent(context, 4102, MainActivity.ACTION_OPEN_INSIGHTS))

        val cycleIntent = Intent(context, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_CYCLE_RADAR
        }
        views.setOnClickPendingIntent(
            R.id.btn_radar_cycle,
            PendingIntent.getBroadcast(context, 4105, cycleIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        val rhythm = FinanceEngine.compute7DayRhythm(entries, noSpendDates)
        val dotIds = intArrayOf(R.id.dot_0, R.id.dot_1, R.id.dot_2, R.id.dot_3, R.id.dot_4, R.id.dot_5, R.id.dot_6)
        rhythm.forEachIndexed { idx, pt ->
            if (idx < 7) {
                val res = when (pt.status) {
                    "HEAVY" -> R.drawable.dot_rust
                    "LIGHT" -> R.drawable.dot_pine
                    "NO_SPEND" -> R.drawable.dot_hollow
                    else -> R.drawable.dot_muted
                }
                views.setImageViewResource(dotIds[idx], res)
            }
        }

        val today = todayIso()
        val todaySpend = rhythm.lastOrNull()?.spend ?: 0.0
        val alreadyNoSpend = today in noSpendDates
        val isEvening = LocalTime.now().hour >= 18
        if (isEvening && todaySpend <= 0.0 && !alreadyNoSpend) {
            views.setViewVisibility(R.id.btn_no_spend, View.VISIBLE)
            val nsIntent = Intent(context, QuickHabitReceiver::class.java).apply {
                action = QuickHabitReceiver.ACTION_MARK_NO_SPEND
            }
            views.setOnClickPendingIntent(
                R.id.btn_no_spend,
                PendingIntent.getBroadcast(context, 4106, nsIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            views.setViewVisibility(R.id.btn_no_spend, View.GONE)
        }

        views.setOnClickPendingIntent(R.id.radar_root, mainAppIntent(context, 4109, null))
        mgr.updateAppWidget(widgetId, views)
    }

    fun updateChefRecipe(
        context: Context,
        mgr: AppWidgetManager,
        widgetId: Int,
        kitchen: KitchenStateBlob
    ) {
        val db = LocalDb(context)
        val swapIdx = db.getKv("chef_widget_swap")?.toIntOrNull() ?: 0
        val views = RemoteViews(context.packageName, R.layout.widget_chef_recipe)

        val todayStr = todayIso()
        val todayMeals = kitchen.mealLogs.filter { it.date == todayStr }
        val eatenKcal = todayMeals.sumOf { it.kcal }
        val eatenProt = todayMeals.sumOf { it.proteinG }
        views.setTextViewText(
            R.id.tv_chef_progress,
            "Today: $eatenKcal/${kitchen.profile.dailyKcalTarget} kcal · ${eatenProt}g P"
        )

        val plan = kitchen.mealPlan
        val allCandidateMeals = mutableListOf<Pair<String, MealSlotPlan>>()
        if (plan != null && plan.days.isNotEmpty()) {
            val todayDay = plan.days.find { it.date == todayStr } ?: plan.days.first()
            val h = LocalTime.now().hour
            val preferredSlot = when {
                h < 11 -> "Morning"
                h < 16 -> "Lunch"
                else -> "Dinner"
            }
            val orderedToday = todayDay.meals.sortedBy { if (it.slot.contains(preferredSlot, ignoreCase = true)) 0 else 1 }
            for (m in orderedToday) allCandidateMeals.add("${todayDay.dayLabel.uppercase()} · ${m.slot.uppercase()}" to m)
            for (d in plan.days) {
                if (d.date != todayDay.date) {
                    for (m in d.meals) allCandidateMeals.add("${d.dayLabel.uppercase()} · ${m.slot.uppercase()}" to m)
                }
            }
        }

        if (!kitchen.profile.mappingCompleted || allCandidateMeals.isEmpty()) {
            views.setTextViewText(R.id.tv_chef_slot, "CHEF · KITCHEN SETUP")
            views.setTextViewText(R.id.tv_chef_macros_badge, "${kitchen.profile.dailyProteinTarget}g P goal")
            views.setTextViewText(R.id.tv_chef_title, if (!kitchen.profile.mappingCompleted) "Start Phase 1 Kitchen Mapping" else "Generate your 4-day meal plan")
            views.setTextViewText(R.id.tv_chef_meta, "Tap here to open Kitchen Chef & unlock offline recipes")
        } else {
            val (slotLbl, meal) = allCandidateMeals[swapIdx % allCandidateMeals.size]
            views.setTextViewText(R.id.tv_chef_slot, "CHEF · $slotLbl")
            views.setTextViewText(R.id.tv_chef_macros_badge, "${meal.proteinG}g P · ${meal.kcal} kcal")
            views.setTextViewText(R.id.tv_chef_title, meal.title)
            val rescue = if (meal.expiryRescue.isNotBlank()) " · Uses ${meal.expiryRescue}" else ""
            val meta = "${meal.cookMinutes}m · ${meal.gear}$rescue — ${meal.visceralFatWhy.ifBlank { meal.ingredients.take(3).joinToString(", ") }}"
            views.setTextViewText(R.id.tv_chef_meta, meta)
        }

        val openChefPi = mainAppIntent(context, 4201, MainActivity.ACTION_OPEN_KITCHEN_CHEF)
        views.setOnClickPendingIntent(R.id.chef_widget_root, openChefPi)
        views.setOnClickPendingIntent(R.id.box_chef_meal, openChefPi)

        val swapIntent = Intent(context, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_SWAP_CHEF_WIDGET
        }
        views.setOnClickPendingIntent(
            R.id.btn_chef_swap,
            PendingIntent.getBroadcast(context, 4202, swapIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        val snapIntent = Intent(context, QuickMealOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        views.setOnClickPendingIntent(
            R.id.btn_chef_snap,
            PendingIntent.getActivity(context, 4203, snapIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        mgr.updateAppWidget(widgetId, views)
    }

    fun updateShoppingList(
        context: Context,
        mgr: AppWidgetManager,
        widgetId: Int,
        kitchen: KitchenStateBlob
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_shop_list)
        val sortedShop = kitchen.shopItems.sortedBy { it.checked }
        val uncheckedCount = sortedShop.count { !it.checked }
        val emptyCount = kitchen.emptyDabbas.size

        views.setTextViewText(
            R.id.tv_shop_header,
            if (uncheckedCount > 0) "KITCHEN SHOP · $uncheckedCount LEFT" else "KITCHEN SHOP"
        )
        views.setTextViewText(
            R.id.tv_shop_dabbas,
            "$emptyCount empty dabba${if (emptyCount == 1) "" else "s"}"
        )

        val rowIds = intArrayOf(R.id.tv_shop_item_0, R.id.tv_shop_item_1, R.id.tv_shop_item_2, R.id.tv_shop_item_3)
        if (sortedShop.isEmpty()) {
            views.setTextViewText(R.id.tv_shop_item_0, "Shopping list clear — pantry stocked ✓")
            views.setViewVisibility(R.id.tv_shop_item_0, View.VISIBLE)
            for (i in 1..3) views.setViewVisibility(rowIds[i], View.GONE)
            views.setOnClickPendingIntent(R.id.tv_shop_item_0, mainAppIntent(context, 4300, MainActivity.ACTION_OPEN_KITCHEN_SHOP))
        } else {
            for (i in 0..3) {
                val item = sortedShop.getOrNull(i)
                if (item != null) {
                    val box = if (item.checked) "[✓]" else "[ ]"
                    val extra = if (i == 3 && sortedShop.size > 4) " (+${sortedShop.size - 4} more)" else ""
                    val reason = if (item.reason.isNotBlank()) " · ${item.reason}" else ""
                    views.setTextViewText(rowIds[i], "$box ${item.name}$reason$extra")
                    views.setViewVisibility(rowIds[i], View.VISIBLE)
                    val toggleIntent = Intent(context, QuickHabitReceiver::class.java).apply {
                        action = QuickHabitReceiver.ACTION_TOGGLE_SHOP_ITEM
                        putExtra(QuickHabitReceiver.EXTRA_SHOP_ITEM_ID, item.id)
                    }
                    views.setOnClickPendingIntent(
                        rowIds[i],
                        PendingIntent.getBroadcast(
                            context,
                            4310 + i,
                            toggleIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                } else {
                    views.setViewVisibility(rowIds[i], View.GONE)
                }
            }
        }

        val openShopPi = mainAppIntent(context, 4301, MainActivity.ACTION_OPEN_KITCHEN_SHOP)
        views.setOnClickPendingIntent(R.id.shop_widget_root, openShopPi)
        views.setOnClickPendingIntent(R.id.btn_shop_restock, openShopPi)
        mgr.updateAppWidget(widgetId, views)
    }

    private fun mainAppIntent(context: Context, reqCode: Int, action: String?): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (action != null) putExtra(MainActivity.EXTRA_ACTION, action)
        }
        return PendingIntent.getActivity(context, reqCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
