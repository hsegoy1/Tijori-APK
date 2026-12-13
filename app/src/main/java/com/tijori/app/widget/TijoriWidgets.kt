package com.tijori.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.tijori.app.MainActivity
import com.tijori.app.R
import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.LocalDb
import com.tijori.app.data.QueuedReceipt
import com.tijori.app.data.fmtRs

class DailyPulseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val db = LocalDb(context)
        val entries = db.getAllEntries()
        val pendingCount = db.getPendingSyncOps().size
        val receipts = db.getAllReceipts()
        for (id in appWidgetIds) {
            WidgetUpdater.updateDailyPulse(context, appWidgetManager, id, entries, pendingCount, receipts)
        }
    }
}

class QuickCaptureWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val db = LocalDb(context)
        val entries = db.getAllEntries()
        for (id in appWidgetIds) {
            WidgetUpdater.updateQuickCapture(context, appWidgetManager, id, entries)
        }
    }
}

object WidgetUpdater {
    fun updateAll(
        context: Context,
        entries: List<Entry>,
        pendingSyncCount: Int,
        receipts: List<QueuedReceipt>
    ) {
        val mgr = AppWidgetManager.getInstance(context)
        val pulseIds = mgr.getAppWidgetIds(ComponentName(context, DailyPulseWidget::class.java))
        for (id in pulseIds) {
            updateDailyPulse(context, mgr, id, entries, pendingSyncCount, receipts)
        }
        val qcIds = mgr.getAppWidgetIds(ComponentName(context, QuickCaptureWidget::class.java))
        for (id in qcIds) {
            updateQuickCapture(context, mgr, id, entries)
        }
    }

    fun updateDailyPulse(
        context: Context,
        mgr: AppWidgetManager,
        widgetId: Int,
        entries: List<Entry>,
        pendingSyncCount: Int,
        receipts: List<QueuedReceipt>
    ) {
        val summary = FinanceEngine.computeSummary(entries)
        val readyCount = receipts.count { it.status == "READY" }
        val views = RemoteViews(context.packageName, R.layout.widget_daily_pulse)

        views.setTextViewText(R.id.tv_bank_val, fmtRs(summary.bank))
        views.setTextViewText(R.id.tv_month_val, fmtRs(summary.monthSpend))
        views.setTextViewText(R.id.tv_cc_val, fmtRs(summary.ccDue))

        val statusTxt = when {
            readyCount > 0 -> "$readyCount bill ready"
            pendingSyncCount > 0 -> "$pendingSyncCount offline"
            else -> "Synced"
        }
        views.setTextViewText(R.id.tv_sync_status, statusTxt)

        val openHomePi = launchIntent(context, 1001, null)
        val openLogPi = launchIntent(context, 1002, MainActivity.ACTION_QUICK_LOG)
        val openBillPi = launchIntent(context, 1003, MainActivity.ACTION_SNAP_BILL)

        views.setOnClickPendingIntent(R.id.widget_root, openHomePi)
        views.setOnClickPendingIntent(R.id.btn_log, openLogPi)
        views.setOnClickPendingIntent(R.id.btn_snap_bill, openBillPi)
        mgr.updateAppWidget(widgetId, views)
    }

    fun updateQuickCapture(
        context: Context,
        mgr: AppWidgetManager,
        widgetId: Int,
        entries: List<Entry>
    ) {
        val habits = FinanceEngine.computeTopHabits(entries, 2)
        val views = RemoteViews(context.packageName, R.layout.widget_quick_capture)

        views.setOnClickPendingIntent(R.id.qc_expense, launchIntent(context, 2001, MainActivity.ACTION_QUICK_LOG))
        views.setOnClickPendingIntent(R.id.qc_bill, launchIntent(context, 2002, MainActivity.ACTION_SNAP_BILL))

        val h1 = habits.getOrNull(0)
        val h2 = habits.getOrNull(1)

        if (h1 != null) {
            views.setTextViewText(R.id.qc_habit_1, "${h1.note.take(8)} · ${h1.amount.toInt()}")
            views.setOnClickPendingIntent(R.id.qc_habit_1, habitBroadcastIntent(context, 2011, h1.note, h1.amount, h1.category, h1.subcategory, h1.account))
        } else {
            views.setTextViewText(R.id.qc_habit_1, "Tea · 40")
            views.setOnClickPendingIntent(R.id.qc_habit_1, habitBroadcastIntent(context, 2011, "Tea", 40.0, "Food & Dining", "Tea & Coffee", "Bank"))
        }

        if (h2 != null) {
            views.setTextViewText(R.id.qc_habit_2, "${h2.note.take(8)} · ${h2.amount.toInt()}")
            views.setOnClickPendingIntent(R.id.qc_habit_2, habitBroadcastIntent(context, 2012, h2.note, h2.amount, h2.category, h2.subcategory, h2.account))
        } else {
            views.setTextViewText(R.id.qc_habit_2, "Khaja · 150")
            views.setOnClickPendingIntent(R.id.qc_habit_2, habitBroadcastIntent(context, 2012, "Khaja", 150.0, "Food & Dining", "Khaja & Snacks", "Bank"))
        }

        mgr.updateAppWidget(widgetId, views)
    }

    private fun launchIntent(context: Context, reqCode: Int, action: String?): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (action != null) putExtra(MainActivity.EXTRA_ACTION, action)
        }
        return PendingIntent.getActivity(context, reqCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun habitBroadcastIntent(
        context: Context,
        reqCode: Int,
        note: String,
        amount: Double,
        category: String,
        subcategory: String,
        account: String
    ): PendingIntent {
        val i = Intent(context, QuickHabitReceiver::class.java).apply {
            putExtra("note", note)
            putExtra("amount", amount)
            putExtra("category", category)
            putExtra("subcategory", subcategory)
            putExtra("account", account)
        }
        return PendingIntent.getBroadcast(context, reqCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
