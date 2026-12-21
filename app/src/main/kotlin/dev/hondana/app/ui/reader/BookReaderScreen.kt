@file:OptIn(ExperimentalReadiumApi::class, ExperimentalMaterial3Api::class)

package dev.hondana.app.ui.reader

import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.BookmarkBorder
import dev.hondana.app.data.Quotes
import dev.hondana.core.database.AnnotationEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.epub.css.Color as CssColor
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.navigator.HyperlinkNavigator
import org.readium.r2.shared.publication.Locator
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.compose.AndroidFragment
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.BookFont
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.BookTheme
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import android.widget.Toast
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import dev.hondana.app.data.Dictionary
import kotlinx.coroutines.CoroutineScope
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.navigator.preferences.Color as ReadiumColor

@Composable
fun BookReaderScreen(
    seriesId: Long,
    chapterId: Long,
    onBack: () -> Unit,
    onOpenChapter: (Long) -> Unit,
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
    val bookmarked = remember(current, annotations) { vm.bookmarkAt(current, annotations) != null }

    ImmersiveMode(hideBars = !showUi)
    TrackReading(seriesId, current?.locations?.position ?: current?.locations?.totalProgression)

    Box(Modifier.fillMaxSize().background(palette.background)) {
        val publication = state.publication
        when {
            state.error != null -> ErrorState(state.error!!, palette, onRetry = { vm.retry() }, onRedownload = { vm.retry(redownload = true) }, onBack = onBack)
            publication == null -> LoadingState(state.status, palette)
            else -> BookNavigator(
                vm = vm,
                state = state,
                annotations = annotations,
                onNavigator = { navigator = it },
                onToggleUi = { showUi = !showUi },
                onFootnote = { footnote = it },
                onEditAnnotation = { editing = it },
            )
        }
        ReaderBrightness(state.settings.brightness)
        if (publication != null && state.settings.brightnessEdge) {
            BrightnessEdge(
                value = state.settings.brightness,
                modifier = Modifier.align(Alignment.CenterStart),
                onChange = { v -> vm.updateSettings { it.copy(brightness = v) } },
                onTap = { if (state.settings.scroll) showUi = !showUi else navigator?.goBackward(animated = true) },
            )
        }

        AnimatedVisibility(showUi && publication != null, enter = fadeIn() + slideInVertically(), exit = fadeOut() + slideOutVertically()) {
            TopBar(
                title = state.series?.title.orEmpty(),
                subtitle = state.chapter?.title.orEmpty(),
                onBack = onBack,
                onSpeak = {
                    showUi = false
                    scope.launch { vm.startSpeech(navigator?.firstVisibleElementLocator()) }
                },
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
                onSeek = { value ->
                    scope.launch { publication?.locateProgression(value)?.let { navigator?.go(it) } }
                },
                onOpenChapter = onOpenChapter,
            )
        }
        state.speech?.let { speech ->
            SpeechBar(
                speech = speech,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (showUi) 150.dp else 16.dp),
                onPrevious = vm::previousSentence,
                onToggle = vm::toggleSpeech,
                onNext = vm::nextSentence,
                onSpeed = vm::cycleSpeechSpeed,
                onStop = vm::stopSpeech,
            )
        }
        if (!showUi && state.speech == null && state.finished && state.next != null) {
            NextVolumeCard(
                next = state.next!!.title,
                palette = palette,
                modifier = Modifier.align(Alignment.BottomCenter),
                onClick = { onOpenChapter(state.next!!.id) },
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
        BookSheet.Settings -> SettingsSheet(state.settings, onDismiss = { sheet = null }, onChange = vm::updateSettings)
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
                    // Se espera a que se cierren la hoja y el teclado: si no, Readium vuelve a paginar
                    // después del salto y el resultado queda en la página anterior.
                    delay(KEYBOARD_SETTLE_MS)
                    navigator?.go(locator)
                    navigator?.applyDecorations(listOf(Decoration("hit", locator, Decoration.Style.Highlight(tint = SEARCH_TINT))), SEARCH_GROUP)
                }
            },
        )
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

private enum class BookSheet { Toc, Settings, Notes, Search }

private const val SEARCH_GROUP = "search"
private const val KEYBOARD_SETTLE_MS = 400L
private const val ANNOTATION_GROUP = "annotations"
private val SEARCH_TINT = 0xFFFF9800.toInt()

private const val SPEECH_GROUP = "speech"

/** 1.0 → "1", 1.25 → "1,25". */
internal fun speedLabel(speed: Double): String =
    String.format(java.util.Locale.ROOT, "%.2f", speed).trimEnd('0').trimEnd('.').replace('.', ',')
