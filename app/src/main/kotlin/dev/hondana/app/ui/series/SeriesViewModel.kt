package dev.hondana.app.ui.series

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
) : ViewModel() {

    private val status = MutableStateFlow(Triple(true, null as String?, true))

    val state: StateFlow<SeriesUi> = combine(
        repo.observeSeries(seriesId),
        repo.observeChapters(seriesId),
        tracks.observeLink(seriesId),
        status,
    ) { series, chapters, track, (refreshing, error, descending) ->
        SeriesUi(series, chapters, descending, refreshing, error, track)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SeriesUi(refreshing = true))

    private val _track = MutableStateFlow(TrackUi())
    val track: StateFlow<TrackUi> = _track.asStateFlow()

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        status.value = status.value.copy(first = true, second = null)
        val error = runCatching { repo.refresh(seriesId) }.exceptionOrNull()?.message
        status.value = status.value.copy(first = false, second = error)
        val loggedIn = tracks.isLoggedIn()
        _track.update { it.copy(loggedIn = loggedIn) }
        // Trae el estado de MAL por si se cambió desde la web; sin red se queda el guardado.
        if (loggedIn) runCatching { tracks.refresh(seriesId) }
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
            _track.update { it.copy(searching = false, message = e.message ?: "No se pudo buscar en MyAnimeList") }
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
        _track.update { it.copy(busy = false, message = error?.let { e -> "MyAnimeList: ${e.message}" } ?: success) }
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
