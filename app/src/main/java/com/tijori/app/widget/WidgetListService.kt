package com.tijori.app.widget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.tijori.app.MainActivity
import com.tijori.app.R
import com.tijori.app.data.CaAnalystEngine
import com.tijori.app.data.CaReportDoc
import com.tijori.app.data.FactKind
import com.tijori.app.data.FactsEngine
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.LocalDb
import com.tijori.app.data.MealSlotPlan
import com.tijori.app.data.RentLedger
import com.tijori.app.data.ShopItem
import com.tijori.app.data.fmtRs
import com.tijori.app.data.todayIso
import java.time.LocalTime

class WidgetListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return when (intent.getStringExtra(EXTRA_WIDGET_KIND)) {
            KIND_CHEF -> ChefListFactory(applicationContext)
            KIND_SHOP -> ShopListFactory(applicationContext)
            else -> RadarListFactory(applicationContext)
        }
    }

    companion object {
        const val EXTRA_WIDGET_KIND = "widget_kind"
        const val KIND_RADAR = "radar"
        const val KIND_CHEF = "chef"
        const val KIND_SHOP = "shop"
    }
}

private data class RadarPanelRow(
    val kicker: String,
    val hero: String,
    val sub: String,
    val actionLabel: String = "",
    val deepLinkAction: String? = null,
    val chartKind: String = "" // "" | "SHELF" | "DOTS"
)

