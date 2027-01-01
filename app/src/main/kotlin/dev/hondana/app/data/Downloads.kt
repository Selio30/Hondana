package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.DownloadQueueEntity
import dev.hondana.core.database.HondanaDatabase
import androidx.room.withTransaction
import dev.hondana.core.database.isDetached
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
        if (queue.failed() == 0) notices.hideFailed()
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
        addToQueue(chapters)
        resume()
    }

    private suspend fun addToQueue(chapters: List<ChapterEntity>) {
        queue.add(chapters.map { DownloadQueueEntity(chapterId = it.id) })
        chapters.map { it.id }.chunked(500).forEach { queue.retry(it) }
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
        // Los N siguientes, estén ya en el móvil o no: si no, en cada capítulo se bajarían otros N.
        val upcoming = chapters.drop(idx + 1).filter { !it.isRead }.take(count).filter { it.downloadedPath == null }
        if (upcoming.isNotEmpty()) enqueue(upcoming)
    }

    suspend fun cancel(chapters: List<ChapterEntity>) {
        chapters.map { it.id }.chunked(500).forEach { queue.removeAll(it) } // todos antes de parar ninguno, o empezaría el siguiente
        chapters.forEach { runner.cancel(it.id) }
        if (queue.failed() == 0) notices.hideFailed()
        files.deletePartials(chapters)
        files.deleteStale(chapters)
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
        val chapters = queue.observeWithSeries().first().map { it.chapter }
        queue.clear()
        settings.setDownloadsPaused(false)
        notices.hidePaused()
        notices.hideFailed()
        jobs.stop()
        runner.cancelAll()
        files.deletePartials()
        files.deleteStale(chapters)
    }

    /** Borra la copia local; el capítulo se seguirá pudiendo leer en línea. */
    suspend fun delete(chapters: List<ChapterEntity>) = withContext(Dispatchers.IO) {
        val own = chapters.filter { it.sourceId != LocalLibrary.SOURCE_ID }
        cancel(own)
        own.forEach { chapter ->
            // Primero se olvida y luego se borra: si se corta a la mitad no queda como descargado algo que ya no está entero.
            val path = db.chapterDao().get(chapter.id)?.downloadedPath ?: return@forEach
            db.chapterDao().setDownloadedPath(chapter.id, null)
            files.delete(File(path))
        }
    }

    /**
     * Lo que se bajó antes de que llegara al servidor el archivo que tiene ahora el capítulo es del que había antes: se vuelve a bajar. También si
     * es el mismo archivo pero ya no tiene las mismas páginas que en [before], los capítulos como estaban antes de actualizar. En un servidor instalado
     * de cero todos los archivos acaban de llegar: ahí solo cuentan las páginas.
     *
     * Aquí solo se apuntan, todos a la vez. Lo antiguo deja de leerse y se queda donde está hasta que la descarga lo sustituye: si se borrara
     * antes, lo que no diera tiempo a apuntar (se sale de la ficha, Android cierra la app) no se volvería a bajar.
     */
    suspend fun replaceOutdated(seriesId: Long, before: List<ChapterEntity>) = withContext(Dispatchers.IO) {
        val known = before.associateBy { it.id }
        val chapters = db.chapterDao().unsorted(seriesId).filter { it.fileSinceEpochMs != null }
        files.evictOutdatedBooks(chapters)
        val old = chapters.filter { c ->
            val file = c.downloadedPath?.let(::File) ?: return@filter false
            val was = known[c.id]
            val changed = (was?.pageCount ?: 0) > 0 && was?.pageCount != c.pageCount
            if (was?.isDetached == true && !changed) file.setLastModified(System.currentTimeMillis())
            changed || files.isOutdated(file, c.fileSinceEpochMs)
        }
        if (old.isEmpty()) return@withContext
        db.withTransaction {
            old.forEach { db.chapterDao().setDownloadedPath(it.id, null) }
            addToQueue(old)
        }
        resume()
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
    fun observeSummary(): Flow<DownloadSummary> = combine(queue.observeWithSeries(), runner.state, HiddenSeries(db, settings).ids) { items, state, hidden ->
        val total = state.done + items.count { it.error == null }
        val current = items.filter { it.chapter.id in state.progress && it.chapter.seriesId !in hidden }.joinToString("\n") { "${it.seriesTitle} · ${it.chapter.title}" }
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

    /** Si hay un límite de espacio en MB, borra lo leído, de lo más antiguo a lo más nuevo. Lo que está por leer no se toca nunca. */
    suspend fun enforceCacheLimit(maxMb: Int) = withContext(Dispatchers.IO) {
        if (maxMb <= 0) return@withContext
        val limitBytes = maxMb * 1024L * 1024L
        var used = usedBytes()
        if (used <= limitBytes) return@withContext
        val candidates = db.chapterDao().downloaded()
            .filter { it.sourceId != LocalLibrary.SOURCE_ID && it.isRead && !it.bookmarked }
            .sortedBy { it.readAtEpochMs ?: 0L }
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
        files.deleteLeftovers()
    }

    /** Espacio que ocupan las descargas, en bytes. */
    suspend fun usedBytes(): Long = files.usedBytes()

    /** Cuántos capítulos quedan descargados de cada serie que ya no está en la biblioteca, por su título. */
    suspend fun outsideLibrary(): Map<String, Int> = db.chapterDao().downloadedOutsideLibrary().groupingBy { it.seriesTitle }.eachCount()

    suspend fun deleteOutsideLibrary() = delete(db.chapterDao().downloadedOutsideLibrary().map { it.chapter })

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
