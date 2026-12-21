package com.tijori.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.google.gson.Gson
import com.tijori.app.MainActivity
import com.tijori.app.QuickMealOverlayActivity
import com.tijori.app.QuickOverlayActivity
import com.tijori.app.R
import com.tijori.app.data.AiInsightDoc
import com.tijori.app.data.Entry
import com.tijori.app.data.KitchenDefaults
import com.tijori.app.data.KitchenStateBlob
import com.tijori.app.data.LocalDb
import com.tijori.app.data.QueuedReceipt
import com.tijori.app.data.RentLedger
import com.tijori.app.data.todayIso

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

        val radarIds = mgr.getAppWidgetIds(ComponentName(context, SmartRadarWidget::class.java))
        for (id in radarIds) updateSmartRadar(context, mgr, id)
        if (radarIds.isNotEmpty()) mgr.notifyAppWidgetViewDataChanged(radarIds, R.id.lv_radar_panels)

        val chefIds = mgr.getAppWidgetIds(ComponentName(context, ChefRecipeWidget::class.java))
        for (id in chefIds) updateChefRecipe(context, mgr, id, kitchen)
        if (chefIds.isNotEmpty()) mgr.notifyAppWidgetViewDataChanged(chefIds, R.id.lv_chef_meals)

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

    fun updateChefRecipe(context: Context, mgr: AppWidgetManager, widgetId: Int, kitchen: KitchenStateBlob) {
        val views = RemoteViews(context.packageName, R.layout.widget_chef_recipe)
        val todayStr = todayIso()
        val todayMeals = kitchen.mealLogs.filter { it.date == todayStr }
        val eatenKcal = todayMeals.sumOf { it.kcal }
        val eatenProt = todayMeals.sumOf { it.proteinG }
        views.setTextViewText(
            R.id.tv_chef_header,
            "Chef · $eatenKcal/${kitchen.profile.dailyKcalTarget} kcal · ${eatenProt}g P"
        )

        val svcIntent = Intent(context, WidgetListService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            putExtra(WidgetListService.EXTRA_WIDGET_KIND, WidgetListService.KIND_CHEF)
            data = Uri.parse("tijori://widget/chef/$widgetId")
        }
        views.setRemoteAdapter(R.id.lv_chef_meals, svcIntent)
        views.setEmptyView(R.id.lv_chef_meals, R.id.tv_chef_empty)

        val templateIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val templatePi = PendingIntent.getActivity(
            context,
            4210,
            templateIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        views.setPendingIntentTemplate(R.id.lv_chef_meals, templatePi)
        views.setOnClickPendingIntent(R.id.tv_chef_empty, mainAppIntent(context, 4211, MainActivity.ACTION_OPEN_KITCHEN_CHEF))
        views.setOnClickPendingIntent(R.id.tv_chef_header, mainAppIntent(context, 4212, MainActivity.ACTION_OPEN_KITCHEN_CHEF))

        val snapIntent = Intent(context, QuickMealOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        views.setOnClickPendingIntent(
            R.id.btn_chef_snap,
            PendingIntent.getActivity(context, 4213, snapIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        mgr.updateAppWidget(widgetId, views)
    }

    fun updateShoppingList(context: Context, mgr: AppWidgetManager, widgetId: Int, kitchen: KitchenStateBlob) {
        val views = RemoteViews(context.packageName, R.layout.widget_shop_list)
        val unchecked = kitchen.shopItems.count { !it.checked }
        val emptyDabbas = kitchen.emptyDabbas.size
        val headerTxt = if (unchecked > 0) "Shop · $unchecked left · $emptyDabbas empty" else "Shop · $emptyDabbas empty dabbas"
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
        views.setOnClickPendingIntent(R.id.tv_shop_empty, mainAppIntent(context, 4311, MainActivity.ACTION_OPEN_KITCHEN_SHOP))
        views.setOnClickPendingIntent(R.id.tv_shop_header, mainAppIntent(context, 4312, MainActivity.ACTION_OPEN_KITCHEN_SHOP))
        views.setOnClickPendingIntent(R.id.btn_shop_restock, mainAppIntent(context, 4313, MainActivity.ACTION_OPEN_KITCHEN_SHOP))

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
