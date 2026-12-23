package dev.hondana.app.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.flow.collectLatest

/**
 * Hoja que sube desde abajo. Todas las de la app pasan por aquí para esquivar un fallo de Material 3 1.5.0: si la hoja cambia
 * de tamaño mientras se arrastra, se queda marcada como «en movimiento» y se traga todos los toques hasta que se cierra.
 *
 * La de Material cambia sola de tamaño al llegar arriba, porque crece para no quedar bajo la hora; esta no pasa de la barra de
 * estado y no lo necesita. Las que crecen porque les llegan resultados mientras se suben se sueltan al pararse.
 *
 * [skipHalf]: se abre entera, sin pararse a media altura.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HondanaSheet(onDismiss: () -> Unit, skipHalf: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = skipHalf)
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        snapshotFlow { if (state.isVisible && state.isAnimationRunning && !touched) state.requireOffset() else null }.collectLatest { offset ->
            if (offset == null) return@collectLatest
            repeat(STILL_FRAMES) { withFrameNanos { } } // si de verdad se mueve, la cuenta vuelve a empezar
            // Llevarla a donde ya está no se nota, y al terminar pierde la marca.
            if (state.currentValue == SheetValue.Expanded) state.expand() else state.partialExpand()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier
            .composed { windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) } // el de la hoja, no el de la pantalla de debajo
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) touched = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                }
            },
        sheetState = state,
        contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Bottom) },
        content = content,
    )
}

/** Fotogramas sin moverse para darla por parada: unas centésimas de segundo. */
private const val STILL_FRAMES = 6
