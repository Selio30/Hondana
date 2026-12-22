package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import dev.hondana.app.MainActivity
import dev.hondana.app.R
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.PublicationStatus
import dev.hondana.core.model.ReadingStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/**
 * Busca capítulos nuevos en las series de la biblioteca: refresca sus capítulos desde el servidor y
 * marca los que aparecen (ver ChapterDao.syncSeries). Se ejecuta cada X horas o a mano.
 */
class LibraryUpdates(
    private val context: Context,
    private val db: HondanaDatabase,
    private val settings: SettingsRepository,
    private val series: SeriesRepository,
    private val downloads: DownloadRepository? = null,
) {
    data class Outcome(val newChapters: List<Pair<SeriesEntity, Int>>, val errors: Int, val checked: Int)

    /** Resultado de una comprobación, para contarlo en Novedades. */
    data class Summary(val newChapters: Int, val failed: Int, val checked: Int) {
        constructor(outcome: Outcome) : this(outcome.newChapters.sumOf { it.second }, outcome.errors, outcome.checked)

        fun toData(): Data = workDataOf(KEY_NEW to newChapters, KEY_FAILED to failed, KEY_CHECKED to checked)

        fun message(): String {
            val found = if (newChapters == 1) "1 capítulo nuevo" else "$newChapters capítulos nuevos"
            return when {
                checked == 0 -> "No hay series de servidor que comprobar"
                failed == checked -> "No se pudo comprobar ninguna serie: revisa la conexión"
                newChapters == 0 && failed == 0 -> "Sin capítulos nuevos en $checked series"
                newChapters == 0 -> "Sin capítulos nuevos ($failed de $checked series fallaron)"
                failed == 0 -> found
                else -> "$found ($failed series fallaron)"
            }
        }

        companion object {
            private const val KEY_NEW = "new"
            private const val KEY_FAILED = "failed"
            private const val KEY_CHECKED = "checked"

            fun from(data: Data) = Summary(data.getInt(KEY_NEW, 0), data.getInt(KEY_FAILED, 0), data.getInt(KEY_CHECKED, 0))
        }
    }

    /** Programa (o quita) la comprobación periódica según los ajustes. */
    fun schedule(prefs: UpdatePrefs) {
        val work = WorkManager.getInstance(context)
        if (prefs.intervalHours <= 0) {
            work.cancelUniqueWork(PERIODIC)
            return
        }
        val request = PeriodicWorkRequestBuilder<LibraryUpdateWorker>(prefs.intervalHours.toLong(), TimeUnit.HOURS)
            .setConstraints(constraints(prefs))
            .setInitialDelay(prefs.intervalHours.toLong(), TimeUnit.HOURS)
            .addTag(TAG)
            .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Comprobación inmediata (botón de Novedades). Espera a que termine; null si no llega a completarse. */
    suspend fun runNow(): Summary? {
        val request = OneTimeWorkRequestBuilder<LibraryUpdateWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(TAG)
            .build()
        val work = WorkManager.getInstance(context)
        // Si ya hay una en marcha no se lanza otra: se espera a esa.
        work.enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request).await()
        val done = work.getWorkInfosForUniqueWorkFlow(NOW).mapNotNull { it.firstOrNull() }.first { it.state.isFinished }
        return done.takeIf { it.state == WorkInfo.State.SUCCEEDED }?.let { Summary.from(it.outputData) }
    }

    /** Si hay una comprobación en marcha (manual o periódica). */
    val running: Flow<Boolean> = WorkManager.getInstance(context).getWorkInfosByTagFlow(TAG).map { infos ->
        infos.any { it.state == WorkInfo.State.RUNNING }
    }

    suspend fun check(): Outcome = coroutineScope {
        val prefs = settings.updates.first()
        val autoDownload = settings.downloads.first().autoDownloadNew
        val categoryLinks = if (prefs.includedCategoryIds.isNotEmpty()) {
            db.categoryDao().allLinks().groupBy({ it.seriesId }, { it.categoryId })
        } else emptyMap()
        val targets = db.seriesDao().library().filter { s ->
            if (s.sourceId == LocalLibrary.SOURCE_ID) return@filter false
            if (prefs.skipCompleted && s.isFinished()) return@filter false
            if (prefs.includedCategoryIds.isNotEmpty()) {
                val cats = categoryLinks[s.id].orEmpty()
                if (cats.none { it in prefs.includedCategoryIds }) return@filter false
            }
            if (prefs.onlyStarted && s.lastReadAtEpochMs == null) return@filter false
            true
        }
        val start = System.currentTimeMillis()
        val gate = Semaphore(PARALLEL)
        val results = targets.map { s ->
            async {
                gate.withPermit {
                    runCatchingCancellable {
                        series.refresh(s.id)
                        val added = db.chapterDao().forSeries(s.id).filter { (it.fetchedAtEpochMs ?: 0) >= start }
                        if (autoDownload && added.isNotEmpty()) downloads?.enqueue(added)
                        added.size
                    }
                }
            }
        }.awaitAll()
        val fresh = targets.zip(results).mapNotNull { (s, r) -> r.getOrNull()?.takeIf { it > 0 }?.let { s to it } }
        Outcome(fresh, results.count { it.isFailure }, targets.size)
    }

    /** Avisa de los capítulos nuevos. Sin permiso de notificaciones no hace nada. */
    fun notify(outcome: Outcome) {
        if (outcome.newChapters.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(context)
        val total = outcome.newChapters.sumOf { it.second }
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_UPDATES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val lines = outcome.newChapters.map { (s, n) -> "${s.title}: $n" }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(if (total == 1) "1 capítulo nuevo" else "$total capítulos nuevos")
            .setContentText(lines.joinToString(" · "))
            .setStyle(NotificationCompat.InboxStyle().also { style -> lines.take(6).forEach(style::addLine) })
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    private fun SeriesEntity.isFinished() =
        status == PublicationStatus.COMPLETED || status == PublicationStatus.CANCELLED ||
            readingStatus == ReadingStatus.COMPLETED || readingStatus == ReadingStatus.DROPPED

    private fun constraints(prefs: UpdatePrefs) = Constraints.Builder()
        .setRequiredNetworkType(if (prefs.onlyWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresCharging(prefs.onlyCharging)
        .setRequiresBatteryNotLow(true)
        .build()

    companion object {
        const val TAG = "library-update"
        const val ACTION_OPEN_UPDATES = "dev.hondana.app.action.UPDATES"
        private const val PERIODIC = "library-update-periodic"
        private const val NOW = "library-update-now"
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 2001
        private const val PARALLEL = 3

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "Capítulos nuevos", NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
    }
}

class LibraryUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {

    private val updates: LibraryUpdates by inject()
    private val folder: LocalFolder by inject()

    override suspend fun doWork(): Result {
        runCatchingCancellable { folder.scan() }
        val outcome = updates.check()
        updates.notify(outcome)
        return Result.success(LibraryUpdates.Summary(outcome).toData())
    }
}
