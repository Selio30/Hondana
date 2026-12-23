package dev.hondana.app.data

import dev.hondana.core.database.SeriesNews
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.database.SyncQueueEntity
import dev.hondana.core.model.ReadingMode
import dev.hondana.source.api.MediaSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

class LibraryRepository(
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val settings: SettingsRepository,
    private val covers: VolumeCovers? = null,
) {
    private val hidden = HiddenSeries(db, settings)

    fun observeLibrary(): Flow<List<SeriesWithUnread>> = db.seriesDao().observeLibrary()

    /** Lo último que se está leyendo, para la biblioteca y los widgets. */
    fun observeContinueReading(limit: Int = 15): Flow<List<SeriesEntity>> =
        combine(db.seriesDao().observeContinueReading(), hidden.ids) { series, hidden -> series.filterNot { it.id in hidden }.take(limit) }

    /** Series con capítulos nuevos sin leer, para los widgets. */
    fun observeNews(limit: Int): Flow<List<SeriesNews>> =
        combine(db.seriesDao().observeNews(), hidden.ids) { news, hidden -> news.filterNot { it.series.id in hidden }.take(limit) }

    /** Descarga la biblioteca de todas las fuentes y la vuelca en Room. Devuelve los errores por fuente. */
    suspend fun refresh(): List<String> {
        val hideSuwayomi = settings.library.first().suwayomi == SuwayomiVisibility.HIDDEN
        val errors = coroutineScope {
            sources.awaitSources()
                // Con Suwayomi oculto no hace falta ni pedirle la biblioteca.
                .filterNot { hideSuwayomi && it.id == SourceManager.SUWAYOMI_ID }
                .map { source ->
                    async {
                        runCatchingCancellable { refreshSource(source) }.exceptionOrNull()?.let {
                            android.util.Log.w("HondanaRefresh", "Fallo al refrescar ${source.name}", it)
                            "${source.name}: ${it.userMessage()}"
                        }
                    }
                }.awaitAll().filterNotNull()
        }
        applySourceVisibility()
        covers?.refreshAll()
        return errors
    }

    /**
     * Saca de la biblioteca las series de Suwayomi que [LibraryPrefs.suwayomi] no quiere ver.
     * Solo cambia `inLibrary`: el progreso, las categorías y los vínculos con MAL se conservan.
     * Volver a mostrarlas lo hace [refresh], que es quien sabe cuáles siguen en Suwayomi.
     */
    suspend fun applySourceVisibility() {
        val mode = settings.library.first().suwayomi
        val kavitaTitles = db.seriesDao().allForSource(SourceManager.KAVITA_ID)
            .filter { it.inLibrary }
            .mapTo(HashSet()) { SourceVisibility.normalize(it.title) }
        val hide = db.seriesDao().allForSource(SourceManager.SUWAYOMI_ID)
            .filter { it.inLibrary && !SourceVisibility.showSuwayomi(it.title, mode, kavitaTitles) }
        if (hide.isNotEmpty()) db.seriesDao().setInLibrary(hide.map { it.id }, false)
    }

    private suspend fun refreshSource(source: MediaSource) {
        val all = mutableListOf<SeriesEntity>()
        var page = 1
        while (page <= MAX_PAGES) {
            val result = source.getSeries(library = null, page = page)
            all += result.items.map { it.toEntity() }
            if (!result.hasNextPage || result.items.isEmpty()) break
            page++
        }
        db.seriesDao().syncSource(source.id, all.distinctBy { it.remoteId })
    }

    private companion object {
        const val MAX_PAGES = 100
    }
}

class SeriesRepository(
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val progress: ProgressRepository,
    private val covers: VolumeCovers? = null,
) {
    fun observeSeries(id: Long): Flow<SeriesEntity?> = db.seriesDao().observe(id)

    fun observeChapters(seriesId: Long): Flow<List<ChapterEntity>> = db.chapterDao().observeForSeries(seriesId)

    /** Refresca ficha y capítulos desde el servidor, fusionando con el progreso local. */
    suspend fun refresh(seriesId: Long) {
        val series = db.seriesDao().get(seriesId) ?: error("Serie no encontrada")
        if (series.sourceId == LocalLibrary.SOURCE_ID) return // archivo del móvil: no hay nada que refrescar
        val source = sources.await(series.sourceId) ?: error("Fuente ${series.sourceId} no configurada")
        val detail = source.getSeriesDetail(series.key)
        val remoteChapters = source.getChapters(series.key).map { it.toEntity(seriesId) }

        // Entre tanto se puede haber marcado como favorita, cambiado de estado…: eso no se toca.
        db.seriesDao().edit(seriesId) { current ->
            current.copy(
                title = detail.title,
                kind = detail.kind,
                coverUrl = detail.coverUrl ?: current.coverUrl,
                summary = detail.summary,
                authors = detail.authors.joinToString(", "),
                genres = detail.genres.joinToString(", "),
                status = detail.status,
                externalLinks = detail.externalLinks.joinToString("\n"),
                detailsSyncedAtEpochMs = System.currentTimeMillis(),
            )
        }
        val pending = db.syncQueueDao().pending(limit = 10_000).mapTo(HashSet()) { it.chapterId }
        db.chapterDao().syncSeries(seriesId, remoteChapters) { local, remote ->
            mergeChapter(local, remote, hasPendingLocalChange = local.id in pending)
        }
        covers?.refresh(seriesId)
    }

    suspend fun setReadingMode(seriesId: Long, mode: ReadingMode?) = db.seriesDao().setReadingMode(seriesId, mode)

    suspend fun setRead(chapters: List<ChapterEntity>, read: Boolean) {
        db.chapterDao().setRead(chapters.map { it.id }, read)
        chapters.forEach { ch ->
            val pages = if (read) ch.pageCount ?: ch.lastPageRead else 0
            progress.enqueue(ch.id, pages, read)
        }
        chapters.mapTo(HashSet()) { it.seriesId }.forEach { covers?.refresh(it) }
    }
}

/** Guarda el progreso en local al instante y lo encola para enviarlo al servidor. */
class ProgressRepository(
    private val db: HondanaDatabase,
    private val scheduler: SyncScheduler,
    private val settings: SettingsRepository? = null,
    private val covers: VolumeCovers? = null,
) {

    @Volatile
    var incognito: Boolean = false

    suspend fun save(chapter: ChapterEntity, pagesRead: Int, completed: Boolean) {
        if (incognito) return
        val now = System.currentTimeMillis()
        val read = completed || chapter.isRead
        db.chapterDao().updateProgress(chapter.id, pagesRead, read, now)
        db.seriesDao().touchRead(chapter.seriesId, now)
        enqueue(chapter.id, pagesRead, read)
        covers?.refresh(chapter.seriesId)
    }

    suspend fun enqueue(chapterId: Long, pagesRead: Int, completed: Boolean) {
        val now = System.currentTimeMillis()
        db.syncQueueDao().enqueue(
            SyncQueueEntity(chapterId = chapterId, target = TARGET_SERVER, page = pagesRead, completed = completed, createdAtEpochMs = now),
        )
        // Al terminar un capítulo o volumen, avisa también a los trackers (MAL solo avanza, así que
        // desmarcar no se envía). El worker descarta el aviso si la serie no está vinculada.
        if (completed) {
            db.syncQueueDao().enqueue(
                SyncQueueEntity(chapterId = chapterId, target = TrackRepository.MAL, page = pagesRead, completed = true, createdAtEpochMs = now),
            )
        }
        scheduler.schedule()
    }

    companion object {
        const val TARGET_SERVER = "server"
    }
}
