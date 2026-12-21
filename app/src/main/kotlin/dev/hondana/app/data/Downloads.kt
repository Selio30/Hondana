package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ChapterFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Estado de descarga de un capítulo que aún no está en el móvil. */
sealed interface DownloadState {
    data object Queued : DownloadState
    data class Running(val progress: Float) : DownloadState
    data object Failed : DownloadState
}

/**
 * Descargas para leer sin conexión.
 *
 * - Manga: cada página como imagen en una carpeta por capítulo (`0001.jpg`, `0002.png`…).
 * - Novela ligera: el EPUB original de Kavita.
 */
class DownloadRepository(
    private val context: Context,
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val books: BookRepository,
    private val http: OkHttpClient,
    private val settings: SettingsRepository,
) {
    private val workManager get() = WorkManager.getInstance(context)

    val root: File get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads")

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    @Volatile
    private var lastQueuedIds: List<Long> = emptyList()

    /**
     * Pausar cancela los trabajos en curso (las páginas ya bajadas se conservan en `.part`);
     * reanudar vuelve a poner en cola lo que quedaba pendiente.
     */
    suspend fun setPaused(pause: Boolean) {
        _paused.value = pause
        if (pause) {
            workManager.cancelAllWorkByTag(TAG)
        } else {
            val pending = lastQueuedIds.mapNotNull { db.chapterDao().get(it) }.filter { it.downloadedPath == null }
            lastQueuedIds = pending.map { it.id }
            enqueue(pending)
        }
    }

    private fun target(series: SeriesEntity, chapter: ChapterEntity): File {
        val base = File(File(File(root, safe(series.sourceId)), safe(series.remoteId)), safe(chapter.remoteId))
        return if (chapter.format == ChapterFormat.EPUB) File(base, "book.epub") else base
    }

    /** Pone en cola los capítulos que aún no están descargados. */
    suspend fun enqueue(all: List<ChapterEntity>) {
        val chapters = all.filter { it.sourceId != LocalLibrary.SOURCE_ID && it.downloadedPath == null }
        if (chapters.isEmpty()) return
        lastQueuedIds = (lastQueuedIds + chapters.map { it.id }).distinct()
        if (_paused.value) return
        val prefs = settings.downloads.first()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (prefs.onlyWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()
        chapters.forEach { chapter ->
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(KEY_CHAPTER to chapter.id))
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG)
                .addTag(chapterTag(chapter.id))
                .build()
            workManager.enqueueUniqueWork(workName(chapter.id), ExistingWorkPolicy.KEEP, request)
        }
    }

    /** Descarga anticipada de los siguientes N capítulos sin leer a partir de [currentChapterId]. */
    suspend fun downloadAhead(seriesId: Long, currentChapterId: Long) {
        val count = settings.downloads.first().downloadAhead
        if (count <= 0) return
        val chapters = db.chapterDao().forSeries(seriesId)
        val idx = chapters.indexOfFirst { it.id == currentChapterId }
        if (idx < 0) return
        val upcoming = chapters.drop(idx + 1).filter { !it.isRead && it.downloadedPath == null }.take(count)
        if (upcoming.isNotEmpty()) enqueue(upcoming)
    }

    fun cancel(chapter: ChapterEntity) = workManager.cancelUniqueWork(workName(chapter.id))

    fun cancelAll() {
        _paused.value = false
        lastQueuedIds = emptyList()
        workManager.cancelAllWorkByTag(TAG)
    }

    /** Borra la copia local; el capítulo se seguirá pudiendo leer en línea. */
    suspend fun delete(chapters: List<ChapterEntity>) = withContext(Dispatchers.IO) {
        chapters.filter { it.sourceId != LocalLibrary.SOURCE_ID }.forEach { chapter ->
            cancel(chapter)
            chapter.downloadedPath?.let { path -> File(path).let { if (it.isDirectory) it.deleteRecursively() else it.delete() } }
            db.chapterDao().setDownloadedPath(chapter.id, null)
        }
    }

    /** Descargas en curso o en cola, por id de capítulo. */
    fun observeStates(): Flow<Map<Long, DownloadState>> =
        workManager.getWorkInfosByTagFlow(TAG).map { infos ->
            infos.mapNotNull { info ->
                val chapterId = info.tags.firstOrNull { it.startsWith(CHAPTER_TAG_PREFIX) }
                    ?.removePrefix(CHAPTER_TAG_PREFIX)?.toLongOrNull() ?: return@mapNotNull null
                val state = when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadState.Queued
                    WorkInfo.State.RUNNING -> DownloadState.Running(info.progress.getFloat(KEY_PROGRESS, 0f))
                    WorkInfo.State.FAILED -> DownloadState.Failed
                    else -> return@mapNotNull null
                }
                chapterId to state
            }
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, states) -> states.minBy { it.priority() } }
        }

    private fun DownloadState.priority() = when (this) {
        is DownloadState.Running -> 0
        DownloadState.Queued -> 1
        DownloadState.Failed -> 2
    }

    /**
     * Si está activado en Ajustes, borra las descargas de lo ya leído conservando los últimos
     * [DownloadPrefs.keepLastReadCount] capítulos leídos de cada serie y respetando marcadores.
     */
    suspend fun deleteReadIfEnabled() {
        val prefs = settings.downloads.first()
        if (prefs.deleteAfterRead) {
            val downloaded = db.chapterDao().downloaded()
            val read = downloaded.map { it.seriesId }.distinct().flatMap { db.chapterDao().forSeries(it).filter { c -> c.isRead } }
            val stale = staleDownloads(downloaded, read, prefs.keepLastReadCount, prefs.deleteBookmarked)
            if (stale.isNotEmpty()) delete(stale)
        }
        enforceCacheLimit(prefs.maxCacheMb)
    }

    /** Si hay un límite de espacio en MB, elimina primero las descargas leídas más antiguas. */
    suspend fun enforceCacheLimit(maxMb: Int) = withContext(Dispatchers.IO) {
        if (maxMb <= 0) return@withContext
        val limitBytes = maxMb * 1024L * 1024L
        var used = usedBytes()
        if (used <= limitBytes) return@withContext
        val candidates = db.chapterDao().downloaded()
            .filter { it.sourceId != LocalLibrary.SOURCE_ID && !it.bookmarked }
            .sortedWith(compareByDescending<ChapterEntity> { it.isRead }.thenBy { it.readAtEpochMs ?: 0L })
        for (ch in candidates) {
            if (used <= limitBytes) break
            val file = ch.downloadedPath?.let(::File) ?: continue
            val size = if (file.isDirectory) file.walkBottomUp().filter { it.isFile }.sumOf { it.length() } else file.length()
            delete(listOf(ch))
            used -= size
        }
    }

    /** Borra todas las descargas de todas las series. */
    suspend fun deleteAll() {
        workManager.cancelAllWorkByTag(TAG)
        delete(db.chapterDao().downloaded())
        withContext(Dispatchers.IO) { root.deleteRecursively() }
    }

    /** Espacio que ocupan las descargas, en bytes. */
    suspend fun usedBytes(): Long = withContext(Dispatchers.IO) {
        root.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
    }

    internal suspend fun maxConcurrent(): Int = settings.downloads.first().maxConcurrent.coerceIn(1, 4)

    /** Descarga un capítulo. Lo llama [DownloadWorker]; [onProgress] recibe valores de 0 a 1. */
    internal suspend fun download(chapterId: Long, onProgress: suspend (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (_paused.value) return@withContext
        val chapter = db.chapterDao().get(chapterId) ?: return@withContext
        if (chapter.downloadedPath?.let { File(it).exists() } == true) return@withContext
        val series = db.seriesDao().get(chapter.seriesId) ?: return@withContext
        val target = target(series, chapter)

        if (chapter.format == ChapterFormat.EPUB) {
            onProgress(0f)
            val cached = books.file(series, chapter)
            target.parentFile?.mkdirs()
            cached.copyTo(target, overwrite = true)
            books.evict(chapter)
        } else {
            val source = sources.await(series.sourceId) ?: throw IOException("Servidor ${series.sourceId} no configurado")
            val pages = source.getPages(chapter.toModel(series))
            if (pages.isEmpty()) throw IOException("El capítulo no tiene páginas")
            val baseHeaders = source.imageHeaders()
            val tmp = File(target.path + ".part").apply { mkdirs() }
            pages.forEachIndexed { i, page ->
                if (_paused.value) throw IOException("Descarga en pausa")
                val existing = tmp.listFiles()?.firstOrNull { it.nameWithoutExtension == pageName(i) }
                if (existing == null || existing.length() == 0L) {
                    val request = Request.Builder().url(page.url)
                        .apply { (baseHeaders + page.headers).forEach { (k, v) -> header(k, v) } }
                        .build()
                    http.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("Error ${response.code} en la página ${i + 1}")
                        val body = response.body ?: throw IOException("Página ${i + 1} vacía")
                        val ext = extensionFor(body.contentType()?.subtype)
                        File(tmp, "${pageName(i)}.$ext").outputStream().use { body.byteStream().copyTo(it) }
                    }
                }
                onProgress((i + 1f) / pages.size)
            }
            target.deleteRecursively()
            if (!tmp.renameTo(target)) throw IOException("No se pudo guardar el capítulo")
            db.chapterDao().setPageCountIfUnknown(chapter.id, pages.size)
        }
        db.chapterDao().setDownloadedPath(chapter.id, target.path)
    }

    companion object {
        /**
         * Descargas que sobran: capítulos leídos que no están entre los últimos [keepLast] leídos
         * de su serie, respetando marcadores si [deleteBookmarked] es false.
         */
        fun staleDownloads(
            downloaded: List<ChapterEntity>,
            read: List<ChapterEntity>,
            keepLast: Int = 1,
            deleteBookmarked: Boolean = false,
        ): List<ChapterEntity> {
            val keptIds = read.groupBy { it.seriesId }.flatMap { (_, chapters) ->
                chapters.sortedWith(compareByDescending<ChapterEntity> { it.readAtEpochMs ?: 0L }.thenByDescending { it.number })
                    .take(keepLast.coerceAtLeast(0))
                    .map { it.id }
            }.toHashSet()
            return downloaded.filter {
                it.isRead && it.id !in keptIds && it.sourceId != LocalLibrary.SOURCE_ID && (deleteBookmarked || !it.bookmarked)
            }
        }

        const val TAG = "download"
        const val KEY_CHAPTER = "chapterId"
        const val KEY_PROGRESS = "progress"
        private const val CHAPTER_TAG_PREFIX = "chapter:"

        fun chapterTag(id: Long) = "$CHAPTER_TAG_PREFIX$id"
        fun workName(id: Long) = "download-$id"
        fun pageName(index: Int) = "%04d".format(index + 1)

        fun extensionFor(subtype: String?): String = when (subtype?.lowercase()) {
            "png" -> "png"
            "webp" -> "webp"
            "gif" -> "gif"
            "avif" -> "avif"
            "jxl" -> "jxl"
            else -> "jpg"
        }

        fun safe(id: String): String = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

        fun localPages(dir: File): List<File> =
            dir.listFiles()?.filter { it.isFile && it.length() > 0 }?.sortedBy { it.name }.orEmpty()
    }
}

