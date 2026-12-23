package dev.hondana.app.ui.reader

import androidx.lifecycle.SavedStateHandle
import dev.hondana.app.data.ChapterGaps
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
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File

private val profileJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Elemento del lector: una página o la pantalla de transición entre capítulos. */
sealed interface ReaderItem {
    val chapterId: Long

    data class Page(override val chapterId: Long, val index: Int, val total: Int, val ref: PageRef) : ReaderItem

    /** [missing]: capítulos que faltan entre los dos. [skipped]: los que están, pero se pasan por alto porque ya se han leído. */
    data class Transition(override val chapterId: Long, val from: ChapterEntity, val to: ChapterEntity?, val missing: Int = 0, val skipped: Int = 0) : ReaderItem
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
    /** Por qué no se ha podido cargar el capítulo siguiente. */
    val nextError: String? = null,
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
    /** Sobrevive a que Android cierre la app en segundo plano. */
    private val saved: SavedStateHandle,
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

    /** Distinta cada vez que se crea el lector: la posición en pantalla que guarda Android solo vale para la misma. */
    val session: Int = Random.nextInt()

    /** El capítulo por el que se va, que al encadenarlos deja de ser el primero. */
    private var openChapterId: Long
        get() = saved[OPEN_CHAPTER] ?: initialChapterId
        set(value) { saved[OPEN_CHAPTER] = value }

