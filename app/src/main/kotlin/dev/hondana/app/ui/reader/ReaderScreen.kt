package dev.hondana.app.ui.reader

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalConfiguration
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.transformations
import dev.hondana.app.data.DoublePage
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.PageScale
import dev.hondana.app.data.Spreads
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.SubcomposeAsyncImage
import dev.hondana.core.model.ReadingMode
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

/** Zona de la pantalla tocada en el lector. */
private enum class TapZone { PREV, NEXT, MENU }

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
    ImmersiveMode(hideBars = !showUi)
    val settings = state.settings
    val look = remember(settings) { PageLook.from(settings) }

    Box(Modifier.fillMaxSize().background(if (settings.eink) Color.White else Color.Black)) {
        when {
            state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            state.message != null -> Text(
                state.message!!,
                Modifier.align(Alignment.Center).padding(24.dp),
                color = if (settings.eink) Color.Black else Color.White,
                textAlign = TextAlign.Center,
            )
            state.items.isNotEmpty() -> {
                val scope = rememberCoroutineScope()
                if (state.mode == ReadingMode.VERTICAL || state.mode == ReadingMode.WEBTOON) {
                    val list = rememberLazyListState(initialFirstVisibleItemIndex = state.startIndex)
                    LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect(vm::onPosition) }
                    fun scroll(dir: Int) = scope.launch {
                        val delta = dir * list.viewportHeight() * 0.8f
                        if (settings.eink) list.scrollBy(delta) else list.animateScrollBy(delta)
                    }
                    VolumeKeyHandler { dir -> scroll(dir) }
                    SliderJump(state) { scope.launch { list.scrollToItem(it) } }
                    VerticalReader(state, list, look, gap = state.mode == ReadingMode.VERTICAL) { zone ->
                        when (zone) {
                            TapZone.MENU -> showUi = !showUi
                            TapZone.NEXT -> scroll(+1)
                            TapZone.PREV -> scroll(-1)
                        }
                    }
                } else {
                    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                    val double = settings.doublePage == DoublePage.ALWAYS || (settings.doublePage == DoublePage.LANDSCAPE && landscape)
                    // Páginas apaisadas detectadas al cargar: en doble página van solas.
                    val wide = remember { mutableStateMapOf<String, Boolean>() }
                    val wideKeys = wide.filterValues { it }.keys.toSet()
                    val spreads = remember(state.items, double, settings.coverAlone, wideKeys) {
                        if (!double) state.items.indices.map { listOf(it) }
                        else Spreads.build(
                            state.items.map { item ->
                                when (item) {
                                    is ReaderItem.Page -> Spreads.Slot(item.chapterId, item.index, item.key() in wideKeys)
                                    is ReaderItem.Transition -> Spreads.Slot(item.chapterId, null)
                                }
                            },
                            settings.coverAlone,
                        )
                    }
                    val latestIndex = rememberUpdatedState(state.currentIndex)
                    val pager = rememberPagerState(initialPage = Spreads.indexOf(spreads, state.startIndex)) { spreads.size }
                    LaunchedEffect(pager, spreads) {
                        // Al cambiar los pliegos (girar el móvil, página apaisada…) se sigue en la misma página.
                        val target = Spreads.indexOf(spreads, latestIndex.value)
                        if (target != pager.currentPage) pager.scrollToPage(target)
                        snapshotFlow { pager.currentPage }.collect { page -> spreads.getOrNull(page)?.let { vm.onPosition(it.last()) } }
                    }
                    fun turn(dir: Int) = scope.launch { pager.go(dir, animate = !settings.eink) }
                    VolumeKeyHandler { dir -> turn(dir) }
                    SliderJump(state) { scope.launch { pager.scrollToPage(Spreads.indexOf(spreads, it)) } }
                    PagedReader(
                        state, pager, spreads, look,
                        rtl = state.mode == ReadingMode.PAGED_RTL,
                        single = !double,
                        onWide = { key, isWide -> if (wide[key] != isWide) wide[key] = isWide },
                    ) { zone ->
                        when (zone) {
                            TapZone.MENU -> showUi = !showUi
                            TapZone.NEXT -> turn(+1)
                            TapZone.PREV -> turn(-1)
                        }
                    }
                }
            }
        }

        if (settings.dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = settings.dim)))

        // Las barras van sobre la imagen, fuera de un Surface: hay que darles el color de texto del tema.
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            AnimatedVisibility(showUi || state.message != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                TopBar(state, onBack) { showSettings = true }
            }
            AnimatedVisibility(showUi && state.items.isNotEmpty(), enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                BottomBar(state, onOpenChapter)
            }
        }
    }

    if (showSettings) {
        ReaderSettingsSheet(state.mode, settings, vm::setMode, vm::updateSettings) { showSettings = false }
    }
}

