package com.tijori.app.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.tijori.app.R
import com.tijori.app.data.ShopItem
import kotlin.math.round

/**
 * Only the Buy List widget uses a scrollable RemoteViews ListView.
 * Money, Tonight, and Quick Bar are direct non-swipeable RemoteViews (zero leaks, zero lag).
 */
class WidgetListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return ShopListFactory(applicationContext)
    }

    companion object {
        const val EXTRA_WIDGET_KIND = "widget_kind"
        const val KIND_SHOP = "shop"
    }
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
        val rightTxt = when {
            item.estPriceRs > 0.0 -> "~Rs.${round(item.estPriceRs).toInt()}"
            item.quantityHint.isNotBlank() -> item.quantityHint
            else -> item.reason
        }
        rv.setTextViewText(R.id.tv_shop_reason, rightTxt)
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
