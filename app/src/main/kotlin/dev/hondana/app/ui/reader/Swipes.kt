package dev.hondana.app.ui.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/**
 * Avisa al deslizar de lado. Hasta entonces, lo que haya debajo recibe el gesto como siempre. [canSwipe] se mira al apoyar el dedo: al levantarlo, la página ya puede ser
 * otra. Para que no cuente seleccionar texto, tiene que empezar a moverse enseguida.
 */
internal fun Modifier.onSwipe(enabled: () -> Boolean = { true }, canSwipe: (forward: Boolean) -> Boolean = { true }, onSwipe: (forward: Boolean) -> Unit) =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!enabled()) return@awaitEachGesture
            val allowed = listOf(false, true).filter(canSwipe)
            if (allowed.isEmpty()) return@awaitEachGesture
            var started = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.size > 1) return@awaitEachGesture
                val change = event.changes.single()
                val (dx, dy) = change.position - down.position
                if (!started && abs(dx) > viewConfiguration.touchSlop) {
                    if (change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
                    started = true
                }
                if (change.pressed) continue
                val forward = dx < 0
                if (started && forward in allowed && abs(dx) > size.width * MIN_SWIPE && abs(dx) > 2 * abs(dy)) {
                    change.consume() // o contaría también como un toque donde se levanta el dedo
                    onSwipe(forward)
                }
                return@awaitEachGesture
            }
        }
    }

/** Lo menos que hay que deslizar, en partes del ancho. */
private const val MIN_SWIPE = 0.12f
