package com.tijori.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.tijori.app.MainActivity
import com.tijori.app.QuickOverlayActivity
import com.tijori.app.R
import com.tijori.app.data.AiInsightDoc
import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.LocalDb
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.QueuedReceipt
import com.tijori.app.data.RentLedger
import com.tijori.app.data.fmtRs
import com.tijori.app.data.todayIso
import java.time.LocalTime

class FloatingAddWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            WidgetUpdater.updateFloatingAdd(context, appWidgetManager, id)
        }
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
        for (p in listOf("daily", "weekly", "monthly")) {
            db.loadInsight(p)?.let { insights[p] = it }
        }
        for (id in appWidgetIds) {
            WidgetUpdater.updateSmartRadar(context, appWidgetManager, id, entries, rentLedger, pendingCount, receipts, insights)
        }
    }
}

object WidgetUpdater {
    fun updateAll(
        context: Context,
        entries: List<Entry>,
        rentLedger: RentLedger,
        pendingSyncCount: Int,
        receipts: List<QueuedReceipt>,
        insights: Map<String, AiInsightDoc>
    ) {
        val mgr = AppWidgetManager.getInstance(context)
        val fabIds = mgr.getAppWidgetIds(ComponentName(context, FloatingAddWidget::class.java))
        for (id in fabIds) {
            updateFloatingAdd(context, mgr, id)
        }
        val radarIds = mgr.getAppWidgetIds(ComponentName(context, SmartRadarWidget::class.java))
        for (id in radarIds) {
            updateSmartRadar(context, mgr, id, entries, rentLedger, pendingSyncCount, receipts, insights)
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
            alerts.add("• Receipt ready: ${first.vendor.take(18)} ${fmtRs(first.totalAmount, hidden)}" to MainActivity.ACTION_REVIEW_RECEIPT)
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
        views.setTextViewText(R.id.tv_alerts_header, if (hasDue) "ACTION NEEDED · ${alerts.size}" else "BILLS & RADAR")

        if (alerts.isEmpty()) {
            val tillStr = rentTill?.let { "Rent paid till ${NepaliCalendar.absToLabel(it)}" } ?: "All bills & splits clear"
            views.setTextViewText(R.id.tv_alert_1, "All bills clear")
            views.setTextViewText(R.id.tv_alert_2, tillStr)
            views.setViewVisibility(R.id.tv_alert_2, View.VISIBLE)
            views.setViewVisibility(R.id.tv_alert_3, View.GONE)
            views.setOnClickPendingIntent(R.id.box_alerts, mainAppIntent(context, 4100, null))
        } else {
            views.setTextViewText(R.id.tv_alert_1, alerts[0].first)
            if (alerts.size > 1) {
                views.setTextViewText(R.id.tv_alert_2, alerts[1].first)
                views.setViewVisibility(R.id.tv_alert_2, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.tv_alert_2, View.GONE)
            }
            if (alerts.size > 2) {
                views.setTextViewText(R.id.tv_alert_3, alerts[2].first)
                views.setViewVisibility(R.id.tv_alert_3, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.tv_alert_3, View.GONE)
            }
            views.setOnClickPendingIntent(R.id.box_alerts, mainAppIntent(context, 4101, alerts[0].second))
        }

        val primaryDoc = insights["daily"] ?: insights["weekly"] ?: insights["monthly"]
        val cards = mutableListOf<Triple<String, String, String>>()
        if (primaryDoc != null) {
            val modelTag = primaryDoc.model.ifBlank { "AI" }
            val brief = primaryDoc.widgetBrief.ifBlank { primaryDoc.tip.ifBlank { primaryDoc.healthSummary } }
            if (brief.isNotBlank()) {
                cards.add(Triple("AI ANALYST · ${primaryDoc.periodType.uppercase()}", brief, "via $modelTag · ${primaryDoc.day}"))
            }
            if (primaryDoc.tip.isNotBlank() && primaryDoc.tip != brief) {
                cards.add(Triple("AI NEXT ACTION", primaryDoc.tip, primaryDoc.healthSummary.take(44)))
            }
            val topSwap = primaryDoc.lifestyleCoach?.smartSwaps?.firstOrNull()
            if (topSwap != null) {
                val saveStr = if (topSwap.monthlySavingRs > 0) "Save ~${fmtRs(topSwap.monthlySavingRs, hidden)}/mo" else topSwap.lifeBenefit
                cards.add(Triple("AI HABIT SWAP", "${topSwap.insteadOf} → ${topSwap.tryThis}", saveStr))
            }
        }
        val mirrors = FinanceEngine.computeLocalHabitMirrors(entries, hidden)
        for ((k, b) in mirrors) {
            cards.add(Triple(k, b, "Local SQLite · Live"))
        }

        if (cards.isEmpty()) {
            views.setTextViewText(R.id.tv_ai_kicker, "AI ANALYST · READY")
            views.setTextViewText(R.id.tv_ai_score, "--")
            views.setTextViewText(R.id.tv_ai_body, "Tap here to run your first Gemini 4 Hydrogen financial analysis.")
            views.setTextViewText(R.id.tv_ai_sub, "Auto-runs daily, weekly & monthly")
        } else {
            val chosen = cards[cycleIdx % cards.size]
            views.setTextViewText(R.id.tv_ai_kicker, chosen.first)
            views.setTextViewText(R.id.tv_ai_score, primaryDoc?.let { "${it.healthScore}/100" } ?: "LIVE")
            views.setTextViewText(R.id.tv_ai_body, chosen.second)
            views.setTextViewText(R.id.tv_ai_sub, chosen.third)
        }
        views.setOnClickPendingIntent(R.id.box_ai_brief, mainAppIntent(context, 4102, MainActivity.ACTION_OPEN_INSIGHTS))

        val cycleIntent = Intent(context, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_CYCLE_RADAR
        }
        val cyclePi = PendingIntent.getBroadcast(context, 4105, cycleIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.btn_radar_cycle, cyclePi)

        val rhythm = FinanceEngine.compute7DayRhythm(entries, noSpendDates)
        val dotIds = intArrayOf(R.id.dot_0, R.id.dot_1, R.id.dot_2, R.id.dot_3, R.id.dot_4, R.id.dot_5, R.id.dot_6)
        val dayIds = intArrayOf(R.id.day_0, R.id.day_1, R.id.day_2, R.id.day_3, R.id.day_4, R.id.day_5, R.id.day_6)
        rhythm.forEachIndexed { idx, pt ->
            if (idx < 7) {
                val res = when (pt.status) {
                    "HEAVY" -> R.drawable.dot_rust
                    "LIGHT" -> R.drawable.dot_pine
                    "NO_SPEND" -> R.drawable.dot_hollow
                    else -> R.drawable.dot_muted
                }
                views.setImageViewResource(dotIds[idx], res)
                views.setTextViewText(dayIds[idx], pt.dayInitial)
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
            val nsPi = PendingIntent.getBroadcast(context, 4106, nsIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.btn_no_spend, nsPi)
        } else {
            views.setViewVisibility(R.id.btn_no_spend, View.GONE)
        }

        views.setOnClickPendingIntent(R.id.radar_root, mainAppIntent(context, 4109, null))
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
