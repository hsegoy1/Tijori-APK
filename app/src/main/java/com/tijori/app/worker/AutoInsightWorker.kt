package com.tijori.app.worker

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.tijori.app.MainActivity
import com.tijori.app.R
import com.tijori.app.TijoriApp
import com.tijori.app.data.TijoriRepository

class AutoInsightWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notif = NotificationCompat.Builder(applicationContext, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Tijori CA & Tally")
            .setContentText("Checking bank SMS, saved statements & CA insights…")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIF_ID_RUNNING, notif)
    }

    override suspend fun doWork(): Result {
        val repo = TijoriRepository.get(applicationContext)
        return try {
            try { repo.syncWithFirestoreNow() } catch (ignored: Exception) {}
            try { repo.runPendingCategoryBatchNow() } catch (ignored: Exception) {}

            val (unmatchedSms, smsDone) = try { repo.runAutonomousDailySmsAuditNow() } catch (ignored: Exception) { 0 to false }
            if (unmatchedSms > 0 && smsDone) {
                val top = repo.smsAlerts.value.firstOrNull { it.status == "UNMATCHED" }
                val body = if (top != null) {
                    "$unmatchedSms bank/card alert${if (unmatchedSms == 1) "" else "s"} need review — e.g. ${top.merchant} (Rs. ${top.amount.toInt()})."
                } else {
                    "$unmatchedSms bank/card SMS alert(s) need your review in Tally."
                }
                postNotification(NOTIF_ID_SMS, "Tijori SMS Tally · $unmatchedSms to review", body, MainActivity.ACTION_OPEN_TALLY)
            }

            val hadPendingBatch = repo.loadSavedStatementBatchLocal()?.aiStatus == "PENDING_AI"
            val batchDone = try { repo.runPendingStatementBatchAuditNow() } catch (ignored: Exception) { false }
            if (hadPendingBatch && batchDone) {
                val props = repo.loadSavedStatementBatchLocal()?.aiProposals.orEmpty()
                postNotification(
                    NOTIF_ID_STATEMENT,
                    "Weekly Statement Audit Ready",
                    if (props.isEmpty()) "Your weekly statements reconciled cleanly — tap to review." else "AI found ${props.size} item(s) to check in your weekly statement tally.",
                    MainActivity.ACTION_OPEN_TALLY
                )
            }

            val ranPeriods = repo.runScheduledInsightsIfDue()
            if (ranPeriods.isNotEmpty()) {
                val p = ranPeriods.first()
                val report = repo.caReports.value[p]
                if (report != null && report.headline.isNotBlank()) {
                    postNotification(NOTIF_ID_DONE, "${p.replaceFirstChar { it.uppercase() }} CA Brief", report.headline, MainActivity.ACTION_OPEN_INSIGHTS)
                }
            }

            try { repo.refreshKitchenPlanIfLowBackup() } catch (ignored: Exception) {}

            if (repo.hasAnyPendingOffPeakAiWork()) {
                InsightScheduler.scheduleNextOffPeakRetry(applicationContext)
            }
            Result.success()
        } catch (ignored: Exception) {
            InsightScheduler.scheduleNextOffPeakRetry(applicationContext)
            if (runAttemptCount < 2) Result.retry() else Result.success()
        }
    }

    private fun postNotification(id: Int, title: String, body: String, deepLinkAction: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, deepLinkAction)
        }
        val pi = PendingIntent.getActivity(applicationContext, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationCompat.Builder(applicationContext, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try { NotificationManagerCompat.from(applicationContext).notify(id, notif) } catch (ignored: SecurityException) {}
    }

    companion object {
        private const val NOTIF_ID_RUNNING = 7901
        private const val NOTIF_ID_DONE = 7902
        private const val NOTIF_ID_SMS = 7903
        private const val NOTIF_ID_STATEMENT = 7904
    }
}
