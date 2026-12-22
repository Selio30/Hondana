package dev.hondana.app.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/** Pone en marcha o para el trabajo que vacía la cola de descargas. */
interface DownloadStarter {
    suspend fun start()
    fun stop()
}

/**
 * Con la app a la vista se usa una «transferencia iniciada por el usuario» ([DownloadJobService]): sigue con la
 * app cerrada, enseña su aviso y no sufre los cortes de los trabajos normales. Android no deja empezarla en
 * segundo plano; para eso (capítulos nuevos encontrados solos) queda un trabajo normal ([DownloadWorker]).
 */
class DownloadJobs(
    private val context: Context,
    private val settings: SettingsRepository,
    private val runner: DownloadRunner,
) : DownloadStarter {
    private val scheduler get() = context.getSystemService(JobScheduler::class.java)
    private val workManager get() = WorkManager.getInstance(context)

    override suspend fun start() {
        val onlyWifi = settings.downloads.first().onlyWifi
        when {
            // Volver a programarla la reiniciaría: ya recoge ella lo que se añada.
            runner.active && scheduler.getPendingJob(JOB_ID) != null -> runner.wake()
            startTransfer(onlyWifi) -> workManager.cancelUniqueWork(WORK)
            runner.active -> runner.wake()
            else -> startWorker(onlyWifi)
        }
    }

    override fun stop() {
        scheduler.cancel(JOB_ID)
        workManager.cancelUniqueWork(WORK)
    }

    private fun startTransfer(onlyWifi: Boolean): Boolean {
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, DownloadJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(if (onlyWifi) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setRequiresStorageNotLow(true)
            .setBackoffCriteria(BACKOFF_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setPersisted(true)
            .build()
        return runCatching { scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS }.getOrDefault(false)
    }

    private fun startWorker(onlyWifi: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (onlyWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MS, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
    }

    companion object {
        const val JOB_ID = 4001
        const val WORK = "downloads"
        private const val BACKOFF_MS = 30_000L
    }
}

/** Vacía la cola de descargas como transferencia iniciada por el usuario, con su aviso. */
class DownloadJobService : JobService() {

    private val downloads: DownloadRepository by inject()
    private val runner: DownloadRunner by inject()
    private val notices: DownloadNotices by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        show(params, DownloadSummary())
        work = scope.launch {
            val notice = launch {
                downloads.observeSummary().conflate().collect { show(params, it); delay(NOTICE_EVERY_MS) }
            }
            val result = runCatchingCancellable { runner.run() }.getOrDefault(DownloadRunner.Result.RETRY_LATER)
            notice.cancelAndJoin()
            notices.finished(runner.state.value.failed)
            jobFinished(params, result == DownloadRunner.Result.RETRY_LATER)
        }
        return true
    }

    /** Se ha ido la wifi, falta espacio…: lo pendiente sigue en la cola y Android lo retoma cuando pueda. */
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show(params: JobParameters, summary: DownloadSummary) =
        setNotification(params, DownloadNotices.PROGRESS_ID, notices.progress(summary), JOB_END_NOTIFICATION_POLICY_REMOVE)

    private companion object {
        const val NOTICE_EVERY_MS = 1_000L
    }
}

/** Vacía la cola cuando se añade algo con la app cerrada. Android puede cortarlo; sigue donde estaba. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {

    private val downloads: DownloadRepository by inject()
    private val runner: DownloadRunner by inject()
    private val notices: DownloadNotices by inject()

    override suspend fun doWork(): Result {
        // Hasta la 0.7.2 había un trabajo por capítulo: los que quedaran a medias entran en la cola.
        inputData.getLong("chapterId", -1).takeIf { it >= 0 }?.let { downloads.adopt(it) }
        val result = runner.run()
        notices.finished(runner.state.value.failed)
        return if (result == DownloadRunner.Result.RETRY_LATER) Result.retry() else Result.success()
    }
}
