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
import com.tijori.app.data.KitchenAiClient
import com.tijori.app.data.KitchenEngine
import com.tijori.app.data.MealLog
import com.tijori.app.data.TijoriRepository
import java.io.File

/**
 * Mirrors ReceiptScanWorker for offline meal plate photos:
 * - Retries automatically when connectivity returns.
 * - Never deletes the photo file until successfully logged or explicitly removed by the user.
 */
class MealSnapScanWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = TijoriRepository.get(applicationContext)
        val pending = repo.getQueuedMealSnaps().filter { it.status == "PENDING" }
        if (pending.isEmpty()) return Result.success()

        var anyRetryable = false
        for (snap in pending) {
            if (!File(snap.imagePath).exists()) {
                repo.removeQueuedMealSnap(snap.id)
                continue
            }
            repo.updateQueuedMealSnap(snap.copy(status = "SCANNING", errorMsg = ""))
            try {
                val kitchenNow = repo.kitchen.value
                val analysis = KitchenAiClient.analyzeMealPlate(
                    imagePath = snap.imagePath,
                    mealHint = snap.hint,
                    ateOutside = snap.ateOutside,
                    pantryItems = kitchenNow.items
                )
                val targetDate = snap.date.takeIf { it.length == 10 } ?: KitchenEngine.effectiveMealDateIso()
                val log = MealLog(
                    id = "meal_${System.currentTimeMillis()}_${snap.id.hashCode() and 0xFFF}",
                    date = targetDate,
                    slot = KitchenEngine.normalizeSlot(analysis.slot),
                    title = analysis.title,
                    kcal = analysis.kcal,
                    proteinG = analysis.proteinG,
                    carbsG = analysis.carbsG,
                    fatG = analysis.fatG,
                    fiberG = analysis.fiberG,
                    ateOutside = snap.ateOutside,
                    photoPath = snap.imagePath,
                    feedback = analysis.feedback.ifBlank { "Analyzed from offline queue" }
                )
                repo.logMealAndApplyDeductions(
                    meal = log,
                    deductions = if (snap.ateOutside) emptyList() else analysis.deductions
                )
                repo.removeQueuedMealSnap(snap.id)
                postLoggedNotification(snap.id, analysis.title, analysis.kcal, analysis.proteinG)
            } catch (e: Exception) {
                val msg = e.message ?: "Scan failed"
                if (runAttemptCount < 3) {
                    repo.updateQueuedMealSnap(snap.copy(status = "PENDING", errorMsg = msg))
                    anyRetryable = true
                } else {
                    repo.updateQueuedMealSnap(snap.copy(status = "FAILED", errorMsg = msg))
                }
            }
        }
        return if (anyRetryable) Result.retry() else Result.success()
    }

    private fun postLoggedNotification(snapId: String, title: String, kcal: Int, proteinG: Int) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            snapId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(applicationContext, TijoriApp.CHANNEL_RECEIPTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Queued meal logged")
            .setContentText("$title · $kcal kcal · ${proteinG}g P")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(applicationContext).notify(9400 + (snapId.hashCode() and 0x0FFF), notif)
        } catch (ignored: SecurityException) {}
    }
}
