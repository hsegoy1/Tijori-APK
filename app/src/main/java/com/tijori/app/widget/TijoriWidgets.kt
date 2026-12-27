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
import java.time.LocalTime
import java.util.Locale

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
        for (id in appWidgetIds) WidgetUpdater.updateSmartRadar(context, appWidgetManager, id)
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
                gson.fromJson(raw, KitchenStateBlob::class.java)?.let {
                    return KitchenEngine.sanitizeLegacyBlob(it)
                }
            } catch (ignored: Exception) {}
        }
        return KitchenStateBlob(zones = KitchenDefaults.defaultZones())
    }

    /**
     * Refreshes only Kitchen widgets (Kitchen Glance & Buy List) from SQLite without touching Finance widgets.
     */
    fun refreshKitchenWidgets(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val kitchen = loadKitchenFromDb(context)

        val chefIds = mgr.getAppWidgetIds(ComponentName(context, ChefRecipeWidget::class.java))
        for (id in chefIds) updateChefRecipe(context, mgr, id, kitchen)

        val shopIds = mgr.getAppWidgetIds(ComponentName(context, ShoppingListWidget::class.java))
        for (id in shopIds) updateShoppingList(context, mgr, id, kitchen)
        if (shopIds.isNotEmpty()) mgr.notifyAppWidgetViewDataChanged(shopIds, R.id.lv_shop_items)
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

        val radarIds = mgr.getAppWidgetIds(ComponentName(context, SmartRadarWidget::class.java))
        for (id in radarIds) updateSmartRadar(context, mgr, id)
        if (radarIds.isNotEmpty()) mgr.notifyAppWidgetViewDataChanged(radarIds, R.id.lv_radar_panels)

        val chefIds = mgr.getAppWidgetIds(ComponentName(context, ChefRecipeWidget::class.java))
        for (id in chefIds) updateChefRecipe(context, mgr, id, kitchen)

        val shopIds = mgr.getAppWidgetIds(ComponentName(context, ShoppingListWidget::class.java))
        for (id in shopIds) updateShoppingList(context, mgr, id, kitchen)
        if (shopIds.isNotEmpty()) mgr.notifyAppWidgetViewDataChanged(shopIds, R.id.lv_shop_items)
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

    fun updateSmartRadar(context: Context, mgr: AppWidgetManager, widgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_smart_radar)
        val svcIntent = Intent(context, WidgetListService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            putExtra(WidgetListService.EXTRA_WIDGET_KIND, WidgetListService.KIND_RADAR)
            data = Uri.parse("tijori://widget/radar/$widgetId")
        }
        views.setRemoteAdapter(R.id.lv_radar_panels, svcIntent)
        views.setEmptyView(R.id.lv_radar_panels, R.id.tv_radar_empty)

        // Template PendingIntent (MUTABLE required by Android for ListView fill-in intents!)
        val templateIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val templatePi = PendingIntent.getActivity(
            context,
            4110,
            templateIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        views.setPendingIntentTemplate(R.id.lv_radar_panels, templatePi)
        views.setOnClickPendingIntent(R.id.tv_radar_empty, mainAppIntent(context, 4111, MainActivity.ACTION_OPEN_INSIGHTS))

        mgr.updateAppWidget(widgetId, views)
    }

    /**
     * Direct non-ListView Kitchen Glance Widget (4x2 resizable):
     * shows kcal left, protein progress, optional urgent prep-ahead/expiring badge,
     * time-aware Up Next focus meal (max 2 gearBadge tags), and 3 deep-link action pills.
     * Never exposes any Finance balance data.
     */
    fun updateChefRecipe(context: Context, mgr: AppWidgetManager, widgetId: Int, kitchen: KitchenStateBlob) {
        val views = RemoteViews(context.packageName, R.layout.widget_chef_recipe)
        val now = LocalTime.now()
        val state = KitchenEngine.mapKitchenWidgetState(kitchen, todayIso(), now.hour, now.minute)

        views.setTextViewText(R.id.tv_kc_kcal, "${state.kcalLeft} kcal left")
        views.setTextViewText(R.id.tv_kc_protein, "${state.proteinEaten}/${state.proteinTarget}g P")
        views.setProgressBar(R.id.pb_kc_protein, 100, state.proteinPct, false)

        if (state.alertBadge.isNotBlank()) {
            views.setTextViewText(R.id.tv_kc_alert, state.alertBadge)
            views.setViewVisibility(R.id.tv_kc_alert, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.tv_kc_alert, View.GONE)
        }

        val slotLabel = state.upNextSlot.uppercase(Locale.US)
        views.setTextViewText(R.id.tv_kc_slot, if (state.hasPlan) "$slotLabel · UP NEXT" else "$slotLabel · READY")
        views.setTextViewText(R.id.tv_kc_macro, state.upNextMeta)
        views.setTextViewText(R.id.tv_kc_title, state.upNextTitle)

        if (state.gearBadges.isNotEmpty()) {
            views.setTextViewText(R.id.tv_kc_gear, state.gearBadges.take(2).joinToString(" · "))
            views.setViewVisibility(R.id.tv_kc_gear, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.tv_kc_gear, View.GONE)
        }

        // Body tap opens Cook Mode (or Chef tab if no plan yet)
        val cookPi = mainAppIntent(
            context = context,
            reqCode = 4211 + widgetId,
            action = if (state.hasPlan) MainActivity.ACTION_OPEN_KITCHEN_COOK else MainActivity.ACTION_OPEN_KITCHEN_CHEF,
            extraKey = MainActivity.EXTRA_MEAL_SLOT,
            extraStr = state.upNextSlotKey
        )
        views.setOnClickPendingIntent(R.id.kc_meal_body, cookPi)
        views.setOnClickPendingIntent(R.id.btn_kc_cook, cookPi)

        // Mic / Chat -> Kitchen Chat tab with voice auto-start extra
        val chatIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_OPEN_KITCHEN_CHAT)
            putExtra(MainActivity.EXTRA_START_VOICE, true)
        }
        val chatPi = PendingIntent.getActivity(
            context,
            4220 + widgetId,
            chatIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.btn_kc_chat, chatPi)

        // Quick Log -> Kitchen Today tab (My Usuals / log section)
        val logPi = mainAppIntent(context, 4230 + widgetId, MainActivity.ACTION_OPEN_KITCHEN_TODAY)
        views.setOnClickPendingIntent(R.id.btn_kc_log, logPi)

        mgr.updateAppWidget(widgetId, views)
    }

    fun updateShoppingList(context: Context, mgr: AppWidgetManager, widgetId: Int, kitchen: KitchenStateBlob) {
        val views = RemoteViews(context.packageName, R.layout.widget_shop_list)
        val unchecked = kitchen.shopItems.count { !it.checked }
        val emptyDabbas = kitchen.emptyDabbas.size
        val headerTxt = if (unchecked > 0) "Buy List · $unchecked left · $emptyDabbas empty" else "Buy List · $emptyDabbas empty dabbas"
        views.setTextViewText(R.id.tv_shop_header, headerTxt)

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
        views.setOnClickPendingIntent(R.id.btn_shop_restock, mainAppIntent(context, 4313, MainActivity.ACTION_OPEN_KITCHEN_PANTRY_BUY))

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
