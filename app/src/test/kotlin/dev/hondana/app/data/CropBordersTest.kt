package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CropBordersTest {

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val ink = 0xFF333333.toInt()

    /** Imagen de [w]x[h] con fondo [bg] y un rectángulo de tinta. */
    private fun image(w: Int, h: Int, bg: Int, l: Int, t: Int, r: Int, b: Int, fill: Int = ink) =
        IntArray(w * h) { i -> val x = i % w; val y = i / w; if (x in l until r && y in t until b) fill else bg }

    @Test fun `recorta los margenes blancos dejando un poco de aire`() {
        val bounds = CropBorders.contentBounds(image(100, 160, white, 10, 20, 90, 150), 100, 160)
        assertEquals(CropBorders.Bounds(6, 16, 94, 154), bounds)
    }

    @Test fun `tambien recorta margenes negros`() {
        assertNotNull(CropBorders.contentBounds(image(100, 160, black, 12, 12, 88, 148, fill = white), 100, 160))
    }

    @Test fun `sin margenes no hay nada que recortar`() {
        assertNull(CropBorders.contentBounds(image(100, 160, white, 0, 0, 100, 160), 100, 160))
    }

    @Test fun `nunca recorta mas de la mitad`() {
        assertNull(CropBorders.contentBounds(image(100, 160, white, 40, 60, 60, 100), 100, 160))
    }

    @Test fun `un fondo de color no se considera margen`() {
        assertNull(CropBorders.contentBounds(image(100, 160, 0xFF3366CC.toInt(), 10, 20, 90, 150), 100, 160))
    }
}
