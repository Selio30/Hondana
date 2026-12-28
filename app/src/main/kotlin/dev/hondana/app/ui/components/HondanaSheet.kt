package dev.hondana.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import dev.hondana.app.ui.theme.SystemBarIcons
import kotlinx.coroutines.flow.collectLatest

/**
 * Hoja que sube desde abajo. Se abre entera: a media altura, lo que no cabe queda detrás de los botones de Android.
 *
 * Todas las de la app pasan por aquí, también para esquivar un fallo de Material 3 1.5.0: si la hoja cambia de tamaño mientras
 * se arrastra, se queda marcada como «en movimiento» y se traga todos los toques hasta que se cierra. La de Material cambia sola
 * de tamaño al llegar arriba, porque crece para no quedar bajo la hora; esta no pasa de la barra de estado y no lo necesita. Las
 * que crecen porque les llegan resultados mientras se arrastran se sueltan al pararse.
 *
 * Entre lo que se toca y los botones de Android queda una franja vacía: al ir a por «atrás», un dedo un poco alto activaba la opción que asomaba
 * por debajo, casi sin verse.
 *
 * [lowered]: deja ver la página de detrás, para los ajustes que la cambian. Lo que no cabe se desplaza por dentro.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HondanaSheet(onDismiss: () -> Unit, lowered: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        snapshotFlow { if (state.isVisible && state.isAnimationRunning && !touched) state.requireOffset() else null }.collectLatest { offset ->
            if (offset == null) return@collectLatest
            repeat(STILL_FRAMES) { withFrameNanos { } } // si de verdad se mueve, la cuenta vuelve a empezar
            state.expand() // ya está ahí, así que no se nota, y al terminar pierde la marca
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
        contentWindowInsets = {
            val hasButtons = WindowInsets.tappableElement.getBottom(LocalDensity.current) > 0
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Bottom).add(WindowInsets(bottom = if (hasButtons) GAP else 0.dp))
        },
    ) {
        SystemBarIcons((LocalView.current.parent as? DialogWindowProvider)?.window)
        CompositionLocalProvider(LocalSheet provides state) {
            if (lowered) {
                val screen = LocalConfiguration.current.screenHeightDp.dp
                Column(Modifier.heightIn(max = maxOf(screen * LOWERED, MIN_LOWERED)), content = content)
            } else {
                content()
            }
        }
    }
}

/** La hoja en la que está esto, o null. */
@OptIn(ExperimentalMaterial3Api::class)
internal val LocalSheet = staticCompositionLocalOf<SheetState?> { null }

private val GAP = 24.dp

/** Parte de la pantalla que ocupa una hoja baja, sin contar la barra para arrastrarla ni los botones de Android. */
private const val LOWERED = 0.45f

/** Con el móvil en horizontal esa parte no daría para nada. */
private val MIN_LOWERED = 320.dp

/** Fotogramas sin moverse para darla por parada: unas centésimas de segundo. */
private const val STILL_FRAMES = 6
