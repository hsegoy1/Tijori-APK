package com.tijori.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.tijori.app.data.PdfTextExtractor
import com.tijori.app.data.TijoriRepository
import com.tijori.app.worker.AutoInsightWorker
import com.tijori.app.worker.InsightScheduler
import com.tijori.app.worker.SyncWorker
import java.util.concurrent.TimeUnit

class TijoriApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PdfTextExtractor.ensureInit(this)
        TijoriRepository.get(this)
        createChannels()
        scheduleWorkers()
        InsightScheduler.scheduleNextEveningAlarm(this)
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java) ?: return
            val receiptsCh = NotificationChannel(
                CHANNEL_RECEIPTS,
                "Scanned receipts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies quietly when an offline receipt finishes scanning"
            }
            val insightsCh = NotificationChannel(
                CHANNEL_INSIGHTS,
                "AI Financial Briefs",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Quiet evening notification when your scheduled Personal CA & Tally brief is ready"
            }
            val timersCh = NotificationChannel(
                CHANNEL_COOK_TIMERS,
                "Cook Mode Timers",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when a cooking step timer finishes, even if the app is closed"
                enableVibration(true)
            }
            mgr.createNotificationChannel(receiptsCh)
            mgr.createNotificationChannel(insightsCh)
            mgr.createNotificationChannel(timersCh)
        }
    }

    private fun scheduleWorkers() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val syncReq = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "tijori_periodic_sync",
            ExistingPeriodicWorkPolicy.KEEP,
            syncReq
        )

        // Periodic backup safety net alongside the 8:30 PM AlarmManager trigger
        val insightReq = PeriodicWorkRequestBuilder<AutoInsightWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "tijori_auto_insights",
            ExistingPeriodicWorkPolicy.KEEP,
            insightReq
        )
    }

    companion object {
        const val CHANNEL_RECEIPTS = "tijori_receipts"
        const val CHANNEL_INSIGHTS = "tijori_insights"
        const val CHANNEL_COOK_TIMERS = "tijori_cook_timers"
    }
}
