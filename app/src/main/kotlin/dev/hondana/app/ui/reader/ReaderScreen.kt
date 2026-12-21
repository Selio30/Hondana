package dev.hondana.app.ui.reader

import android.app.Activity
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
    ImmersiveMode(hideBars = !showUi)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            state.message != null -> Text(
                state.message!!,
                Modifier.align(Alignment.Center).padding(24.dp),
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            state.items.isNotEmpty() -> {
                val scope = rememberCoroutineScope()
                if (state.mode == ReadingMode.VERTICAL || state.mode == ReadingMode.WEBTOON) {
                    val list = rememberLazyListState(initialFirstVisibleItemIndex = state.startIndex)
                    LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect(vm::onPosition) }
                    VolumeKeyHandler { dir -> scope.launch { list.animateScrollBy(dir * list.viewportHeight() * 0.8f) } }
                    SliderJump(state) { scope.launch { list.scrollToItem(it) } }
                    VerticalReader(state, list, gap = state.mode == ReadingMode.VERTICAL) { zone ->
                        when (zone) {
                            TapZone.MENU -> showUi = !showUi
                            TapZone.NEXT -> scope.launch { list.animateScrollBy(list.viewportHeight() * 0.8f) }
                            TapZone.PREV -> scope.launch { list.animateScrollBy(-list.viewportHeight() * 0.8f) }
                        }
                    }
                } else {
                    val pager = rememberPagerState(initialPage = state.startIndex) { state.items.size }
                    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect(vm::onPosition) }
                    VolumeKeyHandler { dir -> scope.launch { pager.go(dir) } }
                    SliderJump(state) { scope.launch { pager.scrollToPage(it) } }
                    PagedReader(state, pager, rtl = state.mode == ReadingMode.PAGED_RTL) { zone ->
                        when (zone) {
                            TapZone.MENU -> showUi = !showUi
                            TapZone.NEXT -> scope.launch { pager.go(+1) }
                            TapZone.PREV -> scope.launch { pager.go(-1) }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(showUi || state.message != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            TopBar(state, onBack, vm::setMode)
        }
        AnimatedVisibility(showUi && state.items.isNotEmpty(), enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            BottomBar(state, onOpenChapter)
        }
    }
}

// ---------- Barras ----------

@Composable
private fun TopBar(state: ReaderUi, onBack: () -> Unit, onMode: (ReadingMode) -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)).statusBarsPadding(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
            Column(Modifier.weight(1f)) {
                Text(state.series?.title.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(state.currentChapter?.title.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ReadingMode.entries.forEach { mode ->
                FilterChip(selected = state.mode == mode, onClick = { onMode(mode) }, label = { Text(mode.label()) })
            }
        }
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
private fun PagedReader(state: ReaderUi, pager: PagerState, rtl: Boolean, onTap: (TapZone) -> Unit) {
    HorizontalPager(
        state = pager,
        reverseLayout = rtl,
        beyondViewportPageCount = 2, // precarga de las páginas vecinas
        key = { i -> state.items[i].key() },
        modifier = Modifier.fillMaxSize(),
    ) { index ->
        when (val item = state.items[index]) {
            is ReaderItem.Page -> ZoomablePage(item, ContentScale.Fit, Modifier.fillMaxSize()) { x, width ->
                // En RTL, tocar a la izquierda avanza (como pasar la página de un manga).
                onTap(zoneFor(x, width, rtl))
            }
            is ReaderItem.Transition -> TransitionPage(item, state.loadingNext, Modifier.fillMaxSize()) { x, width ->
                onTap(zoneFor(x, width, rtl))
            }
        }
    }
}

@Composable
private fun VerticalReader(state: ReaderUi, list: LazyListState, gap: Boolean, onTap: (TapZone) -> Unit) {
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
                is ReaderItem.Page -> PageImage(item, ContentScale.FillWidth, Modifier.fillMaxWidth().heightIn(min = 200.dp))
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
private fun ZoomablePage(item: ReaderItem.Page, scale: ContentScale, modifier: Modifier, onTap: (x: Float, width: Int) -> Unit) {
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
        PageImage(item, scale, Modifier.fillMaxSize())
    }
}

@Composable
private fun PageImage(item: ReaderItem.Page, scale: ContentScale, modifier: Modifier) {
    var attempt by remember { mutableIntStateOf(0) }
    SubcomposeAsyncImage(
        model = item.ref.url + if (attempt > 0) "${if ('?' in item.ref.url) '&' else '?'}retry=$attempt" else "",
        contentDescription = "Página ${item.index + 1}",
        contentScale = scale,
        modifier = modifier,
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

private suspend fun PagerState.go(direction: Int) {
    val target = (currentPage + direction).coerceIn(0, pageCount - 1)
    if (target != currentPage) animateScrollToPage(target)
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

private fun ReadingMode.label() = when (this) {
    ReadingMode.PAGED_RTL -> "Manga (RTL)"
    ReadingMode.PAGED_LTR -> "Cómic (LTR)"
    ReadingMode.VERTICAL -> "Vertical"
    ReadingMode.WEBTOON -> "Webtoon"
}

private const val DOUBLE_TAP_ZOOM = 2.5f
private const val MAX_ZOOM = 5f
