@file:OptIn(ExperimentalReadiumApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.hondana.app.ui.reader

import dev.hondana.core.model.runCatchingCancellable
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.compose.AndroidFragment
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.BookFont
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.BookTextAlign
import dev.hondana.app.data.BookTheme
import dev.hondana.app.data.Dictionary
import dev.hondana.app.data.DictionaryProvider
import dev.hondana.app.data.Quotes
import dev.hondana.app.data.ReaderOrientation
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TapLayout
import dev.hondana.app.data.TapZones
import dev.hondana.core.database.AnnotationEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.HyperlinkNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.css.Color as CssColor
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.toUrl
import java.io.File
import org.readium.r2.navigator.preferences.Color as ReadiumColor

@Composable
fun BookReaderScreen(
    seriesId: Long,
    chapterId: Long,
    onBack: () -> Unit,
    onOpenChapter: (Long) -> Unit,
    autoSpeak: Boolean = false,
) {
    val vm: BookReaderViewModel = koinViewModel(key = "book-$chapterId") { parametersOf(seriesId, chapterId) }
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

    ImmersiveMode(hideBars = !showUi)
    ReaderOrientationEffect(state.settings.orientation)
    TrackReading(seriesId, current?.locations?.position ?: current?.locations?.totalProgression)

    LaunchedEffect(autoSpeak, state.publication, navigator) {
        if (autoSpeak && !autoSpoken && state.publication != null && navigator != null) {
            autoSpoken = true
            delay(400L)
            vm.startSpeech(navigator?.firstVisibleElementLocator())
        }
    }

    Box(Modifier.fillMaxSize().background(palette.background)) {
        val publication = state.publication
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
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
                    )
                }
            }
            if (publication != null && state.settings.showFooter && !showUi) {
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

        AnimatedVisibility(showUi && publication != null, enter = fadeIn() + slideInVertically(), exit = fadeOut() + slideOutVertically()) {
            TopBar(
                state = state,
                brightness = state.settings.brightness,
                onBack = onBack,
                onBrightness = { v -> vm.updateSettings { it.copy(brightness = v) } },
                onSpeak = {
                    showUi = false
                    scope.launch { vm.startSpeech(navigator?.firstVisibleElementLocator()) }
                },
                onIllustrations = { sheet = BookSheet.Illustrations },
                onToc = { sheet = BookSheet.Toc },
                onSettings = { sheet = BookSheet.Settings },
                bookmarked = bookmarked,
                onBookmark = { vm.toggleBookmark(navigator?.currentLocator?.value) },
                onNotes = { sheet = BookSheet.Notes },
                onSearch = { sheet = BookSheet.Search },
            )
        }
        AnimatedVisibility(
            showUi && publication != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
        ) {
            BottomBar(
                state = state,
                bookmarked = bookmarked,
                onBookmark = { vm.toggleBookmark(navigator?.currentLocator?.value) },
                onOrientation = { ori -> vm.updateSettings { it.copy(orientation = ori) } },
                onSeek = { value ->
                    scope.launch { publication?.locateProgression(value)?.let { navigator?.go(it) } }
                },
                onOpenChapter = onOpenChapter,
            )
        }
        state.speech?.let { speech ->
            SpeechBar(
                speech = speech,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (showUi) 160.dp else 44.dp),
                onPrevious = vm::previousSentence,
                onToggle = vm::toggleSpeech,
                onNext = vm::nextSentence,
                onSpeed = vm::cycleSpeechSpeed,
                onSleepTimer = vm::setSleepTimer,
                onStop = vm::stopSpeech,
            )
        }
        if (!showUi && state.speech == null && state.finished && state.next != null) {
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
                navigator?.go(link)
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
        BookSheet.Notes -> NotesSheet(
            annotations = annotations,
            onDismiss = { sheet = null },
            onOpen = { a ->
                sheet = null
                showUi = false
                a.toLocator()?.let { navigator?.go(it) }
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
                    navigator?.go(locator)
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
            onDismiss = { editing = null },
            onSave = { vm.updateAnnotation(it); editing = null },
            onDelete = { vm.deleteAnnotation(annotation.id); editing = null },
        )
    }
    footnote?.let { FootnoteDialog(it) { footnote = null } }
}

private enum class BookSheet { Toc, Settings, Notes, Search, Illustrations }

