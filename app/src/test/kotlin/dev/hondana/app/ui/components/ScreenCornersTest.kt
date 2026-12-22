package dev.hondana.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** Con el radio de las esquinas del POCO F8 Ultra: 174 px. */
class ScreenCornersTest {

    @Test fun `cuanto más cerca del borde, más corta la esquina`() {
        assertEquals(174f, cornerInset(174f, 0f), 0.5f)
        assertEquals(68f, cornerInset(174f, 36f), 0.5f)
        assertEquals(17f, cornerInset(174f, 100f), 0.5f)
    }

    @Test fun `por encima de la curva no hay que apartar nada`() {
        assertEquals(0f, cornerInset(174f, 174f), 0f)
        assertEquals(0f, cornerInset(174f, 500f), 0f)
        assertEquals(0f, cornerInset(0f, 10f), 0f)
    }
}
