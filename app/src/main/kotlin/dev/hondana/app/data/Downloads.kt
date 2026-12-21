package dev.hondana.app.data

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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
 * - Manga: cada página como imagen en una carpeta por capítulo (`001.jpg`, `002.png`…).
 * - Novela ligera: el EPUB original de Kavita.
 *
 * Todo va a `Android/data/dev.hondana.app/files/downloads/{servidor}/{serie}/{capítulo}`, que Android
 * borra al desinstalar. `chapter.downloadedPath` apunta a la carpeta o al EPUB cuando está completo;
 * mientras se descarga se escribe en una ruta `.part` para no dejar capítulos a medias.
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

    private fun target(series: SeriesEntity, chapter: ChapterEntity): File {
        val base = File(File(File(root, safe(series.sourceId)), safe(series.remoteId)), safe(chapter.remoteId))
        return if (chapter.format == ChapterFormat.EPUB) File(base, "book.epub") else base
    }

    /** Pone en cola los capítulos que aún no están descargados. */
    suspend fun enqueue(all: List<ChapterEntity>) {
        val chapters = all.filter { it.sourceId != LocalLibrary.SOURCE_ID } // ya están en el móvil
        if (chapters.isEmpty()) return
        val wifiOnly = settings.downloadOnlyWifi.first()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()
        chapters.filter { it.downloadedPath == null }.forEach { chapter ->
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

    fun cancel(chapter: ChapterEntity) = workManager.cancelUniqueWork(workName(chapter.id))

    /** Borra la copia local; el capítulo se seguirá pudiendo leer en línea. */
    suspend fun delete(chapters: List<ChapterEntity>) = withContext(Dispatchers.IO) {
        // Los archivos importados del móvil no son descargas: nunca se borran desde aquí.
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
                // Un fallo antiguo no debe tapar un reintento en curso.
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, states) -> states.minBy { it.priority() } }
        }

    private fun DownloadState.priority() = when (this) {
        is DownloadState.Running -> 0
        DownloadState.Queued -> 1
        DownloadState.Failed -> 2
    }

    /**
     * Si está activado en Ajustes, borra las descargas de lo ya leído. Se conserva lo último leído
     * de cada serie, que puede seguir abierto en el lector.
     */
    suspend fun deleteReadIfEnabled() {
        if (!settings.deleteAfterRead.first()) return
        val downloaded = db.chapterDao().downloaded()
        val read = downloaded.map { it.seriesId }.distinct().flatMap { db.chapterDao().forSeries(it).filter { c -> c.isRead } }
        val stale = staleDownloads(downloaded, read)
        if (stale.isNotEmpty()) delete(stale)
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

    /** Descarga un capítulo. Lo llama [DownloadWorker]; [onProgress] recibe valores de 0 a 1. */
    internal suspend fun download(chapterId: Long, onProgress: suspend (Float) -> Unit) = withContext(Dispatchers.IO) {
        val chapter = db.chapterDao().get(chapterId) ?: return@withContext
        if (chapter.downloadedPath?.let { File(it).exists() } == true) return@withContext
        val series = db.seriesDao().get(chapter.seriesId) ?: return@withContext
        val target = target(series, chapter)

        if (chapter.format == ChapterFormat.EPUB) {
            onProgress(0f)
            val cached = books.file(series, chapter) // descarga o reutiliza el que ya se abrió
            target.parentFile?.mkdirs()
            cached.copyTo(target, overwrite = true)
            books.evict(chapter) // ya no hace falta la copia temporal
        } else {
            val source = sources.await(series.sourceId) ?: throw IOException("Servidor ${series.sourceId} no configurado")
            val pages = source.getPages(chapter.toModel(series))
            if (pages.isEmpty()) throw IOException("El capítulo no tiene páginas")
            val baseHeaders = source.imageHeaders()
            val tmp = File(target.path + ".part").apply { mkdirs() }
            pages.forEachIndexed { i, page ->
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
         * Descargas que sobran: capítulos leídos que no son el último leído de su serie.
         * [read] son todos los capítulos leídos de esas series, descargados o no.
         */
        fun staleDownloads(downloaded: List<ChapterEntity>, read: List<ChapterEntity>): List<ChapterEntity> {
            val latest = read.groupBy { it.seriesId }
                .mapValues { (_, chapters) -> chapters.maxWithOrNull(compareBy<ChapterEntity>({ it.readAtEpochMs ?: 0L }, { it.number }))?.id }
            return downloaded.filter { it.isRead && it.id != latest[it.seriesId] && it.sourceId != LocalLibrary.SOURCE_ID }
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

        /** Nombre de carpeta seguro a partir de un id remoto (p. ej. "12/345" de Kavita). */
        fun safe(id: String): String = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

        /** Páginas de un capítulo descargado, en orden. */
        fun localPages(dir: File): List<File> =
            dir.listFiles()?.filter { it.isFile && it.length() > 0 }?.sortedBy { it.name }.orEmpty()
    }
}

/** Descarga un capítulo en segundo plano. Como mucho [PARALLEL] a la vez para no saturar el servidor. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {

    private val downloads: DownloadRepository by inject()

    override suspend fun doWork(): Result {
        val chapterId = inputData.getLong(DownloadRepository.KEY_CHAPTER, -1)
        if (chapterId < 0) return Result.failure()
        return limiter.withPermit {
            runCatching {
                downloads.download(chapterId) { setProgress(workDataOf(DownloadRepository.KEY_PROGRESS to it)) }
            }.fold(
                onSuccess = { Result.success() },
                onFailure = { if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure() },
            )
        }
    }

    private companion object {
        const val PARALLEL = 2
        const val MAX_ATTEMPTS = 3
        val limiter = Semaphore(PARALLEL)
    }
}
