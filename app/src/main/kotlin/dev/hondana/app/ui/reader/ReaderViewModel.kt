package dev.hondana.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.Covers
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.userMessage
import dev.hondana.app.data.ProgressRepository
import dev.hondana.app.data.SeriesRepository
import dev.hondana.app.data.SourceManager
import dev.hondana.app.data.effectiveReadingMode
import dev.hondana.app.data.toModel
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.PageRef
import dev.hondana.core.model.ReadingMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** Elemento del lector: una página o la pantalla de transición entre capítulos. */
sealed interface ReaderItem {
    val chapterId: Long

    data class Page(override val chapterId: Long, val index: Int, val total: Int, val ref: PageRef) : ReaderItem
    data class Transition(override val chapterId: Long, val from: ChapterEntity, val to: ChapterEntity?) : ReaderItem
}

data class ReaderUi(
    val loading: Boolean = true,
    val series: SeriesEntity? = null,
    val items: List<ReaderItem> = emptyList(),
    /** Índice del elemento en el que abrir el lector. */
    val startIndex: Int = 0,
    val currentIndex: Int = 0,
    val mode: ReadingMode = ReadingMode.PAGED_RTL,
    val chapters: List<ChapterEntity> = emptyList(),
    val loadingNext: Boolean = false,
    val message: String? = null,
    val settings: MangaSettings = MangaSettings(),
) {
    val current: ReaderItem? get() = items.getOrNull(currentIndex)
    val currentChapter: ChapterEntity? get() = current?.let { c -> chapters.firstOrNull { it.id == c.chapterId } }
    val previousChapter: ChapterEntity?
        get() = currentChapter?.let { c -> chapters.getOrNull(chapters.indexOfFirst { it.id == c.id } - 1) }
    val nextChapter: ChapterEntity?
        get() = currentChapter?.let { c -> chapters.getOrNull(chapters.indexOfFirst { it.id == c.id } + 1) }

    /** Rango de índices de [items] que ocupan las páginas del capítulo actual. */
    fun pageRange(chapterId: Long): IntRange {
        val first = items.indexOfFirst { it is ReaderItem.Page && it.chapterId == chapterId }
        val last = items.indexOfLast { it is ReaderItem.Page && it.chapterId == chapterId }
        return if (first < 0) IntRange.EMPTY else first..last
    }
}

/**
 * Lector de imágenes. Los capítulos se encadenan: al acercarse al final se añaden las páginas del
 * siguiente detrás de una pantalla de transición, sin salir del lector.
 */