private class RadarListFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private val panels = mutableListOf<RadarPanelRow>()
    private var freeCash = 0.0
    private var unpaidRent = 0.0
    private var cardDue = 0.0
    private var rhythm: List<com.tijori.app.data.DayRhythmPoint> = emptyList()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        panels.clear()
        val db = LocalDb(context)
        val hidden = db.getKv("privacy_hidden") == "1"
        val entries = db.getAllEntries()
        val rentLedger = db.loadRentLedger() ?: RentLedger()
        val noSpendDates = db.getKv("no_spend_dates").orEmpty()
            .split(",").map { it.trim() }.filter { it.length == 10 }.toSet()

        val dailyBundle = FactsEngine.buildFacts("daily", entries, rentLedger, null, noSpendDates)
        val weeklyBundle = FactsEngine.buildFacts("weekly", entries, rentLedger, null, noSpendDates)

        val shelf = dailyBundle.byId("tijori_shelf")
        freeCash = (shelf?.values?.get("freeCash") as? Number)?.toDouble() ?: 0.0
        unpaidRent = (shelf?.values?.get("unpaidRent") as? Number)?.toDouble() ?: 0.0
        cardDue = (shelf?.values?.get("cardOutstanding") as? Number)?.toDouble() ?: 0.0
        val owedTotal = (shelf?.values?.get("owedToUser") as? Number)?.toDouble() ?: 0.0
        rhythm = FinanceEngine.compute7DayRhythm(entries, noSpendDates)

        // Panel 1 (Action): Rent due OR Card due OR Overdue receivable (skip if clear!)
        val rentFact = dailyBundle.byId("rent_unpaid")
        val cardFact = dailyBundle.byId("card_due")
        val recFact = dailyBundle.byKind(FactKind.RECEIVABLE)
            .firstOrNull { ((it.values["daysOverdue"] as? Number)?.toInt() ?: 0) >= 14 }

        when {
            rentFact != null -> {
                val months = (rentFact.values["months"] as? List<*>)?.joinToString(" + ") { it.toString() }.orEmpty()
                panels.add(
                    RadarPanelRow(
                        kicker = "Rent due",
                        hero = fmtRs(unpaidRent, false),
                        sub = months.ifBlank { "Unpaid BS rent" },
                        actionLabel = "Mark paid",
                        deepLinkAction = MainActivity.ACTION_OPEN_RENT
                    )
                )
            }
            cardFact != null -> {
                panels.add(
                    RadarPanelRow(
                        kicker = "Credit card due",
                        hero = fmtRs(cardDue, false),
                        sub = "${cardFact.values["itemCount"] ?: 0} unpaid charges",
                        actionLabel = "Pay card",
                        deepLinkAction = MainActivity.ACTION_OPEN_PAY_CC
                    )
                )
            }
            recFact != null -> {
                val alias = recFact.values["personAlias"] as? String ?: ""
                val realName = dailyBundle.personAliasToReal[alias] ?: alias
                val amt = (recFact.values["amount"] as? Number)?.toDouble() ?: 0.0
                val days = (recFact.values["daysOverdue"] as? Number)?.toInt() ?: 0
                panels.add(
                    RadarPanelRow(
                        kicker = "$realName owes",
                        hero = fmtRs(amt, false),
                        sub = "$days days open",
                        actionLabel = "Remind",
                        deepLinkAction = MainActivity.ACTION_OPEN_PEOPLE
                    )
                )
            }
        }

        // Panel 2 (Money): Tijori Shelf ("Yours after dues")
        val owedLine = if (owedTotal > 0.5) "+ ${fmtRs(owedTotal, hidden)} owed to you" else "Free after rent & card"
        panels.add(
            RadarPanelRow(
                kicker = "Yours after dues",
                hero = fmtRs(freeCash, hidden),
                sub = owedLine,
                deepLinkAction = MainActivity.ACTION_OPEN_INSIGHTS,
                chartKind = "SHELF"
            )
        )

        // Panel 3 (Week): This week spend + 7-day dots + outside food
        val wkSpend = (weeklyBundle.byId("period_spend")?.values?.get("amount") as? Number)?.toDouble() ?: 0.0
        val discSpend = (weeklyBundle.byId("period_spend")?.values?.get("discretionarySpend") as? Number)?.toDouble() ?: 0.0
        val weekSub = if (discSpend > 0.5) "Discretionary ${fmtRs(discSpend, false)}" else "Trailing 7 days burn"
        panels.add(
            RadarPanelRow(
                kicker = "This week",
                hero = fmtRs(wkSpend, false),
                sub = weekSub,
                deepLinkAction = MainActivity.ACTION_OPEN_INSIGHTS,
                chartKind = "DOTS"
            )
        )

        // Panel 4 (Personal CA Brief — zero placeholder leaks!)
        if (panels.size < 4) {
            val savedCa = db.getKv("ca_report_daily")?.let {
                try { com.google.gson.Gson().fromJson(it, CaReportDoc::class.java) } catch (ignored: Exception) { null }
            } ?: CaAnalystEngine.buildOfflineCaFallback(dailyBundle)
            if (savedCa.headline.isNotBlank()) {
                panels.add(
                    RadarPanelRow(
                        kicker = "Personal CA",
                        hero = savedCa.headline,
                        sub = savedCa.executiveBrief.take(110),
                        deepLinkAction = MainActivity.ACTION_OPEN_INSIGHTS
                    )
                )
            }
        }
    }

    override fun onDestroy() { panels.clear() }
    override fun getCount(): Int = panels.size

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_radar_item)
        val item = panels.getOrNull(position) ?: return rv

        rv.setTextViewText(R.id.tv_panel_kicker, item.kicker)
        rv.setTextViewText(R.id.tv_panel_hero, item.hero)
        rv.setTextViewText(R.id.tv_panel_sub, item.sub)

        if (item.actionLabel.isNotBlank()) {
            rv.setTextViewText(R.id.tv_panel_action, item.actionLabel)
            rv.setViewVisibility(R.id.tv_panel_action, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.tv_panel_action, View.GONE)
        }

        when (item.chartKind) {
            "SHELF" -> {
                val bmp = WidgetChartBitmaps.renderTijoriShelf(freeCash, unpaidRent, cardDue)
                rv.setImageViewBitmap(R.id.iv_panel_chart, bmp)
                rv.setViewVisibility(R.id.iv_panel_chart, View.VISIBLE)
            }
            "DOTS" -> {
                val bmp = WidgetChartBitmaps.render7DayDots(rhythm)
                rv.setImageViewBitmap(R.id.iv_panel_chart, bmp)
                rv.setViewVisibility(R.id.iv_panel_chart, View.VISIBLE)
            }
            else -> rv.setViewVisibility(R.id.iv_panel_chart, View.GONE)
        }

        val fillIn = Intent().apply {
            if (item.deepLinkAction != null) putExtra(MainActivity.EXTRA_ACTION, item.deepLinkAction)
        }
        rv.setOnClickFillInIntent(R.id.radar_panel_root, fillIn)
        return rv
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}

