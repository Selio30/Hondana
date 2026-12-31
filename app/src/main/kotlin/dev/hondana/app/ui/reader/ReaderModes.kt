package dev.hondana.app.ui.reader

import android.content.res.Configuration
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.hondana.app.data.DoublePage
import dev.hondana.app.data.Spreads
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TapZones
import dev.hondana.app.data.VerticalNavPosition
import dev.hondana.core.model.ReadingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

// Las dos formas de leer un manga: página a página y hacia abajo.

/** Pasar páginas solo. Se para al tocar o arrastrar la página, y mientras la app no esté a la vista. */
internal class AutoAdvance {
    var active by mutableStateOf(false)
    var speed by mutableFloatStateOf(1f)
}

/** Lo que las dos formas de leer necesitan de la pantalla. */
internal class ReaderActions(
    val onColor: ((ReaderItem.Page, Color) -> Unit)?,
    val onLongPress: (ReaderItem.Page) -> Unit,
    val onToggleMenu: () -> Unit,
)

private fun ReaderUi.actionAt(pos: Offset, size: IntSize): TapAction = TapZones.actionAt(
    settings.tapLayout, settings.tapInvert, pos.x / size.width.coerceAtLeast(1), pos.y / size.height.coerceAtLeast(1), mode.nextOnLeft, vertical = !mode.paged,
)

/** Llama a [step] una y otra vez mientras esté en marcha. */
@Composable
private fun AutoAdvanceEffect(auto: AutoAdvance, touches: InteractionSource, step: suspend () -> Unit) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val visible = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val current by rememberUpdatedState(step)
    LaunchedEffect(auto.active, auto.speed, visible) { while (auto.active && visible) current() }
    LaunchedEffect(touches) { touches.interactions.collect { if (it is DragInteraction.Start) auto.active = false } }
}

@Composable
internal fun BoxScope.VerticalPages(vm: ReaderViewModel, state: ReaderUi, look: PageLook, ink: Color, auto: AutoAdvance, showUi: Boolean, actions: ReaderActions) {
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState(initialFirstVisibleItemIndex = state.currentIndex)
    val items by rememberUpdatedState(state.items)
    val loaded = remember { mutableStateMapOf<String, Unit>() }

    KeepSpotOnRotation(list) { index -> items.getOrNull(index)?.let { it is ReaderItem.Transition || it.key in loaded } != false }
    GrowUpwards(list)
    LaunchedEffect(list) { snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String }.filterNotNull().collect(vm::onPosition) }
    LaunchedEffect(list) {
        snapshotFlow {
            val shown = list.layoutInfo.visibleItemsInfo
            // Recién puesto delante el capítulo anterior, lo que se ve aún lleva los números de antes.
            if (shown.any { items.getOrNull(it.index)?.key != it.key }) emptyList() else endsSeen(shown.map { it.index }, items, loaded.keys).map { items[it].key }
        }.distinctUntilChanged().collect { ends -> ends.forEach(vm::onEndSeen) }
    }

    fun scroll(direction: Int) {
        scope.launch {
            val delta = direction * list.viewportHeight() * 0.8f
            if (settings.eink) list.scrollBy(delta) else list.animateScrollBy(delta)
        }
    }
    AutoAdvanceEffect(auto, list.interactionSource) {
        list.scrollBy(3f * auto.speed)
        delay(16L)
    }
    VolumeKeyHandler { dir -> scroll(if (settings.invertVolumeKeys) -dir else dir) }
    SliderJump(state) { scope.launch { list.scrollToItem(it) } }
    VerticalReader(
        state = state,
        list = list,
        look = look,
        ink = ink,
        gap = state.mode == ReadingMode.VERTICAL,
        sidePaddingPercent = settings.webtoonSidePadding,
        onColor = actions.onColor,
        onLoaded = { loaded[it.key] = Unit },
        onLongPress = actions.onLongPress,
        onRetry = { back -> if (back) vm.prependPreviousChapter() else vm.appendNextChapter() },
    ) { pos, size ->
        auto.active = false
        when (state.actionAt(pos, size)) {
            TapAction.MENU -> actions.onToggleMenu()
            TapAction.NEXT -> scroll(+1)
            TapAction.PREV -> scroll(-1)
        }
    }
    val range = state.currentChapter?.id?.let(state::pageRange) ?: IntRange.EMPTY
    if (settings.verticalNavigator != VerticalNavPosition.OFF && !showUi && range.last > range.first) {
        val onLeft = settings.verticalNavigator == VerticalNavPosition.LEFT
        VerticalQuickNav(
            progress = (state.currentIndex - range.first).toFloat() / (range.last - range.first),
            onLeft = onLeft,
            onSeek = { fraction ->
                val index = range.first + (fraction * (range.last - range.first)).toInt()
                scope.launch { list.scrollToItem(index.coerceIn(range.first, range.last)) }
            },
            modifier = Modifier.align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd),
        )
    }
}

/**
 * Los capítulos que se acaban a la vista: asoma la pantalla que sigue a su última página. Con alguna página sin cargar por encima aún no
 * cuenta, porque no ocupa lo que va a ocupar y el final asoma antes de tiempo.
 */
internal fun endsSeen(visible: List<Int>, items: List<ReaderItem>, loaded: Set<String>): List<Int> {
    fun waiting(index: Int) = (items.getOrNull(index) as? ReaderItem.Page)?.let { it.key !in loaded } == true
    return visible.filter { end -> items.getOrNull(end) is ReaderItem.Transition && !waiting(end - 1) && visible.none { it < end && waiting(it) } }
}

/**
 * Al subir, la página que acaba de cargar crece hacia arriba: lo que asoma de ella es su final. La lista la haría crecer hacia abajo, y se
 * saltaría a su principio sin haber visto lo demás.
 */
