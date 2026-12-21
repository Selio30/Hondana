package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SyncQueueEntity
import dev.hondana.core.model.ReadingProgress
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

class SyncScheduler(private val context: Context) {
    /** Programa el envío de la cola en cuanto haya red; las llamadas seguidas se agrupan. */
    fun schedule() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(3, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private companion object {
        const val WORK_NAME = "progress-sync"
    }
}

/** Envía el progreso pendiente de la cola persistente: primero al servidor y después a MAL. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {

    private val db: HondanaDatabase by inject()
    private val sources: SourceManager by inject()
    private val tracks: TrackRepository by inject()
    private val downloads: DownloadRepository by inject()

    override suspend fun doWork(): Result {
        val pending = db.syncQueueDao().pending()
        val failures = sendToServer(pending.filter { it.target == ProgressRepository.TARGET_SERVER }) +
            sendToMal(pending.filter { it.target == TrackRepository.MAL })
        // El progreso acaba de cambiar: buen momento para liberar lo ya leído.
        runCatchingCancellable { downloads.deleteReadIfEnabled() }
        return if (failures == 0) Result.success() else Result.retry()
    }

    /** Los trackers (MAL, AniList) guardan el progreso por serie: se agrupan los avisos y se envía una vez por serie. */
    private suspend fun sendToMal(items: List<SyncQueueEntity>): Int {
        if (items.isEmpty()) return 0
        if (!tracks.isLoggedIn()) {
            items.forEach { db.syncQueueDao().remove(it.id) } // sin sesión no hay a quién enviar
            return 0
        }
        var failures = 0
        val bySeries = items.groupBy { db.chapterDao().get(it.chapterId)?.seriesId }
        for ((seriesId, group) in bySeries) {
            val ok = seriesId == null || runCatchingCancellable { tracks.syncAll(seriesId) }.isSuccess
            if (ok) {
                group.forEach { db.syncQueueDao().remove(it.id) }
            } else {
                failures++
                group.forEach { db.syncQueueDao().markAttempt(it.id) }
            }
        }
        return failures
    }

    private suspend fun sendToServer(items: List<SyncQueueEntity>): Int {
        var failures = 0
        for (item in items) {
            val chapter = db.chapterDao().get(item.chapterId)
            val series = chapter?.let { db.seriesDao().get(it.seriesId) }
            val source = series?.let { sources.await(it.sourceId) }
            if (chapter == null || series == null || series.sourceId == LocalLibrary.SOURCE_ID) {
                db.syncQueueDao().remove(item.id) // ya no existe, o es un archivo del móvil: no hay servidor
                continue
            }
            if (source == null) {
                failures++ // fuente desconfigurada: se reintenta cuando vuelva
                continue
            }
            val model = chapter.toModel(series)
            runCatchingCancellable {
                source.updateProgress(model, ReadingProgress(model.key, item.page, item.completed))
            }.onSuccess {
                db.syncQueueDao().remove(item.id)
            }.onFailure {
                failures++
                db.syncQueueDao().markAttempt(item.id)
            }
        }
        return failures
    }
}
