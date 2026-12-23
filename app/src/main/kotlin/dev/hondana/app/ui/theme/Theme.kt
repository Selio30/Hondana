package dev.hondana.app.ui.theme

import android.graphics.Bitmap
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import dev.hondana.app.data.AppPalette
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.ThemeMode
import kotlin.math.abs
import android.content.Context
import android.util.LruCache
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HondanaTheme(
    prefs: AppPrefs = AppPrefs(),
    dark: Boolean = when (prefs.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    },
    content: @Composable () -> Unit,
) {
    val base = schemeFor(prefs.palette, dark)
    val scheme = if (dark && prefs.amoled) base.toAmoled() else base
    SystemBarIcons(LocalActivity.current?.window, dark)
    MaterialTheme(colorScheme = scheme, content = content)
}

/** La hora, la batería y los botones de Android, claros u oscuros según el tema de la app, que puede no ser el del móvil. */
@Composable
internal fun SystemBarIcons(window: Window?, dark: Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f) = SideEffect {
    window?.let {
        WindowCompat.getInsetsController(it, it.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/** Colores de una paleta. Por defecto en el modo, claro u oscuro, que ya tenga la app. */
@Composable
internal fun schemeFor(palette: AppPalette, dark: Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f): ColorScheme {
    val context = LocalContext.current
    return when {
        palette != AppPalette.DYNAMIC -> paletteScheme(palette, dark)
        dark -> dynamicDarkColorScheme(context)
        else -> dynamicLightColorScheme(context)
    }
}

/** Negro puro (#000000) para pantallas OLED/AMOLED (estilo Mihon). */
fun ColorScheme.toAmoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceVariant = Color(0xFF141414),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF101010),
    surfaceContainerHigh = Color(0xFF181818),
    surfaceContainerHighest = Color(0xFF222222),
)

private fun paletteScheme(palette: AppPalette, dark: Boolean): ColorScheme = when (palette) {
    AppPalette.DYNAMIC, AppPalette.INDIGO -> if (dark) darkColorScheme(
        primary = Color(0xFFB5C4FF),
        onPrimary = Color(0xFF192B68),
        primaryContainer = Color(0xFF324280),
        onPrimaryContainer = Color(0xFFDCE2FF),
        secondary = Color(0xFFE0B482),
        onSecondary = Color(0xFF402B0B),
        tertiary = Color(0xFFE58C8F),
    ) else lightColorScheme(
        primary = Color(0xFF3E52A0),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDCE2FF),
        onPrimaryContainer = Color(0xFF0A1B57),
        secondary = Color(0xFF8A5D2A),
        onSecondary = Color.White,
        tertiary = Color(0xFFB4383D),
    )
    AppPalette.TACHIYOMI -> if (dark) darkColorScheme(
        primary = Color(0xFF9ACBFF),
        onPrimary = Color(0xFF00325A),
        primaryContainer = Color(0xFF00497E),
        onPrimaryContainer = Color(0xFFD0E4FF),
        secondary = Color(0xFFBAC8DC),
        tertiary = Color(0xFFD6BEE4),
    ) else lightColorScheme(
        primary = Color(0xFF00579B),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD0E4FF),
        onPrimaryContainer = Color(0xFF001D36),
        secondary = Color(0xFF535F70),
        tertiary = Color(0xFF6B5778),
    )
    AppPalette.MIDNIGHT_DUSK -> if (dark) darkColorScheme(
        primary = Color(0xFFF02475),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF6B0030),
        onPrimaryContainer = Color(0xFFFFD9E3),
        secondary = Color(0xFFE8619B),
        tertiary = Color(0xFF55971C),
        background = Color(0xFF16151D),
        surface = Color(0xFF16151D),
    ) else lightColorScheme(
        primary = Color(0xFFBB0054),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFD9E3),
        onPrimaryContainer = Color(0xFF3F0019),
        secondary = Color(0xFF9E2B61),
        tertiary = Color(0xFF00668B),
    )
    AppPalette.STRAWBERRY -> if (dark) darkColorScheme(
        primary = Color(0xFFFFB2BF),
        onPrimary = Color(0xFF660027),
        primaryContainer = Color(0xFF91003B),
        onPrimaryContainer = Color(0xFFFFD9DF),
        secondary = Color(0xFFE5BDC4),
        tertiary = Color(0xFFEDBF8F),
    ) else lightColorScheme(
        primary = Color(0xFFB61E40),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFD9DF),
        onPrimaryContainer = Color(0xFF400014),
        secondary = Color(0xFF74565B),
        tertiary = Color(0xFF7A5934),
    )
    AppPalette.GREEN_APPLE -> if (dark) darkColorScheme(
        primary = Color(0xFF7ADC77),
        onPrimary = Color(0xFF00390B),
        primaryContainer = Color(0xFF005313),
        onPrimaryContainer = Color(0xFF96F991),
        secondary = Color(0xFFBACCB3),
        tertiary = Color(0xFFA0CFD2),
    ) else lightColorScheme(
        primary = Color(0xFF188140),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF96F991),
        onPrimaryContainer = Color(0xFF002106),
        secondary = Color(0xFF53634F),
        tertiary = Color(0xFF386668),
    )
}

