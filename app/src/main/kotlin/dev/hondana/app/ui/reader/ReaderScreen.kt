package dev.hondana.app.ui.reader

import dev.hondana.core.model.runCatchingCancellable
import android.app.Activity
import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.request.transformations
import coil3.toBitmap
import dev.hondana.app.data.AnimSpeed
import dev.hondana.app.data.ChapterGaps
import dev.hondana.app.data.DoublePage
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.PageScale
import dev.hondana.app.data.ReaderBackground
import dev.hondana.app.data.ReaderOrientation
import dev.hondana.app.data.Spreads
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TapZones
import dev.hondana.app.data.TintMode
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
    ReaderCutoutEffect(settings.cutoutShort)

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
    val readerBg by animateColorAsState(rawBg, label = "readerBg")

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
        Box(Modifier.fillMaxSize().tint(settings)) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.missingLocalFile -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        state.message ?: "Archivo local no encontrado",
                        color = if (settings.eink || settings.background == ReaderBackground.WHITE) Color.Black else Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { relinkPicker.launch(arrayOf("*/*")) }) {
                        Text("Localizar archivo")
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
                    IconButton(onClick = { autoScrollActive = false }) { Icon(Icons.Default.Pause, "Pausar") }
                }
            }
        }

        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            AnimatedVisibility(showUi || state.message != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                TopBar(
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

private enum class PageAction { SAVE, SHARE, COPY, COVER }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageMenu(page: ReaderItem.Page, onDismiss: () -> Unit, onAction: (PageAction) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp)) {
            Text("Página ${page.index + 1}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            listOf(
                Triple(PageAction.SAVE, Icons.Default.Download, "Guardar en el móvil"),
                Triple(PageAction.SHARE, Icons.Default.Share, "Compartir"),
                Triple(PageAction.COPY, Icons.Default.ContentCopy, "Copiar imagen"),
                Triple(PageAction.COVER, Icons.Default.Image, "Usar como portada de la serie"),
            ).forEach { (action, icon, label) ->
                ListItem(
                    headlineContent = { Text(label) },
                    leadingContent = { Icon(icon, null) },
                    modifier = Modifier.clickable { onAction(action) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}

/** Navegador vertical rápido en el borde izquierdo o derecho (estilo Mihon webtoon). */
@Composable
private fun VerticalQuickNav(
    progress: Float,
    onLeft: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier,
) {
    var height by remember { mutableIntStateOf(1) }
    val seek by rememberUpdatedState(onSeek)
    Box(
        modifier
            .width(26.dp)
            .fillMaxHeight(0.55f)
            .padding(horizontal = 6.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.25f))
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    seek((change.position.y / height).coerceIn(0f, 1f))
                }
            },
        contentAlignment = if (onLeft) Alignment.TopStart else Alignment.TopEnd,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(24.dp)
                .graphicsLayer { translationY = (progress.coerceIn(0f, 1f) * (height - 24.dp.toPx()).coerceAtLeast(0f)) }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)),
        )
    }
}

private fun Modifier.tint(s: MangaSettings): Modifier =
    if (s.tintAlpha <= 0f) this else this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Color(s.tintColor).copy(alpha = s.tintAlpha), blendMode = s.tintMode.blend())
        }

private fun TintMode.blend(): BlendMode = when (this) {
    TintMode.NORMAL -> BlendMode.SrcOver
    TintMode.MULTIPLY -> BlendMode.Multiply
    TintMode.SCREEN -> BlendMode.Screen
    TintMode.OVERLAY -> BlendMode.Overlay
    TintMode.LIGHTEN -> BlendMode.Lighten
    TintMode.DARKEN -> BlendMode.Darken
}

private data class PageLook(val scale: PageScale, val crop: Boolean, val filter: ColorFilter?) {
    companion object {
        fun from(s: MangaSettings): PageLook {
            val matrix = ColorMatrix()
            if (s.grayscale) matrix.setToSaturation(0f)
            if (s.invert) {
                matrix *= ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
            }
            return PageLook(s.scale, s.cropBorders, if (s.grayscale || s.invert) ColorFilter.colorMatrix(matrix) else null)
        }
    }
}

// ---------- Barras estilo Mihon ----------