private const val SPEECH_TINT = 0xFFFFC107.toInt()

@Composable
private fun BookNavigator(
    vm: BookReaderViewModel,
    state: BookUi,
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
    val scroll by rememberUpdatedState(state.settings.scroll)
    val footnote by rememberUpdatedState(onFootnote)
    val edit by rememberUpdatedState(onEditAnnotation)
    val currentAnnotations by rememberUpdatedState(annotations)
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }

    // El fragmento de Readium se crea con la fábrica del libro abierto (ver BookFragmentFactory).
    // Los colores base van en la configuración del fragmento: al cambiar de tema se recrea en la
    // misma posición.
    val colorKey = state.settings.colorKey()
    remember(factory, colorKey) {
        BookFragmentFactory.delegate = factory.createFragmentFactory(
            initialLocator = vm.currentLocator.value ?: state.initialLocator,
            initialPreferences = state.settings.toEpubPreferences(),
            listener = object : EpubNavigatorFragment.Listener {
                override fun onExternalLinkActivated(url: AbsoluteUrl) = openExternal(context, url)

                // Las notas al pie se muestran en una ventana en lugar de saltar a ellas.
                override fun shouldFollowInternalLink(link: Link, context: HyperlinkNavigator.LinkContext?): Boolean {
                    val note = (context as? HyperlinkNavigator.FootnoteContext)?.noteContent ?: return true
                    footnote(note)
                    return false
                }
            },
            configuration = EpubNavigatorFragment.Configuration().apply {
                readiumCssRsProperties = state.settings.rsProperties()
                selectionActionModeCallback = dictionaryCallback(
                    scope, { navigator }, { state.publication?.metadata?.language?.code },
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
                val x = event.point.x / width
                val height = nav.view?.height?.takeIf { it > 0 } ?: return false
                val y = event.point.y / height
                when {
                    // Esquina superior derecha: cambio rápido día/noche.
                    x > 0.85f && y < 0.1f -> vm.updateSettings { it.toggleNight() }
                    scroll || x in 0.3f..0.7f -> toggleUi()
                    x < 0.3f -> nav.goBackward(animated = true)
                    else -> if (!nav.goForward(animated = true)) vm.onReachedEnd()
                }
                return true
            }
        }
    }

    key(colorKey) {
        AndroidFragment<EpubNavigatorFragment>(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) { fragment ->
            if (navigator !== fragment) {
                navigator?.removeInputListener(tapListener)
                navigator = fragment
                fragment.addInputListener(tapListener)
                onNavigator(fragment)
            }
        }
    }

    LaunchedEffect(navigator) { navigator?.currentLocator?.collect(vm::onLocator) }
    // Citas subrayadas; al tocar una se abre su nota.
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
    // Lectura en voz alta: resalta la frase que se lee y pasa de página con ella.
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
    LaunchedEffect(navigator, state.settings) { navigator?.submitPreferences(state.settings.toEpubPreferences()) }
    VolumeKeyHandler { direction ->
        val nav = navigator ?: return@VolumeKeyHandler
        if (direction > 0) {
            if (!nav.goForward(animated = true)) vm.onReachedEnd()
        } else {
            nav.goBackward(animated = true)
        }
    }
    DisposableEffect(Unit) { onDispose { onNavigator(null) } }
}

/**
 * Añade "Diccionario" al menú de texto seleccionado (junto a Copiar, Compartir, Traducir…). Busca la
 * selección en la RAE o en Wiktionary según el idioma del libro.
 */
private fun dictionaryCallback(
    scope: CoroutineScope,
    navigator: () -> EpubNavigatorFragment?,
    bookLanguage: () -> String?,
    onHighlight: (selection: Locator, withNote: Boolean) -> Unit,
) = object : ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        menu.add(Menu.NONE, HIGHLIGHT_ITEM, 0, "Subrayar")
        menu.add(Menu.NONE, NOTE_ITEM, 0, "Nota")
        // Con un menú propio, Readium no añade los del sistema: se ponen aquí Copiar y Compartir.
        menu.add(Menu.NONE, COPY_ITEM, 0, "Copiar")
        menu.add(Menu.NONE, SHARE_ITEM, 1, "Compartir")
        menu.add(Menu.NONE, DICTIONARY_ITEM, 2, "Diccionario")
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        if (item.itemId !in setOf(COPY_ITEM, SHARE_ITEM, DICTIONARY_ITEM, HIGHLIGHT_ITEM, NOTE_ITEM)) return false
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
                else -> Dictionary.urlFor(text, bookLanguage())?.let { url ->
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

/** La cita recién creada, para abrir su nota. */
private suspend fun currentAnnotationsAfterInsert(vm: BookReaderViewModel, id: Long): AnnotationEntity? =
    vm.annotations.first { list -> list.any { it.id == id } }.firstOrNull { it.id == id }

private fun openExternal(context: Context, url: AbsoluteUrl) {
    runCatching { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url.toString())) }
}

