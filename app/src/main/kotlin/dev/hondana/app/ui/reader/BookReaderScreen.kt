@file:OptIn(ExperimentalReadiumApi::class, ExperimentalLayoutApi::class)

package dev.hondana.app.ui.reader

import android.content.Intent
import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.FragmentState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.Quotes
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TapZones
import dev.hondana.app.R
import dev.hondana.app.ui.components.DeleteQuoteDialog
import dev.hondana.app.ui.components.HondanaSheet
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.ChapterEntity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.HyperlinkNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.publication.Locator
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity

@Composable
fun BookReaderScreen(
    seriesId: Long,
    chapterId: Long,
    onBack: () -> Unit,
    onOpenChapter: (id: Long, direction: Int) -> Unit,
    autoSpeak: Boolean = false,
    /** Cita o marcador por el que abrir el libro; 0 = donde se dejó. */
    annotationId: Long = 0,
    /** Hacia dónde se iba al llegar desde otro volumen: 1, adelante, y también para volver a leerlo; -1, atrás. */
    direction: Int = 0,
    onOpenSeries: () -> Unit = onBack,
) {
    val vm: BookReaderViewModel = koinViewModel(key = "book-$chapterId") { parametersOf(seriesId, chapterId, annotationId, direction) }
    val state by vm.state.collectAsStateWithLifecycle()
    var showUi by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<BookSheet?>(null) }
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    val scope = rememberCoroutineScope()
    val palette = state.settings.theme.palette()
    val annotations by vm.annotations.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val current by vm.currentLocator.collectAsStateWithLifecycle()
    // Por su id, para que al girar el móvil no se pierda la nota a medio escribir.
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editing = annotations.firstOrNull { it.id == editingId }
    // Subrayado recién creado con «Nota»: si se cancela, no se queda guardado.
    var newNoteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var footnote by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<AnnotationEntity?>(null) }
    var autoSpoken by rememberSaveable { mutableStateOf(false) } // una sola vez: si no, al girar el móvil volvería a hablar
    var cardClosed by rememberSaveable { mutableStateOf(false) }
    val bookmarked = remember(current, annotations) { vm.bookmarkAt(current, annotations) != null }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val relinkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::relinkLocalFile)
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importCustomFont)
    }

    /** Cambia de sitio. Si se está leyendo en voz alta, la voz se va también: si no, devolvería la página a la frase siguiente. */
    fun move(go: () -> Unit) {
        val speaking = state.speech != null
        if (speaking) vm.holdSpeech()
        go()
        if (speaking) scope.launch {
            delay(JUMP_SETTLE_MS)
            vm.startSpeech(navigator?.visibleLocator(scope))
        }
    }

    /** Va a otra parte del libro desde el menú o una hoja, dejando a mano la página de antes. */
    fun jump(to: Url, go: () -> Unit) {
        vm.beforeJump(JumpKind.MOVE, to)
        move(go)
    }
    val goBack = { vm.returnFromJump()?.let { to -> move { navigator?.go(to) } }; Unit }
    BackHandler(enabled = state.returnTo?.byBackKey == true, onBack = goBack)
    // No son hojas ni diálogos: sin esto «Atrás» cerraría el libro.
    val floating = sheet == BookSheet.Illustrations || sheet == BookSheet.Settings && state.settings.floatingSettings
    BackHandler(enabled = floating) { sheet = null }
    BackHandler(enabled = state.offersPrevious) { vm.dismissPrevious() }
    fun forwardTo(volume: ChapterEntity?) { volume?.let { onOpenChapter(it.id, 1) } }
    fun backTo(volume: ChapterEntity?) { volume?.let { onOpenChapter(it.id, -1) } }

    ImmersiveMode(hideBars = !showUi)
    ReaderOrientationEffect(state.settings.orientation.takeIf { state.series != null })
    TrackReading(seriesId, current?.locations?.position ?: current?.locations?.totalProgression, listening = { vm.state.value.speech?.playing == true })

    LaunchedEffect(autoSpeak, state.publication, navigator) {
        val nav = navigator
        if (autoSpeak && !autoSpoken && state.publication != null && nav != null) {
            delay(JUMP_SETTLE_MS) // que le dé tiempo a colocarse donde se dejó
            // Por la frase en la que se quedó, no por el principio de la página.
            val from = state.initialLocator?.takeIf { !it.text.highlight.isNullOrBlank() } ?: nav.visibleLocator(scope)
            autoSpoken = true
            vm.startSpeech(from)
        }
    }

    // Lo que se puede tocar encima del texto (la franja del brillo, el hueco de la cámara) hace lo mismo que el texto.
    var touches by remember { mutableStateOf<BookTouches?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.background)) {
        val screen = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val publication = state.publication
        when {
            state.missingLocalFile -> MissingLocalState(state.error.orEmpty(), palette, onRelink = { relinkPicker.launch(arrayOf("*/*")) }, onBack = onBack)
            state.error != null -> ErrorState(state.error!!, palette, onRetry = { vm.retry() }, onRedownload = { vm.retry(redownload = true) }, onBack = onBack)
            publication == null -> LoadingState(state.status, palette)
            else -> BookNavigator(
                vm = vm,
                state = state,
                landscape = landscape,
                annotations = annotations,
                onNavigator = { navigator = it },
                onTouches = { touches = it },
                onToggleUi = { showUi = !showUi },
                onFootnote = { footnote = it },
                onEditAnnotation = { editingId = it.id },
                onNewNote = { newNoteId = it.id; editingId = it.id },
                onForwardAtEnd = { forwardTo(vm.onForwardAtEnd()) },
                onBackAtStart = { backTo(vm.onBackAtStart()) },
            )
        }
        // El hueco de la cámara también es pantalla: ahí caen las esquinas que cambian el tema y ponen el marcador.
        if (publication != null) {
            Spacer(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().windowInsetsTopHeight(WindowInsets.displayCutout)
                    .pointerInput(screen) { detectTapGestures { touches?.tap?.invoke(it.x / screen.width, it.y / screen.height) } },
            )
        }
        // El pie va encima del texto, que ya le deja su hueco (ver BookNavigator).
        if (publication != null && state.settings.showFooter && !showUi) {
            Box(Modifier.align(Alignment.BottomCenter)) {
                ReadingFooter(
                    sectionTitle = state.sectionTitle ?: state.chapter?.title,
                    progression = state.progression,
                    currentPage = state.currentPage,
                    totalPages = state.totalPages,
                    remainingMinutes = state.remainingMinutes,
                    chapterMarks = state.chapterMarks,
                    background = palette.background,
                    content = palette.content,
                )
            }
        }

        ReaderBrightness(state.settings.brightness)
        if (publication != null && state.settings.brightnessEdge) {
            BrightnessEdge(
                value = state.settings.brightness,
                modifier = Modifier.align(Alignment.CenterStart),
                onChange = { v -> vm.updateSettings { it.copy(brightness = v) } },
                onTap = { touches?.tap?.invoke(it.x / screen.width, it.y / screen.height) },
                onSwipe = { forward -> touches?.swipe?.invoke(forward) },
            )
        }

        if (showUi) SideButtonsBackdrop(MaterialTheme.colorScheme.surfaceContainer)
        // Lo que flota (la voz, «Volver») va encima de las barras o, sin ellas, del pie.
        val density = LocalDensity.current
        var barHeight by remember { mutableStateOf(0.dp) }
        val aboveBars = if (showUi) Modifier.padding(bottom = barHeight) else Modifier.navigationBarsPadding().padding(bottom = 44.dp)
        AnimatedVisibility(showUi && publication != null, enter = fadeIn() + slideInVertically(), exit = fadeOut() + slideOutVertically()) {
            BookTopBar(
                state = state,
                onBack = onBack,
                onIllustrations = { sheet = BookSheet.Illustrations },
                onSpeak = {
                    showUi = false
                    scope.launch { vm.startSpeech(navigator?.visibleLocator(scope)) }
                },
            )
        }
        AnimatedVisibility(
            showUi && publication != null,
            modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { barHeight = with(density) { it.height.toDp() } },
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
        ) {
            BookBottomBar(
                state = state,
                bookmarked = bookmarked,
                compact = landscape,
                onBookmark = { vm.toggleBookmark(navigator?.currentLocator?.value) },
                onOrientation = { ori -> vm.updateSettings { it.copy(orientation = ori) } },
                onSeek = { value ->
                    scope.launch { publication?.locateProgression(value)?.let { to -> jump(to.href) { navigator?.go(to) } } }
                },
                onOpenChapter = { onOpenChapter(it, 0) },
                onBrightness = { v -> vm.updateSettings { it.copy(brightness = v) } },
                onToc = { sheet = BookSheet.Toc },
                onSearch = { sheet = BookSheet.Search },
                onNotes = { sheet = BookSheet.Notes },
                // El panel flotante enseña los cambios sobre la propia página: sin barras se ve entera.
                onSettings = { sheet = BookSheet.Settings; if (state.settings.floatingSettings) showUi = false },
            )
        }
        // Se queda con el último texto mientras se desvanece.
        val lastReturn = remember { mutableStateOf<ReturnUi?>(null) }
        state.returnTo?.let { lastReturn.value = it }
        AnimatedVisibility(
            visible = state.returnTo != null && state.volumeEnd == null,
            modifier = Modifier.align(Alignment.BottomCenter).then(aboveBars).padding(bottom = if (state.speech != null) 64.dp else 0.dp),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut(),
        ) {
            ReturnPill(page = lastReturn.value?.page, onReturn = goBack, onStay = vm::stayHere)
        }
        state.speech?.let { speech ->
            SpeechBar(
                speech = speech,
                modifier = Modifier.align(Alignment.BottomCenter).then(aboveBars),
                onPrevious = vm::previousSentence,
                onToggle = vm::toggleSpeech,
                onNext = vm::nextSentence,
                onSpeed = vm::cycleSpeechSpeed,
                onSleepTimer = vm::setSleepTimer,
                onVoice = { sheet = BookSheet.Voice },
                onStop = vm::stopSpeech,
            )
        }
        state.volumeEnd?.let { end ->
            VolumeEndSheet(
                title = state.chapter?.title ?: state.series?.title.orEmpty(),
                end = end,
                next = state.next?.title,
                onNext = { vm.dismissVolumeEnd(); forwardTo(state.next) },
                onSeries = { vm.dismissVolumeEnd(); onOpenSeries() },
                onDismiss = vm::dismissVolumeEnd,
            )
        }
        if (!showUi && state.speech == null && state.volumeEnd == null && state.returnTo == null && state.finished && state.next != null && !cardClosed) {
            NextVolumeCard(
                next = state.next!!.title,
                palette = palette,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (state.settings.showFooter) 36.dp else 0.dp),
                onClose = { cardClosed = true },
                onClick = { forwardTo(state.next) },
            )
        }

        // Se queda con el último volumen mientras se va.
        val lastPrevious = remember { mutableStateOf<ReaderItem.Transition?>(null) }
        val volume = state.chapter
        if (volume != null) state.previous?.let { lastPrevious.value = ReaderItem.Transition(it.id, from = it, to = volume) }
        AnimatedVisibility(state.offersPrevious, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
            lastPrevious.value?.let { PreviousVolumePage(it, palette, state.settings.tapLayout, onOpen = { backTo(vm.onBackAtStart()) }, onClose = vm::dismissPrevious) }
        }

        // Panel flotante compacto con vista previa en vivo (estilo ReadEra)
        if (sheet == BookSheet.Settings && state.settings.floatingSettings) {
            FloatingSettingsPanel(
                settings = state.settings,
                onImportFont = { fontPicker.launch(arrayOf("font/*", "application/octet-stream")) },
                onChange = vm::updateSettings,
                onDismiss = { sheet = null },
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp, top = 56.dp, bottom = 56.dp),
            )
        }
    }

    val context = LocalContext.current
    LaunchedEffect(state.message) {
        state.message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); vm.clearMessage() }
    }

    when (sheet) {
        BookSheet.Toc -> state.publication?.let { publication ->
            TocSheet(publication, current = state.sectionTitle, onDismiss = { sheet = null }) { link ->
                sheet = null
                showUi = false
                jump(link.url()) { navigator?.go(link) }
            }
        }
        BookSheet.Settings -> if (!state.settings.floatingSettings) {
            HondanaSheet({ sheet = null }, lowered = true) {
                BookSettingsContent(
                    settings = state.settings,
                    onImportFont = { fontPicker.launch(arrayOf("font/*", "application/octet-stream")) },
                    onChange = vm::updateSettings,
                    modifier = Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        BookSheet.Voice -> state.speech?.let { speech ->
            val natural by vm.naturalVoices.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { vm.listSpeechVoices() }
            VoiceSheet(
                intro = stringResource(R.string.toca_una_voz_para_oirla),
                voice = speech.voice,
                phone = speech.voices,
                natural = natural,
                naturalSize = vm.naturalVoices.size,
                actions = NaturalActions(vm.naturalVoices::download, vm.naturalVoices::cancel, vm::deleteNaturalVoices, onMobileData = { vm.naturalVoices.onMobileData }),
                onSelect = vm::setSpeechVoice,
                onMore = { runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) } },
                onDismiss = { sheet = null },
            )
        }
        BookSheet.Notes -> NotesSheet(
            annotations = annotations,
            onDismiss = { sheet = null },
            onOpen = { a ->
                sheet = null
                showUi = false
                a.toLocator()?.let { to -> jump(to.href) { navigator?.go(to) } }
            },
            onEdit = { editingId = it.id },
            onDelete = { if (it.note.isNullOrBlank()) vm.deleteAnnotation(it.id) else deleting = it },
        )
        BookSheet.Search -> SearchSheet(
            search = search,
            onQuery = vm::search,
            onDismiss = { sheet = null },
            onOpen = { locator ->
                sheet = null
                showUi = false
                scope.launch {
                    delay(KEYBOARD_SETTLE_MS)
                    jump(locator.href) { navigator?.go(locator) }
                    navigator?.applyDecorations(listOf(Decoration("hit", locator, Decoration.Style.Highlight(tint = SEARCH_TINT))), SEARCH_GROUP)
                    delay(SEARCH_SHOWN_MS) // lo justo para encontrarla: si no, se quedaría marcada hasta cerrar el libro
                    navigator?.applyDecorations(emptyList(), SEARCH_GROUP)
                }
            },
        )
        BookSheet.Illustrations -> state.publication?.let { publication ->
            IllustrationsViewer(publication, state.illustrations) { sheet = null }
        }
        null -> Unit
    }
    editing?.let { annotation ->
        AnnotationDialog(
            annotation = annotation,
            onDismiss = {
                if (annotation.id == newNoteId) vm.deleteAnnotation(annotation.id)
                newNoteId = null
                editingId = null
            },
            onSave = { vm.updateAnnotation(it); newNoteId = null; editingId = null },
            onDelete = { vm.deleteAnnotation(annotation.id); editingId = null },
            writing = annotation.id == newNoteId,
        )
    }
    deleting?.let { quote -> DeleteQuoteDialog(quote.note.orEmpty(), onDelete = { vm.deleteAnnotation(quote.id) }, onDismiss = { deleting = null }) }
    footnote?.let { FootnoteDialog(it) { footnote = null } }
}

