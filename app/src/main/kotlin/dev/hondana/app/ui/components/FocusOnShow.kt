package dev.hondana.app.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.flow.first

/** Pone el cursor en el campo nada más aparecer, y con él el teclado. [enabled]: solo cuenta al aparecer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Modifier.focusOnShow(enabled: Boolean = true): Modifier {
    val requester = remember { FocusRequester() }
    val sheet = LocalSheet.current
    LaunchedEffect(requester) {
        if (!enabled) return@LaunchedEffect
        // El teclado cambia el tamaño de la hoja: si sale mientras aún sube, la hoja se queda fuera de la pantalla.
        if (sheet != null) snapshotFlow { sheet.currentValue == SheetValue.Expanded && !sheet.isAnimationRunning }.first { it }
        withFrameNanos { } // recién abierto un diálogo, el campo aún no está puesto
        runCatching { requester.requestFocus() }
    }
    return focusRequester(requester)
}
