package dev.hondana.app.ui.reader

import dev.hondana.app.data.imageUrl
import dev.hondana.app.data.ownReadingMode
import dev.hondana.core.model.runCatchingCancellable
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.Covers
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.ProgressRepository
import dev.hondana.app.data.SeriesReaderProfile
import dev.hondana.app.data.SeriesRepository
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SourceManager
import dev.hondana.app.data.effectiveReadingMode
import dev.hondana.app.data.toModel
import dev.hondana.app.data.userMessage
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File

private val profileJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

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
    val missingLocalFile: Boolean = false,
    val globalSettings: MangaSettings = MangaSettings(),
    val profile: SeriesReaderProfile = SeriesReaderProfile(),
    val settings: MangaSettings = MangaSettings(),
) {
    val current: ReaderItem? get() = items.getOrNull(currentIndex)
    val currentChapter: ChapterEntity? get() = current?.let { c -> chapters.firstOrNull { it.id == c.chapterId } }
    val previousChapter: ChapterEntity?
        get() = currentChapter?.let { c ->
            val idx = chapters.indexOfFirst { it.id == c.id }
            if (idx <= 0) null else chapters.subList(0, idx).lastOrNull { !settings.skipReadChapters || !it.isRead } ?: chapters.getOrNull(idx - 1)
        }
    val nextChapter: ChapterEntity?
        get() = currentChapter?.let { c ->
            val idx = chapters.indexOfFirst { it.id == c.id }
            if (idx < 0) null else chapters.drop(idx + 1).firstOrNull { !settings.skipReadChapters || !it.isRead } ?: chapters.getOrNull(idx + 1)
        }

    /** Rango de índices de [items] que ocupan las páginas del capítulo actual. */
    fun pageRange(chapterId: Long): IntRange {
        val first = items.indexOfFirst { it is ReaderItem.Page && it.chapterId == chapterId }
        val last = items.indexOfLast { it is ReaderItem.Page && it.chapterId == chapterId }
        return if (first < 0) IntRange.EMPTY else first..last
    }
}

