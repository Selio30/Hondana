package dev.hondana.app.ui.reader

import android.graphics.Bitmap
import androidx.core.graphics.scale
import coil3.size.Size
import coil3.transform.Transformation
import dev.hondana.app.data.CropBorders

/** Recorta los márgenes blancos o negros de la página (ver [CropBorders]). */
object CropTransformation : Transformation() {

    override val cacheKey: String = "crop-borders-v1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        // La detección se hace sobre una copia pequeña: es igual de fiable y mucho más rápida.
        val factor = maxOf(input.width, input.height) / SAMPLE.toFloat()
        val sample = if (factor > 1f) input.scale((input.width / factor).toInt().coerceAtLeast(1), (input.height / factor).toInt().coerceAtLeast(1)) else input
        val pixels = IntArray(sample.width * sample.height)
        sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
        if (sample !== input) sample.recycle()
        val bounds = CropBorders.contentBounds(pixels, sample.width, sample.height) ?: return input
        val f = if (factor > 1f) factor else 1f
        val left = (bounds.left * f).toInt().coerceIn(0, input.width - 1)
        val top = (bounds.top * f).toInt().coerceIn(0, input.height - 1)
        val right = (bounds.right * f).toInt().coerceIn(left + 1, input.width)
        val bottom = (bounds.bottom * f).toInt().coerceIn(top + 1, input.height)
        return Bitmap.createBitmap(input, left, top, right - left, bottom - top)
    }

    private const val SAMPLE = 400
}
