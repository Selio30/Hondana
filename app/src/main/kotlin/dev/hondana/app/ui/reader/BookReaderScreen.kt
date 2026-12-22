@file:OptIn(ExperimentalReadiumApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.compose.AndroidFragment
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.Quotes
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TapZones
import dev.hondana.core.database.AnnotationEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.HyperlinkNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import org.readium.r2.shared.publication.Locator
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity

@Composable
fun BookReaderScreen(
    seriesId: Long,
    chapterId: Long,
    onBack: () -> Unit,
    onOpenChapter: (Long) -> Unit,
    autoSpeak: Boolean = false,
    /** Cita o marcador por el que abrir el libro; 0 = donde se dejó. */
    annotationId: Long = 0,
    onOpenSeries: () -> Unit = onBack,
) {
    val vm: BookReaderViewModel = koinViewModel(key = "book-$chapterId") { parametersOf(seriesId, chapterId, annotationId) }
    val state by vm.state.collectAsStateWithLifecycle()
    var showUi by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<BookSheet?>(null) }
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    val scope = rememberCoroutineScope()
    val palette = state.settings.theme.palette()
    val annotations by vm.annotations.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val current by vm.currentLocator.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<AnnotationEntity?>(null) }
    // Subrayado recién creado con «Nota»: si se cancela, no se queda guardado.
    var newNoteId by remember { mutableStateOf<Long?>(null) }
    var footnote by remember { mutableStateOf<String?>(null) }
    var autoSpoken by remember { mutableStateOf(false) }
    val bookmarked = remember(current, annotations) { vm.bookmarkAt(current, annotations) != null }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val relinkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::relinkLocalFile)
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importCustomFont)
    }

    /** Va a otra parte del libro desde el menú o una hoja, dejando a mano la página de antes. */
    fun jump(to: Url, go: () -> Unit) {
        vm.beforeJump(JumpKind.MOVE, to)
        go()
    }
    val goBack = { vm.returnFromJump()?.let { navigator?.go(it) }; Unit }
    BackHandler(enabled = state.returnTo?.byBackKey == true, onBack = goBack)

    ImmersiveMode(hideBars = !showUi)
    ReaderOrientationEffect(state.settings.orientation)
    TrackReading(seriesId, current?.locations?.position ?: current?.locations?.totalProgression)

    LaunchedEffect(autoSpeak, state.publication, navigator) {
        val nav = navigator
        if (autoSpeak && !autoSpoken && state.publication != null && nav != null) {
            delay(VISIBLE_WAIT_MS) // que le dé tiempo a colocarse donde se dejó
            val from = nav.visibleLocator(scope)
            autoSpoken = true
            vm.startSpeech(from)
        }
    }

    Box(Modifier.fillMaxSize().background(palette.background)) {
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
                onToggleUi = { showUi = !showUi },
                onFootnote = { footnote = it },
                onEditAnnotation = { editing = it },
                onNewNote = { newNoteId = it.id; editing = it },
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
                onTap = { if (state.settings.scroll) showUi = !showUi else navigator?.goBackward(animated = state.settings.pageTurnAnimation) },
            )
        }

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
                onOpenChapter = onOpenChapter,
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
                onNext = { vm.dismissVolumeEnd(); state.next?.let { onOpenChapter(it.id) } },
                onSeries = { vm.dismissVolumeEnd(); onOpenSeries() },
                onDismiss = vm::dismissVolumeEnd,
            )
        }
        if (!showUi && state.speech == null && state.volumeEnd == null && state.returnTo == null && state.finished && state.next != null) {
            NextVolumeCard(
                next = state.next!!.title,
                palette = palette,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (state.settings.showFooter) 36.dp else 0.dp),
                onClick = { onOpenChapter(state.next!!.id) },
            )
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
            ModalBottomSheet(onDismissRequest = { sheet = null }) {
                BookSettingsContent(
                    settings = state.settings,
                    onImportFont = { fontPicker.launch(arrayOf("font/*", "application/octet-stream")) },
                    onChange = vm::updateSettings,
                    modifier = Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        BookSheet.Voice -> state.speech?.let { speech ->
            VoiceSheet(
                speech = speech,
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
            onEdit = { editing = it },
            onDelete = { vm.deleteAnnotation(it.id) },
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
                editing = null
            },
            onSave = { vm.updateAnnotation(it); newNoteId = null; editing = null },
            onDelete = { vm.deleteAnnotation(annotation.id); editing = null },
        )
    }
    footnote?.let { FootnoteDialog(it) { footnote = null } }
}

/**
 * Lo primero que se ve en pantalla. Recién abierto el libro, la página puede no contestar nunca y Readium no deja
 * cancelar esa espera: se pregunta aparte, con un límite, y se repite. null = no se sabe.
 */
private suspend fun EpubNavigatorFragment.visibleLocator(scope: CoroutineScope): Locator? {
    repeat(VISIBLE_ATTEMPTS) {
        val answer = scope.async { runCatchingCancellable { firstVisibleElementLocator() }.getOrNull() }
        withTimeoutOrNull(VISIBLE_WAIT_MS) { answer.await() }?.let { return it }
        delay(VISIBLE_WAIT_MS / 2)
    }
    return null
}

private const val VISIBLE_ATTEMPTS = 4
private const val VISIBLE_WAIT_MS = 400L

internal enum class BookSheet { Toc, Settings, Notes, Search, Illustrations, Voice }