@Composable
private fun TopBar(
    state: ReaderUi,
    autoScroll: Boolean,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onToggleAutoScroll: () -> Unit,
) {
    val bookmarked = state.currentChapter?.bookmarked == true
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)).statusBarsPadding(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
        Column(Modifier.weight(1f)) {
            Text(state.series?.title.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(state.currentChapter?.title.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        IconButton(onClick = onToggleAutoScroll) {
            Icon(
                if (autoScroll) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (autoScroll) "Pausar desplazamiento automático" else "Desplazamiento automático",
                tint = if (autoScroll) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
        IconButton(onClick = onBookmark) {
            Icon(
                if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                if (bookmarked) "Quitar marcador" else "Marcar capítulo",
                tint = if (bookmarked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
    }
}

@Composable
private fun BottomOverlay(
    state: ReaderUi,
    rtl: Boolean,
    onOpenChapter: (Long) -> Unit,
    onMode: (ReadingMode) -> Unit,
    onOrientation: (ReaderOrientation) -> Unit,
    onToggleCrop: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val jump = LocalSliderJump.value
    val current = state.current
    val chapterId = current?.chapterId ?: return
    val range = state.pageRange(chapterId)
    val prev = state.previousChapter
    val next = state.nextChapter

    Column(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Píldora flotante del deslizador de páginas
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            shape = CircleShape,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { (if (rtl) next else prev)?.let { onOpenChapter(it.id) } },
                    enabled = (if (rtl) next else prev) != null,
                ) { Icon(Icons.Default.SkipPrevious, "Anterior") }
                if (!range.isEmpty() && range.last > range.first) {
                    var dragging by remember { mutableStateOf<Float?>(null) }
                    val pos = (state.currentIndex - range.first).coerceIn(0, range.last - range.first).toFloat()
                    val pageNum = (current as? ReaderItem.Page)?.let { it.index + 1 } ?: (range.last - range.first + 1)
                    val totalNum = (current as? ReaderItem.Page)?.total ?: (range.last - range.first + 1)
                    Text("$pageNum", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 4.dp))
                    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        Slider(
                            value = dragging ?: pos,
                            onValueChange = { dragging = it },
                            onValueChangeFinished = {
                                dragging?.let { jump?.invoke(range.first + it.toInt()) }
                                dragging = null
                            },
                            valueRange = 0f..(range.last - range.first).toFloat(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text("$totalNum", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 4.dp))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                IconButton(
                    onClick = { (if (rtl) prev else next)?.let { onOpenChapter(it.id) } },
                    enabled = (if (rtl) prev else next) != null,
                ) { Icon(Icons.Default.SkipNext, "Siguiente") }
            }
        }

        // Barra inferior de 4 accesos rápidos (estilo Mihon)
        Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Box {
                    var modeMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { modeMenu = true }) { Icon(Icons.Default.SwapHoriz, "Modo de lectura") }
                    DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                        ReadingMode.entries.forEach { m ->
                            DropdownMenuItem(
                                text = { Text(if (m == state.mode) "✓ ${m.label()}" else m.label()) },
                                onClick = { modeMenu = false; onMode(m) },
                            )
                        }
                    }
                }
                Box {
                    var oriMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { oriMenu = true }) {
                        Icon(
                            Icons.Default.ScreenRotation,
                            "Orientación",
                            tint = if (state.settings.orientation != ReaderOrientation.FREE) MaterialTheme.colorScheme.primary else LocalContentColor.current,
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
                IconButton(onClick = onToggleCrop) {
                    Icon(
                        Icons.Default.Crop,
                        "Recortar bordes",
                        tint = if (state.settings.cropBorders) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    )
                }
                IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Ajustes del lector") }
            }
        }
    }
}

private object LocalSliderJump {
    var value: ((Int) -> Unit)? = null
}

@Composable
private fun SliderJump(@Suppress("UNUSED_PARAMETER") state: ReaderUi, jump: (Int) -> Unit) {
    DisposableEffect(jump) {
        LocalSliderJump.value = jump
        onDispose { if (LocalSliderJump.value === jump) LocalSliderJump.value = null }
    }
}

// ---------- Modos de lectura ----------

@Composable
private fun PagedReader(
    state: ReaderUi,
    pager: PagerState,
    spreads: List<List<Spreads.Part>>,
    look: PageLook,
    settings: MangaSettings,
    rtl: Boolean,
    single: Boolean,
    autoSample: Boolean,
    onSample: (Color) -> Unit,
    onWide: (String, Boolean) -> Unit,
    onLongPress: (ReaderItem.Page) -> Unit,
    onTurn: (Int) -> Unit,
    onToggleMenu: () -> Unit,
    actionAt: (Offset, IntSize) -> TapAction,
) {
    HorizontalPager(
        state = pager,
        reverseLayout = rtl,
        beyondViewportPageCount = 2,
        key = { i -> spreads.getOrNull(i)?.joinToString("+") { state.items.getOrNull(it.item)?.key().orEmpty() + it.half.name } ?: "s$i" },
        modifier = Modifier.fillMaxSize(),
    ) { index ->
        val parts = spreads.getOrNull(index).orEmpty()
        val transition = parts.singleOrNull()?.let { state.items.getOrNull(it.item) } as? ReaderItem.Transition
        if (transition != null) {
            TransitionPage(transition, state.loadingNext, Modifier.fillMaxSize()) { _, _ -> onToggleMenu() }
            return@HorizontalPager
        }
        val pages = parts.mapNotNull { part -> (state.items.getOrNull(part.item) as? ReaderItem.Page)?.let { it to part.half } }
        ZoomablePage(
            modifier = Modifier.fillMaxSize(),
            animSpeed = settings.doubleTapAnimSpeed,
            navigatePan = settings.navigatePan,
            disableZoomOut = false,
            onTapAction = { pos, size -> actionAt(pos, size) },
            onTurn = onTurn,
            onToggleMenu = onToggleMenu,
            onLongPress = { pos, size ->
                val ordered = if (rtl) pages.reversed() else pages
                val page = if (ordered.size == 2 && pos.x >= size.width / 2f) ordered[1] else ordered.firstOrNull()
                page?.let { onLongPress(it.first) }
            },
        ) {
            if (pages.size == 2) {
                val ordered = (if (rtl) pages.reversed() else pages).map { it.first }
                Row(Modifier.fillMaxSize()) {
                    ordered.forEachIndexed { i, page ->
                        PageImage(
                            page, look, ContentScale.Fit,
                            Modifier.weight(1f).fillMaxHeight(),
                            alignment = if (i == 0) Alignment.CenterEnd else Alignment.CenterStart,
                            autoSample = autoSample && i == 0 && index == pager.currentPage,
                            onSample = onSample,
                            onSize = { w, h -> onWide(page.key(), w > h) },
                        )
                    }
                }
            } else {
                val (page, half) = pages.firstOrNull() ?: return@ZoomablePage
                val report = if (half == Spreads.Half.FULL) { w: Int, h: Int -> onWide(page.key(), w > h) } else null
                val sampleHere = autoSample && index == pager.currentPage
                when {
                    !single || look.scale == PageScale.FIT_SCREEN ->
                        PageImage(page, look, ContentScale.Fit, Modifier.fillMaxSize(), half = half, autoSample = sampleHere, onSample = onSample, onSize = report)
                    look.scale == PageScale.FIT_WIDTH ->
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            PageImage(page, look, ContentScale.FillWidth, Modifier.fillMaxWidth(), half = half, autoSample = sampleHere, onSample = onSample, onSize = report)
                        }
                    else ->
                        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState(if (rtl) Int.MAX_VALUE else 0))) {
                            PageImage(page, look, ContentScale.FillHeight, Modifier.fillMaxHeight(), half = half, autoSample = sampleHere, onSample = onSample, onSize = report)
                        }
                }
            }
        }
    }
}