private class ChefListFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private val meals = mutableListOf<Pair<String, MealSlotPlan>>()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        meals.clear()
        val k = WidgetUpdater.loadKitchenFromDb(context)
        val plan = k.mealPlan ?: return
        if (!k.profile.mappingCompleted || plan.days.isEmpty()) return

        val todayStr = todayIso()
        val now = LocalTime.now()
        val preferred = com.tijori.app.data.KitchenEngine.timeWindowSlot(now.hour, now.minute)
        val todayDay = com.tijori.app.data.KitchenEngine.selectDayPlan(plan, todayStr) ?: plan.days.first()
        val orderedToday = todayDay.meals.sortedBy {
            if (com.tijori.app.data.KitchenEngine.normalizeSlot(it.slot) == preferred) 0 else 1
        }
        for (m in orderedToday) meals.add("${todayDay.dayLabel} · ${m.slot}" to m)
        for (d in plan.days) {
            if (d.date != todayDay.date) {
                for (m in d.meals) meals.add("${d.dayLabel} · ${m.slot}" to m)
            }
        }
    }

    override fun onDestroy() { meals.clear() }
    override fun getCount(): Int = meals.size

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_chef_item)
        val (slotLbl, m) = meals.getOrNull(position) ?: return rv
        val badges = com.tijori.app.data.KitchenEngine.sanitizeGearBadge(m.gearBadge, m.gear).joinToString(" · ")
        rv.setTextViewText(R.id.tv_chef_row_slot, slotLbl)
        rv.setTextViewText(R.id.tv_chef_row_macro, "${m.proteinG}g P · ${m.kcal} kcal")
        rv.setTextViewText(R.id.tv_chef_row_title, m.title)
        val rescue = if (m.expiryRescue.isNotBlank()) " · Uses ${m.expiryRescue}" else ""
        rv.setTextViewText(R.id.tv_chef_row_meta, "${m.cookMinutes}m · $badges$rescue")
        val fillIn = Intent().apply {
            putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_OPEN_KITCHEN_COOK)
            putExtra(MainActivity.EXTRA_MEAL_SLOT, com.tijori.app.data.KitchenEngine.normalizeSlot(m.slot))
        }
        rv.setOnClickFillInIntent(R.id.chef_item_root, fillIn)
        return rv
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}

private class ShopListFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private val items = mutableListOf<ShopItem>()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        items.clear()
        val k = WidgetUpdater.loadKitchenFromDb(context)
        items.addAll(k.shopItems.sortedBy { it.checked })
    }

    override fun onDestroy() { items.clear() }
    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_shop_item)
        val item = items.getOrNull(position) ?: return rv
        rv.setTextViewText(R.id.tv_shop_check, if (item.checked) "✓" else "○")
        rv.setTextViewText(R.id.tv_shop_name, item.name)
        rv.setTextViewText(R.id.tv_shop_reason, item.reason.ifBlank { item.quantityHint })
        val fillIn = Intent().apply {
            action = QuickHabitReceiver.ACTION_TOGGLE_SHOP_ITEM
            putExtra(QuickHabitReceiver.EXTRA_SHOP_ITEM_ID, item.id)
        }
        rv.setOnClickFillInIntent(R.id.shop_item_root, fillIn)
        return rv
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}