private const val SEARCH_GROUP = "search"
private const val KEYBOARD_SETTLE_MS = 400L
private const val ANNOTATION_GROUP = "annotations"
private val SEARCH_TINT = 0xFFFF9800.toInt()
private const val SPEECH_GROUP = "speech"
private val SPEECH_TINT = 0xFFFFC107.toInt()

internal fun speedLabel(speed: Double): String =
    String.format(java.util.Locale.ROOT, "%.2f", speed).trimEnd('0').trimEnd('.').replace('.', ',')

@Composable
private fun BookNavigator(
    vm: BookReaderViewModel,
    state: BookUi,
    landscape: Boolean,
    annotations: List<AnnotationEntity>,
    onNavigator: (EpubNavigatorFragment?) -> Unit,
    onToggleUi: () -> Unit,
    onFootnote: (String) -> Unit,
    onEditAnnotation: (AnnotationEntity) -> Unit,
) {
    val context = LocalContext.current
    val factory = vm.navigatorFactory ?: return
    val toggleUi by rememberUpdatedState(onToggleUi)
    val scope = rememberCoroutineScope()
    val settings by rememberUpdatedState(state.settings)
    val footnote by rememberUpdatedState(onFootnote)
    val edit by rememberUpdatedState(onEditAnnotation)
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
                    val note = (context as? HyperlinkNavigator.FootnoteContext)?.noteContent ?: return true
                    footnote(note)
                    return false
                }
            },
            configuration = EpubNavigatorFragment.Configuration().apply {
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
                            if (withNote) currentAnnotationsAfterInsert(vm, id)?.let(edit)
                        }
                    },
                )
            },
        )
        true
    }
    DisposableEffect(factory) { onDispose { BookFragmentFactory.delegate = null } }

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
                        TapAction.NEXT -> if (!nav.goForward(animated = s.pageTurnAnimation)) vm.onReachedEnd()
                    }
                }
                return true
            }
        }
    }

    key(configKey) {
        AndroidFragment<EpubNavigatorFragment>(Modifier.fillMaxSize().statusBarsPadding()) { fragment ->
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
            if (!nav.goForward(animated = settings.pageTurnAnimation)) vm.onReachedEnd()
        } else {
            nav.goBackward(animated = settings.pageTurnAnimation)
        }
    }
    DisposableEffect(Unit) { onDispose { onNavigator(null) } }
}

private fun registerBundledFonts(config: EpubNavigatorFragment.Configuration, customFontPath: String?) {
    val bundled = listOf(
        "Merriweather" to "fonts/Merriweather.ttf",
        "Noto Serif" to "fonts/NotoSerif.ttf",
        "Alice" to "fonts/Alice.ttf",
        "Comfortaa" to "fonts/Comfortaa.ttf",
        "Roboto" to "fonts/Roboto.ttf",
    )
    bundled.forEach { (family, path) ->
        config.addFontFamilyDeclaration(FontFamily(family)) {
            addFontFace { addSource(path) }
        }
    }
    if (!customFontPath.isNullOrBlank()) {
        val file = File(customFontPath)
        if (file.exists()) {
            config.addFontFamilyDeclaration(FontFamily("HondanaCustom")) {
                addFontFace { addSource(file.toUrl(isDirectory = false)) }
            }
        }
    }
}

