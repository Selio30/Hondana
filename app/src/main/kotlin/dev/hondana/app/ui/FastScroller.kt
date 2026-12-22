package dev.hondana.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlin.math.roundToInt

/** Lo que [FastScroller] necesita saber de una lista o de una cuadrícula. */
internal class ScrollPosition(
    val moving: () -> Boolean,
    val total: () -> Int,
    /** Primer elemento a la vista y cuántos caben. */
    val first: () -> Int,
    val visible: () -> Int,
    val scrollTo: suspend (Int) -> Unit,
) {
    /** Último elemento que puede quedar arriba del todo. */
    val last get() = (total() - visible()).coerceAtLeast(1)

    /** Por dónde va la lista, de 0 a 1. */
    val fraction get() = fractionOf(first(), last)

    companion object {
        fun fractionOf(first: Int, last: Int): Float = (first.toFloat() / last.coerceAtLeast(1)).coerceIn(0f, 1f)
        fun indexOf(fraction: Float, last: Int): Int = (fraction.coerceIn(0f, 1f) * last).roundToInt()
    }
}

internal fun LazyListState.position() = ScrollPosition(
    moving = { isScrollInProgress },
    total = { layoutInfo.totalItemsCount },
    first = { firstVisibleItemIndex },
    visible = { layoutInfo.visibleItemsInfo.size },
    scrollTo = { scrollToItem(it) },
)

internal fun LazyGridState.position() = ScrollPosition(
    moving = { isScrollInProgress },
    total = { layoutInfo.totalItemsCount },
    first = { firstVisibleItemIndex },
    visible = { layoutInfo.visibleItemsInfo.size },
    scrollTo = { scrollToItem(it) },
)

/**
 * Tirador del borde derecho para recorrer de una vez una lista larga: sale al desplazarse y, al arrastrarlo, dice por
 * dónde va ([label]). Con menos de [minItems] elementos no aparece.
 */
@Composable
internal fun FastScroller(list: ScrollPosition, label: (index: Int) -> String?, modifier: Modifier = Modifier, minItems: Int = MIN_ITEMS) {
    var dragging by remember { mutableStateOf(false) }
    var dragged by remember { mutableFloatStateOf(0f) }
    var target by remember { mutableIntStateOf(-1) }
    var shown by remember { mutableStateOf(false) }

    LaunchedEffect(list) {
        snapshotFlow { list.total() >= minItems && (dragging || list.moving()) }.collectLatest { active ->
            if (!active) delay(LINGER_MS)
            shown = active
        }
    }
    // Solo se va al último sitio pedido: al arrastrar rápido llegan muchos.
    LaunchedEffect(list) { snapshotFlow { target }.filter { it >= 0 }.collect { list.scrollTo(it) } }

    AnimatedVisibility(shown, modifier, enter = fadeIn(), exit = fadeOut()) {
        BoxWithConstraints(Modifier.fillMaxHeight().fillMaxWidth()) {
            val track = with(LocalDensity.current) { (maxHeight - THUMB).toPx() }.coerceAtLeast(1f)
            val fraction = if (dragging) dragged else list.fraction
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, (fraction * track).roundToInt()) }
                    .systemGestureExclusion()
                    .draggable(
                        state = rememberDraggableState { delta ->
                            dragged = (dragged + delta / track).coerceIn(0f, 1f)
                            target = ScrollPosition.indexOf(dragged, list.last)
                        },
                        orientation = Orientation.Vertical,
                        startDragImmediately = true,
                        onDragStarted = {
                            dragged = list.fraction
                            dragging = true
                        },
                        onDragStopped = {
                            dragging = false
                            target = -1
                        },
                    )
                    .padding(start = 20.dp, end = 4.dp)
                    // Quien usa un lector de pantalla recorre la lista por sus elementos.
                    .clearAndSetSemantics { },
            ) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(6.dp, THUMB)) { }
            }
            val text = if (dragging) label(target.takeIf { it >= 0 } ?: list.first()) else null
            if (text != null) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shadowElevation = 4.dp,
                    modifier = Modifier.align(Alignment.TopEnd).offset { IntOffset(0, (fraction * track).roundToInt()) }.padding(end = 28.dp).wrapContentWidth(),
                ) {
                    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

private const val MIN_ITEMS = 40
private const val LINGER_MS = 1_200L
private val THUMB = 48.dp
