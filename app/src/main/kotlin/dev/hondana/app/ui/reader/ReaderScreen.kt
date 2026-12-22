package dev.hondana.app.ui.reader

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import dev.hondana.core.model.runCatchingCancellable
import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.DoublePage
import dev.hondana.app.data.ReaderBackground
import dev.hondana.app.data.Spreads
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TapZones
import dev.hondana.app.data.VerticalNavPosition
import dev.hondana.app.data.userMessage
import dev.hondana.core.model.ReadingMode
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
    var autoScrollActive by remember { mutableStateOf(false) }
    var autoScrollSpeed by remember { mutableFloatStateOf(1f) }
    var sampledBg by remember { mutableStateOf(Color.Black) }

    val settings = state.settings
    ImmersiveMode(hideBars = !showUi)
    ReaderOrientationEffect(settings.orientation)

    val look = remember(settings) { PageLook.from(settings) }
    val context = LocalContext.current
    val actionScope = rememberCoroutineScope()
    var menuPage by remember { mutableStateOf<ReaderItem.Page?>(null) }
    val rtl = state.mode == ReadingMode.PAGED_RTL
    val isVertical = state.mode == ReadingMode.VERTICAL || state.mode == ReadingMode.WEBTOON
    fun actionAt(pos: Offset, size: IntSize, vertical: Boolean): TapAction =
        TapZones.actionAt(settings.tapLayout, settings.tapInvert, pos.x / size.width.coerceAtLeast(1), pos.y / size.height.coerceAtLeast(1), rtl, vertical)

    val relinkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::relinkLocalFile)
    }

    val rawBg = when {
        settings.eink -> Color.White
        settings.background == ReaderBackground.BLACK -> Color.Black
        settings.background == ReaderBackground.GRAY -> Color(0xFF202125)
        settings.background == ReaderBackground.WHITE -> Color.White
        else -> sampledBg
    }
    val readerBg by animateColorAsState(rawBg, label = stringResource(R.string.readerbg))

    state.series?.let { TrackReading(it.id, state.currentIndex) }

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
        Box(Modifier.fillMaxSize().then(cutout).tint(settings)) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.missingLocalFile -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        state.message ?: stringResource(R.string.archivo_local_no_encontrado),
                        color = if (settings.eink || settings.background == ReaderBackground.WHITE) Color.Black else Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { relinkPicker.launch(arrayOf("*/*")) }) {
                        Text(stringResource(R.string.localizar_archivo))
                    }
                }
                state.message != null -> Text(
                    state.message!!,
                    Modifier.align(Alignment.Center).padding(24.dp),
                    color = if (settings.eink || settings.background == ReaderBackground.WHITE) Color.Black else Color.White,
                    textAlign = TextAlign.Center,
                )
                state.items.isNotEmpty() -> {
                    val scope = rememberCoroutineScope()
                    if (isVertical) {
                        val list = rememberLazyListState(initialFirstVisibleItemIndex = state.startIndex)
                        LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect(vm::onPosition) }
                        fun scroll(dir: Int) = scope.launch {
                            val delta = dir * list.viewportHeight() * 0.8f
                            if (settings.eink) list.scrollBy(delta) else list.animateScrollBy(delta)
                        }
                        LaunchedEffect(autoScrollActive, autoScrollSpeed) {
                            while (autoScrollActive) {
                                list.scrollBy(3f * autoScrollSpeed)
                                delay(16L)
                            }
                        }
                        VolumeKeyHandler { dir -> scroll(if (settings.invertVolumeKeys) -dir else dir) }
                        SliderJump(state) { scope.launch { list.scrollToItem(it) } }
                        VerticalReader(
                            state = state,
                            list = list,
                            look = look,
                            gap = state.mode == ReadingMode.VERTICAL,
                            sidePaddingPercent = settings.webtoonSidePadding,
                            autoSample = settings.background == ReaderBackground.AUTO,
                            onSample = { sampledBg = it },
                            onLongPress = { menuPage = it },
                        ) { pos, size ->
                            autoScrollActive = false
                            when (actionAt(pos, size, vertical = true)) {
                                TapAction.MENU -> showUi = !showUi
                                TapAction.NEXT -> scroll(+1)
                                TapAction.PREV -> scroll(-1)
                            }
                        }
                        if (settings.verticalNavigator != VerticalNavPosition.OFF && !showUi) {
                            val chId = state.current?.chapterId
                            val range = chId?.let(state::pageRange) ?: IntRange.EMPTY
                            if (!range.isEmpty() && range.last > range.first) {
                                VerticalQuickNav(
                                    progress = (state.currentIndex - range.first).toFloat() / (range.last - range.first).coerceAtLeast(1),
                                    onLeft = settings.verticalNavigator == VerticalNavPosition.LEFT,
                                    onSeek = { frac ->
                                        val idx = range.first + (frac * (range.last - range.first)).toInt()
                                        scope.launch { list.scrollToItem(idx.coerceIn(range.first, range.last)) }
                                    },
                                    modifier = Modifier.align(
                                        if (settings.verticalNavigator == VerticalNavPosition.LEFT) Alignment.CenterStart else Alignment.CenterEnd,
                                    ),
                                )
                            }
                        }
                    } else {
                        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                        val double = settings.doublePage == DoublePage.ALWAYS || (settings.doublePage == DoublePage.LANDSCAPE && landscape)
                        val wide = remember { mutableStateMapOf<String, Boolean>() }
                        val wideKeys = wide.filterValues { it }.keys.toSet()
                        val spreads = remember(state.items, double, settings.coverAlone, settings.widePages, rtl, wideKeys) {
                            val slots = state.items.map { item ->
                                when (item) {
                                    is ReaderItem.Page -> Spreads.Slot(item.chapterId, item.index, item.key() in wideKeys)
                                    is ReaderItem.Transition -> Spreads.Slot(item.chapterId, null)
                                }
                            }
                            if (double) Spreads.build(slots, settings.coverAlone) else Spreads.single(slots, settings.widePages, rtl)
                        }
                        val latestIndex = rememberUpdatedState(state.currentIndex)
                        val pager = rememberPagerState(initialPage = Spreads.indexOf(spreads, state.startIndex)) { spreads.size }
                        LaunchedEffect(pager, spreads) {
                            val target = Spreads.indexOf(spreads, latestIndex.value)
                            if (target != pager.currentPage) pager.scrollToPage(target)
                            snapshotFlow { pager.currentPage }.collect { page -> spreads.getOrNull(page)?.let { vm.onPosition(it.last().item) } }
                        }
                        fun turn(dir: Int) = scope.launch { pager.go(dir, animate = !settings.eink) }
                        LaunchedEffect(autoScrollActive, autoScrollSpeed) {
                            while (autoScrollActive) {
                                val delayMs = (4500f / autoScrollSpeed).toLong().coerceAtLeast(1000L)
                                delay(delayMs)
                                if (autoScrollActive) turn(+1)
                            }
                        }
                        VolumeKeyHandler { dir -> turn(if (settings.invertVolumeKeys) -dir else dir) }
                        SliderJump(state) { scope.launch { pager.scrollToPage(Spreads.indexOf(spreads, it)) } }
                        PagedReader(
                            state = state,
                            pager = pager,
                            spreads = spreads,
                            look = look,
                            settings = settings,
                            rtl = rtl,
                            single = !double,
                            autoSample = settings.background == ReaderBackground.AUTO,
                            onSample = { sampledBg = it },
                            onWide = { key, isWide -> if (wide[key] != isWide) wide[key] = isWide },
                            onLongPress = { menuPage = it },
                            onTurn = { dir -> autoScrollActive = false; turn(dir) },
                            onToggleMenu = { autoScrollActive = false; showUi = !showUi },
                            actionAt = { pos, size -> actionAt(pos, size, vertical = false) },
                        )
                    }
                }
            }
        }

        if (flashOn) Box(Modifier.fillMaxSize().background(if (settings.flashWhite) Color.White else Color.Black))
        if (settings.dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = settings.dim)))

        // Indicador discreto de página siempre visible
        if (settings.showPageNumber && !showUi && state.items.isNotEmpty()) {
            (state.current as? ReaderItem.Page)?.let { page ->
                Text(
                    "${page.index + 1} / ${page.total}",
                    color = Color.White,
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        shadow = Shadow(color = Color.Black, blurRadius = 4f),
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 8.dp),
                )
            }
        }

        // Control flotante de auto-scroll
        if (autoScrollActive && !showUi) {
            Surface(
                shape = CircleShape,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 32.dp),
            ) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { autoScrollSpeed = (autoScrollSpeed - 0.5f).coerceAtLeast(0.5f) }) { Text("−") }
                    Text("${autoScrollSpeed}×", style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { autoScrollSpeed = (autoScrollSpeed + 0.5f).coerceAtMost(3f) }) { Text("+") }
                    IconButton(onClick = { autoScrollActive = false }) { Icon(Icons.Default.Pause, stringResource(R.string.pausar)) }
                }
            }
        }

        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            AnimatedVisibility(showUi || state.message != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                MangaTopBar(
                    state = state,
                    autoScroll = autoScrollActive,
                    onBack = onBack,
                    onBookmark = vm::toggleCurrentBookmark,
                    onToggleAutoScroll = { autoScrollActive = !autoScrollActive; if (autoScrollActive) showUi = false },
                )
            }
            AnimatedVisibility(showUi && state.items.isNotEmpty(), enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                BottomOverlay(
                    state = state,
                    rtl = rtl,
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
                        val name = "${state.series?.title.orEmpty()} - ${state.chapters.firstOrNull { it.id == page.chapterId }?.title.orEmpty()} - p${page.index + 1}"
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

private suspend fun PagerState.go(direction: Int, animate: Boolean) {
    val target = (currentPage + direction).coerceIn(0, pageCount - 1)
    if (target == currentPage) return
    if (animate) animateScrollToPage(target) else scrollToPage(target)
}

internal const val DOUBLE_TAP_ZOOM = 2.5f
internal const val FLASH_MS = 120L
internal const val MAX_ZOOM = 5f