internal const val SEARCH_GROUP = "search"
internal const val KEYBOARD_SETTLE_MS = 400L
internal const val ANNOTATION_GROUP = "annotations"
internal val SEARCH_TINT = 0xFFFF9800.toInt()
internal const val SPEECH_GROUP = "speech"
internal val SPEECH_TINT = 0xFFFFC107.toInt()

/** Hueco que el texto deja abajo para [ReadingFooter]. */
private val FOOTER_HEIGHT = 40.dp

@Composable
internal fun BookNavigator(
    vm: BookReaderViewModel,
    state: BookUi,
    landscape: Boolean,
    annotations: List<AnnotationEntity>,
    onNavigator: (EpubNavigatorFragment?) -> Unit,
    onToggleUi: () -> Unit,
    onFootnote: (String) -> Unit,
    onEditAnnotation: (AnnotationEntity) -> Unit,
    onNewNote: (AnnotationEntity) -> Unit,
) {
    val context = LocalContext.current
    val factory = vm.navigatorFactory ?: return
    val toggleUi by rememberUpdatedState(onToggleUi)
    val scope = rememberCoroutineScope()
    val settings by rememberUpdatedState(state.settings)
    val footnote by rememberUpdatedState(onFootnote)
    val edit by rememberUpdatedState(onEditAnnotation)
    val newNote by rememberUpdatedState(onNewNote)
    val currentAnnotations by rememberUpdatedState(annotations)
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }

    val configKey = "${state.settings.colorKey()}-${state.settings.customFontPath.orEmpty()}"
    remember(factory, configKey) {
        BookFragmentFactory.delegate = factory.createFragmentFactory(
            initialLocator = vm.currentLocator.value ?: state.initialLocator,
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
            configuration = EpubNavigatorFragment.Configuration().apply {
                shouldApplyInsetsPadding = false // el recorte de la pantalla lo deja la pantalla de Compose
                servedAssets = listOf("fonts/.*")
                readiumCssRsProperties = state.settings.rsProperties()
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
        )
        true
    }
    DisposableEffect(factory) { onDispose { BookFragmentFactory.delegate = null } }

    /**
     * Pasa página y detecta el final del libro. goForward de Readium devuelve true aunque no haya
     * más páginas (el paso es asíncrono), así que se mira si la posición sigue igual poco después.
     */
    fun forwardOrEnd(nav: EpubNavigatorFragment, animated: Boolean) {
        val before = nav.currentLocator.value
        if (!nav.goForward(animated = animated)) {
            vm.onReachedEnd()
            return
        }
        scope.launch {
            delay(if (animated) 600 else 300)
            vm.onForwardSettled(before, nav.currentLocator.value)
        }
    }

    val tapListener = remember {
        object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                val nav = navigator ?: return false
                val width = nav.view?.width?.takeIf { it > 0 } ?: return false
                val height = nav.view?.height?.takeIf { it > 0 } ?: return false
                val x = event.point.x / width
                val y = event.point.y / height
                val s = settings
                when {
                    // Esquina superior derecha: cambio rápido día/noche.
                    x > 0.85f && y < 0.1f -> vm.updateSettings { it.toggleNight() }
                    // Esquina superior izquierda: marcador rápido (estilo ReadEra).
                    s.cornerBookmarkTap && x < 0.15f && y < 0.1f -> vm.toggleBookmark(nav.currentLocator.value)
                    s.scroll -> toggleUi()
                    else -> when (TapZones.actionAt(s.tapLayout, dev.hondana.app.data.TapInvert.NONE, x, y, rtl = false, vertical = false)) {
                        TapAction.MENU -> toggleUi()
                        TapAction.PREV -> nav.goBackward(animated = s.pageTurnAnimation)
                        TapAction.NEXT -> forwardOrEnd(nav, s.pageTurnAnimation)
                    }
                }
                return true
            }
        }
    }

    // El hueco del texto no depende de si se ven las barras o el pie: si cambiara al abrir el menú, el
    // libro se volvería a paginar y el texto saltaría unas líneas.
    val footer = if (state.settings.showFooter) FOOTER_HEIGHT else 0.dp
    key(configKey) {
        AndroidFragment<EpubNavigatorFragment>(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Vertical))
                .padding(bottom = footer),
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
                nav.go(utterance, animated = false)
            }
        }
    }
    LaunchedEffect(navigator, state.settings, landscape) {
        navigator?.submitPreferences(state.settings.toEpubPreferences(landscape))
    }
    VolumeKeyHandler { direction ->
        val nav = navigator ?: return@VolumeKeyHandler
        if (direction > 0) {
            forwardOrEnd(nav, settings.pageTurnAnimation)
        } else {
            nav.goBackward(animated = settings.pageTurnAnimation)
        }
    }
    DisposableEffect(Unit) { onDispose { onNavigator(null) } }
}

internal const val DICTIONARY_ITEM = 0x48444943
internal const val COPY_ITEM = DICTIONARY_ITEM + 1
internal const val SHARE_ITEM = DICTIONARY_ITEM + 2
internal const val HIGHLIGHT_ITEM = DICTIONARY_ITEM + 3
internal const val NOTE_ITEM = DICTIONARY_ITEM + 4
internal const val TRANSLATE_ITEM = DICTIONARY_ITEM + 5

private suspend fun currentAnnotationsAfterInsert(vm: BookReaderViewModel, id: Long): AnnotationEntity? =
    vm.annotations.first { list -> list.any { it.id == id } }.firstOrNull { it.id == id }

internal data class Palette(val background: Color, val content: Color)

internal fun BookSettings.colorKey(): String = if (keepBookColors) "book-${theme.name}" else "forced"

internal fun Color.toArgbInt(): Int =
    ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()
