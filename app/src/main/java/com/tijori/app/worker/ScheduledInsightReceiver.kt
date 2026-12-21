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
                    postSaturdayReminderNotification(context)
                    repo.markSaturdayStatementReminderSent()
                }
            }
            ACTION_OFFPEAK_RETRY -> InsightScheduler.enqueueOffPeakWorker(context)
            ACTION_RUN_NIGHTLY,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> InsightScheduler.enqueueImmediateAutoInsight(context)
        }
    }

    private fun postSaturdayReminderNotification(context: Context) {
        if (Build.VERSION.SDK_INT >= 33) {
            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!ok) return
        }
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_OPEN_TALLY)
        }
        val pi = PendingIntent.getActivity(context, 7950, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationCompat.Builder(context, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Saturday Weekly Tally")
            .setContentText("Upload your bank PDFs & eSewa/Khalti Excels tonight — AI will audit them overnight for your Sunday review.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Upload your bank PDFs & eSewa/Khalti Excels tonight — Tijori saves them locally and audits them with Helium/Hydrogen overnight so everything is ready on Sunday."))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try { NotificationManagerCompat.from(context).notify(7950, notif) } catch (ignored: SecurityException) {}
    }

    companion object {
        const val ACTION_RUN_NIGHTLY = "com.tijori.app.ACTION_RUN_NIGHTLY_INSIGHT"
        const val ACTION_SATURDAY_TALLY_REMINDER = "com.tijori.app.ACTION_SATURDAY_TALLY_REMINDER"
        const val ACTION_OFFPEAK_RETRY = "com.tijori.app.ACTION_OFFPEAK_RETRY"
    }
}