/** Extrae un color de acento vibrante de una portada (puro Kotlin, sin dependencias). */
object CoverColor {
    private val known = LruCache<String, Color>(64)

    /** El de una portada que ya se ha mirado antes. */
    fun known(url: String?): Color? = url?.let(known::get)

    /** Con el cargador de la app, que comparte lo ya descargado y lleva la sesión del servidor. */
    suspend fun of(context: Context, url: String): Color? = known(url) ?: withContext(Dispatchers.Default) {
        val request = ImageRequest.Builder(context).data(url).memoryCacheKey("color:$url").size(64).allowHardware(false).build()
        val image = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image ?: return@withContext null
        extract(image.toBitmap())?.also { known.put(url, it) }
    }

    fun extract(bitmap: Bitmap): Color? {
        val scaled = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
        val hsv = FloatArray(3)
        var bestColor: Int? = null
        var bestScore = 0f
        for (y in 0 until scaled.height) {
            for (x in 0 until scaled.width) {
                val pixel = scaled.getPixel(x, y)
                if (android.graphics.Color.alpha(pixel) < 200) continue
                android.graphics.Color.colorToHSV(pixel, hsv)
                val sat = hsv[1]
                val valB = hsv[2]
                // Evita blancos, negros y grises apagados.
                if (sat < 0.22f || valB < 0.22f || valB > 0.96f) continue
                val score = sat * (1f - abs(valB - 0.65f))
                if (score > bestScore) {
                    bestScore = score
                    bestColor = pixel
                }
            }
        }
        if (scaled !== bitmap) scaled.recycle()
        return bestColor?.let { Color(it) }
    }

    /** Deriva un esquema acentuado para la ficha de serie a partir del color de la portada. */
    fun accentScheme(base: ColorScheme, accent: Color): ColorScheme {
        val dark = base.surface.luminance() < 0.5f
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
        val primary = if (dark) {
            hsv[1] = hsv[1].coerceAtMost(0.55f)
            hsv[2] = hsv[2].coerceAtLeast(0.82f)
            Color(android.graphics.Color.HSVToColor(hsv))
        } else {
            hsv[1] = hsv[1].coerceAtLeast(0.45f)
            hsv[2] = hsv[2].coerceAtMost(0.62f)
            Color(android.graphics.Color.HSVToColor(hsv))
        }
        // Por encima de 0,18 contrasta más el negro que el blanco: un botón dorado con letras blancas no se lee.
        val onPrimary = if (primary.luminance() > 0.18f) Color(0xFF101010) else Color.White
        val containerHsv = hsv.copyOf().also {
            if (dark) { it[1] = (it[1] * 0.8f).coerceAtLeast(0.25f); it[2] = 0.28f }
            else { it[1] = (it[1] * 0.35f).coerceAtMost(0.32f); it[2] = 0.92f }
        }
        val container = Color(android.graphics.Color.HSVToColor(containerHsv))
        val onContainer = if (dark) Color(0xFFEEEEEE) else Color(0xFF141414)
        return base.copy(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = container,
            onPrimaryContainer = onContainer,
        )
    }
}
