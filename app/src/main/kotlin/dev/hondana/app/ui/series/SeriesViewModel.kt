package dev.hondana.app.ui.series

import dev.hondana.app.data.AppMessages
import dev.hondana.app.data.OwnTracking
import dev.hondana.tracker.mangaupdates.MangaUpdatesTracker
import dev.hondana.app.data.TrackProgress
import dev.hondana.app.data.TrackersFailedException
import dev.hondana.core.model.runCatchingCancellable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.ChapterPrefs
import dev.hondana.app.data.ChapterSort
import dev.hondana.app.data.Covers
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.DownloadState
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.SeriesRepository
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.TrackRepository
import dev.hondana.app.data.isOffline
import dev.hondana.app.data.nextToRead
import dev.hondana.app.data.userMessage
import dev.hondana.core.database.CategoryEntity
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.ReadingOrder
import dev.hondana.core.database.SeriesCategoryEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.ReadingStatus
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.mal.malIdFromUrl
import dev.hondana.app.data.AniListLoginCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import dev.hondana.app.data.Genres

private val chapterPrefsJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

data class SeriesUi(
    val series: SeriesEntity? = null,
    val chapters: List<ChapterEntity> = emptyList(),
    val shown: List<ChapterEntity> = emptyList(),
    /** Los de [shown], por tomos. */
    val groups: List<ChapterGroup> = emptyList(),
    val tomes: Tomes = Tomes(),
    val chapterPrefs: ChapterPrefs = ChapterPrefs(),
    val appPrefs: AppPrefs = AppPrefs(),
    val chapterQuery: String = "",
    val refreshing: Boolean = false,
    val error: String? = null,
    val track: TrackLinkEntity? = null,
    /** Descargas en cola o en curso de esta serie, por id de capítulo. */
    val downloads: Map<Long, DownloadState> = emptyMap(),
    /** Los que el servidor ya no tiene y siguen descargados o tienen citas. Van aparte: no son de [chapters]. */
    val leftovers: List<ChapterEntity> = emptyList(),
) {
    val next: ChapterEntity? get() = chapters.nextToRead()

    /** Sus capítulos se pueden agrupar por tomos, aunque ahora no lo estén. */
    val canGroup: Boolean get() = groupByTome(chapters, chapters, tomes).any { it.tome != null }
    val malId: Long? get() = series?.externalLinks?.lines()?.firstNotNullOfOrNull(::malIdFromUrl)
    val aniListId: Long? get() = series?.externalLinks?.lines()?.firstNotNullOfOrNull(AniListLoginCoordinator::idFromUrl)
    val mangaUpdatesId: Long? get() = series?.externalLinks?.lines()?.firstNotNullOfOrNull(MangaUpdatesTracker::idFromUrl)
    val readCount: Int get() = chapters.count { it.isRead }
    val descending: Boolean get() = chapterPrefs.descending
    val genres: List<String> get() = Genres.of(series?.genres.orEmpty())
}

/** Estado de la vinculación con los trackers (MyAnimeList, AniList) y de su buscador. */
data class TrackUi(
    val loggedIn: Boolean = false,
    /** Trackers con sesión iniciada: id → nombre. */
    val available: List<Pair<String, String>> = emptyList(),
    /** Tracker que se muestra en la ficha. */
    val selected: String = TrackRepository.MAL,
    val busy: Boolean = false,
    val message: String? = null,
    val searching: Boolean = false,
    val query: String = "",
    val results: List<TrackSearchResult> = emptyList(),
    /** Id en el tracker que trae la propia fuente (enlace externo de Kavita), si lo hay. */
    val suggestedId: Long? = null,
)