private fun selectionCallback(
    scope: CoroutineScope,
    navigator: () -> EpubNavigatorFragment?,
    bookLanguage: () -> String?,
    provider: () -> DictionaryProvider,
    onHighlight: (selection: Locator, withNote: Boolean) -> Unit,
) = object : ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        menu.add(Menu.NONE, HIGHLIGHT_ITEM, 0, "Subrayar")
        menu.add(Menu.NONE, NOTE_ITEM, 1, "Nota")
        menu.add(Menu.NONE, COPY_ITEM, 2, "Copiar")
        menu.add(Menu.NONE, SHARE_ITEM, 3, "Compartir")
        menu.add(Menu.NONE, TRANSLATE_ITEM, 4, "Traducir")
        menu.add(Menu.NONE, DICTIONARY_ITEM, 5, "Diccionario")
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        if (item.itemId !in setOf(COPY_ITEM, SHARE_ITEM, DICTIONARY_ITEM, TRANSLATE_ITEM, HIGHLIGHT_ITEM, NOTE_ITEM)) return false
        val nav = navigator() ?: return false
        scope.launch {
            val selection = nav.currentSelection()?.locator
            if (item.itemId == HIGHLIGHT_ITEM || item.itemId == NOTE_ITEM) {
                selection?.let { onHighlight(it, item.itemId == NOTE_ITEM) }
                nav.clearSelection()
                return@launch
            }
            val text = selection?.text?.highlight.orEmpty().trim()
            val context = nav.requireContext()
            when (item.itemId) {
                COPY_ITEM -> context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Hondana", text))
                SHARE_ITEM -> context.startActivity(
                    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null),
                )
                TRANSLATE_ITEM -> Dictionary.translateUrlFor(text, bookLanguage())?.let { url ->
                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
                }
                else -> Dictionary.urlFor(text, bookLanguage(), provider())?.let { url ->
                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
                }
            }
            nav.clearSelection()
        }
        mode.finish()
        return true
    }

    override fun onDestroyActionMode(mode: ActionMode) = Unit
}

private const val DICTIONARY_ITEM = 0x48444943
private const val COPY_ITEM = DICTIONARY_ITEM + 1
private const val SHARE_ITEM = DICTIONARY_ITEM + 2
private const val HIGHLIGHT_ITEM = DICTIONARY_ITEM + 3
private const val NOTE_ITEM = DICTIONARY_ITEM + 4
private const val TRANSLATE_ITEM = DICTIONARY_ITEM + 5

private suspend fun currentAnnotationsAfterInsert(vm: BookReaderViewModel, id: Long): AnnotationEntity? =
    vm.annotations.first { list -> list.any { it.id == id } }.firstOrNull { it.id == id }

private fun openExternal(context: Context, url: AbsoluteUrl) {
    runCatchingCancellable { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url.toString())) }
}

