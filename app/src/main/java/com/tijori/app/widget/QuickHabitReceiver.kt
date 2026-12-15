package com.tijori.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.tijori.app.data.Entry
import com.tijori.app.data.TijoriRepository
import com.tijori.app.data.fmtRs
import com.tijori.app.data.todayIso

class QuickHabitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val repo = TijoriRepository.get(context)
        when (intent.action) {
            ACTION_CYCLE_RADAR -> {
                repo.bumpWidgetCycleIndex()
                return
            }
            ACTION_MARK_NO_SPEND -> {
                repo.markNoSpendToday()
                Toast.makeText(context, "Marked today as No-spend ✓", Toast.LENGTH_SHORT).show()
                return
            }
            ACTION_SWAP_CHEF_WIDGET -> {
                repo.bumpChefWidgetSwapOffset()
                return
            }
            ACTION_TOGGLE_SHOP_ITEM -> {
                val itemId = intent.getStringExtra(EXTRA_SHOP_ITEM_ID) ?: return
                repo.toggleShopItemChecked(itemId)
                return
            }
        }

        val note = intent.getStringExtra("note") ?: return
        val amount = intent.getDoubleExtra("amount", 0.0)
        if (amount <= 0.0) return
        val category = intent.getStringExtra("category") ?: "Food & Dining"
        val subcategory = intent.getStringExtra("subcategory") ?: "Khaja & Snacks"
        val account = intent.getStringExtra("account") ?: "Bank"

        repo.addEntryOfflineFirst(
            Entry(
                id = System.currentTimeMillis().toString(),
                date = todayIso(),
                type = "expense",
                amount = amount,
                category = category,
                subcategory = subcategory,
                account = account,
                note = note,
                syncStatus = "PENDING"
            )
        )
        Toast.makeText(context, "Logged $note (${fmtRs(amount)})", Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val ACTION_CYCLE_RADAR = "com.tijori.app.ACTION_CYCLE_RADAR"
        const val ACTION_MARK_NO_SPEND = "com.tijori.app.ACTION_MARK_NO_SPEND"
        const val ACTION_SWAP_CHEF_WIDGET = "com.tijori.app.ACTION_SWAP_CHEF_WIDGET"
        const val ACTION_TOGGLE_SHOP_ITEM = "com.tijori.app.ACTION_TOGGLE_SHOP_ITEM"
        const val EXTRA_SHOP_ITEM_ID = "shop_item_id"
    }
}