@Composable
private fun TopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onSpeak: () -> Unit,
    onToc: () -> Unit,
    onSettings: () -> Unit,
    bookmarked: Boolean,
    onBookmark: () -> Unit,
    onNotes: () -> Unit,
    onSearch: () -> Unit,
) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver") }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, contentDescription = "Buscar en el libro") }
            IconButton(onClick = onBookmark) {
                Icon(
                    if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = if (bookmarked) "Quitar marcador" else "Añadir marcador",
                )
            }
            IconButton(onClick = onSpeak) { Icon(Icons.Filled.Headphones, contentDescription = "Leer en voz alta") }
            IconButton(onClick = onToc) { Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Índice") }
            IconButton(onClick = onNotes) { Icon(Icons.Filled.FormatQuote, contentDescription = "Marcadores y citas") }
            IconButton(onClick = onSettings) { Icon(Icons.Filled.TextFields, contentDescription = "Ajustes de lectura") }
        }
    }
}

/** Controles de la lectura en voz alta: frase anterior, pausa, frase siguiente, velocidad y parar. */
@Composable
private fun SpeechBar(
    speech: SpeechUi,
    modifier: Modifier,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onSpeed: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp, shadowElevation = 6.dp, modifier = modifier) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) { Icon(Icons.Filled.FastRewind, "Frase anterior") }
            IconButton(onClick = onToggle) {
                Icon(if (speech.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (speech.playing) "Pausar" else "Seguir leyendo")
            }
            IconButton(onClick = onNext) { Icon(Icons.Filled.FastForward, "Frase siguiente") }
            TextButton(onClick = onSpeed) { Text("${speedLabel(speech.speed)}×") }
            IconButton(onClick = onStop) { Icon(Icons.Filled.Close, "Parar la lectura") }
        }
    }
}

@Composable
private fun BottomBar(state: BookUi, onSeek: (Double) -> Unit, onOpenChapter: (Long) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var value by remember { mutableFloatStateOf(0f) }
    val shown = if (dragging) value else state.progression.toFloat()
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.sectionTitle ?: state.chapter?.title.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("${(shown * 100).toInt()} %", style = MaterialTheme.typography.labelLarge)
            }
            Slider(
                value = shown.coerceIn(0f, 1f),
                onValueChange = { dragging = true; value = it },
                onValueChangeFinished = { dragging = false; onSeek(value.toDouble()) },
            )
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
private fun ErrorState(message: String, palette: Palette, onRetry: () -> Unit, onRedownload: () -> Unit, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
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
private fun SettingsSheet(settings: BookSettings, onDismiss: () -> Unit, onChange: ((BookSettings) -> BookSettings) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Label("Tema")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BookTheme.entries.forEach { theme ->
                    FilterChip(selected = settings.theme == theme, onClick = { onChange { it.copy(theme = theme) } }, label = { Text(theme.label()) })
                }
            }

            Label("Tamaño del texto: ${(settings.fontSize * 100).toInt()} %")
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { onChange { it.withFontSize(it.fontSize - BookSettings.FONT_STEP) } }) { Text("A−") }
                Slider(
                    value = settings.fontSize.toFloat(),
                    onValueChange = { v -> onChange { it.withFontSize(v.toDouble()) } },
                    valueRange = BookSettings.MIN_FONT.toFloat()..BookSettings.MAX_FONT.toFloat(),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                OutlinedButton(onClick = { onChange { it.withFontSize(it.fontSize + BookSettings.FONT_STEP) } }) { Text("A+") }
            }

            Label("Fuente")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BookFont.entries.forEach { font ->
                    FilterChip(selected = settings.font == font, onClick = { onChange { it.copy(font = font) } }, label = { Text(font.label()) })
                }
            }

            Label("Interlineado: ${"%.1f".format(settings.lineHeight)}")
            Slider(
                value = settings.lineHeight.toFloat(),
                onValueChange = { v -> onChange { it.withLineHeight(v.toDouble()) } },
                valueRange = 1.0f..2.2f,
            )

            Label("Márgenes: ${"%.1f".format(settings.margins)}")
            Slider(
                value = settings.margins.toFloat(),
                onValueChange = { v -> onChange { it.withMargins(v.toDouble()) } },
                valueRange = 0f..3f,
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SwitchRow("Texto justificado", settings.justify) { v -> onChange { it.copy(justify = v) } }
            SwitchRow("Desplazamiento continuo (sin páginas)", settings.scroll) { v -> onChange { it.copy(scroll = v) } }
            SwitchRow("Respetar los colores del libro (p. ej. nombres de personajes)", settings.keepBookColors) { v -> onChange { it.copy(keepBookColors = v) } }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Label(settings.brightness?.let { "Brillo: ${(it * 100).toInt()} %" } ?: "Brillo: el del sistema")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = settings.brightness ?: 0.6f,
                    onValueChange = { v -> onChange { it.copy(brightness = v) } },
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onChange { it.copy(brightness = null) } }, enabled = settings.brightness != null) { Text("Sistema") }
            }
            SwitchRow("Cambiar el brillo deslizando por el borde izquierdo", settings.brightnessEdge) { v -> onChange { it.copy(brightnessEdge = v) } }
            Text(
                "Toca la esquina superior derecha de la página para cambiar entre tema de día y de noche.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun BookTheme.label() = when (this) {
    BookTheme.LIGHT -> "Claro"
    BookTheme.SEPIA -> "Sepia"
    BookTheme.DARK -> "Oscuro"
    BookTheme.BLACK -> "Negro"
}

