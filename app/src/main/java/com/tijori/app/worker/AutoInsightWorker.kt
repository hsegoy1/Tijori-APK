package com.tijori.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tijori.app.data.TijoriRepository

class AutoInsightWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val repo = TijoriRepository.get(applicationContext)
        return try {
            repo.runScheduledInsightsIfDue()
            Result.success()
        } catch (ignored: Exception) {
            Result.retry()
        }
    }
}