/** Lo que se hace al tocar o deslizar el texto, para las partes de la pantalla que quedan por encima. */
internal class BookTouches(
    /** Un toque, en partes de la pantalla (de 0 a 1). */
    val tap: (x: Float, y: Float) -> Unit,
    val swipe: (forward: Boolean) -> Unit,
)

/** Lo que tarda la página en colocarse tras un salto. */
private const val JUMP_SETTLE_MS = 700L

/** Lo que tarda el libro en volver a repartirse en páginas al cambiar la letra. */
private const val REPAGINATE_MS = 500L

/** Lo que tarda en quedarse quieta una página al pasarla. */
private const val PAGE_SETTLE_MS = 300L

internal enum class BookSheet { Toc, Settings, Notes, Search, Illustrations, Voice }

internal const val SEARCH_GROUP = "search"
internal const val KEYBOARD_SETTLE_MS = 400L
private const val SEARCH_SHOWN_MS = 8_000L
internal const val ANNOTATION_GROUP = "annotations"
internal val SEARCH_TINT = 0xFFFF9800.toInt()
internal const val SPEECH_GROUP = "speech"
internal val SPEECH_TINT = 0xFFFFC107.toInt()

/** Hueco que el texto deja abajo para [ReadingFooter]. */
private val FOOTER_HEIGHT = 40.dp

