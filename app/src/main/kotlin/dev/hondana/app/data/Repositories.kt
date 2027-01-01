package dev.hondana.app.data

import androidx.room.withTransaction
import dev.hondana.core.database.SeriesNews
import dev.hondana.core.database.isDetached
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.database.SyncQueueEntity
import dev.hondana.core.model.ReadingMode
import dev.hondana.core.model.ReadingStatus
import dev.hondana.core.model.RemoteKey
import dev.hondana.core.model.Series
import dev.hondana.source.api.MediaSource
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import dev.hondana.core.database.keepingVersion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class LibraryRepository(
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val settings: SettingsRepository,
    private val covers: VolumeCovers? = null,
    private val coverUpdates: CoverUpdates? = null,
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
        val hideSuwayomi = suwayomiVisibility() == SuwayomiVisibility.HIDDEN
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
        coverUpdates?.soon()
        return errors
    }

    /**
     * Saca de la biblioteca las series de Suwayomi que [LibraryPrefs.suwayomi] no quiere ver.
     * Solo cambia `inLibrary`: el progreso, las categorías y los vínculos con MAL se conservan.
     * Volver a mostrarlas lo hace [refresh], que es quien sabe cuáles siguen en Suwayomi.
     */
    suspend fun applySourceVisibility() {
        val mode = suwayomiVisibility()
        val kavitaTitles = db.seriesDao().allForSource(SourceManager.KAVITA_ID)
            .filter { it.inLibrary }
            .mapTo(HashSet()) { SourceVisibility.normalize(it.title) }
        val hide = db.seriesDao().allForSource(SourceManager.SUWAYOMI_ID)
            .filter { it.inLibrary && !SourceVisibility.showSuwayomi(it.title, mode, kavitaTitles) }
        if (hide.isNotEmpty()) db.seriesDao().setInLibrary(hide.map { it.id }, false)
    }

    /** Lo elegido en Ajustes. Sin Kavita no hay nada repetido que ocultar, y quien solo tiene Suwayomi vería la biblioteca vacía. */
    private suspend fun suwayomiVisibility(): SuwayomiVisibility =
        if (settings.current().hasKavita) settings.library.first().suwayomi else SuwayomiVisibility.ALL

    private suspend fun refreshSource(source: MediaSource) = db.sync(source)
}

/** Trae la lista de series del servidor. Si es otro o se ha instalado de cero, aquí se descubre, y cada una pasa a tener el número de ahora. */
private suspend fun HondanaDatabase.sync(source: MediaSource) =
    seriesDao().syncSource(source.id, source.allSeries().map { it.toEntity() }.distinctBy { it.remoteId })

/** Las series del servidor, de página en página. */
private suspend fun MediaSource.allSeries(): List<Series> = buildList {
    for (page in 1..MAX_PAGES) {
        val result = getSeries(library = null, page = page)
        addAll(result.items)
        if (!result.hasNextPage || result.items.isEmpty()) break
    }
}

private const val MAX_PAGES = 100