@Composable
private fun TopBar(
    state: BookUi,
    brightness: Float?,
    onBack: () -> Unit,
    onBrightness: (Float?) -> Unit,
    onSpeak: () -> Unit,
    onIllustrations: () -> Unit,
    onToc: () -> Unit,
    onSettings: () -> Unit,
    bookmarked: Boolean,
    onBookmark: () -> Unit,
    onNotes: () -> Unit,
    onSearch: () -> Unit,
) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver") }
                Column(Modifier.weight(1f)) {
                    Text(state.series?.title.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val pageStr = if (state.currentPage != null && state.totalPages != null) " · ${state.currentPage}/${state.totalPages}" else ""
                    Text((state.sectionTitle ?: state.chapter?.title.orEmpty()) + pageStr, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (state.illustrations.isNotEmpty()) {
                    IconButton(onClick = onIllustrations) { Icon(Icons.Filled.PhotoLibrary, contentDescription = "Ilustraciones") }
                }
                IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, contentDescription = "Buscar") }
                IconButton(onClick = onSpeak) { Icon(Icons.Filled.Headphones, contentDescription = "Leer en voz alta") }
                IconButton(onClick = onToc) { Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Índice") }
                IconButton(onClick = onNotes) { Icon(Icons.Filled.FormatQuote, contentDescription = "Citas y marcadores") }
                IconButton(onClick = onSettings) { Icon(Icons.Filled.TextFields, contentDescription = "Ajustes de lectura") }
            }
            // Barra de brillo rápida estilo ReadEra con botón Auto
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { onBrightness(if (brightness == null) 0.5f else null) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Default.BrightnessAuto,
                        "Brillo automático",
                        tint = if (brightness == null) MaterialTheme.colorScheme.primary else LocalContentColor.current.copy(alpha = 0.5f),
                        modifier = Modifier.size(20.dp),
                    )
                }
                Slider(
                    value = brightness ?: 0.5f,
                    onValueChange = { onBrightness(it) },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SpeechBar(
    speech: SpeechUi,
    modifier: Modifier,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onSpeed: () -> Unit,
    onSleepTimer: (SleepTimer) -> Unit,
    onStop: () -> Unit,
) {
    var timerMenu by remember { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp, shadowElevation = 6.dp, modifier = modifier) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) { Icon(Icons.Filled.FastRewind, "Frase anterior") }
            IconButton(onClick = onToggle) {
                Icon(if (speech.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (speech.playing) "Pausar" else "Seguir")
            }
            IconButton(onClick = onNext) { Icon(Icons.Filled.FastForward, "Frase siguiente") }
            TextButton(onClick = onSpeed) { Text("${speedLabel(speech.speed)}×") }
            Box {
                IconButton(onClick = { timerMenu = true }) {
                    Icon(
                        Icons.Default.Timer,
                        "Temporizador",
                        tint = if (speech.sleepTimer != SleepTimer.OFF) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    )
                }
                DropdownMenu(expanded = timerMenu, onDismissRequest = { timerMenu = false }) {
                    SleepTimer.entries.forEach { t ->
                        DropdownMenuItem(
                            text = { Text(if (t == speech.sleepTimer) "✓ ${t.label}" else t.label) },
                            onClick = { timerMenu = false; onSleepTimer(t) },
                        )
                    }
                }
            }
            speech.sleepRemainingSec?.let { sec ->
                Text(
                    "%d:%02d".format(sec / 60, sec % 60),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
            IconButton(onClick = onStop) { Icon(Icons.Filled.Close, "Parar") }
        }
    }
}

@Composable
private fun BottomBar(
    state: BookUi,
    bookmarked: Boolean,
    onBookmark: () -> Unit,
    onOrientation: (ReaderOrientation) -> Unit,
    onSeek: (Double) -> Unit,
    onOpenChapter: (Long) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    var value by remember { mutableFloatStateOf(0f) }
    val shown = if (dragging) value else state.progression.toFloat()
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val pageInfo = if (state.currentPage != null && state.totalPages != null) "${state.currentPage} de ${state.totalPages} · " else ""
                Text(
                    "$pageInfo${(shown * 100).toInt()} %",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    var oriMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { oriMenu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Default.ScreenRotation,
                            "Orientación",
                            tint = if (state.settings.orientation != ReaderOrientation.FREE) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(expanded = oriMenu, onDismissRequest = { oriMenu = false }) {
                        ReaderOrientation.entries.forEach { o ->
                            DropdownMenuItem(
                                text = { Text(if (o == state.settings.orientation) "✓ ${o.label()}" else o.label()) },
                                onClick = { oriMenu = false; onOrientation(o) },
                            )
                        }
                    }
                }
                IconButton(onClick = onBookmark, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        "Marcador",
                        tint = if (bookmarked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Box(Modifier.fillMaxWidth()) {
                Slider(
                    value = shown.coerceIn(0f, 1f),
                    onValueChange = { dragging = true; value = it },
                    onValueChangeFinished = { dragging = false; onSeek(value.toDouble()) },
                )
                if (state.chapterMarks.isNotEmpty()) {
                    val markColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                    Canvas(Modifier.fillMaxWidth().height(8.dp).align(Alignment.BottomCenter).padding(horizontal = 10.dp)) {
                        for (m in state.chapterMarks) {
                            drawCircle(markColor, radius = 2.5f, center = Offset(size.width * m, size.height / 2f))
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { state.previous?.let { onOpenChapter(it.id) } }, enabled = state.previous != null) {
                    Text("Volumen anterior")
                }
                TextButton(onClick = { state.next?.let { onOpenChapter(it.id) } }, enabled = state.next != null) {
                    Text("Siguiente volumen")
                }
            }
        }
    }
}

/** Panel flotante compacto con vista previa en vivo (estilo ReadEra). */
@Composable
private fun FloatingSettingsPanel(
    settings: BookSettings,
    onImportFont: () -> Unit,
    onChange: ((BookSettings) -> BookSettings) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 8.dp,
        shadowElevation = 12.dp,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        modifier = modifier.fillMaxWidth(0.76f).heightIn(max = 520.dp),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Ajustes del libro", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Cerrar", Modifier.size(18.dp)) }
            }
            BookSettingsContent(
                settings = settings,
                onImportFont = onImportFont,
                onChange = onChange,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun BookSettingsContent(
    settings: BookSettings,
    onImportFont: () -> Unit,
    onChange: ((BookSettings) -> BookSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth()) {
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf("Texto", "Diseño", "Tema").forEachIndexed { i, title ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title, maxLines = 1) })
            }
        }
        Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (tab) {
                0 -> {
                    Label("Tamaño: ${(settings.fontSize * 100).toInt()} %")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { onChange { it.withFontSize(it.fontSize - BookSettings.FONT_STEP) } }) { Text("A−") }
                        Slider(
                            value = settings.fontSize.toFloat(),
                            onValueChange = { v -> onChange { it.withFontSize(v.toDouble()) } },
                            valueRange = BookSettings.MIN_FONT.toFloat()..BookSettings.MAX_FONT.toFloat(),
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        )
                        OutlinedButton(onClick = { onChange { it.withFontSize(it.fontSize + BookSettings.FONT_STEP) } }) { Text("A+") }
                    }
                    Label("Grosor de fuente: ${"%.1f".format(settings.fontWeight)}")
                    Slider(
                        value = settings.fontWeight.toFloat(),
                        onValueChange = { v -> onChange { it.withFontWeight(v.toDouble()) } },
                        valueRange = 0.5f..2.0f,
                    )
                    Label("Fuente")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BookFont.entries.filter { it != BookFont.CUSTOM || settings.customFontPath != null }.forEach { f ->
                            FilterChip(
                                selected = settings.font == f,
                                onClick = { onChange { it.copy(font = f) } },
                                label = { Text(if (f == BookFont.CUSTOM) settings.customFontName ?: "Propia" else f.label(), maxLines = 1) },
                            )
                        }
                        OutlinedButton(onClick = onImportFont) { Text("+ .ttf/.otf") }
                    }
                }
                1 -> {
                    Label("Alineación")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BookTextAlign.entries.forEach { a ->
                            FilterChip(selected = settings.textAlign == a, onClick = { onChange { it.copy(textAlign = a) } }, label = { Text(a.label()) })
                        }
                    }
                    SwitchRow("Guiones automáticos", settings.hyphens) { v -> onChange { it.copy(hyphens = v) } }
                    Label("Interlineado: ${"%.1f".format(settings.lineHeight)}")
                    Slider(settings.lineHeight.toFloat(), { v -> onChange { it.withLineHeight(v.toDouble()) } }, valueRange = 1.0f..2.2f)
                    Label("Márgenes: ${"%.1f".format(settings.margins)}")
                    Slider(settings.margins.toFloat(), { v -> onChange { it.withMargins(v.toDouble()) } }, valueRange = 0f..3f)
                    Label("Sangría de párrafo: ${"%.1f".format(settings.paragraphIndent)}")
                    Slider(settings.paragraphIndent.toFloat(), { v -> onChange { it.withParagraphIndent(v.toDouble()) } }, valueRange = 0f..2f)
                    Label("Espacio entre párrafos: ${"%.1f".format(settings.paragraphSpacing)}")
                    Slider(settings.paragraphSpacing.toFloat(), { v -> onChange { it.withParagraphSpacing(v.toDouble()) } }, valueRange = 0f..2f)
                    HorizontalDivider()
                    SwitchRow("Dos columnas en horizontal", settings.twoColumnsLandscape) { v -> onChange { it.copy(twoColumnsLandscape = v) } }
                    SwitchRow("Desplazamiento vertical continuo", settings.scroll) { v -> onChange { it.copy(scroll = v) } }
                    SwitchRow("Animación al pasar página", settings.pageTurnAnimation) { v -> onChange { it.copy(pageTurnAnimation = v) } }
                }
                2 -> {
                    Label("Tema de color")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BookTheme.entries.forEach { t ->
                            FilterChip(selected = settings.theme == t, onClick = { onChange { it.copy(theme = t) } }, label = { Text(t.label()) })
                        }
                    }
                    Label("Cambio rápido (esquina sup. der.)")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Día:", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium)
                        listOf(BookTheme.LIGHT, BookTheme.SEPIA, BookTheme.SEPIA_CONTRAST).forEach { t ->
                            FilterChip(settings.dayTheme == t, { onChange { it.copy(dayTheme = t) } }, label = { Text(t.label(), maxLines = 1) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Noche:", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium)
                        listOf(BookTheme.DARK, BookTheme.TWILIGHT, BookTheme.BLACK).forEach { t ->
                            FilterChip(settings.nightTheme == t, { onChange { it.copy(nightTheme = t) } }, label = { Text(t.label(), maxLines = 1) })
                        }
                    }
                    HorizontalDivider()
                    Label("Diccionario por defecto")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DictionaryProvider.entries.forEach { p ->
                            FilterChip(settings.dictionaryProvider == p, { onChange { it.copy(dictionaryProvider = p) } }, label = { Text(p.label()) })
                        }
                    }
                    HorizontalDivider()
                    SwitchRow("Pie de página (progreso, reloj, batería)", settings.showFooter) { v -> onChange { it.copy(showFooter = v) } }
                    SwitchRow("Respetar colores del libro", settings.keepBookColors) { v -> onChange { it.copy(keepBookColors = v) } }
                    SwitchRow("Marcador tocando esquina sup. izq.", settings.cornerBookmarkTap) { v -> onChange { it.copy(cornerBookmarkTap = v) } }
                    SwitchRow("Panel flotante (vista previa en vivo)", settings.floatingSettings) { v -> onChange { it.copy(floatingSettings = v) } }
                }
            }
        }
    }
}

