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
import androidx.work.WorkerParameters
import com.tijori.app.MainActivity
import com.tijori.app.R
import com.tijori.app.TijoriApp
import com.tijori.app.data.AiClient
import com.tijori.app.data.LocalDb
import com.tijori.app.data.TijoriRepository
import com.tijori.app.data.fmtRs

class ReceiptScanWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = LocalDb(applicationContext)
        val repo = TijoriRepository.get(applicationContext)
        val pending = db.getAllReceipts().filter { it.status == "PENDING" }
        if (pending.isEmpty()) return Result.success()

        var anyRetryableFailure = false
        for (rcpt in pending) {
            db.upsertReceipt(rcpt.copy(status = "SCANNING", errorMsg = ""))
            repo.reloadFromLocal()
            try {
                val out = AiClient.scanReceiptImage(rcpt.imagePath)
                val ready = rcpt.copy(
                    status = "READY",
                    vendor = out.vendor,
                    totalAmount = out.totalAmount,
                    category = out.category,
                    subcategory = out.subcategory,
                    date = out.date,
                    items = out.items,
                    modelUsed = out.modelUsed,
                    errorMsg = ""
                )
                db.upsertReceipt(ready)
                repo.reloadFromLocal()
                postReadyNotification(ready.id, ready.vendor, ready.totalAmount)
            } catch (e: Exception) {
                val msg = e.message ?: "Scan failed"
                if (runAttemptCount < 2) {
                    db.upsertReceipt(rcpt.copy(status = "PENDING", errorMsg = msg))
                    anyRetryableFailure = true
                } else {
                    db.upsertReceipt(rcpt.copy(status = "FAILED", errorMsg = msg))
                }
                repo.reloadFromLocal()
            }
        }
        return if (anyRetryableFailure) Result.retry() else Result.success()
    }

    private fun postReadyNotification(receiptId: String, vendor: String, totalAmount: Double) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_REVIEW_RECEIPT)
            putExtra(MainActivity.EXTRA_RECEIPT_ID, receiptId)
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            receiptId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(applicationContext, TijoriApp.CHANNEL_RECEIPTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Receipt ready to review")
            .setContentText("$vendor · ${fmtRs(totalAmount)} — tap to pick Bank/CC and save")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(applicationContext).notify(receiptId.hashCode(), notif)
        } catch (ignored: SecurityException) {}
    }
}