class SeriesRepository(
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val progress: ProgressRepository,
    private val covers: VolumeCovers? = null,
    private val own: OwnTracking? = null,
    private val coverUpdates: CoverUpdates? = null,
    private val downloads: DownloadRepository? = null,
) {
    private val asked = ConcurrentHashMap<Long, Long>()

    fun observeSeries(id: Long): Flow<SeriesEntity?> = db.seriesDao().observe(id)

    fun observeChapters(seriesId: Long): Flow<List<ChapterEntity>> = db.chapterDao().observeForSeries(seriesId)

    /** Los que el servidor ya no tiene y siguen descargados o tienen citas. */
    fun observeLeftovers(seriesId: Long): Flow<List<ChapterEntity>> = db.chapterDao().observeLeftovers(seriesId)

    /** Refresca ficha y capítulos desde el servidor, fusionando con el progreso local. */
    suspend fun refresh(seriesId: Long) {
        var series = db.seriesDao().get(seriesId) ?: error("Serie no encontrada")
        if (series.sourceId == LocalLibrary.SOURCE_ID) return // archivo del móvil: no hay nada que refrescar
        val source = sources.await(series.sourceId) ?: error("Fuente ${series.sourceId} no configurada")
        val asked = System.currentTimeMillis()
        val queued = waiting() // si se envía mientras contesta, al terminar ya no estará en la cola
        val detail = try {
            sources.detail(series)
        } catch (_: OtherServerException) {
            db.sync(source)
            series = db.seriesDao().get(seriesId)?.takeUnless { it.isDetached } ?: throw IOException("Ya no está en el servidor")
            sources.detail(series)
        }
        val remoteChapters = source.getChapters(series.key).map { it.toEntity(seriesId) }

        // Entre tanto se puede haber marcado como favorita, cambiado de estado…: eso no se toca.
        db.seriesDao().edit(seriesId) { current ->
            current.copy(
                title = detail.title,
                kind = detail.kind,
                coverUrl = detail.coverUrl.keepingVersion(current.coverUrl) ?: current.coverUrl,
                summary = detail.summary,
                authors = detail.authors.joinToString(", "),
                genres = detail.genres.joinToString(", "),
                status = detail.status,
                externalLinks = detail.externalLinks.joinToString("\n"),
                detailsSyncedAtEpochMs = System.currentTimeMillis(),
            )
        }
        // También lo que haya cambiado mientras contestaba el servidor, aunque ya se le haya enviado: su respuesta puede ser la de antes.
        val pending = queued + waiting() + progress.changedSince(asked)
        val before = db.chapterDao().unsorted(seriesId)
        val untold = ArrayList<ChapterEntity>()
        // El servidor ya ha contestado y esto es rápido: se hace entero aunque se salga de la ficha. A medias, lo que hay que volver a bajar
        // parecería ya al día.
        withContext(NonCancellable) {
            db.chapterDao().syncSeries(seriesId, remoteChapters) { local, remote ->
                mergeChapter(local, remote, hasPendingLocalChange = local.id in pending).also { if (local.isDetached && it.isAheadOf(remote)) untold += it }
            }
            if (before.any { it.isDetached }) progress.tell(untold)
            downloads?.replaceOutdated(seriesId, before)
            own?.refreshed(series, before)
            // Al final: si se corta antes, la próxima vez hay que volver a pedir los capítulos.
            db.seriesDao().setRevision(seriesId, detail.revision)
        }
        covers?.refresh(seriesId)
        coverUpdates?.soon(seriesId)
    }

    /** ¿No contesta a nada? Que falle una serie puede ser cosa suya: una muy larga también tarda. */
    suspend fun isServerDown(sourceId: String): Boolean = sources.await(sourceId)?.ping()?.isFailure ?: true

    /** Los capítulos con algo por enviar. */
    private suspend fun waiting(): Set<Long> = db.syncQueueDao().pending(limit = Int.MAX_VALUE).mapTo(HashSet()) { it.chapterId }

    /** Cómo está ahora cada serie en su servidor. Las de uno que no contesta no salen. */
    suspend fun revisions(series: List<SeriesEntity>): Map<RemoteKey, String> = coroutineScope {
        series.map { it.sourceId }.distinct()
            .map { id -> async { runCatchingCancellable { sources.await(id)?.allSeries() }.getOrNull().orEmpty() } }.awaitAll().flatten()
            .mapNotNull { s -> s.revision?.let { s.key to it } }.toMap()
    }

    /**
     * ¿Se puede dar por actualizada sin pedir sus capítulos? [revision]: cómo está ahora en el servidor. De vez en cuando se pide igual: que la
     * obra haya terminado o que cambie un título no se nota ahí.
     */
    fun isUpToDate(series: SeriesEntity, revision: String?): Boolean =
        revision != null && revision == series.revision && System.currentTimeMillis() - (series.detailsSyncedAtEpochMs ?: 0) < FULL_REFRESH_MS

    /**
     * Antes de seguir leyendo: trae lo que se haya leído en otro sitio, para no abrir por una página vieja. No hace esperar: si se
     * miró hace nada no se repite, y si el servidor tarda se abre con lo que haya en el móvil.
     */
    suspend fun catchUp(seriesId: Long) {
        val now = System.currentTimeMillis()
        val synced = db.seriesDao().get(seriesId)?.detailsSyncedAtEpochMs ?: 0
        if (now - maxOf(synced, asked[seriesId] ?: 0) < CAUGHT_UP_MS) return
        asked[seriesId] = now // también si no contesta: que abrir el lector no espere dos veces
        withTimeoutOrNull(CATCH_UP_LIMIT_MS) { runCatchingCancellable { refresh(seriesId) } }
    }

    /**
     * Trae la ficha y los capítulos de las series que aún no se han abierto. La lista del servidor no los trae, y sin ellos no se sabe
     * si una serie es +18 ni qué le queda por leer. De pocas en pocas; si alguna falla, se volverá a probar la próxima vez.
     */
    suspend fun loadNew() =
        db.seriesDao().library().filter { it.detailsSyncedAtEpochMs == null && it.sourceId != LocalLibrary.SOURCE_ID }.forEachByServer({ it.sourceId }) { refresh(it.id) }

    suspend fun setReadingMode(seriesId: Long, mode: ReadingMode?) = db.seriesDao().setReadingMode(seriesId, mode)

    /** [dated]: si es uno solo, se ha leído ahora. */
    suspend fun setRead(chapters: List<ChapterEntity>, read: Boolean, dated: Boolean = true) {
        // A la vez: si la ficha se actualizara entre una cosa y la otra, volvería a poner lo que aún dice el servidor.
        db.withTransaction {
            db.chapterDao().setRead(chapters.map { it.id }, read)
            progress.enqueue(chapters, read) { ch -> if (read) ch.pageCount ?: ch.lastPageRead else 0 }
        }
        progress.marked(chapters, read, dated)
        progress.schedule()
        chapters.mapTo(HashSet()) { it.seriesId }.forEach { covers?.refresh(it) }
    }

    /** Deja lo leído justo hasta [upTo]: capítulos o, en una novela, tomos. También hacia atrás. */
    suspend fun setProgress(seriesId: Long, upTo: Int) {
        val changes = TrackProgress.changes(db.chapterDao().forSeries(seriesId), upTo)
        if (changes.missing.isNotEmpty()) setRead(changes.missing, true)
        if (changes.extra.isNotEmpty()) setRead(changes.extra, false)
        own?.corrected(seriesId)
    }

    /** El estado del seguimiento propio. «Por leer» es no haber empezado: también se quita lo que hubiera leído. */
    suspend fun setStatus(seriesIds: List<Long>, status: ReadingStatus?) {
        if (status == ReadingStatus.PLAN_TO_READ) seriesIds.forEach { setProgress(it, 0) }
        own?.setStatus(seriesIds, status)
    }

    private companion object {
        const val CAUGHT_UP_MS = 2 * 60_000L
        const val CATCH_UP_LIMIT_MS = 1_500L
        const val FULL_REFRESH_MS = 7 * 24 * 60 * 60_000L
    }
}

