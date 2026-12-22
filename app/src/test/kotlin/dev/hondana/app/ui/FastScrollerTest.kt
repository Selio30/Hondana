package dev.hondana.app.ui

import dev.hondana.app.ui.ScrollPosition.Companion.fractionOf
import dev.hondana.app.ui.ScrollPosition.Companion.indexOf
import org.junit.Assert.assertEquals
import org.junit.Test

class FastScrollerTest {

    @Test fun `arrastrar hasta abajo llega al último elemento`() {
        val last = 455 - 8
        assertEquals(0, indexOf(0f, last))
        assertEquals(last, indexOf(1f, last))
        assertEquals(224, indexOf(0.5f, last))
        assertEquals("fuera de la barra no se pasa", last, indexOf(1.4f, last))
    }

    @Test fun `el tirador va por donde va la lista`() {
        assertEquals(0.5f, fractionOf(200, 400), 0.001f)
        assertEquals("sin sitio para desplazarse", 0f, fractionOf(0, 0), 0f)
        assertEquals(1f, fractionOf(500, 400), 0f)
    }
}