    private val position = MutableStateFlow<ReaderItem?>(null)
    private var appendJob: Job? = null
    /** Por dónde se abrió. Abrir no es leer: hasta que no se pasa de página no se guarda ni se envía nada. */
    private var openedAt: ReaderItem? = null
    private var startedAt: Long = -1
    /** Último progreso guardado por capítulo (páginas y si está terminado), para no repetir escrituras. */
    private val written = HashMap<Long, Pair<Int, Boolean>>()
    private val writing = Mutex()
    private var lastAheadChapterId: Long = -1

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            combine(settingsRepository.manga, db.seriesDao().observe(seriesId)) { global, s ->
                val prof = s?.readerProfile?.let {
                    runCatchingCancellable { profileJson.decodeFromString(SeriesReaderProfile.serializer(), it) }.getOrNull()
                } ?: SeriesReaderProfile()
                Triple(global, prof, s)
            }.collect { (global, prof, s) -> _state.update { it.copy(series = s ?: it.series).with(global, prof) } }
        }
        viewModelScope.launch {
            position.filterNotNull().distinctUntilChanged().debounce(800).collect { save(it) }
        }
    }

    fun retry() = viewModelScope.launch { load() }

    private suspend fun load() {
        _state.update { it.copy(loading = true, message = null, missingLocalFile = false) }
        seriesRepository.catchUp(seriesId)
        val global = settingsRepository.manga.first()
        val series = db.seriesDao().get(seriesId)
        val chapters = db.chapterDao().forSeries(seriesId)
        val chapter = chapters.firstOrNull { it.id == openChapterId }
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
                mode = series.effectiveReadingMode(global.defaultMode),
            ).with(global, prof)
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
                val items = pages + transitionAfter(chapter, chapters, _state.value.settings.skipReadChapters)
                val resume = if (chapter.isRead || chapter.lastPageRead <= 0) 0 else chapter.lastPageRead - 1
                val start = resume.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                openedAt = items.getOrNull(start)
                startedAt = chapter.id
                _state.update { it.copy(loading = false, items = items, startIndex = start, currentIndex = start) }
                triggerDownloadAhead(chapter.id)
            }
            .onFailure { e -> _state.update { it.copy(loading = false, message = "No se pudo cargar el capítulo: ${e.userMessage()}") } }
    }

    fun relinkLocalFile(uri: Uri) = viewModelScope.launch {
        runCatchingCancellable { local.relink(openChapterId, uri) }
            .onSuccess { load() }
            .onFailure { e -> _state.update { it.copy(message = e.userMessage("No se pudo vincular el archivo")) } }
    }

    private suspend fun pagesFor(series: SeriesEntity, chapter: ChapterEntity): List<ReaderItem.Page> {
        // Un PDF del móvil se dibuja página a página con PdfPageFetcher. Los de Kavita no llegan aquí: los da ya convertidos en imágenes.
        val pdf = chapter.downloadedPath?.let(::File)?.takeIf { chapter.format == ChapterFormat.PDF && it.isFile }
        if (pdf != null) {
            val count = chapter.pageCount?.takeIf { it > 0 } ?: dev.hondana.app.data.PdfPageFetcher.pageCount(pdf).also {
                if (it > 0) db.chapterDao().setPageCountIfUnknown(chapter.id, it)
            }
            val encoded = Uri.encode(pdf.absolutePath)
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
        // Un archivo estropeado en el servidor. Sin páginas no hay nada que leer, así que tampoco se da por leído.
        if (refs.isEmpty()) error("«${chapter.title}» no tiene páginas en el servidor")
        db.chapterDao().setPageCountIfUnknown(chapter.id, refs.size)
        return refs.mapIndexed { i, ref -> ReaderItem.Page(chapter.id, i, refs.size, ref) }
    }

    private fun transitionAfter(chapter: ChapterEntity, chapters: List<ChapterEntity>, skipRead: Boolean): ReaderItem.Transition {
        val after = chapters.dropWhile { it.id != chapter.id }.drop(1)
        val skipped = if (skipRead) after.takeWhile { it.isRead } else emptyList()
        val next = after.getOrNull(skipped.size)
        // De uno en uno, para no dar por perdidos los que se saltan.
        val missing = if (next == null) 0 else (listOf(chapter) + skipped + next).zipWithNext(ChapterGaps::missingBetween).sum()
        return ReaderItem.Transition(chapter.id, chapter, next, missing, skipped.size)
    }

    /** Aplica los ajustes. Al cambiar «Saltar capítulos leídos» se vuelve a mirar cuál es el siguiente. */
    private fun ReaderUi.with(global: MangaSettings, profile: SeriesReaderProfile): ReaderUi {
        val merged = global.mergedWith(profile)
        val last = items.lastOrNull()
        val next = if (merged.skipReadChapters == settings.skipReadChapters || last !is ReaderItem.Transition) items
        else items.dropLast(1) + transitionAfter(last.from, chapters, merged.skipReadChapters)
        return copy(globalSettings = global, profile = profile, settings = merged, items = next)
    }

    /** Lo llama la UI cada vez que cambia el elemento visible. */
    fun onPosition(index: Int) {
        val s = _state.value
        val item = s.items.getOrNull(index) ?: return
        _state.update { it.copy(currentIndex = index) }
        position.value = item
        if (openChapterId != item.chapterId) openChapterId = item.chapterId
        triggerDownloadAhead(item.chapterId)
        if (item is ReaderItem.Transition) viewModelScope.launch { save(item) }
        if (s.items.size - index <= PRELOAD_THRESHOLD) appendNextChapter()
    }

    /** En vertical, ya se ve el final de la última página: el elemento [index] es la pantalla que le sigue. */
    fun onEndSeen(index: Int) {
        val end = _state.value.items.getOrNull(index) as? ReaderItem.Transition ?: return
        viewModelScope.launch { save(end) }
    }

    private fun triggerDownloadAhead(chapterId: Long) {
        if (chapterId == lastAheadChapterId) return
        lastAheadChapterId = chapterId
        viewModelScope.launch { downloads.downloadAhead(seriesId, chapterId) }
    }

    fun appendNextChapter() {
        if (appendJob?.isActive == true) return
        val s = _state.value
        val to = (s.items.lastOrNull() as? ReaderItem.Transition)?.to ?: return
        val series = s.series ?: return
        if (to.format == ChapterFormat.EPUB) {
            _state.update { it.copy(nextError = "El siguiente es un libro: ábrelo desde la ficha de la serie") }
            return
        }
        appendJob = viewModelScope.launch {
            _state.update { it.copy(loadingNext = true, nextError = null) }
            // Se vuelve a mirar: puede haberse descargado mientras se leía el anterior.
            val next = db.chapterDao().get(to.id) ?: to
            runCatchingCancellable { pagesFor(series, next) }
                .onSuccess { pages ->
                    _state.update {
                        val end = it.items.last() as ReaderItem.Transition
                        it.copy(
                            items = it.items.dropLast(1) + end.copy(to = next) + pages + transitionAfter(next, it.chapters, it.settings.skipReadChapters),
                            loadingNext = false,
                        )
                    }
                }
                .onFailure { e -> _state.update { it.copy(loadingNext = false, nextError = e.userMessage()) } }
        }
    }

    /** De uno en uno: si dos se cruzaran, el que leyó antes la base de datos podría deshacer lo del otro. */
    private suspend fun save(item: ReaderItem) = writing.withLock {
        val chapter = db.chapterDao().get(item.chapterId) ?: return@withLock
        val (pagesRead, completed) = when (item) {
            is ReaderItem.Transition -> (chapter.pageCount ?: chapter.lastPageRead) to true
            is ReaderItem.Page -> when {
                item.index + 1 < item.total -> item.index + 1 to false
                _state.value.mode.paged -> item.total to true
                // En vertical la última puede ocupar varias pantallas: hasta ver su final (ver [onEndSeen]) no está leída.
                else -> item.total - 1 to false
            }
        }
        if (pagesRead == 0 && !completed || written[chapter.id] == pagesRead to completed) return@withLock
        if (chapter.isRead && !completed) return@withLock
        if (item == openedAt && !completed) return@withLock
        // Al encadenar con uno que ya iba a medias se empieza por su primera página: hasta pasar de donde iba no se cambia.
        if (!completed && chapter.id != startedAt && chapter.id !in written && pagesRead < chapter.lastPageRead) return@withLock
        openedAt = null
        written[chapter.id] = pagesRead to completed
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
        _state.update { it.with(updatedGlobal, it.profile) }
        viewModelScope.launch { settingsRepository.saveManga(updatedGlobal) }
    }

    override fun onCleared() {
        val last = position.value ?: return
        appScope.launch { save(last) }
    }

    private companion object {
        const val PRELOAD_THRESHOLD = 5
        const val OPEN_CHAPTER = "capitulo"
    }
}
