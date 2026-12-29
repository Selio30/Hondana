package dev.hondana.app.ui.reader

import android.graphics.Typeface
import dev.hondana.app.data.SeriesRepository
import dev.hondana.core.model.runCatchingCancellable
import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.BookProgress
import dev.hondana.app.data.BookRepository
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.NaturalVoices
import dev.hondana.app.data.ProgressRepository
import dev.hondana.app.data.Quotes
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.VoicesState
import dev.hondana.app.data.userMessage
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.publication.services.search.search
import java.io.File

/** Datos de la pantalla de fin de volumen. */
data class VolumeEndUi(
    val volumesRead: Int,
    val volumesTotal: Int,
    /** Tiempo de lectura acumulado en la serie, en minutos. */
    val seriesMinutes: Long,
    val quotes: Int,
    val bookmarks: Int,
    /** Nombres de los trackers vinculados a los que se enviará el progreso. */
    val trackers: List<String>,
)

data class BookUi(
    val loading: Boolean = true,
    val status: String = "Preparando el libro…",
    val error: String? = null,
    val missingLocalFile: Boolean = false,
    val series: SeriesEntity? = null,
    val chapter: ChapterEntity? = null,
    val next: ChapterEntity? = null,
    val previous: ChapterEntity? = null,
    val publication: Publication? = null,
    val initialLocator: Locator? = null,
    val settings: BookSettings = BookSettings(),
    /** Avance total en el volumen, de 0 a 1. */
    val progression: Double = 0.0,
    val currentPage: Int? = null,
    val totalPages: Int? = null,
    /** Marcas de capítulo en el deslizador (posiciones 0..1). */
    val chapterMarks: List<Float> = emptyList(),
    /** Ilustraciones extraídas del EPUB. */
    val illustrations: List<Link> = emptyList(),
    /** Título de la sección que se está leyendo (del índice del libro). */
    val sectionTitle: String? = null,
    /** Se ha pasado de la última página y se sigue en ella. */
    val finished: Boolean = false,
    /** Se ha retrocedido desde la primera página: se enseña cuál es el volumen anterior. */
    val offersPrevious: Boolean = false,
    /** Resumen de fin de volumen, o null si no se muestra. */
    val volumeEnd: VolumeEndUi? = null,
    /** Se puede volver a la página desde la que se saltó, o null. */
    val returnTo: ReturnUi? = null,
    /** Lectura en voz alta en curso, o null. */
    val speech: SpeechUi? = null,
    val message: String? = null,
) {
    /** Minutos aproximados restantes (~1.2 min por posición de Readium). */
    val remainingMinutes: Int?
        get() = if (totalPages != null && currentPage != null && totalPages > 0) {
            ((totalPages - currentPage).coerceAtLeast(0) * 1.1).toInt().coerceAtLeast(1)
        } else null
}

/** Página a la que se puede volver tras un salto. */
data class ReturnUi(
    /** Número de página, si el libro lo da. */
    val page: Int?,
    /** El botón «Atrás» del móvil también vuelve (enlace recién seguido). */
    val byBackKey: Boolean,
)

@OptIn(FlowPreview::class)
data class SearchUi(
    val query: String = "",
    val running: Boolean = false,
    val results: List<Locator> = emptyList(),
    val error: String? = null,
)

fun AnnotationEntity.toLocator(): Locator? = runCatchingCancellable { Locator.fromJSON(JSONObject(locator)) }.getOrNull()

private const val MAX_RESULTS = 300