@Composable
private fun VerticalReader(
    state: ReaderUi,
    list: LazyListState,
    look: PageLook,
    gap: Boolean,
    sidePaddingPercent: Int,
    autoSample: Boolean,
    onSample: (Color) -> Unit,
    onLongPress: (ReaderItem.Page) -> Unit,
    onTap: (Offset, IntSize) -> Unit,
) {
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    val items by rememberUpdatedState(state.items)
    val horizontalPad = (LocalConfiguration.current.screenWidthDp * sidePaddingPercent / 100f).dp
    LazyColumn(
        state = list,
        verticalArrangement = Arrangement.spacedBy(if (gap) 6.dp else 0.dp),
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = horizontalPad)
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap(it, size) },
                    onLongPress = { offset ->
                        val hit = list.layoutInfo.visibleItemsInfo.firstOrNull { offset.y >= it.offset && offset.y < it.offset + it.size }
                        (hit?.let { items.getOrNull(it.index) } as? ReaderItem.Page)?.let(onLongPress)
                    },
                )
            },
    ) {
        itemsIndexed(state.items, key = { _, item -> item.key() }) { idx, item ->
            when (item) {
                is ReaderItem.Page -> PageImage(
                    item, look, ContentScale.FillWidth,
                    Modifier.fillMaxWidth().heightIn(min = 200.dp),
                    tall = true,
                    autoSample = autoSample && idx == list.firstVisibleItemIndex,
                    onSample = onSample,
                )
                is ReaderItem.Transition -> TransitionPage(item, state.loadingNext, Modifier.fillMaxWidth().height(320.dp), onTap = null)
            }
        }
    }
}

