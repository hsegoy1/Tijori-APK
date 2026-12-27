package com.tijori.app.worker

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tijori.app.MainActivity
import com.tijori.app.R
import com.tijori.app.TijoriApp
import com.tijori.app.data.TijoriRepository

class ScheduledInsightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        InsightScheduler.scheduleNextEveningAlarm(context)

        when (action) {
            ACTION_SATURDAY_TALLY_REMINDER -> {
                val repo = TijoriRepository.get(context)
                if (repo.shouldSendSaturdayStatementReminderToday()) {
                    postReminder(
                        context,
                        7950,
                        "Saturday Weekly Tally",
                        "Upload your bank PDFs & eSewa/Khalti Excels tonight — AI will audit them overnight for your Sunday review."
                    )
                    repo.markSaturdayStatementReminderSent()
                }
            }
            ACTION_MONTHLY_CC_REMINDER -> {
                val repo = TijoriRepository.get(context)
                if (repo.shouldSendMonthlyCcReminderToday()) {
                    postReminder(
                        context,
                        7951,
                        "Monthly Nabil Credit Card Statement",
                        "Drop your Nabil Credit Card PDF or screenshot in Tally to check all purchases, payments, fees, and due date."
                    )
                    repo.markMonthlyCcReminderSent()
                }
            }
            ACTION_REFRESH_KITCHEN_WIDGETS -> {
                com.tijori.app.widget.WidgetUpdater.refreshKitchenWidgets(context)
                InsightScheduler.scheduleNextKitchenWidgetRefresh(context)
            }
            ACTION_OFFPEAK_RETRY -> InsightScheduler.enqueueOffPeakWorker(context)
            ACTION_RUN_NIGHTLY -> InsightScheduler.enqueueImmediateAutoInsight(context)
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                com.tijori.app.widget.WidgetUpdater.refreshKitchenWidgets(context)
                InsightScheduler.enqueueImmediateAutoInsight(context)
            }
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED -> {
                com.tijori.app.widget.WidgetUpdater.refreshKitchenWidgets(context)
            }
        }
    }

    private fun postReminder(context: Context, id: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!ok) return
        }
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_OPEN_TALLY)
        }
        val pi = PendingIntent.getActivity(context, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationCompat.Builder(context, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try { NotificationManagerCompat.from(context).notify(id, notif) } catch (ignored: SecurityException) {}
    }

    companion object {
        const val ACTION_RUN_NIGHTLY = "com.tijori.app.ACTION_RUN_NIGHTLY_INSIGHT"
        const val ACTION_SATURDAY_TALLY_REMINDER = "com.tijori.app.ACTION_SATURDAY_TALLY_REMINDER"
        const val ACTION_MONTHLY_CC_REMINDER = "com.tijori.app.ACTION_MONTHLY_CC_REMINDER"
        const val ACTION_OFFPEAK_RETRY = "com.tijori.app.ACTION_OFFPEAK_RETRY"
        const val ACTION_REFRESH_KITCHEN_WIDGETS = "com.tijori.app.ACTION_REFRESH_KITCHEN_WIDGETS"
    }
}