@Composable
private fun NextVolumeCard(next: String, palette: Palette, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        color = palette.background,
        contentColor = palette.content,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.navigationBarsPadding().padding(16.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Volumen terminado", style = MaterialTheme.typography.labelMedium)
                Text(next, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onClick) { Text("Seguir") }
        }
    }
}

@Composable
private fun LoadingState(status: String, palette: Palette) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = palette.content)
        Spacer(Modifier.height(16.dp))
        Text(status, color = palette.content)
    }
}

@Composable
private fun MissingLocalState(message: String, palette: Palette, onRelink: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = palette.content, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRelink) { Text("Localizar archivo") }
        TextButton(onClick = onBack) { Text("Volver") }
    }
}

@Composable
private fun ErrorState(message: String, palette: Palette, onRetry: () -> Unit, onRedownload: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = palette.content, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text("Reintentar") }
        OutlinedButton(onClick = onRedownload) { Text("Volver a descargar") }
        TextButton(onClick = onBack) { Text("Volver") }
    }
}

@Composable
private fun TocSheet(publication: Publication, current: String?, onDismiss: () -> Unit, onSelect: (Link) -> Unit) {
    val entries = remember(publication) {
        publication.tableOfContents.flattenWithDepth().ifEmpty { publication.readingOrder.map { it to 0 } }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text("Índice", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            items(entries) { (link, depth) ->
                val selected = link.title != null && link.title == current
                Text(
                    link.title ?: link.href.toString(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(link) }
                        .padding(start = (24 + depth * 16).dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
                )
            }
        }
    }
}

private fun List<Link>.flattenWithDepth(depth: Int = 0): List<Pair<Link, Int>> =
    flatMap { listOf(it to depth) + it.children.flattenWithDepth(depth + 1) }

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun BookTheme.label() = when (this) {
    BookTheme.LIGHT -> "Día"
    BookTheme.SEPIA -> "Sepia"
    BookTheme.SEPIA_CONTRAST -> "Sepia+"
    BookTheme.DARK -> "Noche"
    BookTheme.DARK_CONTRAST -> "Noche+"
    BookTheme.TWILIGHT -> "Crepúsculo"
    BookTheme.CONSOLE -> "Consola"
    BookTheme.BLACK -> "AMOLED"
}

private fun BookFont.label() = when (this) {
    BookFont.ORIGINAL -> "Del libro"
    BookFont.MERRIWEATHER -> "Merriweather"
    BookFont.NOTO_SERIF -> "Noto Serif"
    BookFont.ALICE -> "Alice"
    BookFont.COMFORTAA -> "Comfortaa"
    BookFont.ROBOTO -> "Roboto"
    BookFont.OPEN_DYSLEXIC -> "OpenDyslexic"
    BookFont.SERIF -> "Serif"
    BookFont.SANS -> "Sans"
    BookFont.CUSTOM -> "Propia"
}

private fun BookTextAlign.label() = when (this) {
    BookTextAlign.ORIGINAL -> "Original"
    BookTextAlign.START -> "Izquierda"
    BookTextAlign.JUSTIFY -> "Justificado"
    BookTextAlign.CENTER -> "Centrado"
}

private fun DictionaryProvider.label() = when (this) {
    DictionaryProvider.AUTO -> "Auto"
    DictionaryProvider.RAE -> "RAE"
    DictionaryProvider.WIKTIONARY -> "Wiktionary"
    DictionaryProvider.GOOGLE_TRANSLATE -> "Google"
    DictionaryProvider.DEEPL -> "DeepL"
    DictionaryProvider.WEB -> "Web"
}

private data class Palette(val background: Color, val content: Color)

private fun BookTheme.palette(): Palette = when (this) {
    BookTheme.LIGHT -> Palette(Color(0xFFFFFFFF), Color(0xFF141414))
    BookTheme.SEPIA -> Palette(Color(0xFFFAF4E8), Color(0xFF2B2318))
    BookTheme.SEPIA_CONTRAST -> Palette(Color(0xFFF3E6C8), Color(0xFF120C06))
    BookTheme.DARK -> Palette(Color(0xFF1C1B1F), Color(0xFFE6E1E5))
    BookTheme.DARK_CONTRAST -> Palette(Color(0xFF121212), Color(0xFFFFFFFF))
    BookTheme.TWILIGHT -> Palette(Color(0xFF1B2432), Color(0xFFD5DCE6))
    BookTheme.CONSOLE -> Palette(Color(0xFF0A140D), Color(0xFF9EE8A6))
    BookTheme.BLACK -> Palette(Color(0xFF000000), Color(0xFFBDBDBD))
}

internal fun BookSettings.toEpubPreferences(landscape: Boolean = false): EpubPreferences {
    val palette = theme.palette()
    val dark = theme.isDark
    return EpubPreferences(
        theme = when {
            keepBookColors -> Theme.LIGHT
            theme == BookTheme.LIGHT -> Theme.LIGHT
            theme == BookTheme.SEPIA || theme == BookTheme.SEPIA_CONTRAST -> Theme.SEPIA
            else -> Theme.DARK
        },
        backgroundColor = if (keepBookColors || dark || theme == BookTheme.SEPIA_CONTRAST) ReadiumColor(palette.background.toArgbInt()) else null,
        textColor = if (!keepBookColors && (dark || theme == BookTheme.SEPIA_CONTRAST)) ReadiumColor(palette.content.toArgbInt()) else null,
        fontSize = fontSize,
        fontWeight = fontWeight.takeIf { it != 1.0 },
        fontFamily = when (font) {
            BookFont.ORIGINAL -> null
            BookFont.MERRIWEATHER -> FontFamily("Merriweather")
            BookFont.NOTO_SERIF -> FontFamily("Noto Serif")
            BookFont.ALICE -> FontFamily("Alice")
            BookFont.COMFORTAA -> FontFamily("Comfortaa")
            BookFont.ROBOTO -> FontFamily("Roboto")
            BookFont.OPEN_DYSLEXIC -> FontFamily.OPEN_DYSLEXIC
            BookFont.SERIF -> FontFamily.SERIF
            BookFont.SANS -> FontFamily.SANS_SERIF
            BookFont.CUSTOM -> if (!customFontPath.isNullOrBlank()) FontFamily("HondanaCustom") else null
        },
        publisherStyles = false,
        lineHeight = lineHeight,
        pageMargins = margins,
        paragraphIndent = paragraphIndent.takeIf { it > 0.0 },
        paragraphSpacing = paragraphSpacing.takeIf { it > 0.0 },
        textAlign = when (textAlign) {
            BookTextAlign.ORIGINAL -> null
            BookTextAlign.START -> TextAlign.START
            BookTextAlign.JUSTIFY -> TextAlign.JUSTIFY
            BookTextAlign.CENTER -> TextAlign.CENTER
        },
        hyphens = hyphens,
        scroll = scroll,
        columnCount = if (twoColumnsLandscape && landscape && !scroll) ColumnCount.TWO else ColumnCount.ONE,
    )
}

internal fun BookSettings.rsProperties(): RsProperties {
    val palette = theme.palette()
    val dark = theme.isDark
    return RsProperties(
        textColor = CssColor.Int(palette.content.toArgbInt()),
        backgroundColor = CssColor.Int(palette.background.toArgbInt()),
        linkColor = CssColor.Int(if (dark) 0xFF63CAFF.toInt() else 0xFF0000EE.toInt()),
        visitedColor = CssColor.Int(if (dark) 0xFF0099E5.toInt() else 0xFF551A8B.toInt()),
    )
}

internal fun BookSettings.colorKey(): String = if (keepBookColors) "book-${theme.name}" else "forced"

private fun Color.toArgbInt(): Int =
    ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()
