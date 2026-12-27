package com.tijori.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.google.gson.Gson
import com.tijori.app.MainActivity
import com.tijori.app.QuickMealOverlayActivity
import com.tijori.app.QuickOverlayActivity
import com.tijori.app.R
import com.tijori.app.data.AiInsightDoc
import com.tijori.app.data.Entry
import com.tijori.app.data.KitchenDefaults
import com.tijori.app.data.KitchenEngine
import com.tijori.app.data.KitchenStateBlob
import com.tijori.app.data.LocalDb
import com.tijori.app.data.QueuedReceipt
import com.tijori.app.data.RentLedger
import com.tijori.app.data.todayIso

/**
 * 4 Consolidated Action-First Widgets:
 *  1) SmartRadarWidget ("Money" 4x2) — Yours after dues, Rent + Card together, [+ Expense], [Hide/Show]
 *  2) TonightWidget ("Tonight" 4x2) — Dish · prep min, Use first (expiring > prep), [Cooked], [Another], [Ask]
 *  3) QuickBarWidget ("Quick Bar" 4x1) — [Expense] · [Meal] · [Voice]
 *  4) ShoppingListWidget ("Buy List" 4x2) — Ticking items + [Done Shopping]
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

class TonightWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val k = WidgetUpdater.loadKitchenFromDb(context)
        for (id in appWidgetIds) WidgetUpdater.updateTonight(context, appWidgetManager, id, k)
    }
}

class QuickBarWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) WidgetUpdater.updateQuickBar(context, appWidgetManager, id)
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
                gson.fromJson(raw, KitchenStateBlob::class.java)?.let {
                    return KitchenEngine.sanitizeLegacyBlob(it)
                }
            } catch (ignored: Exception) {}
        }
        return KitchenStateBlob(zones = KitchenDefaults.defaultZones())
    }

    fun refreshKitchenWidgets(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val kitchen = loadKitchenFromDb(context)

        val tonightIds = mgr.getAppWidgetIds(ComponentName(context, TonightWidget::class.java))
        for (id in tonightIds) updateTonight(context, mgr, id, kitchen)

        val shopIds = mgr.getAppWidgetIds(ComponentName(context, ShoppingListWidget::class.java))
        for (id in shopIds) updateShoppingList(context, mgr, id, kitchen)
        if (shopIds.isNotEmpty()) mgr.notifyAppWidgetViewDataChanged(shopIds, R.id.lv_shop_items)
    }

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
        pendingSyncCount: Int,
        receipts: List<QueuedReceipt>,
        insights: Map<String, AiInsightDoc>,
        kitchen: KitchenStateBlob
    ) {
        val mgr = AppWidgetManager.getInstance(context)
        val hidden = LocalDb(context).getKv("privacy_hidden") == "1"

        val moneyIds = mgr.getAppWidgetIds(ComponentName(context, SmartRadarWidget::class.java))
        for (id in moneyIds) updateMoney(context, mgr, id, entries, rentLedger, hidden)

        val quickIds = mgr.getAppWidgetIds(ComponentName(context, QuickBarWidget::class.java))
        for (id in quickIds) updateQuickBar(context, mgr, id)

        val tonightIds = mgr.getAppWidgetIds(ComponentName(context, TonightWidget::class.java))
        for (id in tonightIds) updateTonight(context, mgr, id, kitchen)

        val shopIds = mgr.getAppWidgetIds(ComponentName(context, ShoppingListWidget::class.java))
        for (id in shopIds) updateShoppingList(context, mgr, id, kitchen)
        if (shopIds.isNotEmpty()) mgr.notifyAppWidgetViewDataChanged(shopIds, R.id.lv_shop_items)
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
        val state = KitchenEngine.mapMoneyWidgetState(entries, rentLedger, hidden)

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

    fun updateTonight(context: Context, mgr: AppWidgetManager, widgetId: Int, kitchen: KitchenStateBlob) {
        val views = RemoteViews(context.packageName, R.layout.widget_tonight)
        val state = KitchenEngine.mapTonightWidgetState(kitchen, todayIso())

        views.setTextViewText(R.id.tv_tonight_dish, state.headerLine)
        views.setTextViewText(R.id.tv_tonight_gear, state.gearBadges.take(2).joinToString(" · "))
        if (state.useFirstLine.isNotBlank()) {
            views.setTextViewText(R.id.tv_tonight_use_first, state.useFirstLine)
            views.setInt(
                R.id.tv_tonight_use_first,
                "setBackgroundResource",
                if (state.useFirstUrgent) R.drawable.widget_chip_urgent else R.drawable.widget_chip_amber
            )
            views.setViewVisibility(R.id.tv_tonight_use_first, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.tv_tonight_use_first, View.GONE)
        }

        // Body tap opens Tonight tab
        views.setOnClickPendingIntent(R.id.tonight_body, mainAppIntent(context, 4201 + widgetId, MainActivity.ACTION_OPEN_KITCHEN_TONIGHT))

        // [Cooked] -> offline log + auto-deduct Active ingredients + Undo toast/notif
        val cookedIntent = Intent(context, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_TONIGHT_COOKED
        }
        views.setOnClickPendingIntent(
            R.id.btn_tonight_cooked,
            PendingIntent.getBroadcast(context, 4210 + widgetId, cookedIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        // [Another] -> offline rotation cycle (zero API wait!)
        val anotherIntent = Intent(context, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_TONIGHT_ANOTHER
        }
        views.setOnClickPendingIntent(
            R.id.btn_tonight_another,
            PendingIntent.getBroadcast(context, 4220 + widgetId, anotherIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        // [Ask] -> deep-link directly to Kitchen -> Chat tab
        views.setOnClickPendingIntent(
            R.id.btn_tonight_ask,
            mainAppIntent(context, 4230 + widgetId, MainActivity.ACTION_OPEN_KITCHEN_CHAT)
        )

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

        val mealIntent = Intent(context, QuickMealOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        views.setOnClickPendingIntent(
            R.id.btn_qb_meal,
            PendingIntent.getActivity(context, 4410 + widgetId, mealIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        val voiceIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_OPEN_KITCHEN_CHAT)
            putExtra(MainActivity.EXTRA_START_VOICE, true)
        }
        views.setOnClickPendingIntent(
            R.id.btn_qb_voice,
            PendingIntent.getActivity(context, 4420 + widgetId, voiceIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        mgr.updateAppWidget(widgetId, views)
    }

    fun updateShoppingList(context: Context, mgr: AppWidgetManager, widgetId: Int, kitchen: KitchenStateBlob) {
        val views = RemoteViews(context.packageName, R.layout.widget_shop_list)
        val state = KitchenEngine.mapBuyListWidgetState(kitchen)
        views.setTextViewText(R.id.tv_shop_header, state.headerLine)
        views.setTextViewText(R.id.btn_shop_done, state.doneButtonLabel)

        val svcIntent = Intent(context, WidgetListService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            putExtra(WidgetListService.EXTRA_WIDGET_KIND, WidgetListService.KIND_SHOP)
            data = Uri.parse("tijori://widget/shop/$widgetId")
        }
        views.setRemoteAdapter(R.id.lv_shop_items, svcIntent)
        views.setEmptyView(R.id.lv_shop_items, R.id.tv_shop_empty)

        val toggleTemplate = Intent(context, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_TOGGLE_SHOP_ITEM
        }
        val togglePi = PendingIntent.getBroadcast(
            context,
            4310,
            toggleTemplate,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        views.setPendingIntentTemplate(R.id.lv_shop_items, togglePi)
        views.setOnClickPendingIntent(R.id.tv_shop_empty, mainAppIntent(context, 4311, MainActivity.ACTION_OPEN_KITCHEN_PANTRY_BUY))
        views.setOnClickPendingIntent(R.id.tv_shop_header, mainAppIntent(context, 4312, MainActivity.ACTION_OPEN_KITCHEN_PANTRY_BUY))

        val doneIntent = Intent(context, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_DONE_SHOPPING
        }
        views.setOnClickPendingIntent(
            R.id.btn_shop_done,
            PendingIntent.getBroadcast(context, 4320 + widgetId, doneIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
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
