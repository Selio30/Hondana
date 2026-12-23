package dev.hondana.app.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.hondana.app.data.ReaderOrientation

// Lo que el lector cambia en la ventana mientras está abierto: barras, pantalla encendida, giro, brillo y teclas de volumen.

/**
 * Algo que un lector pone y deshace al irse. Al pasar de capítulo conviven un momento dos lectores, y el que se va termina después de que
 * el nuevo haya empezado: solo deshace el último que lo puso, o dejaría al nuevo sin pantalla completa.
 */
internal class ReaderClaim {
    private var owner: Any? = null

    fun take(who: Any) { owner = who }

    fun release(who: Any, undo: () -> Unit) {
        if (owner !== who) return
        owner = null
        undo()
    }
}

private val screenClaim = ReaderClaim()
private val orientationClaim = ReaderClaim()
private val brightnessClaim = ReaderClaim()
private val volumeClaim = ReaderClaim()

/** Lo coge mientras esté en pantalla y, al irse, deshace si nadie más lo ha cogido después. */
@Composable
private fun Claim(claim: ReaderClaim, undo: () -> Unit) {
    val me = remember { Any() }
    DisposableEffect(claim) {
        claim.take(me)
        onDispose { claim.release(me, undo) }
    }
}

/** Mientras esté en pantalla, las teclas de volumen pasan página. */
@Composable
internal fun VolumeKeyHandler(onKey: (Int) -> Unit) {
    val current by rememberUpdatedState(onKey)
    DisposableEffect(Unit) {
        VolumeKeys.enabled = true
        onDispose { }
    }
    Claim(volumeClaim) { VolumeKeys.enabled = false }
    LaunchedEffect(Unit) { VolumeKeys.events.collect { current(it) } }
}

@Composable
internal fun ImmersiveMode(hideBars: Boolean) {
    val view = LocalView.current
    val window = LocalContext.current.findHostActivity()?.window
    DisposableEffect(hideBars) {
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hideBars) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { }
    }
    Claim(screenClaim) {
        view.keepScreenOn = false
        window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** Aplica el bloqueo de orientación elegido mientras el lector está abierto. null: aún no se sabe cuál es, y no se gira nada. */
@Composable
internal fun ReaderOrientationEffect(orientation: ReaderOrientation?) {
    val activity = LocalContext.current.findHostActivity() ?: return
    DisposableEffect(activity, orientation) {
        when (orientation) {
            null -> Unit
            ReaderOrientation.FREE -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ReaderOrientation.PORTRAIT -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            ReaderOrientation.LANDSCAPE -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ReaderOrientation.LOCKED_PORTRAIT -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            ReaderOrientation.LOCKED_LANDSCAPE -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            ReaderOrientation.REVERSE_PORTRAIT -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
        }
        onDispose { }
    }
    Claim(orientationClaim) {
        // Al girar también se va esta pantalla, pero para volver enseguida: soltarlo entonces la giraría otra vez.
        if (!activity.isChangingConfigurations) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}

/** Brillo de la pantalla mientras el lector está abierto, de 0 a 1; null, el del sistema. */
@Composable
internal fun WindowBrightness(value: Float?) {
    val window = LocalContext.current.findHostActivity()?.window ?: return
    fun set(brightness: Float) { window.attributes = window.attributes.apply { screenBrightness = brightness } }
    DisposableEffect(window, value) {
        set(value ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        onDispose { }
    }
    Claim(brightnessClaim) { set(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
}

internal fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
