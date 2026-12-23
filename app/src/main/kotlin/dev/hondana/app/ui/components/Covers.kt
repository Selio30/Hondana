package dev.hondana.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import android.graphics.Bitmap
import android.graphics.Color
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import coil3.request.crossfade

/** Esquinas de las portadas grandes y de las pequeñas de las listas. */
internal val COVER_SHAPE = RoundedCornerShape(14.dp)
internal val SMALL_COVER_SHAPE = RoundedCornerShape(10.dp)

/** Portada de una serie. Mientras carga, o si no se puede, enseña el título (en las pequeñas, un icono) en vez de dejar un hueco. */
@Composable
internal fun Cover(url: String?, title: String, modifier: Modifier = Modifier, shape: Shape = COVER_SHAPE, decorative: Boolean = false) {
    val context = LocalContext.current
    // La misma clave a cualquier tamaño: si ya se ha visto en otra pantalla, sale al momento mientras llega la buena.
    val request = remember(url) { ImageRequest.Builder(context).data(url).memoryCacheKey(url).placeholderMemoryCacheKey(url).crossfade(FADE_MS).build() }
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        if (!loaded && shape == SMALL_COVER_SHAPE) {
            Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (!loaded) {
            Text(
                title,
                Modifier.padding(8.dp).clearAndSetSemantics { },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AsyncImage(
            request,
            if (decorative) null else title,
            Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
            onLoading = { loaded = it.painter != null },
            onSuccess = { loaded = true },
        )
    }
}

/** Fondo con los colores de una portada: se difumina en pequeño, una sola vez, y se amplía. */
@Composable
internal fun CoverBackdrop(url: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Con su propia clave: si no, saldría nítida cuando la portada ya está en memoria a su tamaño.
    val request = remember(url) { ImageRequest.Builder(context).data(url).size(BACKDROP_PX).precision(Precision.EXACT).memoryCacheKey("fondo:$url").transformations(Soften).crossfade(FADE_MS).build() }
    AsyncImage(request, null, modifier, contentScale = ContentScale.Crop)
}

private const val BACKDROP_PX = 32
private const val FADE_MS = 200

/** Desenfoca una imagen diminuta. Tres pasadas de la media de los vecinos se parecen mucho a un desenfoque gaussiano. */
private object Soften : Transformation() {
    private const val RADIUS = 3
    override val cacheKey = "Soften"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val (w, h) = input.width to input.height
        var pixels = IntArray(w * h).also { input.getPixels(it, 0, w, 0, 0, w, h) }
        repeat(3) { pixels = average(average(pixels, w, h, 1, 0), w, h, 0, 1) }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun average(from: IntArray, w: Int, h: Int, dx: Int, dy: Int) = IntArray(from.size) { i ->
        var red = 0
        var green = 0
        var blue = 0
        for (k in -RADIUS..RADIUS) {
            val color = from[(i / w + k * dy).coerceIn(0, h - 1) * w + (i % w + k * dx).coerceIn(0, w - 1)]
            red += Color.red(color)
            green += Color.green(color)
            blue += Color.blue(color)
        }
        val n = 2 * RADIUS + 1
        Color.rgb(red / n, green / n, blue / n)
    }
}

/** Pantalla sin nada que enseñar: qué saldrá aquí y, si se puede, cómo empezar. */
@Composable
internal fun EmptyState(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    tone: BadgeTone = BadgeTone.PRIMARY,
    action: (@Composable () -> Unit)? = null,
) = Column(
    modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 24.dp), // en horizontal no cabe
    verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    IconBadge(icon, tone, 88.dp)
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    action?.invoke()
}
