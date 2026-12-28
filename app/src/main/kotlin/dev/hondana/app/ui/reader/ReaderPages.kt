package dev.hondana.app.ui.reader

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.luminance
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import dev.hondana.app.data.ImageCache
import dev.hondana.app.data.PdfPageFetcher
import dev.hondana.app.ui.components.label
import dev.hondana.core.model.ReadingMode
import dev.hondana.core.model.runCatchingCancellable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.PageScale
import dev.hondana.app.data.Spreads
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TintMode
import kotlin.math.roundToInt

// Lectores paginado y vertical, páginas, transiciones y filtros de color. El zoom está en ReaderZoom.

@Composable
internal fun PagedReader(
    state: ReaderUi,
    pager: PagerState,
    spreads: List<List<Spreads.Part>>,
    look: PageLook,
    ink: Color,
    settings: MangaSettings,
    mode: ReadingMode,
    single: Boolean,
    onColor: ((ReaderItem.Page, Color) -> Unit)?,
    onWide: (String, Boolean) -> Unit,
    onLongPress: (ReaderItem.Page) -> Unit,
    onTurn: (Int) -> Unit,
    onToggleMenu: () -> Unit,
    onRetry: (back: Boolean) -> Unit,
    actionAt: (Offset, IntSize) -> TapAction,
) {
    HorizontalPager(
        state = pager,
        reverseLayout = mode.nextOnLeft,
        beyondViewportPageCount = 2,
        key = { i -> spreads.getOrNull(i)?.joinToString("+") { state.items.getOrNull(it.item)?.key.orEmpty() + it.half.name } ?: "s$i" },
        modifier = Modifier.fillMaxSize(),
    ) { index ->
        val parts = spreads.getOrNull(index).orEmpty()
        val at = parts.singleOrNull()?.item ?: -1
        val transition = state.items.getOrNull(at) as? ReaderItem.Transition
        if (transition != null) {
            TransitionPage(transition, state.crossing(at), ink, Modifier.fillMaxSize(), onRetry) { pos, size ->
                when (actionAt(pos, size)) {
                    TapAction.MENU -> onToggleMenu()
                    TapAction.NEXT -> onTurn(+1)
                    TapAction.PREV -> onTurn(-1)
                }
            }
            return@HorizontalPager
        }
        val pages = parts.mapNotNull { part -> (state.items.getOrNull(part.item) as? ReaderItem.Page)?.let { it to part.half } }
        ZoomablePage(
            modifier = Modifier.fillMaxSize(),
            animSpeed = settings.doubleTapAnimSpeed,
            navigatePan = settings.navigatePan,
            onTapAction = actionAt,
            onTurn = onTurn,
            onToggleMenu = onToggleMenu,
            onLongPress = { pos, size ->
                val ordered = if (mode.rightToLeft) pages.reversed() else pages
                val page = if (ordered.size == 2 && pos.x >= size.width / 2f) ordered[1] else ordered.firstOrNull()
                page?.let { onLongPress(it.first) }
            },
        ) { zoomed ->
            if (pages.size == 2) {
                val ordered = (if (mode.rightToLeft) pages.reversed() else pages).map { it.first }
                Row(Modifier.fillMaxSize()) {
                    ordered.forEachIndexed { i, page ->
                        PageImage(
                            page, look, ContentScale.Fit,
                            Modifier.weight(1f).fillMaxHeight(),
                            alignment = if (i == 0) Alignment.CenterEnd else Alignment.CenterStart,
                            sharp = zoomed,
                            onColor = onColor,
                            onSize = { w, h -> onWide(page.key, w > h) },
                        )
                    }
                }
            } else {
                val (page, half) = pages.firstOrNull() ?: return@ZoomablePage
                val report = if (half == Spreads.Half.FULL) { w: Int, h: Int -> onWide(page.key, w > h) } else null
                when {
                    !single || look.scale == PageScale.FIT_SCREEN ->
                        PageImage(page, look, ContentScale.Fit, Modifier.fillMaxSize(), half = half, sharp = zoomed, onColor = onColor, onSize = report)
                    look.scale == PageScale.FIT_WIDTH ->
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                            PageImage(page, look, ContentScale.FillWidth, Modifier.fillMaxWidth(), half = half, sharp = zoomed, onColor = onColor, onSize = report)
                        }
                    else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                        // Lo que sobra a lo ancho no se sabe hasta que carga la imagen, y hasta entonces no hay por dónde desplazarse.
                        var ratio by remember { mutableFloatStateOf(0f) }
                        val extra = (constraints.maxHeight * ratio - constraints.maxWidth).roundToInt().coerceAtLeast(0)
                        val start = settings.zoomStart.position(mode.rightToLeft)
                        Box(
                            Modifier.fillMaxSize().horizontalScroll(remember(extra, start) { ScrollState((extra * start).roundToInt()) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            PageImage(
                                page, look, ContentScale.FillHeight, Modifier.fillMaxHeight(), half = half, sharp = zoomed, onColor = onColor,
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
    ink: Color,
    gap: Boolean,
    sidePaddingPercent: Int,
    onColor: ((ReaderItem.Page, Color) -> Unit)?,
    onLoaded: (ReaderItem.Page) -> Unit,
    onLongPress: (ReaderItem.Page) -> Unit,
    onRetry: (back: Boolean) -> Unit,
    onTap: (Offset, IntSize) -> Unit,
) {
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    val items by rememberUpdatedState(state.items)
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    LazyColumn(
        state = list,
        verticalArrangement = Arrangement.spacedBy(if (gap) 6.dp else 0.dp),
        // Por dentro: en el margen también se puede tocar y deslizar.
        contentPadding = PaddingValues(horizontal = (LocalConfiguration.current.screenWidthDp * sidePaddingPercent / 100f).dp),
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { tap(it, size) },
                    onLongPress = { offset ->
                        val hit = list.layoutInfo.visibleItemsInfo.firstOrNull { offset.y >= it.offset && offset.y < it.offset + it.size }
                        (hit?.let { items.getOrNull(it.index) } as? ReaderItem.Page)?.let(longPress)
                    },
                )
            },
    ) {
        itemsIndexed(state.items, key = { _, item -> item.key }) { index, item ->
            when (item) {
                is ReaderItem.Page ->
                    PageImage(
                        item, look, ContentScale.FillWidth, Modifier.fillMaxWidth(), tall = true, onColor = onColor,
                        // Mientras carga ocupa toda la pantalla: con menos, al abrir por la última se vería el final de la anterior.
                        waiting = Modifier.fillParentMaxHeight(),
                        onPlaced = { onLoaded(item) },
                    )
                is ReaderItem.Transition ->
                    TransitionPage(item, state.crossing(index), ink, Modifier.fillMaxWidth().height(320.dp), onRetry, onTap = null)
            }
        }
    }
}

// ---------- Páginas ----------

@Composable
internal fun PageImage(
    item: ReaderItem.Page,
    look: PageLook,
    scale: ContentScale,
    modifier: Modifier,
    alignment: Alignment = Alignment.Center,
    half: Spreads.Half = Spreads.Half.FULL,
    tall: Boolean = false,
    /** Lo que ocupa mientras carga o si falla. */
    waiting: Modifier = Modifier.height(400.dp),
    /** Ampliada: se pide otra vez a su tamaño, porque la copia hecha para la pantalla se vería borrosa. */
    sharp: Boolean = false,
    /** Color de los bordes tal como es en la página, sin filtros, para el fondo automático. */
    onColor: ((ReaderItem.Page, Color) -> Unit)? = null,
    onSize: ((width: Int, height: Int) -> Unit)? = null,
    /** Ya se ve, y ocupa lo que tiene que ocupar. */
    onPlaced: (() -> Unit)? = null,
) {
    var attempt by remember(item.ref.url) { mutableIntStateOf(0) }
    val context = LocalPlatformContext.current
    val sample = onColor != null
    fun request(full: Boolean) = ImageRequest.Builder(context).data(item.ref.url).diskCacheKey(ImageCache.pageKey(item.ref.url)).apply {
        // Coil da por iguales dos peticiones si solo cambia esto, y no la repetiría.
        if (attempt > 0) memoryCacheKeyExtra("intento", "$attempt")
        if (sample) allowHardware(false).memoryCacheKeyExtra("fondo", "sí")
        val steps = buildList {
            if (look.crop) add(CropTransformation)
            if (half != Spreads.Half.FULL) add(PartTransformation(half))
        }
        if (steps.isNotEmpty()) transformations(steps)
        if (tall) maxBitmapSize(TALL_MAX_BITMAP)
        if (full) size(coil3.size.Size.ORIGINAL)
    }.build()
    val model = remember(item.ref.url, look.crop, half, tall, attempt, sample) { request(full = false) }
    val description = stringResource(R.string.pagina, item.index + 1)
    Box(modifier, propagateMinConstraints = true) {
        SubcomposeAsyncImage(
            model = model,
            contentDescription = description,
            contentScale = scale,
            alignment = alignment,
            colorFilter = look.filter,
            onSuccess = { s ->
                onSize?.invoke(s.result.image.width, s.result.image.height)
                if (onColor != null) runCatchingCancellable { sampleEdgeColor(s.result.image.toBitmap()) }.getOrNull()?.let { onColor(item, it) }
            },
            success = { SubcomposeAsyncImageContent(Modifier.onSizeChanged { onPlaced?.invoke() }) },
            loading = {
                Box(Modifier.fillMaxWidth().then(waiting), Alignment.Center) {
                    Text("${item.index + 1}", color = Color.Gray, style = MaterialTheme.typography.headlineMedium)
                }
            },
            error = {
                Box(Modifier.fillMaxWidth().then(waiting), Alignment.Center) {
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.error_al_cargar_la_pagina_reintentar, item.index + 1)) }
                }
            },
        )
        if (sharp && !item.ref.url.startsWith(PdfPageFetcher.SCHEME)) { // las de un PDF ya se dibujan más grandes que la pantalla
            // Encima, y solo se ve cuando ya ha cargado: mientras tanto sigue la otra.
            AsyncImage(
                remember(model) { request(full = true) }, contentDescription = null, contentScale = scale, alignment = alignment, colorFilter = look.filter,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/** Cómo se pasa por una pantalla de transición: hacia dónde, y si ya está lo que hay al otro lado. */
internal class Crossing(val back: Boolean, val loading: Boolean = false, val error: String? = null)

/** Solo falta por traer lo que hay más allá de la primera y de la última. */
private fun ReaderUi.crossing(index: Int): Crossing = when (index) {
    0 -> Crossing(isBehind(index), loadingPrevious, previousError)
    items.lastIndex -> Crossing(isBehind(index), loadingNext, nextError)
    else -> Crossing(isBehind(index))
}

/**
 * Entre dos capítulos: el que se ha terminado y el siguiente o, al retroceder, el anterior y el actual. [ink]: color del texto que se lee sobre el
 * fondo del lector. [hint]: cómo seguir, si no es pasando página.
 */
@Composable
internal fun TransitionPage(
    item: ReaderItem.Transition,
    crossing: Crossing,
    ink: Color,
    modifier: Modifier,
    onRetry: (back: Boolean) -> Unit,
    hint: String? = null,
    onTap: ((Offset, IntSize) -> Unit)?,
) {
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    val tap by rememberUpdatedState(onTap)
    Column(
        modifier
            .onSizeChanged { size = it }
            .then(if (onTap != null) Modifier.pointerInput(Unit) { detectTapGestures { tap?.invoke(it, size) } } else Modifier)
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(if (crossing.back) R.string.anterior else R.string.terminado), color = Color.Gray, style = MaterialTheme.typography.titleSmall)
        Text(item.from.label(), Modifier.padding(top = 4.dp), color = ink, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        val next = item.to
        if (next == null) {
            Text(
                stringResource(if (item.skipped > 0) R.string.los_que_quedan_ya_estan_leidos else R.string.no_hay_mas_capitulos),
                color = ink, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
            )
            return@Column
        }
        Text(stringResource(if (crossing.back) R.string.actual else R.string.siguiente), color = Color.Gray, style = MaterialTheme.typography.titleSmall)
        Text(next.label(), Modifier.padding(top = 4.dp), color = ink, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (item.missing > 0) {
            Text(
                if (item.missing == 1) stringResource(R.string.falta_1_capitulo_entre_estos_dos) else stringResource(R.string.faltan_capitulos_entre_estos_dos, item.missing),
                color = if (ink.luminance() > 0.5f) Color(0xFFFFB74D) else Color(0xFFA85400),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        val detail = when {
            crossing.error != null -> stringResource(R.string.no_se_pudo_cargar, crossing.error)
            hint != null -> hint
            (if (crossing.back) item.from else next).downloadedPath != null -> stringResource(R.string.en_el_movil_se_lee_sin)
            else -> stringResource(R.string.se_cargara_del_servidor)
        }
        val skipped = when (item.skipped) {
            0 -> ""
            1 -> stringResource(R.string.se_salta_1_ya_leido) + ". "
            else -> stringResource(R.string.se_saltan_ya_leidos, item.skipped) + ". "
        }
        Text(skipped + detail, color = Color.Gray, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
        if (crossing.loading) CircularProgressIndicator(Modifier.padding(top = 16.dp))
        else if (crossing.error != null) TextButton(onClick = { onRetry(crossing.back) }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.reintentar)) }
    }
}

internal fun LazyListState.viewportHeight(): Float = layoutInfo.viewportSize.height.toFloat()

internal val TALL_MAX_BITMAP = coil3.size.Size(1440, 16384)

/** Filtro de color. El fondo se pinta dentro: mezclado con un hueco transparente, el filtro teñiría también las bandas negras. */
internal fun Modifier.tint(s: MangaSettings, background: Color): Modifier =
    if (s.tintAlpha <= 0f) this else this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawRect(background)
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

internal data class PageLook(val scale: PageScale, val crop: Boolean, val filter: ColorFilter?, val grayscale: Boolean = false, val invert: Boolean = false) {

    /** Cómo se ve un color de la página con los filtros puestos. */
    fun seen(color: Color): Color {
        val base = if (grayscale) color.luminance().let { Color(it, it, it) } else color
        return if (invert) Color(1f - base.red, 1f - base.green, 1f - base.blue) else base
    }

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
            return PageLook(s.scale, s.cropBorders, if (s.grayscale || s.invert) ColorFilter.colorMatrix(matrix) else null, s.grayscale, s.invert)
        }
    }
}