/**
 * Lector de imágenes y PDFs. Los capítulos se encadenan con pantalla de transición y precarga.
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
    private val downloads: DownloadRepository,
    private val local: LocalLibrary,
) : ViewModel() {

    private val _state = MutableStateFlow(ReaderUi())
    val state: StateFlow<ReaderUi> = _state

    private val position = MutableStateFlow<ReaderItem?>(null)
    private var appendJob: Job? = null
    /** Último progreso guardado por capítulo, para no repetir escrituras. */
    private val saved = HashMap<Long, Int>()
    private var lastAheadChapterId: Long = -1

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            combine(settingsRepository.manga, db.seriesDao().observe(seriesId)) { global, s ->
                val prof = s?.readerProfile?.let {
                    runCatchingCancellable { profileJson.decodeFromString(SeriesReaderProfile.serializer(), it) }.getOrNull()
                } ?: SeriesReaderProfile()
                Triple(global, prof, s)
            }.collect { (global, prof, s) ->
                _state.update {
                    it.copy(
                        series = s ?: it.series,
                        globalSettings = global,
                        profile = prof,
                        settings = global.mergedWith(prof),
                    )
                }
            }
        }
        viewModelScope.launch {
            position.filterNotNull().distinctUntilChanged().debounce(800).collect { save(it) }
        }
    }

    private suspend fun load() {
        _state.update { it.copy(loading = true, message = null, missingLocalFile = false) }
        val series = db.seriesDao().get(seriesId)
        val chapters = db.chapterDao().forSeries(seriesId)
        val chapter = chapters.firstOrNull { it.id == initialChapterId }
        if (series == null || chapter == null) {
            _state.update { it.copy(loading = false, message = "Capítulo no encontrado") }
            return
        }
        val prof = series.readerProfile?.let {
            runCatchingCancellable { profileJson.decodeFromString(SeriesReaderProfile.serializer(), it) }.getOrNull()
        } ?: SeriesReaderProfile()
        _state.update {
            it.copy(
                series = series,
                chapters = chapters,
                mode = series.effectiveReadingMode(it.globalSettings.defaultMode),
                profile = prof,
                settings = it.globalSettings.mergedWith(prof),
            )
        }
        if (chapter.format == ChapterFormat.EPUB) {
            _state.update { it.copy(loading = false, message = "Este volumen es un EPUB: ábrelo desde la ficha de la serie.") }
            return
        }
        if (chapter.sourceId == LocalLibrary.SOURCE_ID && chapter.downloadedPath?.let { File(it).exists() } != true) {
            _state.update {
                it.copy(
                    loading = false,
                    missingLocalFile = true,
                    message = "El archivo local no se encuentra en el móvil.",
                )
            }
            return
        }
        runCatchingCancellable { pagesFor(series, chapter) }
            .onSuccess { pages ->
                val items = pages + transitionAfter(chapter, chapters)
                val resume = if (chapter.isRead || chapter.lastPageRead <= 0) 0 else chapter.lastPageRead - 1
                val start = resume.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                _state.update { it.copy(loading = false, items = items, startIndex = start, currentIndex = start) }
                triggerDownloadAhead(chapter.id)
            }
            .onFailure { e -> _state.update { it.copy(loading = false, message = "No se pudo cargar el capítulo: ${e.userMessage()}") } }
    }

    fun relinkLocalFile(uri: Uri) = viewModelScope.launch {
        runCatchingCancellable { local.relink(initialChapterId, uri) }
            .onSuccess { load() }
            .onFailure { e -> _state.update { it.copy(message = e.userMessage("No se pudo vincular el archivo")) } }
    }

    private suspend fun pagesFor(series: SeriesEntity, chapter: ChapterEntity): List<ReaderItem.Page> {
        // PDF local: se renderiza página a página con PdfPageFetcher nativo.
        if (chapter.format == ChapterFormat.PDF) {
            val path = chapter.downloadedPath ?: error("Archivo PDF no disponible")
            val file = File(path)
            if (!file.exists()) error("El archivo PDF no existe")
            val count = chapter.pageCount?.takeIf { it > 0 } ?: dev.hondana.app.data.PdfPageFetcher.pageCount(file).also {
                if (it > 0) db.chapterDao().setPageCountIfUnknown(chapter.id, it)
            }
            val encoded = Uri.encode(file.absolutePath)
            return (0 until count).map { i ->
                ReaderItem.Page(chapter.id, i, count, PageRef(i, "hondana-pdf://$encoded?page=$i"))
            }
        }
        // Descargado: se lee del móvil, sin red ni servidor.
        val localPages = chapter.downloadedPath?.let { DownloadRepository.localPages(File(it)) }.orEmpty()
        if (localPages.isNotEmpty()) {
            return localPages.mapIndexed { i, file -> ReaderItem.Page(chapter.id, i, localPages.size, PageRef(i, file.imageUrl())) }
        }
        val source = sources.await(series.sourceId) ?: error("Fuente ${series.sourceId} no configurada")
        val refs = source.getPages(chapter.toModel(series))
        if (refs.isNotEmpty()) db.chapterDao().setPageCountIfUnknown(chapter.id, refs.size)
        return refs.mapIndexed { i, ref -> ReaderItem.Page(chapter.id, i, refs.size, ref) }
    }

    private fun transitionAfter(chapter: ChapterEntity, chapters: List<ChapterEntity>): ReaderItem.Transition {
        val idx = chapters.indexOfFirst { it.id == chapter.id }
        val skipRead = _state.value.settings.skipReadChapters
        val next = if (idx < 0) null else chapters.drop(idx + 1).firstOrNull { !skipRead || !it.isRead }
        return ReaderItem.Transition(chapter.id, chapter, next)
    }

    /** Lo llama la UI cada vez que cambia el elemento visible. */
    fun onPosition(index: Int) {
        val s = _state.value
        val item = s.items.getOrNull(index) ?: return
        _state.update { it.copy(currentIndex = index) }
        position.value = item
        triggerDownloadAhead(item.chapterId)
        if (item is ReaderItem.Transition) viewModelScope.launch { save(item) }
        if (s.items.size - index <= PRELOAD_THRESHOLD) appendNextChapter()
    }

    private fun triggerDownloadAhead(chapterId: Long) {
        if (chapterId == lastAheadChapterId) return
        lastAheadChapterId = chapterId
        viewModelScope.launch { downloads.downloadAhead(seriesId, chapterId) }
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
            runCatchingCancellable { pagesFor(series, next) }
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
        if (chapter.isRead && !completed) return
        saved[chapter.id] = pagesRead
        progress.save(chapter, pagesRead, completed)
    }

    fun toggleCurrentBookmark() = viewModelScope.launch {
        val ch = _state.value.currentChapter ?: return@launch
        val next = !ch.bookmarked
        db.chapterDao().setBookmarked(listOf(ch.id), next)
        _state.update { state ->
            state.copy(chapters = state.chapters.map { if (it.id == ch.id) it.copy(bookmarked = next) else it })
        }
    }

    fun setMode(mode: ReadingMode) {
        val state = _state.updateAndGet { it.copy(mode = mode) }
        val own = state.series?.ownReadingMode(mode, state.globalSettings.defaultMode)
        viewModelScope.launch { seriesRepository.setReadingMode(seriesId, own) }
    }

    fun setSeriesProfile(transform: (SeriesReaderProfile) -> SeriesReaderProfile) = viewModelScope.launch {
        val updated = transform(_state.value.profile)
        db.seriesDao().setReaderProfile(seriesId, profileJson.encodeToString(SeriesReaderProfile.serializer(), updated))
    }

    /** Usa la página como portada de la serie. */
    suspend fun setCover(bitmap: Bitmap) = covers.set(seriesId, bitmap)

    fun updateSettings(transform: (MangaSettings) -> MangaSettings) {
        val updatedGlobal = transform(_state.value.globalSettings)
        _state.update { it.copy(globalSettings = updatedGlobal, settings = updatedGlobal.mergedWith(it.profile)) }
        viewModelScope.launch { settingsRepository.saveManga(updatedGlobal) }
    }

    override fun onCleared() {
        val last = position.value ?: return
        appScope.launch { save(last) }
    }

    private companion object {
        const val PRELOAD_THRESHOLD = 5
    }
}
