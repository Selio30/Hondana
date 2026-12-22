package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.DownloadQueueEntity
import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/** Estado de descarga de un capítulo que aún no está en el móvil. */
sealed interface DownloadState {
    data object Queued : DownloadState
    data class Running(val progress: Float) : DownloadState
    data class Failed(val reason: String) : DownloadState
}

/** Un capítulo de la cola, tal como se enseña en Descargas. */
data class QueueItem(val chapter: ChapterEntity, val seriesTitle: String, val cover: String?, val state: DownloadState)

/**
 * Descargas para leer sin conexión: la cola y los archivos. Quien baja los capítulos es [ChapterDownloader], y
 * quien decide cuándo, [DownloadRunner] y [DownloadJobs].
 */
class DownloadRepository(
    private val db: HondanaDatabase,
    private val settings: SettingsRepository,
    private val files: ChapterDownloader,
    private val runner: DownloadRunner,
    private val jobs: DownloadStarter,
    private val notices: DownloadNotices,
) {
    private val queue get() = db.downloadQueueDao()

    val paused: Flow<Boolean> get() = settings.downloadsPaused

    /** Al pausar se conservan las páginas ya bajadas; al reanudar se sigue por donde iba. */
    suspend fun setPaused(pause: Boolean) {
        settings.setDownloadsPaused(pause)
        if (pause) jobs.stop() else resume()
    }

    suspend fun pauseFromNotice() {
        setPaused(true)
        notices.paused(left = queue.pending().size)
    }

    /** Sigue con lo que quede pendiente. Se llama también al abrir la app, por si Android paró las descargas. */
    suspend fun resume() {
        if (settings.downloadsPaused.first()) return
        notices.hidePaused()
        if (queue.pending().isNotEmpty()) jobs.start()
    }

    /** Vuelve a empezar la tanda con los ajustes de ahora. */
    suspend fun restart() {
        jobs.stop()
        resume()
    }

    /** Pone en cola los capítulos que aún no están descargados. Los que habían fallado se vuelven a intentar. */
    suspend fun enqueue(all: List<ChapterEntity>) {
        val chapters = all.filter { it.sourceId != LocalLibrary.SOURCE_ID && it.downloadedPath == null }
        if (chapters.isEmpty()) return
        queue.add(chapters.map { DownloadQueueEntity(chapterId = it.id) })
        chapters.map { it.id }.chunked(500).forEach { queue.retry(it) }
        resume()
    }

    suspend fun retryFailed() {
        queue.retryFailed()
        resume()
    }

    /** Capítulo que se quedó a medias en una versión anterior. */
    internal suspend fun adopt(chapterId: Long) = queue.add(listOf(DownloadQueueEntity(chapterId = chapterId)))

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

    suspend fun cancel(chapter: ChapterEntity) {
        queue.remove(chapter.id)
        runner.cancel(chapter.id)
        files.deletePartial(chapter)
    }

    /** Baja estos capítulos antes que los demás ([first]) o después de todos, sin cambiar el orden entre ellos. */
    suspend fun move(chapterIds: Collection<Long>, first: Boolean) {
        val ids = chapterIds.toHashSet()
        queue.reorder { items ->
            val (moved, rest) = items.partition { it.chapterId in ids }
            if (first) moved + rest else rest + moved
        }
    }

    suspend fun cancelAll() {
        queue.clear()
        settings.setDownloadsPaused(false)
        notices.hidePaused()
        jobs.stop()
        runner.cancelAll()
        files.deletePartials()
    }

    /** Borra la copia local; el capítulo se seguirá pudiendo leer en línea. */
    suspend fun delete(chapters: List<ChapterEntity>) = withContext(Dispatchers.IO) {
        chapters.filter { it.sourceId != LocalLibrary.SOURCE_ID }.forEach { chapter ->
            cancel(chapter)
            chapter.downloadedPath?.let { path -> File(path).let { if (it.isDirectory) it.deleteRecursively() else it.delete() } }
            db.chapterDao().setDownloadedPath(chapter.id, null)
        }
    }

    /** Descargas en curso, en cola o fallidas, por id de capítulo. */
    fun observeStates(): Flow<Map<Long, DownloadState>> = combine(queue.observe(), runner.state) { items, state ->
        items.associate { it.chapterId to stateOf(it.chapterId, it.error, state) }
    }

    /**
     * La cola en el orden en que se baja, con lo fallido al final. Lo que está en marcha no se adelanta: ya va
     * primero, y si cambiara de sitio al empezar o acabar la lista de la pantalla se desplazaría sola.
     */
    fun observeQueue(): Flow<List<QueueItem>> = combine(queue.observeWithSeries(), runner.state) { items, state ->
        items.map { QueueItem(it.chapter, it.seriesTitle, it.seriesCover, stateOf(it.chapter.id, it.error, state)) }
            .sortedBy { it.state is DownloadState.Failed }
    }

    private fun stateOf(chapterId: Long, error: String?, state: DownloadRunner.State): DownloadState =
        state.progress[chapterId]?.let(DownloadState::Running) ?: error?.let(DownloadState::Failed) ?: DownloadState.Queued

    /** Cómo va la tanda, para el aviso. */
    fun observeSummary(): Flow<DownloadSummary> = combine(queue.observeWithSeries(), runner.state) { items, state ->
        val total = state.done + items.count { it.error == null }
        val current = items.filter { it.chapter.id in state.progress }.joinToString("\n") { "${it.seriesTitle} · ${it.chapter.title}" }
        DownloadSummary(state.done, total, current, if (total == 0) 0f else (state.done + state.progress.values.sum()) / total)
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
        cancelAll()
        delete(db.chapterDao().downloaded())
        withContext(Dispatchers.IO) { files.root.deleteRecursively() }
    }

    /** Espacio que ocupan las descargas, en bytes. */
    suspend fun usedBytes(): Long = withContext(Dispatchers.IO) {
        files.root.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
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