@OptIn(FlowPreview::class)
class ReaderViewModel(
    private val seriesId: Long,
    private val initialChapterId: Long,
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val progress: ProgressRepository,
    private val seriesRepository: SeriesRepository,
    private val appScope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val covers: Covers,
) : ViewModel() {

    private val _state = MutableStateFlow(ReaderUi())
    val state: StateFlow<ReaderUi> = _state

    private val position = MutableStateFlow<ReaderItem?>(null)
    private var appendJob: Job? = null
    /** Último progreso guardado por capítulo, para no repetir escrituras. */
    private val saved = HashMap<Long, Int>()

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch { settingsRepository.manga.collect { m -> _state.update { it.copy(settings = m) } } }
        viewModelScope.launch {
            position.filterNotNull().distinctUntilChanged().debounce(800).collect { save(it) }
        }
    }

    private suspend fun load() {
        val series = db.seriesDao().get(seriesId)
        val chapters = db.chapterDao().forSeries(seriesId)
        val chapter = chapters.firstOrNull { it.id == initialChapterId }
        if (series == null || chapter == null) {
            _state.update { it.copy(loading = false, message = "Capítulo no encontrado") }
            return
        }
        _state.update { it.copy(series = series, chapters = chapters, mode = series.effectiveReadingMode()) }
        if (chapter.format == ChapterFormat.EPUB) {
            // ReaderHost abre los EPUB en el lector de novela; aquí solo llegaría por error.
            _state.update { it.copy(loading = false, message = "Este volumen es un EPUB: ábrelo desde la ficha de la serie.") }
            return
        }
        runCatching { pagesFor(series, chapter) }
            .onSuccess { pages ->
                val items = pages + transitionAfter(chapter, chapters)
                val resume = if (chapter.isRead || chapter.lastPageRead <= 0) 0 else chapter.lastPageRead - 1
                val start = resume.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                _state.update { it.copy(loading = false, items = items, startIndex = start, currentIndex = start) }
            }
            .onFailure { e -> _state.update { it.copy(loading = false, message = "No se pudo cargar el capítulo: ${e.userMessage()}") } }
    }

    private suspend fun pagesFor(series: SeriesEntity, chapter: ChapterEntity): List<ReaderItem.Page> {
        // Descargado: se lee del móvil, sin red ni servidor.
        val local = chapter.downloadedPath?.let { DownloadRepository.localPages(File(it)) }.orEmpty()
        if (local.isNotEmpty()) {
            return local.mapIndexed { i, file -> ReaderItem.Page(chapter.id, i, local.size, PageRef(i, file.toURI().toString())) }
        }
        val source = sources.await(series.sourceId) ?: error("Fuente ${series.sourceId} no configurada")
        val refs = source.getPages(chapter.toModel(series))
        if (refs.isNotEmpty()) db.chapterDao().setPageCountIfUnknown(chapter.id, refs.size)
        return refs.mapIndexed { i, ref -> ReaderItem.Page(chapter.id, i, refs.size, ref) }
    }

    private fun transitionAfter(chapter: ChapterEntity, chapters: List<ChapterEntity>): ReaderItem.Transition =
        ReaderItem.Transition(chapter.id, chapter, chapters.getOrNull(chapters.indexOfFirst { it.id == chapter.id } + 1))

    /** Lo llama la UI cada vez que cambia el elemento visible. */
    fun onPosition(index: Int) {
        val s = _state.value
        val item = s.items.getOrNull(index) ?: return
        _state.update { it.copy(currentIndex = index) }
        position.value = item
        // Al llegar a la transición el capítulo cuenta como terminado aunque no se espere al debounce.
        if (item is ReaderItem.Transition) viewModelScope.launch { save(item) }
        if (s.items.size - index <= PRELOAD_THRESHOLD) appendNextChapter()
    }

    private fun appendNextChapter() {
        if (appendJob?.isActive == true) return
        val s = _state.value
        val last = s.items.lastOrNull() as? ReaderItem.Transition ?: return
        val next = last.to ?: return
        if (s.items.any { it is ReaderItem.Page && it.chapterId == next.id }) return
        val series = s.series ?: return
        if (next.format == ChapterFormat.EPUB) return
        appendJob = viewModelScope.launch {
            _state.update { it.copy(loadingNext = true) }
            runCatching { pagesFor(series, next) }
                .onSuccess { pages ->
                    _state.update {
                        it.copy(items = it.items + pages + transitionAfter(next, it.chapters), loadingNext = false)
                    }
                }
                .onFailure { _state.update { it.copy(loadingNext = false) } }
        }
    }

    private suspend fun save(item: ReaderItem) {
        val chapter = db.chapterDao().get(item.chapterId) ?: return
        val (pagesRead, completed) = when (item) {
            is ReaderItem.Page -> (item.index + 1) to (item.index + 1 >= item.total)
            is ReaderItem.Transition -> (chapter.pageCount ?: chapter.lastPageRead) to true
        }
        if (saved[chapter.id] == pagesRead) return
        // Nunca retroceder un capítulo ya leído al volver a hojearlo.
        if (chapter.isRead && !completed) return
        saved[chapter.id] = pagesRead
        progress.save(chapter, pagesRead, completed)
    }

    fun setMode(mode: ReadingMode) {
        _state.update { it.copy(mode = mode) }
        viewModelScope.launch { seriesRepository.setReadingMode(seriesId, mode) }
    }

    /** Usa la página como portada de la serie. */
    suspend fun setCover(bitmap: android.graphics.Bitmap) = covers.set(seriesId, bitmap)

    fun updateSettings(transform: (MangaSettings) -> MangaSettings) {
        val updated = transform(_state.value.settings)
        _state.update { it.copy(settings = updated) }
        viewModelScope.launch { settingsRepository.saveManga(updated) }
    }

    override fun onCleared() {
        // Guarda la posición final aunque el debounce no haya llegado a dispararse.
        val last = position.value ?: return
        appScope.launch { save(last) }
    }

    private companion object {
        const val PRELOAD_THRESHOLD = 5
    }
}
