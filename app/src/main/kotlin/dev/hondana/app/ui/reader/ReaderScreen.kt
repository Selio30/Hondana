package dev.hondana.app.ui.reader

import androidx.compose.runtime.key
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import dev.hondana.core.model.runCatchingCancellable
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.ReaderBackground
import dev.hondana.app.data.userMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun ReaderScreen(
    seriesId: Long,
    chapterId: Long,
    onBack: () -> Unit,
    onOpenChapter: (Long) -> Unit,
    vm: ReaderViewModel = koinViewModel { parametersOf(seriesId, chapterId) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var showUi by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val auto = remember { AutoAdvance() }

    val settings = state.settings
    ImmersiveMode(hideBars = !showUi)
    ReaderOrientationEffect(settings.orientation.takeIf { state.series != null })

    val look = remember(settings) { PageLook.from(settings) }
    val context = LocalContext.current
    val actionScope = rememberCoroutineScope()
    var menuPage by remember { mutableStateOf<ReaderItem.Page?>(null) }

    val relinkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::relinkLocalFile)
    }

    // Fondo automático: el color del borde de cada página, que se apunta al cargarla. Los filtros se le ponen aquí, para que cambie con ellos.
    val edges = remember { mutableStateMapOf<String, Color>() }
    var lastEdge by remember { mutableStateOf<Color?>(null) }
    val edge = state.current?.let { edges[it.key()] }
    LaunchedEffect(edge) { if (edge != null) lastEdge = edge }
    val rawBg = when {
        settings.eink -> Color.White
        settings.background == ReaderBackground.BLACK -> Color.Black
        settings.background == ReaderBackground.GRAY -> Color(0xFF202125)
        settings.background == ReaderBackground.WHITE -> Color.White
        else -> (edge ?: lastEdge)?.let(look::seen) ?: Color.Black
    }
    val readerBg by animateColorAsState(rawBg, label = "fondo")
    val ink = if (rawBg.luminance() > 0.5f) Color.Black else Color.White

    // Con las páginas ya puestas: si no, abrir por la 50 contaría como haber pasado una.
    if (state.items.isNotEmpty()) state.series?.let { TrackReading(it.id, state.currentIndex) }

    // Destello al pasar página (pantallas e-ink).
    var flashOn by remember { mutableStateOf(false) }
    var turns by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.currentIndex) {
        turns++
        if (!settings.flash || turns <= 1 || (turns - 1) % settings.flashEvery.coerceAtLeast(1) != 0) return@LaunchedEffect
        try {
            flashOn = true
            delay(FLASH_MS)
        } finally {
            flashOn = false
        }
    }

    Box(Modifier.fillMaxSize().background(readerBg)) {
        // Android ya no deja apartar la ventana de la cámara: se aparta el contenido.
        val cutout = if (settings.cutoutShort) Modifier else Modifier.windowInsetsPadding(WindowInsets.displayCutout)
        Box(Modifier.fillMaxSize().then(cutout).tint(settings, readerBg)) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.missingLocalFile -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        state.message ?: stringResource(R.string.archivo_local_no_encontrado),
                        color = ink,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { relinkPicker.launch(arrayOf("*/*")) }) {
                        Text(stringResource(R.string.localizar_archivo))
                    }
                }
                state.message != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.message!!, color = ink, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { vm.retry() }) { Text(stringResource(R.string.reintentar)) }
                }
                // La posición que Android guarda de la pantalla solo vale para el lector que la guardó: uno nuevo sabe por dónde se va.
                state.items.isNotEmpty() -> key(vm.session) {
                    val actions = ReaderActions(
                        onColor = if (settings.background == ReaderBackground.AUTO && !settings.eink) { page, color -> edges[page.key()] = color } else null,
                        onLongPress = { menuPage = it },
                        onToggleMenu = { showUi = !showUi },
                    )
                    if (state.mode.paged) SidewaysPages(vm, state, look, ink, auto, actions) else VerticalPages(vm, state, look, ink, auto, showUi, actions)
                }
            }
        }

        if (flashOn) Box(Modifier.fillMaxSize().background(if (settings.flashWhite) Color.White else Color.Black))
        if (settings.dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = settings.dim)))

        // Indicador discreto de página siempre visible
        if (settings.showPageNumber && !showUi && state.items.isNotEmpty()) {
            (state.current as? ReaderItem.Page)?.let { page ->
                // Con el contorno se lee sobre cualquier página, también sobre una blanca.
                Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp)) {
                    val number = "${page.index + 1} / ${page.total}"
                    val style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(number, color = Color.Black, style = style.copy(drawStyle = Stroke(width = 6f, join = StrokeJoin.Round)), modifier = Modifier.clearAndSetSemantics { })
                    Text(number, color = Color.White, style = style)
                }
            }
        }

        // Control flotante de auto-scroll
        if (auto.active && !showUi) {
            Surface(
                shape = CircleShape,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 32.dp),
            ) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { auto.speed = (auto.speed - 0.5f).coerceAtLeast(0.5f) }) { Text("−") }
                    Text("${auto.speed}×", style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { auto.speed = (auto.speed + 0.5f).coerceAtMost(3f) }) { Text("+") }
                    IconButton(onClick = { auto.active = false }) { Icon(Icons.Default.Pause, stringResource(R.string.pausar)) }
                }
            }
        }

        if (showUi) SideButtonsBackdrop(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            AnimatedVisibility(showUi || state.message != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                MangaTopBar(
                    state = state,
                    autoScroll = auto.active,
                    onBack = onBack,
                    onBookmark = vm::toggleCurrentBookmark,
                    onToggleAutoScroll = { auto.active = !auto.active; if (auto.active) showUi = false },
                )
            }
            AnimatedVisibility(showUi && state.items.isNotEmpty(), enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                BottomOverlay(
                    state = state,
                    nextOnLeft = state.mode.nextOnLeft,
                    onOpenChapter = onOpenChapter,
                    onMode = vm::setMode,
                    onOrientation = { ori -> vm.setSeriesProfile { it.copy(orientation = ori) } },
                    onToggleCrop = {
                        val next = !settings.cropBorders
                        vm.updateSettings { it.copy(cropBorders = next) }
                        vm.setSeriesProfile { it.copy(cropBorders = next) }
                    },
                    onOpenSettings = { showSettings = true },
                )
            }
        }
    }

    if (showSettings) {
        ReaderSettingsSheet(
            mode = state.mode,
            settings = settings,
            profile = state.profile,
            onMode = vm::setMode,
            onProfile = vm::setSeriesProfile,
            onChange = vm::updateSettings,
            onDismiss = { showSettings = false },
        )
    }

    menuPage?.let { page ->
        PageMenu(
            page = page,
            onDismiss = { menuPage = null },
            onAction = { action ->
                menuPage = null
                actionScope.launch {
                    val message = runCatchingCancellable {
                        val bitmap = PageActions.bitmap(context, page.ref.url)
                        val name = PageActions.fileName(state.series?.title.orEmpty(), state.chapters.firstOrNull { it.id == page.chapterId }?.title.orEmpty(), page.index + 1)
                        when (action) {
                            PageAction.SAVE -> "Guardada en ${PageActions.save(context, bitmap, name)}"
                            PageAction.SHARE -> { PageActions.share(context, PageActions.shareableUri(context, bitmap)); null }
                            PageAction.COPY -> { PageActions.copy(context, PageActions.shareableUri(context, bitmap)); "Página copiada" }
                            PageAction.COVER -> { vm.setCover(bitmap); "Portada de la serie cambiada" }
                        }
                    }.getOrElse { "No se pudo: ${it.userMessage()}" }
                    message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                }
            },
        )
    }
}

internal const val FLASH_MS = 120L