private fun BookFont.label() = when (this) {
    BookFont.ORIGINAL -> "Del libro"
    BookFont.SERIF -> "Serif"
    BookFont.SANS -> "Sans"
}

private data class Palette(val background: Color, val content: Color)

private fun BookTheme.palette(): Palette = when (this) {
    BookTheme.LIGHT -> Palette(Color(0xFFFFFFFF), Color(0xFF121212))
    BookTheme.SEPIA -> Palette(Color(0xFFFAF4E8), Color(0xFF121212))
    BookTheme.DARK -> Palette(Color(0xFF1C1B1F), Color(0xFFE6E1E5))
    BookTheme.BLACK -> Palette(Color(0xFF000000), Color(0xFFBDBDBD))
}

/** Traduce los ajustes de la app a las preferencias de Readium. */
internal fun BookSettings.toEpubPreferences(): EpubPreferences {
    val palette = theme.palette()
    val dark = theme == BookTheme.DARK || theme == BookTheme.BLACK
    return EpubPreferences(
        // Los temas sepia y noche de Readium CSS ponen "color: inherit !important" a todo y borran
        // los colores del libro. Respetándolos, se usa el tema base: el fondo va como preferencia
        // (solo afecta al fondo) y el color del texto como propiedad base, sin forzar (ver rsProperties).
        theme = when {
            keepBookColors -> Theme.LIGHT
            theme == BookTheme.LIGHT -> Theme.LIGHT
            theme == BookTheme.SEPIA -> Theme.SEPIA
            else -> Theme.DARK
        },
        backgroundColor = if (keepBookColors || dark) ReadiumColor(palette.background.toArgbInt()) else null,
        textColor = if (!keepBookColors && dark) ReadiumColor(palette.content.toArgbInt()) else null,
        fontSize = fontSize,
        fontFamily = when (font) {
            BookFont.ORIGINAL -> null
            BookFont.SERIF -> FontFamily.SERIF
            BookFont.SANS -> FontFamily.SANS_SERIF
        },
        // Sin desactivar los estilos del editor, Readium ignora interlineado, márgenes y alineación.
        publisherStyles = false,
        lineHeight = lineHeight,
        pageMargins = margins,
        textAlign = if (justify) TextAlign.JUSTIFY else TextAlign.START,
        hyphens = justify,
        scroll = scroll,
    )
}

/** Colores base del texto y de los enlaces, sin "!important": el libro puede cambiarlos. */
internal fun BookSettings.rsProperties(): RsProperties {
    val palette = theme.palette()
    val dark = theme == BookTheme.DARK || theme == BookTheme.BLACK
    return RsProperties(
        textColor = CssColor.Int(palette.content.toArgbInt()),
        backgroundColor = CssColor.Int(palette.background.toArgbInt()),
        linkColor = CssColor.Int(if (dark) 0xFF63CAFF.toInt() else 0xFF0000EE.toInt()),
        visitedColor = CssColor.Int(if (dark) 0xFF0099E5.toInt() else 0xFF551A8B.toInt()),
    )
}

/** Cambia cuando hay que recrear el lector para aplicar los colores base (no se pueden cambiar en vivo). */
internal fun BookSettings.colorKey(): String = if (keepBookColors) "book-${theme.name}" else "forced"

private fun Color.toArgbInt(): Int =
    ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()
