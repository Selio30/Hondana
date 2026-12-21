package dev.hondana.app.ui.series

import dev.hondana.app.data.Covers
import dev.hondana.core.database.CategoryEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesCategoryEntity
import dev.hondana.core.model.ReadingStatus
import kotlinx.coroutines.flow.map
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.isOffline
import dev.hondana.app.data.userMessage
import dev.hondana.app.data.DownloadState
import dev.hondana.app.data.SeriesRepository
import dev.hondana.app.data.TrackRepository
import dev.hondana.app.data.nextToRead
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.mal.malIdFromUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SeriesUi(
    val series: SeriesEntity? = null,
    val chapters: List<ChapterEntity> = emptyList(),
    /** Orden de visualización: los más recientes primero, como en Mihon. */
    val descending: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val track: TrackLinkEntity? = null,
    /** Descargas en cola o en curso de esta serie, por id de capítulo. */
    val downloads: Map<Long, DownloadState> = emptyMap(),
) {
    val next: ChapterEntity? get() = chapters.nextToRead()
    val malId: Long? get() = series?.externalLinks?.lines()?.firstNotNullOfOrNull(::malIdFromUrl)
    val shown: List<ChapterEntity> get() = if (descending) chapters.asReversed() else chapters
    val readCount: Int get() = chapters.count { it.isRead }
}