@Composable
internal fun GrowUpwards(list: LazyListState) {
    LaunchedEffect(list) {
        /** La primera que se ve y lo que mide. */
        var before: Pair<Any, Int>? = null
        snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull()?.let { it.key to it.size } }.collect { now ->
            val was = before
            before = now
            if (was != null && now != null && was.first == now.first && list.lastScrolledBackward) list.dispatchRawDelta((now.second - was.second).toFloat())
        }
    }
}

/**
 * Al girar el móvil las páginas miden otra cosa: se vuelve al mismo punto de la página y no a los mismos píxeles, que caerían en otro
 * sitio. [isLoaded]: hasta que la página no carga no se sabe cuánto mide.
 */
@Composable
private fun KeepSpotOnRotation(list: LazyListState, isLoaded: (index: Int) -> Boolean) {
    val width = LocalConfiguration.current.screenWidthDp
    /** Página, por dónde va (de 0 a 1) y ancho de la pantalla. */
    var spot by rememberSaveable { mutableStateOf<Triple<Int, Float, Int>?>(null) }
    fun height(index: Int) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size
    LaunchedEffect(list) {
        spot?.takeIf { it.third != width }?.let { (index, fraction, _) ->
            list.scrollToItem(index)
            withTimeoutOrNull(PAGE_LOAD_MS) { snapshotFlow { isLoaded(index) && height(index) != null }.first { it } }
            height(index)?.takeUnless { list.isScrollInProgress }?.let { list.scrollToItem(index, (it * fraction).roundToInt()) }
        }
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.collect { (index, pixels) ->
            height(index)?.takeIf { it > 0 }?.let { spot = Triple(index, pixels / it.toFloat(), width) }
        }
    }
}

@Composable
internal fun SidewaysPages(vm: ReaderViewModel, state: ReaderUi, look: PageLook, ink: Color, auto: AutoAdvance, actions: ReaderActions) {
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val double = settings.doublePage == DoublePage.ALWAYS || (settings.doublePage == DoublePage.LANDSCAPE && landscape)
    val wide = remember { mutableStateMapOf<String, Boolean>() }
    val wideKeys = wide.filterValues { it }.keys.toSet()
    val spreads = remember(state.items, double, settings.coverAlone, settings.widePages, state.mode.rightToLeft, wideKeys) {
        val slots = state.items.map { item ->
            when (item) {
                is ReaderItem.Page -> Spreads.Slot(item.chapterId, item.index, item.key in wideKeys)
                is ReaderItem.Transition -> Spreads.Slot(item.chapterId, null)
            }
        }
        if (double) Spreads.build(slots, settings.coverAlone) else Spreads.single(slots, settings.widePages, state.mode.rightToLeft)
    }
    // La primera página de lo que se ve. Al girar el móvil, al descubrir una apaisada o al poner delante el capítulo anterior, las páginas se
    // reparten de otra forma: esta es la que tiene que seguir a la vista, o se saltaría sin leerla.
    var anchor by rememberSaveable { mutableStateOf(state.current?.key.orEmpty()) }
    val latest = rememberUpdatedState(spreads)
    val pager = remember { PagerState(Spreads.indexOf(spreads, state.items.indexOfFirst { it.key == anchor })) { latest.value.size } }
    LaunchedEffect(pager, spreads) {
        val items = state.items
        fun isAnchored() = spreads.getOrNull(pager.currentPage).orEmpty().any { items.getOrNull(it.item)?.key == anchor }
        // Si la página es la misma y solo ha cambiado de número, el pager la encuentra por su clave al volver a medir.
        if (!isAnchored()) withFrameNanos { }
        if (!isAnchored()) pager.jumpTo(Spreads.indexOf(spreads, items.indexOfFirst { it.key == anchor }))
        snapshotFlow { pager.currentPage }.collect { page ->
            val shown = spreads.getOrNull(page) ?: return@collect
            if (shown.none { items[it.item].key == anchor }) anchor = items[shown.first().item].key
            vm.onPosition(items[shown.last().item].key)
        }
    }

    fun turn(direction: Int) { scope.launch { pager.go(direction, animate = !settings.eink) } }
    AutoAdvanceEffect(auto, pager.interactionSource) {
        delay((4500f / auto.speed).toLong().coerceAtLeast(1000L))
        turn(+1)
    }
    VolumeKeyHandler { dir -> turn(if (settings.invertVolumeKeys) -dir else dir) }
    SliderJump(state) { scope.launch { pager.scrollToPage(Spreads.indexOf(spreads, it)) } }
    PagedReader(
        state = state,
        pager = pager,
        spreads = spreads,
        look = look,
        ink = ink,
        settings = settings,
        mode = state.mode,
        single = !double,
        onColor = actions.onColor,
        onWide = { key, isWide -> if (wide[key] != isWide) wide[key] = isWide },
        onLongPress = actions.onLongPress,
        onTurn = { direction -> auto.active = false; turn(direction) },
        onToggleMenu = { auto.active = false; actions.onToggleMenu() },
        onRetry = { back -> if (back) vm.prependPreviousChapter() else vm.appendNextChapter() },
        actionAt = state::actionAt,
    )
}

private suspend fun PagerState.go(direction: Int, animate: Boolean) {
    val target = (currentPage + direction).coerceIn(0, pageCount - 1)
    if (target == currentPage) return
    if (animate) animateScrollToPage(target) else scrollToPage(target)
}

/** Como `scrollToPage`, pero si se está pasando la página con el dedo, manda el dedo. */
private suspend fun PagerState.jumpTo(page: Int) = try {
    scrollToPage(page)
} catch (_: CancellationException) {
    currentCoroutineContext().ensureActive()
}

private const val PAGE_LOAD_MS = 3_000L