class SeriesViewModel(
    private val seriesId: Long,
    private val repo: SeriesRepository,
    private val tracks: TrackRepository,
    private val downloads: DownloadRepository,
    private val local: LocalLibrary,
    private val db: HondanaDatabase,
    private val covers: Covers,
    private val settings: SettingsRepository,
    private val appScope: CoroutineScope,
    private val messages: AppMessages,
    private val own: OwnTracking,
) : ViewModel() {

    /** Lo que se ha pedido se termina aunque se salga de la ficha: borrar una serie entera o avisar a los servicios tarda un rato. */
    private fun work(block: suspend () -> Unit): Job = appScope.launch { block() }

    val categories: StateFlow<List<CategoryEntity>> =
        db.categoryDao().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val seriesCategories: StateFlow<Set<Long>> = db.categoryDao().observeForSeries(seriesId)
        .map { it.toSet() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun setFavorite(value: Boolean) = work { db.seriesDao().setFavorite(seriesId, value) }
    fun setAdult(value: Boolean) = work { db.seriesDao().setAdult(listOf(seriesId), value) }
    fun setReadingStatus(value: ReadingStatus?) = work { repo.setStatus(listOf(seriesId), value) }
    fun setOwnProgress(upTo: Int) = work { repo.setProgress(seriesId, upTo) }
    fun setOwnScore(value: Int) = work { own.setScore(seriesId, value) }
    fun setOwnDates(startedOn: String?, finishedOn: String?) = work { own.setDates(seriesId, startedOn, finishedOn) }
    fun resetCover() = work { covers.reset(seriesId) }
    fun setNotes(notes: String) = work { db.seriesDao().setNotes(seriesId, notes.trim().ifEmpty { null }) }

    fun updateMetadata(title: String, authors: String, genres: String, summary: String) = work {
        db.seriesDao().updateMetadata(seriesId, title, authors, genres, summary.ifEmpty { null })
    }

    fun setCategory(categoryId: Long, member: Boolean) = work {
        if (member) db.categoryDao().link(SeriesCategoryEntity(seriesId, categoryId)) else db.categoryDao().unlink(seriesId, categoryId)
    }

    fun createCategory(name: String) = work {
        val clean = name.trim().takeIf { it.isNotEmpty() } ?: return@work
        val id = db.categoryDao().insert(CategoryEntity(name = clean, position = categories.value.size))
        db.categoryDao().link(SeriesCategoryEntity(seriesId, id))
    }

    fun deleteCategory(categoryId: Long) = work { db.categoryDao().remove(categoryId) }

    private val status = MutableStateFlow(Pair(true, null as String?))
    private val selectedTracker = MutableStateFlow(TrackRepository.MAL)
    private val chapterQuery = MutableStateFlow("")

    @OptIn(ExperimentalCoroutinesApi::class)
    private val baseData = combine(
        repo.observeSeries(seriesId),
        repo.observeChapters(seriesId),
        selectedTracker.flatMapLatest { tracks.observeLink(seriesId, it) },
        downloads.observeStates(),
        settings.app,
    ) { series, chapters, track, downloadStates, appPrefs ->
        BaseData(series, chapters, track, downloadStates, appPrefs)
    }

    private data class BaseData(
        val series: SeriesEntity?,
        val chapters: List<ChapterEntity>,
        val track: TrackLinkEntity?,
        val downloadStates: Map<Long, DownloadState>,
        val appPrefs: AppPrefs,
    )

    /** Aparte y sin repetirse: cambia si hay capítulos nuevos o se sabe más de los tomos, no a cada página que se lee. */
    private val tomes = combine(repo.observeChapters(seriesId), db.seriesVolumesDao().observe(seriesId), Tomes::of).distinctUntilChanged().flowOn(Dispatchers.Default)

    val state: StateFlow<SeriesUi> = combine(baseData, status, chapterQuery, tomes, repo.observeLeftovers(seriesId)) { d, (refreshing, error), q, tomes, leftovers ->
        val ids = d.chapters.mapTo(HashSet()) { it.id }
        val cPrefs = d.series?.chapterPrefs?.let {
            runCatchingCancellable { chapterPrefsJson.decodeFromString(ChapterPrefs.serializer(), it) }.getOrNull()
        } ?: d.appPrefs.defaultChapterPrefs
        val shown = applyChapterPrefs(d.chapters, cPrefs, q)
        SeriesUi(
            series = d.series,
            chapters = d.chapters,
            shown = shown,
            // Lo que se busca sale seguido, y en otro orden los de un tomo no van juntos.
            groups = if (cPrefs.byVolume && cPrefs.sort == ChapterSort.NUMBER && q.isBlank()) groupByTome(shown, d.chapters, tomes) else listOf(ChapterGroup(shown)),
            tomes = tomes,
            chapterPrefs = cPrefs,
            appPrefs = d.appPrefs,
            chapterQuery = q,
            refreshing = refreshing,
            error = error,
            track = d.track,
            downloads = d.downloadStates.filterKeys { it in ids },
            leftovers = if (cPrefs.descending) leftovers.asReversed() else leftovers,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SeriesUi(refreshing = true))

    private val _track = MutableStateFlow(TrackUi())
    val track: StateFlow<TrackUi> = _track.asStateFlow()

    /** Cómo va la serie en cada tracker en el que está vinculada. */
    val links: StateFlow<Map<String, TrackLinkEntity>> = tracks.observeLinks(seriesId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init { refresh() }

    fun setChapterQuery(q: String) { chapterQuery.value = q }

    fun updateChapterPrefs(transform: (ChapterPrefs) -> ChapterPrefs) = viewModelScope.launch {
        val updated = transform(state.value.chapterPrefs)
        db.seriesDao().setChapterPrefs(seriesId, chapterPrefsJson.encodeToString(ChapterPrefs.serializer(), updated))
    }

    fun setChapterPrefsAsDefault() = viewModelScope.launch {
        val current = state.value.chapterPrefs
        settings.saveApp(state.value.appPrefs.copy(defaultChapterPrefs = current))
        db.seriesDao().setChapterPrefs(seriesId, null)
    }

    fun resetChapterPrefs() = viewModelScope.launch {
        db.seriesDao().setChapterPrefs(seriesId, null)
    }

    fun refresh() = viewModelScope.launch {
        status.value = true to null
        // Las sesiones están en el móvil: el seguimiento sale ya, sin esperar al servidor. Si no, al llegar empuja los capítulos.
        val loggedIn = tracks.loggedIn()
        val selected = selectedTracker.value.takeIf { it in loggedIn } ?: loggedIn.firstOrNull() ?: TrackRepository.MAL
        selectedTracker.value = selected
        _track.update {
            it.copy(loggedIn = loggedIn.isNotEmpty(), available = loggedIn.map { id -> id to tracks.nameOf(id) }, selected = selected)
        }
        val error = runCatchingCancellable { repo.refresh(seriesId) }.exceptionOrNull()?.let { e ->
            if (e.isOffline()) "Sin conexión: se muestran los datos guardados" else e.userMessage()
        }
        status.value = false to error
        // Trae el estado de cada tracker por si se cambió desde la web; sin red se queda el guardado.
        loggedIn.forEach { id -> runCatchingCancellable { tracks.refresh(id, seriesId) } }
    }

    // --- Descargas ---

    fun download(chapter: ChapterEntity) = downloadChapters(listOf(chapter))

    fun downloadChapters(chapters: List<ChapterEntity>) = work {
        downloads.enqueue(chapters)
        if (chapters.isNotEmpty() && downloads.paused.first()) messages.show("En la cola, pero las descargas están en pausa: se reanudan en Más → Descargas")
    }

    fun downloadUnread() = downloadChapters(state.value.chapters.filterNot { it.isRead })

    fun downloadAll() = downloadChapters(state.value.chapters)

    fun cancelDownload(chapter: ChapterEntity) = work { downloads.cancel(listOf(chapter)) }

    fun deleteDownload(chapter: ChapterEntity) = deleteDownloads(listOf(chapter))

    fun deleteDownloads(chapters: List<ChapterEntity>) = work { downloads.delete(chapters) }

    /** Quita de la biblioteca un libro importado del móvil y borra su copia. [onDone] solo se llama si se sigue en la ficha. */
    fun removeLocal(onDone: () -> Unit) = viewModelScope.launch {
        work { local.remove(seriesId) }.join()
        onDone()
    }

    fun deleteAllDownloads() = deleteDownloads(state.value.run { chapters.filter { it.downloadedPath != null || it.id in downloads } + leftovers })

    fun deleteLeftovers() = deleteDownloads(state.value.leftovers)

    // --- Trackers (MyAnimeList, AniList, MangaUpdates) ---

    private val trackerId get() = selectedTracker.value
    private val trackerName get() = tracks.nameOf(trackerId)

    private var search: Job? = null

    fun selectTracker(id: String) {
        // Lo que se estuviera buscando era de otro servicio: allí ese número es otra obra.
        search?.cancel()
        selectedTracker.value = id
        _track.update { it.copy(selected = id, message = null, searching = false, results = emptyList()) }
    }

    fun openTrackSearch() {
        val series = state.value.series ?: return
        val suggested = when (trackerId) {
            TrackRepository.ANILIST -> state.value.aniListId
            TrackRepository.MANGAUPDATES -> state.value.mangaUpdatesId
            else -> state.value.malId
        }
        _track.update { it.copy(query = series.title, results = emptyList(), suggestedId = suggested, message = null) }
        searchTrack(series.title)
    }

    fun searchTrack(query: String) {
        search?.cancel()
        val tracker = trackerId
        _track.update { it.copy(query = query, searching = true, message = null) }
        search = viewModelScope.launch {
            runCatchingCancellable {
                val found = tracks.search(tracker, query)
                val suggested = _track.value.suggestedId?.takeIf { id -> found.none { it.remoteId == id } }?.let { tracks.lookup(tracker, it) }
                listOfNotNull(suggested) + found
            }.onSuccess { results ->
                _track.update { it.copy(searching = false, results = results) }
            }.onFailure { e ->
                _track.update { it.copy(searching = false, message = e.userMessage("No se pudo buscar en ${tracks.nameOf(tracker)}")) }
            }
        }
    }

    fun link(result: TrackSearchResult) = trackAction("Vinculada con ${result.title}") { tracks.link(it, seriesId, result.remoteId) }

    fun unlink() = trackAction("Vinculación con $trackerName eliminada") { tracks.unlink(it, seriesId) }

    fun syncTrack() = trackAction("Progreso sincronizado con $trackerName") { tracks.sync(it, seriesId) }

    fun setTrackStatus(value: TrackStatus) = trackAction(null) { tracks.setStatus(it, seriesId, value) }

    fun setTrackScore(value: Int) = trackAction(null) { tracks.setScore(it, seriesId, value) }

    /** Corrige por dónde se va. [inApp]: también en Hondana, aunque algún servicio falle; si no, al acabar otro capítulo se volvería a enviar lo de antes. */
    fun setTrackProgress(chapters: Int? = null, volumes: Int? = null, inApp: Boolean = false) = trackAction("Progreso corregido") {
        val failure = runCatchingCancellable { tracks.setProgress(seriesId, chapters, volumes) }.exceptionOrNull()
        val upTo = chapters ?: volumes
        if (inApp && upTo != null) repo.setProgress(seriesId, upTo)
        failure?.let { throw it }
    }

    fun clearTrackMessage() = _track.update { it.copy(message = null) }

    private fun trackAction(success: String?, block: suspend (tracker: String) -> Unit): Job {
        val tracker = trackerId
        _track.update { it.copy(busy = true, message = null) }
        return work {
            val error = runCatchingCancellable { block(tracker) }.exceptionOrNull()
            val names = (error as? TrackersFailedException)?.names?.joinToString(" y ") ?: tracks.nameOf(tracker)
            _track.update { it.copy(busy = false, message = error?.let { e -> "$names: ${e.userMessage()}" } ?: success) }
        }
    }

    fun toggleOrder() = updateChapterPrefs { it.copy(descending = !it.descending) }

    fun toggleRead(chapter: ChapterEntity) = setReadBatch(listOf(chapter), !chapter.isRead)

    fun setReadBatch(chapters: List<ChapterEntity>, read: Boolean) = work { if (chapters.isNotEmpty()) repo.setRead(chapters, read) }

    fun toggleBookmark(chapter: ChapterEntity) = setBookmarkBatch(listOf(chapter), !chapter.bookmarked)

    fun setBookmarkBatch(chapters: List<ChapterEntity>, bookmarked: Boolean) = work {
        if (chapters.isNotEmpty()) db.chapterDao().setBookmarked(chapters.map { it.id }, bookmarked)
    }

    /** Marca como leídos todos los capítulos anteriores al dado (en orden de lectura). */
    fun markPreviousRead(chapter: ChapterEntity): Job {
        val chapters = state.value.chapters
        return setReadBatch(chapters.take(chapters.indexOfFirst { it.id == chapter.id }).filterNot { it.isRead }, true)
    }

    companion object {
        fun applyChapterPrefs(chapters: List<ChapterEntity>, prefs: ChapterPrefs, query: String): List<ChapterEntity> {
            val q = query.trim()
            val filtered = ReadingOrder.sort(chapters).filter { c ->
                prefs.unread.matches(!c.isRead) &&
                    prefs.downloaded.matches(c.downloadedPath != null) &&
                    prefs.bookmarked.matches(c.bookmarked) &&
                    (q.isBlank() || c.title.contains(q, ignoreCase = true) || c.number.toString().contains(q))
            }
            val comparator: Comparator<ChapterEntity>? = when (prefs.sort) {
                ChapterSort.NUMBER -> null // ya están en orden de lectura
                ChapterSort.UPLOAD_DATE -> compareBy({ it.uploadedAtEpochMs ?: 0L }, { it.number }, { it.id })
                ChapterSort.SOURCE -> compareBy { it.id }
                ChapterSort.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            }
            val sorted = if (comparator != null) filtered.sortedWith(comparator) else filtered
            return if (prefs.descending) sorted.asReversed() else sorted
        }
    }
}