/** Cómo se pinta cada página según los ajustes: escalado, recorte y filtro de color. */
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

// ---------- Barras ----------

@Composable
private fun TopBar(state: ReaderUi, onBack: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)).statusBarsPadding(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
        Column(Modifier.weight(1f)) {
            Text(state.series?.title.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(state.currentChapter?.title.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        IconButton(onClick = onSettings) { Icon(Icons.Default.Tune, "Ajustes del lector") }
    }
}

@Composable
private fun BottomBar(state: ReaderUi, onOpenChapter: (Long) -> Unit) {
    val jump = LocalSliderJump.value
    val current = state.current
    val chapterId = current?.chapterId ?: return
    val range = state.pageRange(chapterId)
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)).navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { state.previousChapter?.let { onOpenChapter(it.id) } }, enabled = state.previousChapter != null) {
                Icon(Icons.Default.SkipPrevious, "Capítulo anterior")
            }
            if (!range.isEmpty() && range.last > range.first) {
                var dragging by remember { mutableStateOf<Float?>(null) }
                val pos = (state.currentIndex - range.first).coerceIn(0, range.last - range.first).toFloat()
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
                val page = (current as? ReaderItem.Page)?.let { "${it.index + 1}/${it.total}" } ?: "Fin"
                Text(page, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 6.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }
            IconButton(onClick = { state.nextChapter?.let { onOpenChapter(it.id) } }, enabled = state.nextChapter != null) {
                Icon(Icons.Default.SkipNext, "Capítulo siguiente")
            }
        }
    }
}

/** Permite que la barra inferior salte a una posición del lector activo. */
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
    spreads: List<List<Int>>,
    look: PageLook,
    rtl: Boolean,
    single: Boolean,
    onWide: (String, Boolean) -> Unit,
    onTap: (TapZone) -> Unit,
) {
    HorizontalPager(
        state = pager,
        reverseLayout = rtl,
        beyondViewportPageCount = 2, // precarga de las páginas vecinas
        key = { i -> spreads.getOrNull(i)?.joinToString("+") { state.items.getOrNull(it)?.key().orEmpty() } ?: "s$i" },
        modifier = Modifier.fillMaxSize(),
    ) { index ->
        val members = spreads.getOrNull(index).orEmpty().mapNotNull { state.items.getOrNull(it) }
        val transition = members.singleOrNull() as? ReaderItem.Transition
        if (transition != null) {
            TransitionPage(transition, state.loadingNext, Modifier.fillMaxSize()) { x, width -> onTap(zoneFor(x, width, rtl)) }
            return@HorizontalPager
        }
        val pages = members.filterIsInstance<ReaderItem.Page>()
        // En RTL, tocar a la izquierda avanza (como pasar la página de un manga).
        ZoomablePage(Modifier.fillMaxSize(), onTap = { x, width -> onTap(zoneFor(x, width, rtl)) }) {
            if (pages.size == 2) {
                // Manga: la primera página a la derecha. Cada una pegada al lomo.
                val ordered = if (rtl) pages.reversed() else pages
                Row(Modifier.fillMaxSize()) {
                    ordered.forEachIndexed { i, page ->
                        PageImage(
                            page, look, ContentScale.Fit,
                            Modifier.weight(1f).fillMaxHeight(),
                            alignment = if (i == 0) Alignment.CenterEnd else Alignment.CenterStart,
                            onSize = { w, h -> onWide(page.key(), w > h) },
                        )
                    }
                }
            } else {
                val page = pages.firstOrNull() ?: return@ZoomablePage
                val report = { w: Int, h: Int -> onWide(page.key(), w > h) }
                when {
                    !single || look.scale == PageScale.FIT_SCREEN ->
                        PageImage(page, look, ContentScale.Fit, Modifier.fillMaxSize(), onSize = report)
                    look.scale == PageScale.FIT_WIDTH ->
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            PageImage(page, look, ContentScale.FillWidth, Modifier.fillMaxWidth(), onSize = report)
                        }
                    else ->
                        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState(if (rtl) Int.MAX_VALUE else 0))) {
                            PageImage(page, look, ContentScale.FillHeight, Modifier.fillMaxHeight(), onSize = report)
                        }
                }
            }
        }
    }
}

