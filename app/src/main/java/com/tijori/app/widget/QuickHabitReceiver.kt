package com.tijori.app.widget

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tijori.app.R
import com.tijori.app.TijoriApp
import com.tijori.app.data.Entry
import com.tijori.app.data.TijoriRepository
import com.tijori.app.data.fmtRs
import com.tijori.app.data.todayIso

class QuickHabitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val repo = TijoriRepository.get(context)
        when (intent.action) {
            ACTION_TOGGLE_PRIVACY -> {
                repo.setPrivacyHidden(!repo.getPrivacyHidden())
                WidgetUpdater.refreshMoneyWidgets(context)
                return
            }
            ACTION_TONIGHT_COOKED -> {
                val (dish, deducted) = repo.logTonightWidgetCookedOffline()
                val note = if (deducted.isNotEmpty()) "Deducted ${deducted.joinToString(", ")}" else "Logged offline"
                Toast.makeText(context, "Cooked $dish · $note", Toast.LENGTH_LONG).show()
                postUndoNotification(context, "Cooked $dish", note)
                return
            }
            ACTION_TONIGHT_ANOTHER -> {
                repo.bumpWidgetDishIndex()
                return
            }
            ACTION_UNDO_KITCHEN -> {
                if (repo.undoLastKitchenChange()) {
                    Toast.makeText(context, "Undone ✓", Toast.LENGTH_SHORT).show()
                }
                try { NotificationManagerCompat.from(context).cancel(NOTIF_UNDO_KITCHEN_ID) } catch (ignored: Exception) {}
                return
            }
            ACTION_DONE_SHOPPING -> {
                val count = repo.restockCheckedShopItems()
                val msg = if (count > 0) "Moved $count item${if (count == 1) "" else "s"} to Pantry ✓" else "Tick items first to restock"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                return
            }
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
                repo.bumpWidgetDishIndex()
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

    private fun postUndoNotification(context: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!ok) return
        }
        val undoIntent = Intent(context, QuickHabitReceiver::class.java).apply { action = ACTION_UNDO_KITCHEN }
        val undoPi = PendingIntent.getBroadcast(
            context,
            NOTIF_UNDO_KITCHEN_ID,
            undoIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setTimeoutAfter(25_000L)
            .setAutoCancel(true)
            .addAction(0, "Undo", undoPi)
            .build()
        try { NotificationManagerCompat.from(context).notify(NOTIF_UNDO_KITCHEN_ID, notif) } catch (ignored: SecurityException) {}
    }

    companion object {
        const val ACTION_TOGGLE_PRIVACY = "com.tijori.app.ACTION_TOGGLE_PRIVACY"
        const val ACTION_TONIGHT_COOKED = "com.tijori.app.ACTION_TONIGHT_COOKED"
        const val ACTION_TONIGHT_ANOTHER = "com.tijori.app.ACTION_TONIGHT_ANOTHER"
        const val ACTION_UNDO_KITCHEN = "com.tijori.app.ACTION_UNDO_KITCHEN"
        const val ACTION_DONE_SHOPPING = "com.tijori.app.ACTION_DONE_SHOPPING"
        const val ACTION_CYCLE_RADAR = "com.tijori.app.ACTION_CYCLE_RADAR"
        const val ACTION_MARK_NO_SPEND = "com.tijori.app.ACTION_MARK_NO_SPEND"
        const val ACTION_SWAP_CHEF_WIDGET = "com.tijori.app.ACTION_SWAP_CHEF_WIDGET"
        const val ACTION_TOGGLE_SHOP_ITEM = "com.tijori.app.ACTION_TOGGLE_SHOP_ITEM"
        const val ACTION_LOG_SMS_ALERT = "com.tijori.app.ACTION_LOG_SMS_ALERT"
        const val ACTION_IGNORE_SMS_ALERT = "com.tijori.app.ACTION_IGNORE_SMS_ALERT"
        const val EXTRA_SHOP_ITEM_ID = "shop_item_id"
        const val EXTRA_SMS_ALERT_ID = "sms_alert_id"
        const val EXTRA_NOTIF_ID = "notif_id"
        private const val NOTIF_UNDO_KITCHEN_ID = 7960
    }
}