// ---------- Páginas ----------

@Composable
internal fun ZoomablePage(
    modifier: Modifier,
    animSpeed: AnimSpeed = AnimSpeed.NORMAL,
    navigatePan: Boolean = false,
    disableZoomOut: Boolean = false,
    onTapAction: ((Offset, IntSize) -> TapAction)? = null,
    onTurn: ((Int) -> Unit)? = null,
    onToggleMenu: (() -> Unit)? = null,
    onLongPress: (Offset, IntSize) -> Unit = { _, _ -> },
    content: @Composable () -> Unit,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var targetZoom by remember { mutableFloatStateOf(1f) }
    var targetOffset by remember { mutableStateOf(Offset.Zero) }

    val duration = when (animSpeed) {
        AnimSpeed.NONE -> 0
        AnimSpeed.FAST -> 120
        AnimSpeed.NORMAL -> 260
    }
    val zoom by animateFloatAsState(targetZoom, tween(duration), label = "zoom")
    val offX by animateFloatAsState(targetOffset.x, tween(duration), label = "offX")
    val offY by animateFloatAsState(targetOffset.y, tween(duration), label = "offY")

    fun clamp(o: Offset, z: Float): Offset {
        val maxX = size.width * (z - 1) / 2f
        val maxY = size.height * (z - 1) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    fun panOrTurn(dir: Int) {
        if (navigatePan && targetZoom > 1.05f && size.height > 0) {
            val maxY = size.height * (targetZoom - 1) / 2f
            val step = size.height * 0.65f
            val nextY = targetOffset.y - dir * step
            if (dir > 0 && targetOffset.y > -maxY + 8f) {
                targetOffset = clamp(targetOffset.copy(y = nextY), targetZoom)
                return
            } else if (dir < 0 && targetOffset.y < maxY - 8f) {
                targetOffset = clamp(targetOffset.copy(y = nextY), targetZoom)
                return
            }
        }
        onTurn?.invoke(dir)
    }

    Box(
        modifier
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { pos ->
                        val action = onTapAction?.invoke(pos, size) ?: TapAction.MENU
                        when (action) {
                            TapAction.MENU -> onToggleMenu?.invoke()
                            TapAction.NEXT -> panOrTurn(+1)
                            TapAction.PREV -> panOrTurn(-1)
                        }
                    },
                    onLongPress = { onLongPress(it, size) },
                    onDoubleTap = { tap ->
                        if (targetZoom > 1f) {
                            targetZoom = 1f; targetOffset = Offset.Zero
                        } else {
                            targetZoom = DOUBLE_TAP_ZOOM
                            val center = Offset(size.width / 2f, size.height / 2f)
                            targetOffset = clamp((center - tap) * (DOUBLE_TAP_ZOOM - 1), targetZoom)
                        }
                    },
                )
            }
            .pointerInput(disableZoomOut) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2 || targetZoom > 1f) {
                            val minZ = if (disableZoomOut) 1f else 1f
                            targetZoom = (targetZoom * event.calculateZoom()).coerceIn(minZ, MAX_ZOOM)
                            targetOffset = if (targetZoom == 1f) Offset.Zero else clamp(targetOffset + event.calculatePan(), targetZoom)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = zoom; scaleY = zoom
                translationX = offX; translationY = offY
            },
    ) {
        content()
    }
}