@Composable
private fun VerticalReader(state: ReaderUi, list: LazyListState, look: PageLook, gap: Boolean, onTap: (TapZone) -> Unit) {
    var height by remember { mutableIntStateOf(1) }
    LazyColumn(
        state = list,
        verticalArrangement = Arrangement.spacedBy(if (gap) 6.dp else 0.dp),
        modifier = Modifier.fillMaxSize().onSizeChanged { height = it.height }.pointerInput(Unit) {
            detectTapGestures { offset ->
                onTap(
                    when {
                        offset.y < height / 3f -> TapZone.PREV
                        offset.y > height * 2f / 3f -> TapZone.NEXT
                        else -> TapZone.MENU
                    },
                )
            }
        },
    ) {
        itemsIndexed(state.items, key = { _, item -> item.key() }) { _, item ->
            when (item) {
                is ReaderItem.Page -> PageImage(item, look, ContentScale.FillWidth, Modifier.fillMaxWidth().heightIn(min = 200.dp))
                is ReaderItem.Transition -> TransitionPage(item, state.loadingNext, Modifier.fillMaxWidth().height(320.dp), onTap = null)
            }
        }
    }
}

private fun zoneFor(x: Float, width: Int, rtl: Boolean): TapZone = when {
    x < width / 3f -> if (rtl) TapZone.NEXT else TapZone.PREV
    x > width * 2f / 3f -> if (rtl) TapZone.PREV else TapZone.NEXT
    else -> TapZone.MENU
}

// ---------- Páginas ----------

@Composable
private fun ZoomablePage(modifier: Modifier, onTap: (x: Float, width: Int) -> Unit, content: @Composable () -> Unit) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    fun clamp(o: Offset, z: Float): Offset {
        val maxX = size.width * (z - 1) / 2f
        val maxY = size.height * (z - 1) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Box(
        modifier
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap(it.x, size.width) },
                    onDoubleTap = { tap ->
                        if (zoom > 1f) {
                            zoom = 1f; offset = Offset.Zero
                        } else {
                            zoom = DOUBLE_TAP_ZOOM
                            val center = Offset(size.width / 2f, size.height / 2f)
                            offset = clamp((center - tap) * (DOUBLE_TAP_ZOOM - 1), zoom)
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                // Pellizco y arrastre con zoom. Con un dedo y sin zoom no se consume nada, para que el pager pase página.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2 || zoom > 1f) {
                            zoom = (zoom * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
                            offset = if (zoom == 1f) Offset.Zero else clamp(offset + event.calculatePan(), zoom)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = zoom; scaleY = zoom
                translationX = offset.x; translationY = offset.y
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
    onSize: ((width: Int, height: Int) -> Unit)? = null,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalPlatformContext.current
    val url = item.ref.url + if (attempt > 0 && !item.ref.url.startsWith("file:")) "${if ('?' in item.ref.url) '&' else '?'}retry=$attempt" else ""
    val request = remember(url, look.crop, attempt) {
        ImageRequest.Builder(context).data(url).apply { if (look.crop) transformations(CropTransformation) }.build()
    }
    SubcomposeAsyncImage(
        model = request,
        contentDescription = "Página ${item.index + 1}",
        contentScale = scale,
        alignment = alignment,
        colorFilter = look.filter,
        modifier = modifier,
        onSuccess = { s -> onSize?.invoke(s.result.image.width, s.result.image.height) },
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
    onTap: ((x: Float, width: Int) -> Unit)?,
) {
    var width by remember { mutableIntStateOf(1) }
    Column(
        modifier
            .onSizeChanged { width = it.width }
            .then(if (onTap != null) Modifier.pointerInput(Unit) { detectTapGestures { onTap(it.x, width) } } else Modifier)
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
            if (loadingNext) CircularProgressIndicator(Modifier.padding(top = 16.dp))
        } else {
            Text("No hay más capítulos", color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
    }
}

// ---------- Utilidades ----------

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

/** Pantalla completa mientras el menú está oculto, y pantalla siempre encendida al leer. */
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
private const val MAX_ZOOM = 5f