class BookReaderViewModel(
    private val seriesId: Long,
    private val chapterId: Long,
    /** Cita o marcador por el que se abre el libro; 0 = donde se dejó. */
    private val annotationId: Long,
    /** Hacia dónde se iba al llegar desde otro volumen: 1, adelante, y también para volver a leerlo; -1, atrás. 0 si se ha abierto directamente. */
    private val direction: Int,
    private val db: HondanaDatabase,
    private val seriesRepository: SeriesRepository,
    private val books: BookRepository,
    private val progress: ProgressRepository,
    private val settings: SettingsRepository,
    private val local: LocalLibrary,
    private val downloads: DownloadRepository,
    /** Las voces naturales de la lectura en voz alta, que se bajan aparte. */
    val naturalVoices: NaturalVoices,
    private val appScope: CoroutineScope,
    private val app: Application,
) : ViewModel() {

    private val _state = MutableStateFlow(BookUi())
    val state: StateFlow<BookUi> = _state

    var navigatorFactory: EpubNavigatorFactory? = null
        private set

    private val locator = MutableStateFlow<Locator?>(null)
    private var sent: Pair<Int, Boolean>? = null
    /** Por dónde se abrió. Abrir no es leer: hasta que no se pasa de ahí no se envía nada, o se pisaría lo leído en otro sitio. */
    private var openedAt: Locator? = null
    private val jumps = JumpHistory<Locator>()

    /** Dónde está el final, mientras se siga en él. */
    private var endPlace: Locator? = null

    /** La página que se ve, con sus primeras palabras. */
    private var shown: Locator? = null

    /** Por dónde se va, con las primeras palabras de la página si ya se saben: la encuentran aunque el libro se reparta de otra forma. */
    val readingPlace: Locator? get() = locator.value?.let(::withWords)

    private fun withWords(value: Locator) = value.takeIf { it.text.highlight != null } ?: shown?.takeIf { it.isSamePlace(value) } ?: value

    fun onPlace(value: Locator) { shown = value }

    /** Las últimas palabras por las que se iba, aunque la página ya sea otra: recién girado el móvil se sigue leyendo por ellas. */
    val lastPlace: Locator? get() = shown

    /** Página que se ve (desde 0), las que tiene su archivo y cuál es, si se lee por páginas. */
    private var pageInResource: Triple<Int, Int, Url>? = null

    private val speech = BookSpeech(app, viewModelScope, naturalVoices, onNotice = { notice -> _state.update { it.copy(message = notice) } }, onEnd = ::onReachedEnd)
    val speechUtterance: StateFlow<Locator?> = speech.utterance

    init {
        viewModelScope.launch { speech.ui.collect { s -> _state.update { it.copy(speech = s) } } }
        viewModelScope.launch { settings.book.collect { s -> _state.update { it.copy(settings = s) } } }
        viewModelScope.launch { locator.filterNotNull().debounce(1_000).collect { save(it) } }
        // Con la pantalla apagada la página no se mueve: por dónde se va lo dice la voz.
        viewModelScope.launch { speech.utterance.filterNotNull().sample(SPOKEN_SAVE_MS).collect { save(it) } }
        // Recién bajadas, se ponen a leer: para eso se han pedido.
        viewModelScope.launch {
            var before = naturalVoices.state.value
            naturalVoices.state.collect { now ->
                val language = _state.value.publication?.let(::speechLanguage)
                if (before is VoicesState.Downloading && now == VoicesState.Ready && language != null) speech.setVoice(_state.value.settings.withNaturalVoices().voiceFor(language, natural = true), play = false)
                before = now
            }
        }
        load()
    }

    /** [redownload]: el archivo está estropeado, así que se borra también lo descargado, o se volvería a abrir lo mismo. */
    fun retry(redownload: Boolean = false) = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null, missingLocalFile = false) }
        val chapter = _state.value.chapter
        if (redownload && chapter != null && chapter.sourceId != LocalLibrary.SOURCE_ID) {
            books.evict(chapter)
            downloads.delete(listOf(chapter))
        }
        load()
    }

    fun relinkLocalFile(uri: Uri) = viewModelScope.launch {
        runCatchingCancellable { local.relink(chapterId, uri) }
            .onSuccess { retry() }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage("No se pudo vincular el archivo")) } }
    }

    private fun load() = viewModelScope.launch {
        seriesRepository.catchUp(seriesId)
        val series = db.seriesDao().get(seriesId)
        val chapters = db.chapterDao().alongside(seriesId, chapterId)
        val index = chapters.indexOfFirst { it.id == chapterId }
        val chapter = chapters.getOrNull(index)
        if (series == null || chapter == null) {
            _state.update { it.copy(loading = false, error = "Volumen no encontrado") }
            return@launch
        }
        if (chapter.sourceId == LocalLibrary.SOURCE_ID && chapter.downloadedPath?.let { File(it).exists() } != true) {
            _state.update {
                it.copy(
                    loading = false,
                    series = series,
                    chapter = chapter,
                    missingLocalFile = true,
                    error = "El archivo local no está disponible en el móvil.",
                )
            }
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
        runCatchingCancellable {
            val file = books.file(series, chapter)
            _state.update { it.copy(status = "Abriendo el libro…") }
            books.open(file)
        }.onSuccess { publication ->
            navigatorFactory = EpubNavigatorFactory(publication)
            val positions = runCatchingCancellable { publication.positions() }.getOrDefault(emptyList())
            val totalPos = positions.size.takeIf { it > 0 }
            // Uno ya leído se queda por el final: al llegar a él pasando página, o al volver a leerlo, se empieza otra vez.
            val saved = resumeLocator(publication, chapter)?.takeUnless {
                direction > 0 && chapter.isRead && BookProgress.isCompleted(it.locations.totalProgression, it.locations.position, totalPos)
            }
            val quote = annotationId.takeIf { it > 0 }?.let { db.annotationDao().get(it) }?.toLocator()
            val end = if (direction < 0) publication.lastPlace() else null
            jumps.clear()
            if (quote != null) jumps.jump(saved?.let(::place), JumpKind.QUOTE, quote.href.chapter(), now())
            // También es echar un vistazo. Si se había dejado a medias, se puede volver a donde se iba.
            else if (end != null) jumps.jump(saved?.takeUnless { chapter.isRead }?.let(::place), JumpKind.QUOTE, end.href.chapter(), now())
            val initLoc = quote ?: end ?: saved
            val marks = computeChapterMarks(publication, positions)
            val images = extractIllustrations(publication)
            _state.update {
                it.copy(
                    loading = false,
                    publication = publication,
                    initialLocator = initLoc,
                    totalPages = totalPos,
                    chapterMarks = marks,
                    illustrations = images,
                )
            }
            downloads.downloadAhead(seriesId, chapterId)
        }.onFailure { e ->
            _state.update { it.copy(loading = false, error = e.userMessage("No se pudo abrir el libro")) }
        }
    }

    private fun computeChapterMarks(publication: Publication, positions: List<Locator>): List<Float> {
        if (positions.isEmpty()) return emptyList()
        val tocHrefs = publication.tableOfContents.flatMap { listOf(it) + it.children }
            .map { it.url().removeFragment().toString() }
            .distinct()
        if (tocHrefs.isEmpty()) return emptyList()
        val firstByHref = HashMap<String, Float>()
        for (pos in positions) {
            val href = pos.href.removeFragment().toString()
            val prog = pos.locations.totalProgression?.toFloat() ?: continue
            if (href !in firstByHref) firstByHref[href] = prog
        }
        return tocHrefs.mapNotNull { firstByHref[it] }.filter { it > 0.01f && it < 0.99f }.sorted()
    }

    private fun extractIllustrations(publication: Publication): List<Link> {
        val all = (publication.resources + publication.readingOrder).distinctBy { it.href.toString() }
        return all.filter { link ->
            val type = link.mediaType?.toString().orEmpty().lowercase()
            val path = link.href.toString().lowercase()
            val isImg = type.startsWith("image/") && "svg" !in type || path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") || path.endsWith(".webp")
            isImg && !path.contains("icon") && !path.contains("thumb")
        }
    }

    /** Importa una fuente .ttf / .otf del usuario para el lector EPUB. */
    fun importCustomFont(uri: Uri) = viewModelScope.launch {
        val result = runCatchingCancellable {
            withContext(Dispatchers.IO) {
                // Con otro nombre cada vez: si no, el lector seguiría enseñando la anterior.
                val dest = File(books.fontsDir, "propia-${System.currentTimeMillis()}.ttf")
                app.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                } ?: error("No se pudo leer la fuente")
                if (runCatching { Typeface.Builder(dest).build() }.getOrNull() == null) {
                    dest.delete()
                    error("Ese archivo no es una fuente")
                }
                books.fontsDir.listFiles().orEmpty().filter { it != dest }.forEach { it.delete() }
                val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }?.substringBeforeLast('.') ?: "Personalizada"
                dest.absolutePath to name
            }
        }
        result.onSuccess { (path, name) ->
            updateSettings {
                it.copy(
                    font = dev.hondana.app.data.BookFont.CUSTOM,
                    customFontPath = path,
                    customFontName = name,
                )
            }
            _state.update { it.copy(message = "Fuente «$name» cargada") }
        }.onFailure { e ->
            _state.update { it.copy(message = e.userMessage("No se pudo importar la fuente")) }
        }
    }

    private fun resumeLocator(publication: Publication, chapter: ChapterEntity): Locator? {
        val size = publication.readingOrder.size
        val localLoc = chapter.locator?.let { runCatchingCancellable { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
        val localIndex = localLoc?.let { publication.readingOrderIndex(it) }
        val serverIndex = BookProgress.toReadingOrderIndex(chapter.lastPageRead, size, chapter.pageCount)
        return when (val r = BookProgress.resume(localIndex, serverIndex, chapter.isRead)) {
            BookProgress.Resume.Local -> localLoc
            BookProgress.Resume.Start -> null
            is BookProgress.Resume.ServerResource ->
                publication.readingOrder.getOrNull(r.index)?.let(publication::locatorFromLink)
        }
    }

    // ---- Volver tras un salto ----

    private fun now() = SystemClock.elapsedRealtime()

    private fun place(l: Locator) = Place(
        chapter = l.href.chapter(),
        // Con desplazamiento continuo no hay páginas: cuenta la posición (unas 1000 letras).
        offset = l.locations.position?.toDouble()?.takeIf { _state.value.settings.scroll } ?: l.locations.progression ?: 0.0,
        value = l,
    )

    private fun returnUi() = jumps.origin?.let { ReturnUi(it.locations.position, jumps.undoneByBackKey) }

    /** Antes de ir a otra parte del libro ([to]): recuerda la página actual para poder volver. */
    internal fun beforeJump(kind: JumpKind, to: Url) {
        val here = readingPlace ?: return
        // A partir de aquí el punto de lectura no se mueve: se guarda ya, sin esperar al retardo normal.
        if (kind == JumpKind.LINK) viewModelScope.launch { save(here) }
        jumps.jump(place(here), kind, to.chapter(), now())
        _state.update { it.copy(returnTo = returnUi()) }
    }

    /** Deshace el último salto: devuelve la página a la que tiene que ir el lector. */
    fun returnFromJump(): Locator? {
        val to = jumps.back(now()) ?: return null
        // Desde ya, para que no llegue a guardarse la página de la nota mientras carga la otra.
        locator.value = to
        _state.update { it.copy(returnTo = returnUi()) }
        return to
    }

    /** Se sigue leyendo aquí: se quita el botón y el punto de lectura pasa a ser este. */
    fun stayHere() {
        jumps.clear()
        _state.update { it.copy(returnTo = null) }
        viewModelScope.launch { locator.value?.let { save(it) } }
    }

    fun onLocator(value: Locator) {
        val publication = _state.value.publication ?: return
        if (locator.value == null) openedAt = value
        jumps.onMove(place(value), now())
        val title = value.title ?: publication.sectionAt(value)?.title
        val total = value.locations.totalProgression ?: _state.value.progression
        val page = value.locations.position ?: _state.value.totalPages?.let { (total * it).toInt().coerceIn(1, it) }
        if (endPlace?.isSamePlace(value) == false) endPlace = null // se ha vuelto atrás
        val moved = locator.value?.isSamePlace(value) == false
        _state.update {
            it.copy(
                // En la última posición ya no queda nada por delante, aunque empiece en el 98 %.
                progression = if (BookProgress.isCompleted(total, value.locations.position, it.totalPages)) 1.0 else total,
                currentPage = page ?: it.currentPage,
                sectionTitle = title,
                finished = endPlace != null,
                offersPrevious = it.offersPrevious && !moved,
                returnTo = returnUi(),
            )
        }
        locator.value = value
    }

    /** Página [page] (desde 0) de las [pages] que tiene el archivo [file]. */
    fun onPage(file: Url, page: Int, pages: Int) { pageInResource = Triple(page, pages, file.removeFragment()) }

    /** Se está en la última página del libro: al pasar otra ya no hay más. null: no se sabe. */
    fun onLastPage(): Boolean? = pageHere()?.let { (page, pages) -> onLastResource() && page >= pages - 1 }

    /** Se está en la primera página del libro. null: no se sabe. */
    fun onFirstPage(): Boolean? = pageHere()?.let { (page, _) -> onFirstResource() && page == 0 }

    /** Recién llegado a un archivo, lo que se sabe es aún del anterior: entonces, null. */
    private fun pageHere() = pageInResource?.takeIf { (_, _, file) -> file == locator.value?.href?.removeFragment() }

    /** Se está en el último archivo del libro. */
    fun onLastResource(): Boolean = resourceIndex()?.let { it == _state.value.publication?.readingOrder?.lastIndex } == true

    /** Se está en el primer archivo del libro. */
    fun onFirstResource(): Boolean = resourceIndex() == 0

    private fun resourceIndex(): Int? = locator.value?.let { here -> _state.value.publication?.readingOrderIndex(here) }

    /** Leyendo hacia abajo se ha llegado al final del todo. Se apunta, pero sin el resumen: aún se están leyendo las últimas líneas. */
    fun onBottomReached() {
        if (jumps.holdsProgress || endPlace != null) return
        endPlace = locator.value
        _state.update { it.copy(finished = true) }
        viewModelScope.launch { locator.value?.let { save(it, forceCompleted = true) } }
    }

    fun onReachedEnd() {
        if (jumps.holdsProgress) return
        endPlace = locator.value
        val firstTime = _state.value.volumeEnd == null && !endShown
        _state.update { it.copy(finished = true) }
        viewModelScope.launch { locator.value?.let { save(it, forceCompleted = true) } }
        if (firstTime) viewModelScope.launch {
            runCatchingCancellable { showVolumeEnd() }
                .onFailure { android.util.Log.w("HondanaFin", "resumen de fin de volumen", it) }
        }
    }

    private var endShown = false
    private var endDismissed = false

    /** Tras pasar página: si no se ha movido y está en el primer o el último archivo, por ahí ya no hay más. */
    fun isStuck(before: Locator, after: Locator, forward: Boolean): Boolean {
        val order = _state.value.publication?.readingOrder ?: return false
        val index = _state.value.publication?.readingOrderIndex(after)
        val samePlace = after.href == before.href && abs((after.locations.progression ?: 0.0) - (before.locations.progression ?: 0.0)) < 1e-4
        return samePlace && index == if (forward) order.lastIndex else 0
    }

    /**
     * Se quiere avanzar desde la última página. Devuelve el volumen siguiente si hay que abrirlo ya: se ha venido de él, o se ha cerrado el
     * resumen y se insiste. Si no, null, y sale el resumen.
     */
    fun onForwardAtEnd(): ChapterEntity? {
        val next = _state.value.next
        if (next != null && (endDismissed || direction < 0 && jumps.holdsProgress)) return next
        onReachedEnd()
        return null
    }

    /** Se quiere retroceder desde la primera página. La primera vez, null, y se enseña cuál es el volumen anterior; si se insiste, se devuelve para abrirlo. */
    fun onBackAtStart(): ChapterEntity? {
        val previous = _state.value.previous ?: return null
        if (_state.value.offersPrevious) return previous
        _state.update { it.copy(offersPrevious = true) }
        return null
    }

    fun dismissPrevious() = _state.update { it.copy(offersPrevious = false) }

    /** Resumen al pasar de la última página: progreso en la serie, tiempo, citas y trackers. */
    private suspend fun showVolumeEnd() {
        endShown = true
        val chapters = db.chapterDao().alongside(seriesId, chapterId)
        val notes = annotations.value.ifEmpty { db.annotationDao().observeForChapter(chapterId).first() }
        val trackers = if (progress.incognito) emptyList() else db.trackLinkDao().forSeries(seriesId).map { link ->
            when (link.tracker) {
                "anilist" -> "AniList"
                "mal" -> "MyAnimeList"
                "mangaupdates" -> "MangaUpdates"
                else -> link.tracker
            }
        }
        val end = VolumeEndUi(
            volumesRead = chapters.count { it.isRead || it.id == chapterId },
            volumesTotal = chapters.size,
            seriesMinutes = db.readingLogDao().totalDuration(seriesId) / 60_000,
            quotes = notes.count { it.kind == "highlight" },
            bookmarks = notes.count { it.kind == "bookmark" },
            trackers = trackers,
        )
        _state.update { it.copy(volumeEnd = end) }
    }

    fun dismissVolumeEnd() {
        endDismissed = true
        _state.update { it.copy(volumeEnd = null) }
    }

    // ---- Marcadores y citas ----

    val annotations: StateFlow<List<AnnotationEntity>> = db.annotationDao().observeForChapter(chapterId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val currentLocator: StateFlow<Locator?> get() = locator

    /** El marcador de la página que se ve. Se compara dentro del capítulo: el avance del libro entero es el mismo en varias páginas. */
    fun bookmarkAt(current: Locator?, list: List<AnnotationEntity>): AnnotationEntity? {
        val start = current?.locations?.progression ?: return null
        val page = 1.0 / (pageInResource?.second?.takeIf { it > 0 && !_state.value.settings.scroll } ?: PAGES_WHEN_UNKNOWN)
        return list.firstOrNull { a ->
            a.kind == Quotes.BOOKMARK && a.toLocator()?.let { l ->
                val at = l.locations.progression ?: return@let false
                l.href.removeFragment() == current.href.removeFragment() && at > start - page * PAGE_MARGIN && at < start + page * (1 - PAGE_MARGIN)
            } == true
        }
    }

    fun toggleBookmark(at: Locator?) = viewModelScope.launch {
        val current = (at ?: locator.value ?: return@launch).let(::withWords)
        val existing = bookmarkAt(current, annotations.value)
        if (existing != null) {
            db.annotationDao().delete(existing.id)
            _state.update { it.copy(message = "Marcador quitado") }
        } else {
            db.annotationDao().insert(
                AnnotationEntity(
                    chapterId = chapterId, kind = Quotes.BOOKMARK, locator = current.toJSON().toString(),
                    text = current.text.highlight.orEmpty().replace(SPACES, " ").trim().ifEmpty { _state.value.sectionTitle.orEmpty() },
                    createdAtEpochMs = System.currentTimeMillis(),
                ),
            )
            _state.update { it.copy(message = "Marcador añadido") }
        }
    }

    suspend fun addHighlight(selection: Locator, color: Int, note: String? = null): Long =
        db.annotationDao().insert(
            AnnotationEntity(
                chapterId = chapterId, kind = Quotes.HIGHLIGHT, locator = selection.toJSON().toString(),
                text = selection.text.highlight?.trim().orEmpty(), note = note, color = color,
                createdAtEpochMs = System.currentTimeMillis(),
            ),
        )

    fun updateAnnotation(annotation: AnnotationEntity) = viewModelScope.launch { db.annotationDao().update(annotation) }

    fun deleteAnnotation(id: Long) = viewModelScope.launch { db.annotationDao().delete(id) }

    // ---- Búsqueda en el libro ----

    private val _search = MutableStateFlow(SearchUi())
    val search: StateFlow<SearchUi> = _search
    private var searchJob: Job? = null

    @OptIn(ExperimentalReadiumApi::class)
    fun search(query: String) {
        searchJob?.cancel()
        val publication = _state.value.publication ?: return
        val q = query.trim()
        if (q.length < 2) {
            _search.value = SearchUi(query = query)
            return
        }
        _search.value = SearchUi(query = query, running = true)
        searchJob = viewModelScope.launch {
            val iterator = publication.search(q)
            if (iterator == null) {
                _search.update { it.copy(running = false, error = "Este libro no permite buscar") }
                return@launch
            }
            try {
                while (_search.value.results.size < MAX_RESULTS) {
                    val page = iterator.next().getOrNull() ?: break
                    _search.update { it.copy(results = it.results + page.locators) }
                }
            } finally {
                iterator.close()
                _search.update { it.copy(running = false) }
            }
        }
    }

    fun updateSettings(transform: (BookSettings) -> BookSettings) {
        val updated = transform(_state.value.settings)
        _state.update { it.copy(settings = updated) }
        viewModelScope.launch { settings.saveBook(updated) }
    }

    /** El motor de voz tarda un poco en arrancar: se dice, para que no se vuelva a pedir. */
    fun startSpeech(from: Locator?) = viewModelScope.launch {
        val publication = _state.value.publication ?: return@launch
        if (_state.value.speech == null) _state.update { it.copy(message = "Preparando la voz…") }
        val start = SpeechStart.find(publication, visible = from, current = locator.value)
        val prefs = _state.value.settings
        val voice = prefs.voiceFor(speechLanguage(publication), natural = naturalVoices.folder != null)
        speech.start(publication, start, prefs.ttsSpeed, voice, chapterOf = { publication.sectionAt(it) ?: it.href.chapter() })?.let { error ->
            _state.update { it.copy(message = error) }
        }
    }

    /** Se ha saltado a otra parte del libro con la voz puesta: se calla hasta empezar desde allí ([startSpeech]). */
    fun holdSpeech() = speech.hold()

    fun toggleSpeech() = speech.toggle()
    fun previousSentence() = speech.previous()
    fun nextSentence() = speech.next()
    fun stopSpeech() = speech.stop()
    fun setSleepTimer(timer: SleepTimer) = speech.setSleepTimer(timer)

    fun cycleSpeechSpeed() {
        val speed = BookSpeech.nextSpeed(_state.value.speech?.speed ?: _state.value.settings.ttsSpeed)
        speech.setSpeed(speed)
        updateSettings { it.copy(ttsSpeed = speed) }
    }

    /** Va a elegir voz: la lista enseña también las del móvil. */
    fun listSpeechVoices() = speech.listVoices()

    /** Voz para leer en voz alta los libros en este idioma. null = la predeterminada del móvil. */
    fun setSpeechVoice(id: String?) {
        val language = speechLanguage(_state.value.publication ?: return)
        speech.setVoice(id)
        updateSettings { it.copy(ttsVoices = it.ttsVoices + (language to (id ?: PHONE_DEFAULT))) }
    }

    /** Quita las voces naturales. Si está leyendo una, sigue la del móvil. */
    fun deleteNaturalVoices() {
        if (naturalNumber(_state.value.speech?.voice) != null) speech.setVoice(null, play = false)
        updateSettings { it.withoutNaturalVoices() }
        naturalVoices.delete()
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private suspend fun save(value: Locator, forceCompleted: Boolean = false) {
        // En incógnito no queda rastro. Mirando una nota o una cita, ni se mueve el punto de lectura ni se envía progreso.
        if (progress.incognito || jumps.holdsPlace) return
        val holdsProgress = jumps.holdsProgress
        val holdsEnd = jumps.holdsEnd
        val publication = _state.value.publication ?: return
        val chapter = db.chapterDao().get(chapterId) ?: return
        db.chapterDao().updateLocator(chapter.id, withWords(value).toJSON().toString())
        if (holdsProgress) return

        val size = publication.readingOrder.size
        val index = publication.readingOrderIndex(value) ?: return
        val completed = forceCompleted || !holdsEnd && BookProgress.isCompleted(value.locations.totalProgression, value.locations.position, _state.value.totalPages)
        val page = if (completed) chapter.pageCount ?: size else BookProgress.toServerPage(index, size, chapter.pageCount)
        if (chapter.isRead && !completed) return
        if (!forceCompleted && (!completed || chapter.isRead) && openedAt?.isSamePlace(value) == true) return
        openedAt = null
        if (sent == page to completed) return
        sent = page to completed
        progress.save(chapter, page, completed)
    }

    override fun onCleared() {
        val last = speech.utterance.value ?: locator.value // con la pantalla apagada la página se queda atrás
        speech.stop()
        val publication = _state.value.publication
        appScope.launch {
            if (last != null) save(last)
            publication?.close()
        }
    }
}

private fun Locator.isSamePlace(other: Locator): Boolean =
    href == other.href && abs((locations.progression ?: 0.0) - (other.locations.progression ?: 0.0)) < SAME_PLACE

/** Menos que esto es el mismo sitio: el navegador redondea al abrir. */
private const val SAME_PLACE = 0.0005

private val SPACES = Regex("\\s+")

/** Cada cuánto se guarda por dónde va la voz. */
private const val SPOKEN_SAVE_MS = 5_000L

/** Leyendo hacia abajo no hay páginas: un marcador vale para un trozo pequeño del capítulo. */
private const val PAGES_WHEN_UNKNOWN = 100

/** Al volver a abrir el libro la página puede empezar un pelo antes o después que cuando se marcó. */
private const val PAGE_MARGIN = 0.05

private fun Url.chapter(): String = removeFragment().toString()

/** La última página del libro. */
private fun Publication.lastPlace(): Locator? = readingOrder.lastOrNull()?.let(::locatorFromLink)?.let { it.copy(locations = Locator.Locations(progression = 1.0)) }

private fun Publication.readingOrderIndex(locator: Locator): Int? =
    readingOrder.indexOfFirst { it.url().removeFragment() == locator.href.removeFragment() }.takeIf { it >= 0 }

/**
 * El capítulo del índice en el que está un punto del libro: el del mismo archivo o, si ese no sale en el índice (una ilustración, la
 * segunda parte de un capítulo largo…), el último que haya antes.
 */
internal fun Publication.sectionAt(locator: Locator): Link? {
    val here = readingOrderIndex(locator) ?: return null
    val order = readingOrder.withIndex().associate { (i, link) -> link.url().removeFragment() to i }
    val entries = tableOfContents.flattened().mapNotNull { link -> order[link.url().removeFragment()]?.let { it to link } }
    return entries.firstOrNull { it.first == here }?.second ?: entries.filter { it.first < here }.maxByOrNull { it.first }?.second
}

private fun List<Link>.flattened(): List<Link> = flatMap { listOf(it) + it.children.flattened() }
