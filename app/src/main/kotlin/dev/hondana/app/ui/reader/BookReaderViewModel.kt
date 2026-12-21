package dev.hondana.app.ui.reader

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.BookProgress
import dev.hondana.app.data.userMessage
import dev.hondana.app.data.BookRepository
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.ProgressRepository
import dev.hondana.app.data.SettingsRepository
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

data class BookUi(
    val loading: Boolean = true,
    val status: String = "Preparando el libro…",
    val error: String? = null,
    val series: SeriesEntity? = null,
    val chapter: ChapterEntity? = null,
    val next: ChapterEntity? = null,
    val previous: ChapterEntity? = null,
    val publication: Publication? = null,
    val initialLocator: Locator? = null,
    val settings: BookSettings = BookSettings(),
    /** Avance total en el volumen, de 0 a 1. */
    val progression: Double = 0.0,
    /** Título de la sección que se está leyendo (del índice del libro). */
    val sectionTitle: String? = null,
    val finished: Boolean = false,
    /** Lectura en voz alta en curso, o null. */
    val speech: SpeechUi? = null,
    val message: String? = null,
)

/**
 * Lector de novela ligera: descarga el EPUB del servidor, lo abre con Readium y guarda el progreso.
 * La posición exacta (Locator) se guarda en el móvil; al servidor se envía la página equivalente de Kavita.
 */