/** Lo menos que se separa el texto del borde de la pantalla, por arriba y por abajo. */
private val PAGE_EDGE = 16.dp

@Composable
internal fun BookNavigator(
    vm: BookReaderViewModel,
    state: BookUi,
    landscape: Boolean,
    annotations: List<AnnotationEntity>,
    onNavigator: (EpubNavigatorFragment?) -> Unit,
    onTouches: (BookTouches?) -> Unit,
    onToggleUi: () -> Unit,
    onFootnote: (String) -> Unit,
    onEditAnnotation: (AnnotationEntity) -> Unit,
    onNewNote: (AnnotationEntity) -> Unit,
    /** Se quiere pasar de la última página. */
    onForwardAtEnd: () -> Unit,
    /** Se quiere retroceder desde la primera. */
    onBackAtStart: () -> Unit,
) {
    val context = LocalContext.current
    val factory = vm.navigatorFactory ?: return
    val toggleUi by rememberUpdatedState(onToggleUi)
    val scope = rememberCoroutineScope()
    val settings by rememberUpdatedState(state.settings)
    val footnote by rememberUpdatedState(onFootnote)
    val edit by rememberUpdatedState(onEditAnnotation)
    val newNote by rememberUpdatedState(onNewNote)
    val forwardAtEnd by rememberUpdatedState(onForwardAtEnd)
    val backAtStart by rememberUpdatedState(onBackAtStart)
    val currentAnnotations by rememberUpdatedState(annotations)
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }

    val configKey = state.settings.fixedKey(landscape)
    val fragments = remember(factory, configKey) {
        factory.createFragmentFactory(
            initialLocator = vm.readingPlace ?: state.initialLocator,
            initialPreferences = state.settings.toEpubPreferences(landscape),
            listener = object : EpubNavigatorFragment.Listener {
                override fun onExternalLinkActivated(url: AbsoluteUrl) = openExternal(context, url)

                override fun shouldFollowInternalLink(link: Link, context: HyperlinkNavigator.LinkContext?): Boolean {
                    val note = (context as? HyperlinkNavigator.FootnoteContext)?.noteContent
                    if (note == null) {
                        vm.beforeJump(JumpKind.LINK, link.url())
                        return true
                    }
                    footnote(note)
                    return false
                }
            },
            paginationListener = object : EpubNavigatorFragment.PaginationListener {
                override fun onPageChanged(pageIndex: Int, totalPages: Int, locator: Locator) = vm.onPage(locator.href, pageIndex, totalPages)
            },
            configuration = EpubNavigatorFragment.Configuration().apply {
                shouldApplyInsetsPadding = false // el recorte de la pantalla lo deja la pantalla de Compose
                servedAssets = listOf("fonts/.*")
                readiumCssRsProperties = state.settings.rsProperties(landscape)
                registerBundledFonts(this, state.settings.customFontPath)
                selectionActionModeCallback = selectionCallback(
                    scope = scope,
                    navigator = { navigator },
                    bookLanguage = { state.publication?.metadata?.language?.code },
                    provider = { settings.dictionaryProvider },
                    onHighlight = { selection, withNote ->
                        scope.launch {
                            val id = vm.addHighlight(selection, HIGHLIGHT_COLORS[0])
                            if (withNote) currentAnnotationsAfterInsert(vm, id)?.let(newNote)
                        }
                    },
                )
            },
        ).also { BookFragmentFactory.delegate = it }
    }
    // Solo si sigue siendo la de este libro: al pasar de volumen, el lector que se va acaba después de que el nuevo ponga la suya.
    DisposableEffect(fragments) { onDispose { if (BookFragmentFactory.delegate === fragments) BookFragmentFactory.delegate = null } }

    /** No hay más páginas hacia ahí: se pasa a otro volumen. */
    fun leave(forward: Boolean) = if (forward) forwardAtEnd() else backAtStart()

    /**
     * Pasa página, y detecta el final y el principio del libro. Readium dice que ha pasado aunque no haya más páginas (el paso es asíncrono): se
     * sabe por el número de página y, si aún no lo ha dicho, mirando si la posición sigue igual poco después.
     */
    fun turnOrLeave(nav: EpubNavigatorFragment, forward: Boolean, animated: Boolean) {
        val onEdge = if (forward) vm.onLastPage() else vm.onFirstPage()
        if (onEdge == true) return leave(forward)
        val before = nav.currentLocator.value
        val turned = if (forward) nav.goForward(animated = animated) else nav.goBackward(animated = animated)
        if (onEdge == false) return
        if (!turned) return leave(forward)
        scope.launch {
            delay(if (animated) 600 else 300)
            if (vm.isStuck(before, nav.currentLocator.value, forward)) leave(forward)
        }
    }

    /** Leyendo hacia abajo Readium solo sabe pasar de archivo en archivo: aquí se baja (o se sube) una pantalla. */
    fun scrollPage(nav: EpubNavigatorFragment, forward: Boolean) {
        scope.launch {
            if (nav.evaluateJavascript(scrollScript(forward)) == "true") return@launch
            when {
                !forward && vm.onFirstResource() -> leave(forward = false)
                !forward -> {
                    nav.goBackward(animated = false)
                    // Readium deja el archivo anterior unas veces por el final y otras por arriba.
                    repeat(3) { delay(TO_END_MS); nav.evaluateJavascript(TO_END_SCRIPT) }
                }
                vm.onLastResource() -> leave(forward = true)
                else -> nav.goForward(animated = false)
            }
        }
    }

    fun turn(nav: EpubNavigatorFragment, forward: Boolean) {
        val s = settings
        when {
            // Con el volumen anterior a la vista: atrás lo abre y adelante vuelve al libro.
            vm.state.value.offersPrevious -> if (forward) vm.dismissPrevious() else leave(forward = false)
            s.scroll -> scrollPage(nav, forward)
            else -> turnOrLeave(nav, forward, s.pageTurnAnimation)
        }
    }

    /** Un toque en ([x], [y]), en partes de la pantalla (de 0 a 1). */
    fun tapped(nav: EpubNavigatorFragment, x: Float, y: Float) {
        val s = settings
        when {
            // Esquina superior derecha: cambio rápido día/noche.
            x > 0.85f && y < 0.1f -> vm.updateSettings { it.toggleNight() }
            // Esquina superior izquierda: marcador rápido (estilo ReadEra).
            s.cornerBookmarkTap && x < 0.15f && y < 0.1f -> vm.toggleBookmark(nav.currentLocator.value)
            s.scroll -> toggleUi()
            else -> when (TapZones.actionAt(s.tapLayout, dev.hondana.app.data.TapInvert.NONE, x, y, rtl = false, vertical = false)) {
                TapAction.MENU -> toggleUi()
                TapAction.PREV -> turn(nav, forward = false)
                TapAction.NEXT -> turn(nav, forward = true)
            }
        }
    }

    val tapListener = remember {
        object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                val nav = navigator ?: return false
                val width = nav.view?.width?.takeIf { it > 0 } ?: return false
                val height = nav.view?.height?.takeIf { it > 0 } ?: return false
                tapped(nav, event.point.x / width, event.point.y / height)
                return true
            }
        }
    }
    DisposableEffect(navigator) {
        onTouches(navigator?.let { nav -> BookTouches(tap = { x, y -> tapped(nav, x, y) }, swipe = { forward -> if (!settings.scroll) turn(nav, forward) }) })
        onDispose { onTouches(null) }
    }

    // El hueco del texto no depende de si se ven las barras o el pie: si cambiara al abrir el menú, el
    // libro se volvería a paginar y el texto saltaría unas líneas.
    val footer = if (state.settings.showFooter) FOOTER_HEIGHT else 0.dp
    // Con el móvil en horizontal no hay cámara arriba, y sin este margen la primera línea tocaría el borde.
    val edges = WindowInsets.displayCutout.only(WindowInsetsSides.Vertical).union(WindowInsets(top = PAGE_EDGE, bottom = if (state.settings.showFooter) 0.dp else PAGE_EDGE))
    key(configKey) {
        AndroidFragment<EpubNavigatorFragment>(
            // Las páginas las pasa Readium con el dedo; en la primera y en la última no hace nada, y ahí se pasa a otro volumen.
            Modifier.fillMaxSize().onSwipe(
                enabled = { !settings.scroll },
                canSwipe = { forward -> (if (forward) vm.onLastPage() else vm.onFirstPage()) == true },
                onSwipe = ::leave,
            ).windowInsetsPadding(edges).padding(bottom = footer),
            // Sin guardar su estado: Android lo guarda aparte en vertical y en horizontal, y al girar volvería a la página que se veía la
            // última vez que se tuvo así. Por dónde se va lo sabe el ViewModel.
            fragmentState = remember { FragmentState() },
        ) { fragment ->
            if (navigator !== fragment) {
                navigator?.removeInputListener(tapListener)
                navigator = fragment
                fragment.addInputListener(tapListener)
                onNavigator(fragment)
            }
        }
    }

    LaunchedEffect(navigator) { navigator?.currentLocator?.collect(vm::onLocator) }
    LaunchedEffect(navigator, annotations) {
        val nav = navigator ?: return@LaunchedEffect
        nav.applyDecorations(
            annotations.filter { it.kind == Quotes.HIGHLIGHT }.mapNotNull { a ->
                a.toLocator()?.let { Decoration(a.id.toString(), it, Decoration.Style.Highlight(tint = a.color ?: HIGHLIGHT_COLORS[0], isActive = !a.note.isNullOrBlank())) }
            },
            ANNOTATION_GROUP,
        )
    }
    DisposableEffect(navigator) {
        val nav = navigator
        val listener = object : DecorableNavigator.Listener {
            override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                val annotation = currentAnnotations.firstOrNull { it.id.toString() == event.decoration.id } ?: return false
                edit(annotation)
                return true
            }
        }
        nav?.addDecorationListener(ANNOTATION_GROUP, listener)
        onDispose { nav?.removeDecorationListener(listener) }
    }
    LaunchedEffect(navigator) {
        val nav = navigator ?: return@LaunchedEffect
        vm.speechUtterance.collect { utterance ->
            if (utterance == null) {
                nav.applyDecorations(emptyList(), SPEECH_GROUP)
            } else {
                nav.applyDecorations(listOf(Decoration("speech", utterance, Decoration.Style.Highlight(tint = SPEECH_TINT))), SPEECH_GROUP)
                // Esa espera no se puede cancelar: al salir del libro o al girar el móvil se llega aquí con la página ya cerrada, y Readium fallaría.
                currentCoroutineContext().ensureActive()
                if (nav.view != null) nav.go(utterance, animated = false)
            }
        }
    }
    // Al cambiar la letra o los márgenes el libro se reparte en otras páginas, y Readium se queda en la que caiga: se vuelve a lo que se
    // estaba leyendo. Moviendo un deslizador llegan muchos cambios seguidos: cuenta el sitio de antes del primero.
    var layout by remember(navigator) { mutableStateOf<EpubPreferences?>(null) }
    var anchor by remember(navigator) { mutableStateOf<Locator?>(null) }
    val preferences = state.settings.toEpubPreferences(landscape)
    LaunchedEffect(navigator, preferences) {
        val nav = navigator ?: return@LaunchedEffect
        val before = layout
        layout = preferences
        // Con un sitio al que volver a medias hay que terminar, aunque este cambio sea solo de color.
        if (before == null || anchor == null && before.sameLayout(preferences)) {
            nav.submitPreferences(preferences)
            return@LaunchedEffect
        }
        if (anchor == null) anchor = vm.readingPlace?.takeIf { it.text.highlight != null } ?: nav.readingPlace(null, before.scroll == true, scope)
        nav.submitPreferences(preferences)
        delay(REPAGINATE_MS)
        anchor?.let { nav.go(it, animated = false) }
        delay(PAGE_SETTLE_MS)
        nav.readingPlace(kept = anchor, state.settings.scroll, scope)?.let(vm::onPlace)
        anchor = null
    }
    LaunchedEffect(navigator, state.settings.scroll) {
        val nav = navigator ?: return@LaunchedEffect
        var turned = vm.lastPlace
        nav.currentLocator.collectLatest {
            delay(PAGE_SETTLE_MS)
            if (anchor != null) return@collectLatest
            val place = nav.readingPlace(kept = turned ?: vm.readingPlace, state.settings.scroll, scope) ?: return@collectLatest
            if (anchor == null) {
                vm.onPlace(place)
                turned = null
            }
        }
    }
    // Hacia abajo no hay última página que pasar: se acaba al llegar al final del último archivo.
    LaunchedEffect(navigator, state.settings.scroll) {
        val nav = navigator?.takeIf { state.settings.scroll } ?: return@LaunchedEffect
        nav.currentLocator.collectLatest {
            delay(REPAGINATE_MS)
            if (vm.onLastResource() && nav.evaluateJavascript(AT_BOTTOM_SCRIPT) == "true") vm.onBottomReached()
        }
    }
    // Leyendo en voz alta, las teclas de volumen son para el volumen.
    if (state.speech == null) VolumeKeyHandler { direction -> navigator?.let { turn(it, forward = direction > 0) } }
    DisposableEffect(Unit) { onDispose { onNavigator(null) } }
}