/** Estado de la vinculación con MyAnimeList y de su buscador. */
data class TrackUi(
    val loggedIn: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val searching: Boolean = false,
    val query: String = "",
    val results: List<TrackSearchResult> = emptyList(),
    /** Id de MAL que trae la propia fuente (enlace externo de Kavita), si lo hay. */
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
) : ViewModel() {

    val categories: StateFlow<List<CategoryEntity>> =
        db.categoryDao().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val seriesCategories: StateFlow<Set<Long>> = db.categoryDao().observeForSeries(seriesId)
        .map { it.toSet() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun setFavorite(value: Boolean) = viewModelScope.launch { db.seriesDao().setFavorite(seriesId, value) }
    fun setReadingStatus(value: ReadingStatus?) = viewModelScope.launch { db.seriesDao().setReadingStatus(seriesId, value) }
    fun resetCover() = viewModelScope.launch { covers.reset(seriesId) }

    fun setCategory(categoryId: Long, member: Boolean) = viewModelScope.launch {
        if (member) db.categoryDao().link(SeriesCategoryEntity(seriesId, categoryId)) else db.categoryDao().unlink(seriesId, categoryId)
    }

    fun createCategory(name: String) = viewModelScope.launch {
        val clean = name.trim().takeIf { it.isNotEmpty() } ?: return@launch
        val id = db.categoryDao().insert(CategoryEntity(name = clean, position = categories.value.size))
        db.categoryDao().link(SeriesCategoryEntity(seriesId, id))
    }

    fun deleteCategory(categoryId: Long) = viewModelScope.launch {
        db.categoryDao().clearCategory(categoryId)
        db.categoryDao().delete(categoryId)
    }

    private val status = MutableStateFlow(Triple(true, null as String?, true))

    val state: StateFlow<SeriesUi> = combine(
        repo.observeSeries(seriesId),
        repo.observeChapters(seriesId),
        tracks.observeLink(seriesId),
        downloads.observeStates(),
        status,
    ) { series, chapters, track, downloadStates, (refreshing, error, descending) ->
        val ids = chapters.mapTo(HashSet()) { it.id }
        SeriesUi(series, chapters, descending, refreshing, error, track, downloadStates.filterKeys { it in ids })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SeriesUi(refreshing = true))

    private val _track = MutableStateFlow(TrackUi())
    val track: StateFlow<TrackUi> = _track.asStateFlow()

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        status.value = status.value.copy(first = true, second = null)
        val error = runCatching { repo.refresh(seriesId) }.exceptionOrNull()?.let { e ->
            if (e.isOffline()) "Sin conexión: se muestran los datos guardados" else e.userMessage()
        }
        status.value = status.value.copy(first = false, second = error)
        val loggedIn = tracks.isLoggedIn()
        _track.update { it.copy(loggedIn = loggedIn) }
        // Trae el estado de MAL por si se cambió desde la web; sin red se queda el guardado.
        if (loggedIn) runCatching { tracks.refresh(seriesId) }
    }

    // --- Descargas ---

    fun download(chapter: ChapterEntity) = viewModelScope.launch { downloads.enqueue(listOf(chapter)) }

    fun downloadUnread() = viewModelScope.launch { downloads.enqueue(state.value.chapters.filterNot { it.isRead }) }

    fun downloadAll() = viewModelScope.launch { downloads.enqueue(state.value.chapters) }

    fun cancelDownload(chapter: ChapterEntity) = downloads.cancel(chapter)

    fun deleteDownload(chapter: ChapterEntity) = viewModelScope.launch { downloads.delete(listOf(chapter)) }

    /** Quita de la biblioteca un libro importado del móvil y borra su copia. */
    fun removeLocal(onDone: () -> Unit) = viewModelScope.launch {
        local.remove(seriesId)
        onDone()
    }

    fun deleteAllDownloads() = viewModelScope.launch {
        downloads.delete(state.value.chapters.filter { it.downloadedPath != null || it.id in state.value.downloads })
    }

    // --- MyAnimeList ---

    fun openTrackSearch() {
        val series = state.value.series ?: return
        _track.update { it.copy(query = series.title, results = emptyList(), suggestedId = state.value.malId, message = null) }
        searchTrack(series.title)
    }

    fun searchTrack(query: String) = viewModelScope.launch {
        _track.update { it.copy(query = query, searching = true, message = null) }
        runCatching {
            val found = tracks.search(query)
            // La sugerencia de la fuente va primero aunque la búsqueda por título no la encuentre.
            val suggested = _track.value.suggestedId?.takeIf { id -> found.none { it.remoteId == id } }?.let { tracks.lookup(it) }
            listOfNotNull(suggested) + found
        }.onSuccess { results ->
            _track.update { it.copy(searching = false, results = results) }
        }.onFailure { e ->
            _track.update { it.copy(searching = false, message = e.userMessage("No se pudo buscar en MyAnimeList")) }
        }
    }

    fun link(result: TrackSearchResult) = trackAction("Vinculada con ${result.title}") { tracks.link(seriesId, result.remoteId) }

    fun unlink() = trackAction("Vinculación con MyAnimeList eliminada") { tracks.unlink(seriesId) }

    fun syncTrack() = trackAction("Progreso sincronizado con MyAnimeList") { tracks.sync(seriesId) }

    fun setTrackStatus(value: TrackStatus) = trackAction(null) { tracks.setStatus(seriesId, value) }

    fun setTrackScore(value: Int) = trackAction(null) { tracks.setScore(seriesId, value) }

    fun clearTrackMessage() = _track.update { it.copy(message = null) }

    private fun trackAction(success: String?, block: suspend () -> Unit) = viewModelScope.launch {
        _track.update { it.copy(busy = true, message = null) }
        val error = runCatching { block() }.exceptionOrNull()
        _track.update { it.copy(busy = false, message = error?.let { e -> "MyAnimeList: ${e.userMessage()}" } ?: success) }
    }

    fun toggleOrder() { status.value = status.value.copy(third = !status.value.third) }

    fun toggleRead(chapter: ChapterEntity) = viewModelScope.launch { repo.setRead(listOf(chapter), !chapter.isRead) }

    /** Marca como leídos todos los capítulos anteriores al dado (en orden de lectura). */
    fun markPreviousRead(chapter: ChapterEntity) = viewModelScope.launch {
        val chapters = state.value.chapters
        val previous = chapters.take(chapters.indexOfFirst { it.id == chapter.id }).filterNot { it.isRead }
        if (previous.isNotEmpty()) repo.setRead(previous, true)
    }
}
