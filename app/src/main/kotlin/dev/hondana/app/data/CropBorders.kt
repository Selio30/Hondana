package dev.hondana.app.data

import kotlin.math.abs
import kotlin.math.max

/** Detección de los márgenes blancos o negros de una página escaneada. */
object CropBorders {

    /** Zona con contenido: [left, top, right, bottom) en píxeles. */
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    /**
     * Devuelve la zona con contenido de una imagen ARGB, o null si no hay nada que recortar.
     * El color de fondo es el de la esquina superior izquierda y solo se recorta si es casi blanco o
     * casi negro. Una línea cuenta como borde si casi todos sus píxeles son del color de fondo
     * (tolera algo de ruido del escaneo). Nunca deja menos de la mitad de la imagen.
     */
    fun contentBounds(pixels: IntArray, width: Int, height: Int, tolerance: Int = 28): Bounds? {
        if (width < 16 || height < 16 || pixels.size < width * height) return null
        val background = pixels[0]
        val luminance = (red(background) + green(background) + blue(background)) / 3
        if (luminance in 40..215) return null // fondo de color: no es un margen

        fun isBackground(p: Int) = max(abs(red(p) - red(background)), max(abs(green(p) - green(background)), abs(blue(p) - blue(background)))) <= tolerance
        fun rowEmpty(y: Int): Boolean {
            var ink = 0
            for (x in 0 until width) if (!isBackground(pixels[y * width + x])) ink++
            return ink <= width * NOISE
        }
        fun columnEmpty(x: Int, top: Int, bottom: Int): Boolean {
            var ink = 0
            for (y in top until bottom) if (!isBackground(pixels[y * width + x])) ink++
            return ink <= (bottom - top) * NOISE
        }

        var top = 0
        while (top < height - 1 && rowEmpty(top)) top++
        var bottom = height
        while (bottom > top + 1 && rowEmpty(bottom - 1)) bottom--
        var left = 0
        while (left < width - 1 && columnEmpty(left, top, bottom)) left++
        var right = width
        while (right > left + 1 && columnEmpty(right - 1, top, bottom)) right--

        val bounds = Bounds(
            (left - MARGIN).coerceAtLeast(0), (top - MARGIN).coerceAtLeast(0),
            (right + MARGIN).coerceAtMost(width), (bottom + MARGIN).coerceAtMost(height),
        )
        val trivial = bounds.width >= width - 2 * MARGIN && bounds.height >= height - 2 * MARGIN
        val tooMuch = bounds.width < width / 2 || bounds.height < height / 2
        // Una página medio vacía no se recorta hasta dejarla apaisada: el lector la tomaría por una doble.
        val turned = height >= width && bounds.width > bounds.height
        return if (trivial || tooMuch || turned) null else bounds
    }

    private fun red(p: Int) = (p shr 16) and 0xFF
    private fun green(p: Int) = (p shr 8) and 0xFF
    private fun blue(p: Int) = p and 0xFF

    /** Fracción de píxeles distintos que se tolera en una línea de margen. */
    private const val NOISE = 0.005
    /** Píxeles de margen que se dejan alrededor del contenido. */
    private const val MARGIN = 4
}