/** Si dos ajustes reparten el libro en las mismas páginas: los colores no mueven el texto. */
private fun EpubPreferences.sameLayout(other: EpubPreferences) =
    copy(theme = null, backgroundColor = null, textColor = null) == other.copy(theme = null, backgroundColor = null, textColor = null)

/** Baja o sube casi una pantalla. Contesta «false» si ya no quedaba nada hacia ahí. */
private fun scrollScript(forward: Boolean) = """
    (function() {
        var page = document.scrollingElement, end = page.scrollHeight - window.innerHeight, step = window.innerHeight * 0.85;
        if (${if (forward) "page.scrollTop >= end - 2" else "page.scrollTop <= 2"}) return false;
        window.scrollTo({ top: Math.max(0, Math.min(end, page.scrollTop ${if (forward) "+" else "-"} step)), behavior: 'smooth' });
        return true;
    })();
""".trimIndent()

private const val TO_END_SCRIPT = "document.scrollingElement.scrollTop = document.scrollingElement.scrollHeight;"
private const val TO_END_MS = 80L

private const val AT_BOTTOM_SCRIPT =
    "(function() { var page = document.scrollingElement; return page.scrollTop >= page.scrollHeight - window.innerHeight - 4; })();"

internal const val DICTIONARY_ITEM = 0x48444943
internal const val COPY_ITEM = DICTIONARY_ITEM + 1
internal const val SHARE_ITEM = DICTIONARY_ITEM + 2
internal const val HIGHLIGHT_ITEM = DICTIONARY_ITEM + 3
internal const val NOTE_ITEM = DICTIONARY_ITEM + 4
internal const val TRANSLATE_ITEM = DICTIONARY_ITEM + 5

private suspend fun currentAnnotationsAfterInsert(vm: BookReaderViewModel, id: Long): AnnotationEntity? =
    vm.annotations.first { list -> list.any { it.id == id } }.firstOrNull { it.id == id }

internal data class Palette(val background: Color, val content: Color)

internal fun Color.toArgbInt(): Int =
    ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()
