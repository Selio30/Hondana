package dev.hondana.app.ui.series

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.SeriesRepository
import dev.hondana.app.data.nextToRead
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.tracker.mal.malIdFromUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SeriesUi(
    val series: SeriesEntity? = null,
    val chapters: List<ChapterEntity> = emptyList(),
    /** Orden de visualización: los más recientes primero, como en Mihon. */
    val descending: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
) {
    val next: ChapterEntity? get() = chapters.nextToRead()
    val malId: Long? get() = series?.externalLinks?.lines()?.firstNotNullOfOrNull(::malIdFromUrl)
    val shown: List<ChapterEntity> get() = if (descending) chapters.asReversed() else chapters
    val readCount: Int get() = chapters.count { it.isRead }
}

class SeriesViewModel(private val seriesId: Long, private val repo: SeriesRepository) : ViewModel() {

    private val status = MutableStateFlow(Triple(true, null as String?, true))

    val state: StateFlow<SeriesUi> = combine(
        repo.observeSeries(seriesId),
        repo.observeChapters(seriesId),
        status,
    ) { series, chapters, (refreshing, error, descending) ->
        SeriesUi(series, chapters, descending, refreshing, error)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SeriesUi(refreshing = true))

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        status.value = status.value.copy(first = true, second = null)
        val error = runCatching { repo.refresh(seriesId) }.exceptionOrNull()?.message
        status.value = status.value.copy(first = false, second = error)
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
