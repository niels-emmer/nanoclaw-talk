package com.macjuu.nanoclawtalk.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.macjuu.nanoclawtalk.data.SendScheduler
import com.macjuu.nanoclawtalk.data.ThreadRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/** Hilt entry point for the worker (WorkManager instantiates workers itself). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WorkerEntryPoint {
    fun threadRepository(): ThreadRepository
}

/**
 * Sends one pending turn with exponential backoff. The idempotency key lives in the
 * pending row and the input data, so every retry presents the same key to the host.
 */
class SendTurnWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val key = inputData.getString(KEY_IDEMPOTENCY_KEY) ?: return Result.failure()
        val repository =
            EntryPointAccessors.fromApplication(applicationContext, WorkerEntryPoint::class.java).threadRepository()
        return when (repository.processPendingTurn(key)) {
            ThreadRepository.ProcessResult.DONE -> Result.success()
            ThreadRepository.ProcessResult.RETRY -> Result.retry()
            ThreadRepository.ProcessResult.PERMANENT -> Result.failure()
        }
    }

    companion object {
        const val KEY_IDEMPOTENCY_KEY = "idempotency_key"
    }
}

class WorkManagerSendScheduler(
    private val context: Context,
) : SendScheduler {
    override fun enqueue(
        idempotencyKey: String,
        replace: Boolean,
    ) {
        val request =
            OneTimeWorkRequestBuilder<SendTurnWorker>()
                .setInputData(workDataOf(SendTurnWorker.KEY_IDEMPOTENCY_KEY to idempotencyKey))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
                .build()
        WorkManager
            .getInstance(context)
            .enqueueUniqueWork("send-$idempotencyKey", ExistingWorkPolicy.KEEP, request)
    }
}
