package com.tijori.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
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
            ACTION_LOG_SMS_ALERT -> {
                val alertId = intent.getStringExtra(EXTRA_SMS_ALERT_ID) ?: return
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                repo.logSmsAlertAsEntry(alertId)
                if (notifId > 0) try { NotificationManagerCompat.from(context).cancel(notifId) } catch (ignored: Exception) {}
                Toast.makeText(context, "Logged from SMS ✓", Toast.LENGTH_SHORT).show()
                return
            }
            ACTION_IGNORE_SMS_ALERT -> {
                val alertId = intent.getStringExtra(EXTRA_SMS_ALERT_ID) ?: return
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                repo.ignoreSmsAlert(alertId)
                if (notifId > 0) try { NotificationManagerCompat.from(context).cancel(notifId) } catch (ignored: Exception) {}
                return
            }
        }

        val note = intent.getStringExtra("note") ?: return
        val amount = intent.getDoubleExtra("amount", 0.0)
        if (amount <= 0.0) return
        val category = intent.getStringExtra("category") ?: "Eating out"
        val subcategory = intent.getStringExtra("subcategory") ?: "Khaja"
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
        const val ACTION_LOG_SMS_ALERT = "com.tijori.app.ACTION_LOG_SMS_ALERT"
        const val ACTION_IGNORE_SMS_ALERT = "com.tijori.app.ACTION_IGNORE_SMS_ALERT"
        const val EXTRA_SHOP_ITEM_ID = "shop_item_id"
        const val EXTRA_SMS_ALERT_ID = "sms_alert_id"
        const val EXTRA_NOTIF_ID = "notif_id"
    }
}
