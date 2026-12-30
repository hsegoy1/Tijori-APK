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
import com.tijori.app.data.QueuedReceipt
import com.tijori.app.data.RentLedger

/**
 * 2 Action-First Finance Widgets:
 *  1) SmartRadarWidget ("Money" 4x2) — Yours after dues, Rent + Card together, [+ Expense], [Hide/Show]
 *  2) QuickBarWidget ("Quick Bar" 4x1) — [Expense] · [Snap Bill] · [Voice]
 */
class SmartRadarWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val db = LocalDb(context)
        val entries = db.getAllEntries()
        val rent = db.loadRentLedger() ?: RentLedger()
        val hidden = db.getKv("privacy_hidden") == "1"
        for (id in appWidgetIds) WidgetUpdater.updateMoney(context, appWidgetManager, id, entries, rent, hidden)
    }
}

class QuickBarWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) WidgetUpdater.updateQuickBar(context, appWidgetManager, id)
    }
}

object WidgetUpdater {

    fun refreshMoneyWidgets(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val db = LocalDb(context)
        val entries = db.getAllEntries()
        val rent = db.loadRentLedger() ?: RentLedger()
        val hidden = db.getKv("privacy_hidden") == "1"
        val ids = mgr.getAppWidgetIds(ComponentName(context, SmartRadarWidget::class.java))
        for (id in ids) updateMoney(context, mgr, id, entries, rent, hidden)
    }

    fun updateAll(
        context: Context,
        entries: List<Entry>,
        rentLedger: RentLedger,
        pendingSyncCount: Int = 0,
        receipts: List<QueuedReceipt> = emptyList(),
        insights: Map<String, AiInsightDoc> = emptyMap()
    ) {
        val mgr = AppWidgetManager.getInstance(context)
        val hidden = LocalDb(context).getKv("privacy_hidden") == "1"

        val moneyIds = mgr.getAppWidgetIds(ComponentName(context, SmartRadarWidget::class.java))
        for (id in moneyIds) updateMoney(context, mgr, id, entries, rentLedger, hidden)

        val quickIds = mgr.getAppWidgetIds(ComponentName(context, QuickBarWidget::class.java))
        for (id in quickIds) updateQuickBar(context, mgr, id)
    }

    fun updateMoney(
        context: Context,
        mgr: AppWidgetManager,
        widgetId: Int,
        entries: List<Entry>,
        rentLedger: RentLedger,
        hidden: Boolean
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_smart_radar)
        val state = FinanceEngine.mapMoneyWidgetState(entries, rentLedger, hidden)

        views.setTextViewText(R.id.tv_money_free, state.yoursAfterDuesText)
        views.setTextViewText(R.id.tv_money_rent, state.rentText)
        views.setTextViewText(R.id.tv_money_card, state.cardText)
        views.setViewVisibility(R.id.tv_money_privacy_tag, if (state.hidden) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.btn_money_privacy, state.privacyButtonLabel)

        val barBmp = if (state.hidden) {
            WidgetChartBitmaps.renderTijoriShelf(0.0, 0.0, 0.0, widthPx = 560, heightPx = 18)
        } else {
            WidgetChartBitmaps.renderTijoriShelf(state.freeCash, state.unpaidRent, state.cardDue, widthPx = 560, heightPx = 18)
        }
        views.setImageViewBitmap(R.id.iv_money_bar, barBmp)

        val expIntent = Intent(context, QuickOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(QuickOverlayActivity.EXTRA_MODE, QuickOverlayActivity.MODE_ENTRY)
        }
        views.setOnClickPendingIntent(
            R.id.btn_money_expense,
            PendingIntent.getActivity(context, 4101 + widgetId, expIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        val toggleIntent = Intent(context, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_TOGGLE_PRIVACY
        }
        views.setOnClickPendingIntent(
            R.id.btn_money_privacy,
            PendingIntent.getBroadcast(context, 4110 + widgetId, toggleIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        views.setOnClickPendingIntent(R.id.tv_money_free, mainAppIntent(context, 4120 + widgetId, MainActivity.ACTION_OPEN_INSIGHTS))
        views.setOnClickPendingIntent(R.id.tv_money_kicker, mainAppIntent(context, 4121 + widgetId, MainActivity.ACTION_OPEN_INSIGHTS))
        views.setOnClickPendingIntent(R.id.tv_money_rent, mainAppIntent(context, 4122 + widgetId, MainActivity.ACTION_OPEN_RENT))
        views.setOnClickPendingIntent(R.id.tv_money_card, mainAppIntent(context, 4123 + widgetId, MainActivity.ACTION_OPEN_PAY_CC))

        mgr.updateAppWidget(widgetId, views)
    }

    fun updateQuickBar(context: Context, mgr: AppWidgetManager, widgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_quick_bar)

        val expIntent = Intent(context, QuickOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(QuickOverlayActivity.EXTRA_MODE, QuickOverlayActivity.MODE_ENTRY)
        }
        views.setOnClickPendingIntent(
            R.id.btn_qb_expense,
            PendingIntent.getActivity(context, 4401 + widgetId, expIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        val scanIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_SNAP_BILL)
        }
        views.setOnClickPendingIntent(
            R.id.btn_qb_scan,
            PendingIntent.getActivity(context, 4410 + widgetId, scanIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        val voiceIntent = Intent(context, QuickOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(QuickOverlayActivity.EXTRA_MODE, QuickOverlayActivity.MODE_ENTRY)
            putExtra(QuickOverlayActivity.EXTRA_AUTO_VOICE, true)
        }
        views.setOnClickPendingIntent(
            R.id.btn_qb_voice,
            PendingIntent.getActivity(context, 4420 + widgetId, voiceIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        mgr.updateAppWidget(widgetId, views)
    }

    private fun mainAppIntent(
        context: Context,
        reqCode: Int,
        action: String?,
        extraKey: String? = null,
        extraStr: String? = null
    ): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (action != null) putExtra(MainActivity.EXTRA_ACTION, action)
            if (!extraKey.isNullOrBlank() && extraStr != null) putExtra(extraKey, extraStr)
        }
        return PendingIntent.getActivity(context, reqCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