/** Por dónde va, para decírselo al servidor. */
internal fun ChapterEntity.forServer() = SyncQueueEntity(
    chapterId = id, target = ProgressRepository.TARGET_SERVER, page = lastPageRead, completed = isRead, createdAtEpochMs = System.currentTimeMillis(),
)

/** Guarda el progreso en local al instante y lo encola para enviarlo al servidor. */
class ProgressRepository(
    private val db: HondanaDatabase,
    private val scheduler: SyncScheduler,
    private val settings: SettingsRepository? = null,
    private val covers: VolumeCovers? = null,
    private val own: OwnTracking? = null,
    private val registry: Registry? = null,
) {

    @Volatile
    var incognito: Boolean = false

    /** Cuándo ha cambiado por última vez el progreso de cada capítulo. */
    private val changes = ConcurrentHashMap<Long, Long>()

    fun changedSince(time: Long): Set<Long> = changes.filterValues { it >= time }.keys

    suspend fun save(chapter: ChapterEntity, pagesRead: Int, completed: Boolean) {
        if (incognito) return
        val now = System.currentTimeMillis()
        val read = completed || chapter.isRead
        db.chapterDao().updateProgress(chapter.id, pagesRead, read, now)
        db.seriesDao().touchRead(chapter.seriesId, now)
        enqueue(listOf(chapter), read) { pagesRead }
        own?.afterReading(chapter.seriesId, setOf(chapter.id), dated = true)
        registry?.mark(listOf(chapter.seriesId))
        schedule()
        // Al pasar las páginas de uno ya empezado, el tomo sigue siendo el mismo.
        if (read != chapter.isRead || chapter.lastPageRead == 0) covers?.refresh(chapter.seriesId)
    }

    /** Se han marcado capítulos a mano: el seguimiento propio avanza, y al registro va todo, también lo que se desmarca. */
    suspend fun marked(chapters: List<ChapterEntity>, read: Boolean, dated: Boolean = true) {
        val bySeries = chapters.groupBy({ it.seriesId }, { it.id })
        if (read) bySeries.forEach { (seriesId, ids) -> own?.afterReading(seriesId, ids.toSet(), dated = dated && ids.size == 1) }
        registry?.mark(bySeries.keys)
    }

    /** Deja en la cola lo leído de estos capítulos. Falta pedir que se envíe: [schedule]. */
    suspend fun enqueue(chapters: List<ChapterEntity>, completed: Boolean, pagesRead: (ChapterEntity) -> Int) {
        val now = System.currentTimeMillis()
        chapters.forEach { changes[it.id] = now }
        // Al terminar un capítulo o volumen, avisa también a los servicios en los que esté la serie (solo avanzan, así que desmarcar no se
        // envía). Si no hay sesión, el aviso espera a que se vuelva a entrar.
        val trackers = if (!completed) emptyMap() else chapters.map { it.seriesId }.distinct().associateWith { id -> db.trackLinkDao().forSeries(id).map { it.tracker } }
        db.syncQueueDao().enqueue(
            chapters.flatMap { chapter ->
                (listOf(TARGET_SERVER) + trackers[chapter.seriesId].orEmpty()).map { target ->
                    SyncQueueEntity(chapterId = chapter.id, target = target, page = pagesRead(chapter), completed = completed, createdAtEpochMs = now)
                }
            },
        )
    }

    /** Un servidor instalado de cero no sabe nada de lo leído: se le dice por dónde se iba. Y ya puede salir lo que estuviera esperando. */
    suspend fun tell(chapters: List<ChapterEntity>) {
        db.syncQueueDao().enqueue(chapters.map { it.forServer() })
        schedule()
    }

    fun schedule() = scheduler.schedule()

    /** Envía lo que se quedara pendiente. Se llama al abrir la app y al volver a entrar en un servidor o servicio. */
    suspend fun resume() {
        if (db.syncQueueDao().pending(limit = 1).isNotEmpty() || registry?.hasPending() == true) schedule()
    }

    companion object {
        const val TARGET_SERVER = "server"
    }
}