/** Descarga un capítulo en segundo plano respetando el límite de concurrencia. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {

    private val downloads: DownloadRepository by inject()

    override suspend fun doWork(): Result {
        val chapterId = inputData.getLong(DownloadRepository.KEY_CHAPTER, -1)
        if (chapterId < 0) return Result.failure()
        return limiter.withSlot(limit = { downloads.maxConcurrent() }) {
            runCatchingCancellable {
                downloads.download(chapterId) { setProgress(workDataOf(DownloadRepository.KEY_PROGRESS to it)) }
            }.fold(
                onSuccess = { Result.success() },
                // En pausa no es un error (no se marca como fallido); al reanudar se vuelve a poner en cola.
                onFailure = { if (downloads.paused.value) Result.success() else if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure() },
            )
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        val limiter = ConcurrencyLimiter()
    }
}

/**
 * Limita cuántos bloques se ejecutan a la vez con un límite que puede cambiar en caliente
 * (Ajustes → concurrencia de descargas). A diferencia de cambiar de `Semaphore`, los que ya
 * están en marcha cuentan siempre contra el límite nuevo.
 */
class ConcurrencyLimiter(private val pollMs: Long = 200) {
    private val running = java.util.concurrent.atomic.AtomicInteger(0)

    val active: Int get() = running.get()

    suspend fun <T> withSlot(limit: suspend () -> Int, block: suspend () -> T): T {
        while (true) {
            val current = running.get()
            if (current < limit().coerceAtLeast(1) && running.compareAndSet(current, current + 1)) break
            kotlinx.coroutines.delay(pollMs)
        }
        try {
            return block()
        } finally {
            running.decrementAndGet()
        }
    }
}
