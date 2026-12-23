package dev.hondana.app.ui.reader

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import dev.hondana.app.data.AnimSpeed
import dev.hondana.app.data.TapAction
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Cuánto está ampliada una página y hacia dónde. Con los dedos va al instante, para que la página no se quede atrás; solo se animan el
 * doble toque y los pasos que se dan tocando.
 */
internal class ZoomState {
    var size by mutableStateOf(IntSize.Zero)
    var zoom by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    private val center get() = Offset(size.width / 2f, size.height / 2f)

    private fun clamp(to: Offset, zoom: Float): Offset {
        val maxX = size.width * (zoom - 1) / 2f
        val maxY = size.height * (zoom - 1) / 2f
        return Offset(to.x.coerceIn(-maxX, maxX), to.y.coerceIn(-maxY, maxY))
    }

    /** Lo que han hecho los dedos: se amplía alrededor de [centroid], que es lo que hay entre ellos. */
    fun gesture(centroid: Offset, pan: Offset, change: Float) {
        val next = (zoom * change).coerceIn(1f, MAX_ZOOM)
        val from = centroid - center
        offset = clamp(from - (from - offset) * (next / zoom) + pan, next)
        zoom = next
    }

    suspend fun animateTo(target: Float, to: Offset, durationMs: Int) {
        val end = clamp(to, target)
        val fromZoom = zoom
        val fromOffset = offset
        if (durationMs > 0) {
            animate(0f, 1f, animationSpec = tween(durationMs)) { t, _ ->
                zoom = lerp(fromZoom, target, t)
                offset = lerp(fromOffset, end, t)
            }
        }
        zoom = target
        offset = end
    }

    /** Dónde hay que ir para ampliar lo que se ha tocado. */
    fun around(tap: Offset, zoom: Float) = (center - tap) * (zoom - 1)

    /** Un paso hacia abajo (o hacia arriba) dentro de la página ampliada, o null si ya no queda nada que recorrer hacia ahí. */
    fun step(direction: Int): Offset? {
        val maxY = size.height * (zoom - 1) / 2f
        val more = if (direction > 0) offset.y > -maxY + EDGE else offset.y < maxY - EDGE
        return if (more) clamp(offset.copy(y = offset.y - direction * size.height * PAN_STEP), zoom) else null
    }

    /** El punto de la página, sin ampliar, que hay en ese punto de la pantalla. */
    fun toPage(point: Offset) = center + (point - center - offset) / zoom

    private companion object {
        const val EDGE = 8f
        const val PAN_STEP = 0.65f
    }
}

/** Una página (o dos) que se amplía con dos dedos o con un doble toque. [content] recibe si está ampliada. */
@Composable
internal fun ZoomablePage(
    modifier: Modifier,
    animSpeed: AnimSpeed = AnimSpeed.NORMAL,
    navigatePan: Boolean = false,
    onTapAction: (Offset, IntSize) -> TapAction = { _, _ -> TapAction.MENU },
    onTurn: (Int) -> Unit = {},
    onToggleMenu: () -> Unit = {},
    /** Dónde se ha dejado el dedo, en la página sin ampliar. */
    onLongPress: (Offset, IntSize) -> Unit = { _, _ -> },
    content: @Composable (zoomed: Boolean) -> Unit,
) {
    val state = remember { ZoomState() }
    val scope = rememberCoroutineScope()
    val zoomed by remember { derivedStateOf { state.zoom > MIN_ZOOM } }
    var animation by remember { mutableStateOf<Job?>(null) }
    val duration by rememberUpdatedState(
        when (animSpeed) {
            AnimSpeed.NONE -> 0
            AnimSpeed.FAST -> 120
            AnimSpeed.NORMAL -> 260
        },
    )

    fun animateTo(zoom: Float, offset: Offset) {
        animation?.cancel()
        animation = scope.launch { state.animateTo(zoom, offset, duration) }
    }

    // Los gestos no se reinician al cambiar los ajustes: tienen que mirar siempre lo último.
    val tap by rememberUpdatedState { at: Offset ->
        val direction = when (onTapAction(at, state.size)) {
            TapAction.MENU -> 0
            TapAction.NEXT -> 1
            TapAction.PREV -> -1
        }
        val step = if (navigatePan && zoomed && direction != 0) state.step(direction) else null
        when {
            direction == 0 -> onToggleMenu()
            step != null -> animateTo(state.zoom, step)
            else -> onTurn(direction)
        }
    }
    val longPress by rememberUpdatedState { at: Offset -> onLongPress(state.toPage(at), state.size) }

    Box(
        modifier
            .onSizeChanged { state.size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { tap(it) },
                    onLongPress = { longPress(it) },
                    onDoubleTap = { if (state.zoom > 1f) animateTo(1f, Offset.Zero) else animateTo(DOUBLE_TAP_ZOOM, state.around(it, DOUBLE_TAP_ZOOM)) },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } >= 2 || state.zoom > 1f) {
                            val pan = event.calculatePan()
                            val change = event.calculateZoom()
                            if (pan != Offset.Zero || change != 1f) {
                                animation?.cancel()
                                state.gesture(event.calculateCentroid(useCurrent = false), pan, change)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    // Ampliada tan poco que no se nota, deslizar no pasaría página sin que se sepa por qué.
                    if (state.zoom > 1f && state.zoom < MIN_ZOOM) animateTo(1f, Offset.Zero)
                }
            }
            .graphicsLayer {
                scaleX = state.zoom; scaleY = state.zoom
                translationX = state.offset.x; translationY = state.offset.y
            },
    ) {
        content(zoomed)
    }
}

internal const val DOUBLE_TAP_ZOOM = 2.5f
internal const val MAX_ZOOM = 5f
internal const val MIN_ZOOM = 1.05f
