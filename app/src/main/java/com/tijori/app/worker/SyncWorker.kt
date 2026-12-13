package com.tijori.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tijori.app.data.TijoriRepository

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val repo = TijoriRepository.get(applicationContext)
        val res = repo.syncWithFirestoreNow()
        return if (res.isSuccess) Result.success() else Result.retry()
    }
}
