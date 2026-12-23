package dev.hondana.app.ui.reader

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.hondana.app.data.ReaderOrientation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding

/** Aplica el bloqueo de orientación elegido mientras el lector está abierto. */
@Composable
internal fun ReaderOrientationEffect(orientation: ReaderOrientation) {
    val activity = LocalContext.current.findHostActivity() ?: return
    DisposableEffect(activity, orientation) {
        val previous = activity.requestedOrientation
        activity.requestedOrientation = when (orientation) {
            ReaderOrientation.FREE -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ReaderOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            ReaderOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ReaderOrientation.LOCKED_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            ReaderOrientation.LOCKED_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            ReaderOrientation.REVERSE_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
        }
        onDispose { activity.requestedOrientation = previous }
    }
}

/** Muestrea los bordes de una página para elegir el fondo automático (claro vs oscuro). */
internal fun sampleEdgeColor(bitmap: Bitmap): Color {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 4 || h < 4) return Color.Black
    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var count = 0
    val stepX = (w / 10).coerceAtLeast(1)
    val stepY = (h / 10).coerceAtLeast(1)
    fun add(x: Int, y: Int) {
        val px = bitmap.getPixel(x.coerceIn(0, w - 1), y.coerceIn(0, h - 1))
        rSum += android.graphics.Color.red(px)
        gSum += android.graphics.Color.green(px)
        bSum += android.graphics.Color.blue(px)
        count++
    }
    var x = 0
    while (x < w) { add(x, 1); add(x, h - 2); x += stepX }
    var y = 0
    while (y < h) { add(1, y); add(w - 2, y); y += stepY }
    if (count == 0) return Color.Black
    val r = (rSum / count).toInt()
    val g = (gSum / count).toInt()
    val b = (bSum / count).toInt()
    return Color(r, g, b)
}

internal fun ReaderOrientation.label(): String = when (this) {
    ReaderOrientation.FREE -> "Libre"
    ReaderOrientation.PORTRAIT -> "Vertical (sensor)"
    ReaderOrientation.LANDSCAPE -> "Horizontal (sensor)"
    ReaderOrientation.LOCKED_PORTRAIT -> "Vertical fijo"
    ReaderOrientation.LOCKED_LANDSCAPE -> "Horizontal fijo"
    ReaderOrientation.REVERSE_PORTRAIT -> "Vertical invertido"
}

private fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/** Lo que se lee, con el título entero aunque ocupe dos líneas, y debajo por dónde se va. */
@Composable
internal fun RowScope.ReaderTitle(title: String, detail: String) = Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (detail.isNotEmpty()) {
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Lo que falta para terminar, a ojo: en minutos o, a partir de una hora, en horas. */
@Composable
internal fun timeLeft(minutes: Int): String = if (minutes < 60) stringResource(R.string.m, minutes) else stringResource(R.string.h, (minutes + 30) / 60)

/** Con el móvil en horizontal, la cámara y los botones de Android quedan a los lados: que no tapen el menú. */
@Composable
internal fun Modifier.besideSystemBars(): Modifier = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