@Composable
private fun PageImage(
    item: ReaderItem.Page,
    look: PageLook,
    scale: ContentScale,
    modifier: Modifier,
    alignment: Alignment = Alignment.Center,
    half: Spreads.Half = Spreads.Half.FULL,
    tall: Boolean = false,
    autoSample: Boolean = false,
    onSample: ((Color) -> Unit)? = null,
    onSize: ((width: Int, height: Int) -> Unit)? = null,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalPlatformContext.current
    val isLocalScheme = item.ref.url.startsWith("file:") || item.ref.url.startsWith("hondana-pdf:")
    val url = item.ref.url + if (attempt > 0 && !isLocalScheme) "${if ('?' in item.ref.url) '&' else '?'}retry=$attempt" else ""
    val request = remember(url, look.crop, half, tall, attempt, autoSample) {
        ImageRequest.Builder(context).data(url).apply {
            if (autoSample) allowHardware(false)
            val steps = buildList {
                if (look.crop) add(CropTransformation)
                if (half != Spreads.Half.FULL) add(PartTransformation(half))
            }
            if (steps.isNotEmpty()) transformations(steps)
            if (tall) maxBitmapSize(TALL_MAX_BITMAP)
        }.build()
    }
    SubcomposeAsyncImage(
        model = request,
        contentDescription = "Página ${item.index + 1}",
        contentScale = scale,
        alignment = alignment,
        colorFilter = look.filter,
        modifier = modifier,
        onSuccess = { s ->
            onSize?.invoke(s.result.image.width, s.result.image.height)
            if (autoSample && onSample != null) {
                runCatchingCancellable { sampleEdgeColor(s.result.image.toBitmap()) }.getOrNull()?.let(onSample)
            }
        },
        loading = {
            Box(Modifier.fillMaxWidth().height(400.dp), Alignment.Center) {
                Text("${item.index + 1}", color = Color.Gray, style = MaterialTheme.typography.headlineMedium)
            }
        },
        error = {
            Box(Modifier.fillMaxWidth().height(400.dp), Alignment.Center) {
                TextButton(onClick = { attempt++ }) { Text("Error al cargar la página ${item.index + 1}. Reintentar") }
            }
        },
    )
}

@Composable
private fun TransitionPage(
    item: ReaderItem.Transition,
    loadingNext: Boolean,
    modifier: Modifier,
    onTap: ((Offset, IntSize) -> Unit)?,
) {
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    Column(
        modifier
            .onSizeChanged { size = it }
            .then(if (onTap != null) Modifier.pointerInput(Unit) { detectTapGestures { onTap(it, size) } } else Modifier)
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Terminado", color = Color.Gray, style = MaterialTheme.typography.labelLarge)
        Text(item.from.title, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        if (item.to != null) {
            Text("Siguiente", color = Color.Gray, style = MaterialTheme.typography.labelLarge)
            Text(item.to.title, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            val missing = ChapterGaps.missingBetween(item.from, item.to)
            if (missing > 0) {
                Text(
                    if (missing == 1) "Falta 1 capítulo entre estos dos" else "Faltan $missing capítulos entre estos dos",
                    color = Color(0xFFFFB74D),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            Text(
                if (item.to.downloadedPath != null) "En el móvil: se lee sin conexión" else "Se cargará del servidor",
                color = Color.Gray,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (loadingNext) CircularProgressIndicator(Modifier.padding(top = 16.dp))
        } else {
            Text("No hay más capítulos", color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun ReaderItem.key(): String = when (this) {
    is ReaderItem.Page -> "p$chapterId-$index"
    is ReaderItem.Transition -> "t$chapterId"
}

private suspend fun PagerState.go(direction: Int, animate: Boolean) {
    val target = (currentPage + direction).coerceIn(0, pageCount - 1)
    if (target == currentPage) return
    if (animate) animateScrollToPage(target) else scrollToPage(target)
}

private fun LazyListState.viewportHeight(): Float = layoutInfo.viewportSize.height.toFloat()

@Composable
internal fun VolumeKeyHandler(onKey: (Int) -> Unit) {
    DisposableEffect(Unit) {
        VolumeKeys.enabled = true
        onDispose { VolumeKeys.enabled = false }
    }
    LaunchedEffect(Unit) { VolumeKeys.events.collect(onKey) }
}

@Composable
internal fun ImmersiveMode(hideBars: Boolean) {
    val view = LocalView.current
    DisposableEffect(hideBars) {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hideBars) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {}
    }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            (view.context as? Activity)?.window?.let {
                WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

private const val DOUBLE_TAP_ZOOM = 2.5f
private const val FLASH_MS = 120L
private val TALL_MAX_BITMAP = coil3.size.Size(1440, 16384)
private const val MAX_ZOOM = 5f
