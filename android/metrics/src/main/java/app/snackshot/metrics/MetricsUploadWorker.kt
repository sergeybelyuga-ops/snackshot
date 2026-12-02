package app.snackshot.metrics

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/** Runs [MetricsUploader] once a day with a network connection; retries with backoff (WBS 10.2). */
class MetricsUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun uploader(): MetricsUploader
    }

    override suspend fun doWork(): Result {
        val uploader = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).uploader()
        return when (runCatching { uploader.upload() }.getOrDefault(MetricsUploader.Result.RETRY)) {
            MetricsUploader.Result.DONE -> Result.success()
            MetricsUploader.Result.RETRY -> Result.retry()
        }
    }

    companion object {
        private const val NAME = "product-metrics-upload"

        /** Called at every app start; keeps the existing schedule. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<MetricsUploadWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        private const val BACKOFF_MINUTES = 30L
    }
}
