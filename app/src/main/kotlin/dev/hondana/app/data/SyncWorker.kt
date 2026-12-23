package dev.hondana.app.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.hondana.core.model.runCatchingCancellable
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/** Pide que se envíe lo que haya en la cola de progreso. */
fun interface SyncScheduler {
    fun schedule()
}

/**
 * Envía la cola en cuanto haya red; las llamadas seguidas se agrupan. Cada una sustituye a la anterior: la cola está en la base de
 * datos, así que no se pierde nada, y lo nuevo no se queda esperando detrás de un envío que falló hace horas.
 */
class SyncJobs(private val context: Context) : SyncScheduler {
    override fun schedule() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(3, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    private companion object {
        const val WORK_NAME = "progress-sync"
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {

    private val progress: ProgressSync by inject()
    private val downloads: DownloadRepository by inject()

    override suspend fun doWork(): Result {
        val done = progress.send()
        // El progreso acaba de cambiar: buen momento para liberar lo ya leído.
        runCatchingCancellable { downloads.deleteReadIfEnabled() }
        return if (done) Result.success() else Result.retry()
    }
}