@OptIn(FlowPreview::class)
class BookReaderViewModel(
    private val seriesId: Long,
    private val chapterId: Long,
    private val db: HondanaDatabase,
    private val books: BookRepository,
    private val progress: ProgressRepository,
    private val settings: SettingsRepository,
    private val appScope: CoroutineScope,
    app: Application,
) : ViewModel() {

    private val _state = MutableStateFlow(BookUi())
    val state: StateFlow<BookUi> = _state

    var navigatorFactory: EpubNavigatorFactory? = null
        private set

    private val locator = MutableStateFlow<Locator?>(null)
    /** Último progreso enviado al servidor, para no repetir escrituras. */
    private var sent: Pair<Int, Boolean>? = null

    private val speech = BookSpeech(app, viewModelScope)
    /** Frase que se está leyendo en voz alta, para resaltarla y seguirla. */
    val speechUtterance: StateFlow<Locator?> = speech.utterance

    init {
        viewModelScope.launch { speech.ui.collect { s -> _state.update { it.copy(speech = s) } } }
        viewModelScope.launch { settings.book.collect { s -> _state.update { it.copy(settings = s) } } }
        viewModelScope.launch { locator.filterNotNull().debounce(1_000).collect { save(it) } }
        load()
    }

    fun retry(redownload: Boolean = false) {
        if (redownload) _state.value.chapter?.let(books::evict)
        _state.update { it.copy(loading = true, error = null) }
        load()
    }

    private fun load() = viewModelScope.launch {
        val series = db.seriesDao().get(seriesId)
        val chapters = db.chapterDao().forSeries(seriesId)
        val index = chapters.indexOfFirst { it.id == chapterId }
        val chapter = chapters.getOrNull(index)
        if (series == null || chapter == null) {
            _state.update { it.copy(loading = false, error = "Volumen no encontrado") }
            return@launch
        }
        _state.update {
            it.copy(
                series = series,
                chapter = chapter,
                previous = chapters.getOrNull(index - 1),
                next = chapters.getOrNull(index + 1),
                status = if (books.cachedFile(chapter).exists()) "Abriendo el libro…" else "Descargando el volumen…",
            )
        }
        runCatching {
            val file = books.file(series, chapter)
            _state.update { it.copy(status = "Abriendo el libro…") }
            books.open(file)
        }.onSuccess { publication ->
            navigatorFactory = EpubNavigatorFactory(publication)
            _state.update {
                it.copy(loading = false, publication = publication, initialLocator = resumeLocator(publication, chapter))
            }
        }.onFailure { e ->
            _state.update { it.copy(loading = false, error = e.userMessage("No se pudo abrir el libro")) }
        }
    }

    private fun resumeLocator(publication: Publication, chapter: ChapterEntity): Locator? {
        val size = publication.readingOrder.size
        val local = chapter.locator?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
        val localIndex = local?.let { publication.readingOrderIndex(it) }
        val serverIndex = BookProgress.toReadingOrderIndex(chapter.lastPageRead, size, chapter.pageCount)
        return when (val r = BookProgress.resume(localIndex, serverIndex, chapter.isRead)) {
            BookProgress.Resume.Local -> local
            BookProgress.Resume.Start -> null
            is BookProgress.Resume.ServerResource ->
                publication.readingOrder.getOrNull(r.index)?.let(publication::locatorFromLink)
        }
    }

    /** Lo llama la pantalla cada vez que cambia la posición visible. */
    fun onLocator(value: Locator) {
        val publication = _state.value.publication ?: return
        val title = value.title ?: publication.tableOfContents.titleFor(value)
        val total = value.locations.totalProgression ?: _state.value.progression
        _state.update {
            it.copy(
                progression = total,
                sectionTitle = title ?: it.sectionTitle,
                finished = it.finished || BookProgress.isCompleted(total),
            )
        }
        locator.value = value
    }

    /** Se intentó pasar de página en la última: el volumen está terminado. */
    fun onReachedEnd() {
        _state.update { it.copy(finished = true) }
        locator.value?.let { viewModelScope.launch { save(it, forceCompleted = true) } }
    }

    fun updateSettings(transform: (BookSettings) -> BookSettings) {
        val updated = transform(_state.value.settings)
        _state.update { it.copy(settings = updated) }
        viewModelScope.launch { settings.saveBook(updated) }
    }

    /** Empieza a leer en voz alta desde [from] (lo primero visible en pantalla). */
    fun startSpeech(from: Locator?) = viewModelScope.launch {
        val publication = _state.value.publication ?: return@launch
        speech.start(publication, from ?: locator.value, _state.value.settings.ttsSpeed)?.let { error ->
            _state.update { it.copy(message = error) }
        }
    }

    fun toggleSpeech() = speech.toggle()
    fun previousSentence() = speech.previous()
    fun nextSentence() = speech.next()
    fun stopSpeech() = speech.stop()

    fun cycleSpeechSpeed() {
        val speed = BookSpeech.nextSpeed(_state.value.speech?.speed ?: _state.value.settings.ttsSpeed)
        speech.setSpeed(speed)
        updateSettings { it.copy(ttsSpeed = speed) }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private suspend fun save(value: Locator, forceCompleted: Boolean = false) {
        val publication = _state.value.publication ?: return
        val chapter = db.chapterDao().get(chapterId) ?: return
        db.chapterDao().updateLocator(chapter.id, value.toJSON().toString())

        val size = publication.readingOrder.size
        val index = publication.readingOrderIndex(value) ?: return
        val completed = forceCompleted || BookProgress.isCompleted(value.locations.totalProgression)
        val page = if (completed) chapter.pageCount ?: size else BookProgress.toServerPage(index, size, chapter.pageCount)
        // Nunca retroceder en el servidor un volumen ya leído al volver a hojearlo.
        if (chapter.isRead && !completed) return
        if (sent == page to completed) return
        sent = page to completed
        progress.save(chapter, page, completed)
    }

    override fun onCleared() {
        speech.stop()
        val last = locator.value
        val publication = _state.value.publication
        appScope.launch {
            if (last != null) save(last)
            publication?.close()
        }
    }
}

private fun Publication.readingOrderIndex(locator: Locator): Int? =
    readingOrder.indexOfFirst { it.url().removeFragment() == locator.href.removeFragment() }.takeIf { it >= 0 }

/** Título de la entrada del índice que apunta al recurso del [locator]. */
private fun List<org.readium.r2.shared.publication.Link>.titleFor(locator: Locator): String? {
    for (link in this) {
        if (link.url().removeFragment() == locator.href.removeFragment()) return link.title
        link.children.titleFor(locator)?.let { return it }
    }
    return null
}
