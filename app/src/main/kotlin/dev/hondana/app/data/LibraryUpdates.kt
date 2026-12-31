package dev.hondana.app.data

import android.net.ConnectivityManager
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.model.runCatchingCancellable
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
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
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.PublicationStatus
import dev.hondana.core.model.ReadingStatus
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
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
 * Busca capítulos nuevos en las series de la biblioteca: refresca los capítulos de las que han cambiado en el servidor
 * (ver SeriesRepository.isUpToDate) y marca los que aparecen (ver ChapterDao.syncSeries). Se ejecuta cada X horas o a mano.
 */
class LibraryUpdates(
    private val context: Context,
    private val db: HondanaDatabase,
    private val settings: SettingsRepository,
    private val series: SeriesRepository,
    private val downloads: DownloadRepository? = null,
) {
    /** [downloading]: los capítulos nuevos ya se están descargando solos. */
    data class Outcome(val newChapters: List<NewChapters>, val errors: Int, val checked: Int, val downloading: Boolean = false)

    /** Resultado de una comprobación, para contarlo en Novedades. */
    data class Summary(val newChapters: Int, val failed: Int, val checked: Int) {
        constructor(outcome: Outcome) : this(outcome.newChapters.sumOf { it.chapters.size }, outcome.errors, outcome.checked)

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

    /** Comprobación inmediata (botón de Novedades). Espera a que termine; null si no llega a completarse. Sin red, falla en el acto. */
    suspend fun runNow(): Summary? {
        // El trabajo esperaría a que volviera la red, y parecería que el botón no hace nada.
        if (context.getSystemService(ConnectivityManager::class.java).activeNetwork == null) throw IOException("Sin conexión: no se han podido buscar capítulos nuevos")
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
    val running: Flow<Boolean> get() = WorkManager.getInstance(context).getWorkInfosByTagFlow(TAG).map { infos ->
        infos.any { it.state == WorkInfo.State.RUNNING }
    }

    /** Busca y dice lo que hay de nuevo. Hasta que no se cuenta con [notify], lo que haya traído sigue siendo nuevo la próxima vez. */
    suspend fun check(): Outcome = coroutineScope {
        val prefs = settings.updates.first()
        val autoDownload = settings.downloads.first().autoDownloadNew
        // Las que se hayan borrado no cuentan: si no queda ninguna de las elegidas, se busca en todas.
        val included = prefs.includedCategoryIds.intersect(db.categoryDao().all().mapTo(HashSet()) { it.id })
        val categoryLinks = if (included.isEmpty()) emptyMap() else db.categoryDao().allLinks().groupBy({ it.seriesId }, { it.categoryId })
        val started = if (prefs.onlyStarted) db.chapterDao().startedSeries().toHashSet() else emptySet()
        val targets = db.seriesDao().library().filter { s ->
            if (s.sourceId == LocalLibrary.SOURCE_ID) return@filter false
            if (prefs.skipCompleted && s.isFinished()) return@filter false
            if (included.isNotEmpty() && categoryLinks[s.id].orEmpty().none { it in included }) return@filter false
            if (prefs.onlyStarted && s.id !in started) return@filter false
            true
        }
        val start = System.currentTimeMillis()
        val since = settings.beginUpdates(start)
        val revisions = series.revisions(targets)
        val gate = Semaphore(PARALLEL)
        // Uno que no contesta tarda 15 segundos en darse por perdido: no se prueba con cada serie.
        val down = ConcurrentHashMap.newKeySet<String>()
        val results = targets.map { s ->
            async {
                gate.withPermit {
                    val upToDate = series.isUpToDate(s, revisions[s.key])
                    val failed = !upToDate && (s.sourceId in down || runCatchingCancellable { series.refresh(s.id) }
                        .onFailure { if (it.isServerDown() && series.isServerDown(s.sourceId)) down += s.sourceId }.isFailure)
                    // Aunque no haya cambiado o falle: puede quedar algo por contar de la vez anterior.
                    if (since == start && (upToDate || failed)) return@withPermit Checked(emptyList(), failed)
                    // Los que ya se hayan leído en la web del servidor no son noticia, ni hace falta bajarlos.
                    val added = db.chapterDao().forSeries(s.id).filter { (it.fetchedAtEpochMs ?: 0) >= since && !it.isRead }
                    if (autoDownload && added.isNotEmpty()) runCatchingCancellable { downloads?.enqueue(added) }
                    Checked(added, failed)
                }
            }
        }.awaitAll()
        val hidden = HiddenSeries(db, settings).ids.first() // se buscan y se descargan igual, pero no se avisa
        val fresh = targets.zip(results).filter { (s, r) -> r.added.isNotEmpty() && s.id !in hidden }.map { (s, r) -> NewChapters(s, r.added) }
        Outcome(fresh, results.count { it.failed }, targets.size, downloading = autoDownload)
    }

    private class Checked(val added: List<ChapterEntity>, val failed: Boolean)

    /** Avisa de los capítulos nuevos, que dejan de serlo. Sin permiso de notificaciones no se ve nada. */
    suspend fun notify(outcome: Outcome) {
        NewChapterNotices(context).show(outcome.newChapters, offerDownload = !outcome.downloading)
        settings.endUpdates()
    }

    /** Las portadas se miran después de avisar y en otro trabajo: son muchas peticiones, y Android puede cortarlo a la mitad. */
    internal suspend fun checkCovers() {
        val network = if (settings.updates.first().onlyWifi) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<CoverUpdateWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(network).build()).build()
        WorkManager.getInstance(context).enqueueUniqueWork(COVERS, ExistingWorkPolicy.KEEP, request)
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
        private const val COVERS = "library-update-covers"
        internal const val CHANNEL = "updates"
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
        updates.checkCovers()
        return Result.success(LibraryUpdates.Summary(outcome).toData())
    }
}

class CoverUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {

    private val covers: CoverUpdates by inject()

    /** Si algo falla no se repite: se vuelven a mirar en la próxima búsqueda y al abrir la app. */
    override suspend fun doWork(): Result {
        runCatchingCancellable { covers.update() }
        return Result.success()
    }
}
