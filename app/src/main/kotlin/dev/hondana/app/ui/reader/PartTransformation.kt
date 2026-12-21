package dev.hondana.app.ui.reader

import android.graphics.Bitmap
import android.graphics.Matrix
import coil3.size.Size
import coil3.transform.Transformation
import dev.hondana.app.data.Spreads

/** Muestra solo una mitad de una página apaisada, o la gira 90° para leerla en vertical. */
class PartTransformation(private val half: Spreads.Half) : Transformation() {

    override val cacheKey: String = "part-${half.name}-v1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap = when (half) {
        Spreads.Half.FULL -> input
        Spreads.Half.LEFT -> Bitmap.createBitmap(input, 0, 0, input.width / 2, input.height)
        Spreads.Half.RIGHT -> Bitmap.createBitmap(input, input.width / 2, 0, input.width - input.width / 2, input.height)
        Spreads.Half.ROTATED -> Bitmap.createBitmap(input, 0, 0, input.width, input.height, Matrix().apply { postRotate(90f) }, true)
    }
}
