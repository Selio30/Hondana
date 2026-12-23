package dev.hondana.app.ui.reader

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import dev.hondana.core.model.ReadingMode
import dev.hondana.core.model.runCatchingCancellable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.request.transformations
import coil3.toBitmap
import dev.hondana.app.data.AnimSpeed
import dev.hondana.app.data.ChapterGaps
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.PageScale
import dev.hondana.app.data.Spreads
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TintMode
import kotlin.math.roundToInt

// Lectores paginado y vertical, página con zoom, transiciones y filtros de color.

@Composable
internal fun PagedReader(
    state: ReaderUi,
    pager: PagerState,
    spreads: List<List<Spreads.Part>>,
    look: PageLook,
    settings: MangaSettings,
    mode: ReadingMode,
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
        reverseLayout = mode.nextOnLeft,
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
            onTapAction = { pos, size -> actionAt(pos, size) },
            onTurn = onTurn,
            onToggleMenu = onToggleMenu,
            onLongPress = { pos, size ->
                val ordered = if (mode.rightToLeft) pages.reversed() else pages
                val page = if (ordered.size == 2 && pos.x >= size.width / 2f) ordered[1] else ordered.firstOrNull()
                page?.let { onLongPress(it.first) }
            },
        ) {
            if (pages.size == 2) {
                val ordered = (if (mode.rightToLeft) pages.reversed() else pages).map { it.first }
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
                    else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                        // Lo que sobra a lo ancho no se sabe hasta que carga la imagen, y hasta entonces no hay por dónde desplazarse.
                        var ratio by remember { mutableFloatStateOf(0f) }
                        val extra = (constraints.maxHeight * ratio - constraints.maxWidth).roundToInt().coerceAtLeast(0)
                        val start = settings.zoomStart.position(mode.rightToLeft)
                        Box(Modifier.fillMaxSize().horizontalScroll(remember(extra, start) { ScrollState((extra * start).roundToInt()) })) {
                            PageImage(
                                page, look, ContentScale.FillHeight, Modifier.fillMaxHeight(), half = half, autoSample = sampleHere, onSample = onSample,
                                onSize = { w, h -> ratio = w / h.toFloat(); report?.invoke(w, h) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VerticalReader(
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
    val offX by animateFloatAsState(targetOffset.x, tween(duration), label = stringResource(R.string.offx))
    val offY by animateFloatAsState(targetOffset.y, tween(duration), label = stringResource(R.string.offy))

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
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2 || targetZoom > 1f) {
                            targetZoom = (targetZoom * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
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
internal fun PageImage(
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
    val url = item.ref.url + if (attempt > 0 && !isLocalScheme) stringResource(R.string.retry, if ('?' in item.ref.url) '&' else '?', attempt) else ""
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
        contentDescription = stringResource(R.string.pagina, item.index + 1),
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
                TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.error_al_cargar_la_pagina_reintentar, item.index + 1)) }
            }
        },
    )
}

@Composable
internal fun TransitionPage(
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
        Text(stringResource(R.string.terminado), color = Color.Gray, style = MaterialTheme.typography.labelLarge)
        Text(item.from.title, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        if (item.to != null) {
            Text(stringResource(R.string.siguiente), color = Color.Gray, style = MaterialTheme.typography.labelLarge)
            Text(item.to.title, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            val missing = ChapterGaps.missingBetween(item.from, item.to)
            if (missing > 0) {
                Text(
                    if (missing == 1) stringResource(R.string.falta_1_capitulo_entre_estos_dos) else stringResource(R.string.faltan_capitulos_entre_estos_dos, missing),
                    color = Color(0xFFFFB74D),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            Text(
                if (item.to.downloadedPath != null) stringResource(R.string.en_el_movil_se_lee_sin) else stringResource(R.string.se_cargara_del_servidor),
                color = Color.Gray,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (loadingNext) CircularProgressIndicator(Modifier.padding(top = 16.dp))
        } else {
            Text(stringResource(R.string.no_hay_mas_capitulos), color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
    }
}

internal fun ReaderItem.key(): String = when (this) {
    is ReaderItem.Page -> "p$chapterId-$index"
    is ReaderItem.Transition -> "t$chapterId"
}

internal fun LazyListState.viewportHeight(): Float = layoutInfo.viewportSize.height.toFloat()

internal val TALL_MAX_BITMAP = coil3.size.Size(1440, 16384)

internal fun Modifier.tint(s: MangaSettings): Modifier =
    if (s.tintAlpha <= 0f) this else this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Color(s.tintColor).copy(alpha = s.tintAlpha), blendMode = s.tintMode.blend())
        }

internal fun TintMode.blend(): BlendMode = when (this) {
    TintMode.NORMAL -> BlendMode.SrcOver
    TintMode.MULTIPLY -> BlendMode.Multiply
    TintMode.SCREEN -> BlendMode.Screen
    TintMode.OVERLAY -> BlendMode.Overlay
    TintMode.LIGHTEN -> BlendMode.Lighten
    TintMode.DARKEN -> BlendMode.Darken
}

internal data class PageLook(val scale: PageScale, val crop: Boolean, val filter: ColorFilter?) {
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
