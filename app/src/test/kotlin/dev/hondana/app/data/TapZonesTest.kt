package dev.hondana.app.data

import dev.hondana.app.data.TapAction.MENU
import dev.hondana.app.data.TapAction.NEXT
import dev.hondana.app.data.TapAction.PREV
import org.junit.Assert.assertEquals
import org.junit.Test

class TapZonesTest {

    private fun at(layout: TapLayout, x: Float, y: Float, rtl: Boolean = false, vertical: Boolean = false, invert: TapInvert = TapInvert.NONE) =
        TapZones.actionAt(layout, invert, x, y, rtl, vertical)

    @Test fun `automatico pagina por los lados y en manga se refleja`() {
        assertEquals(PREV, at(TapLayout.AUTO, 0.1f, 0.5f))
        assertEquals(NEXT, at(TapLayout.AUTO, 0.1f, 0.5f, rtl = true))
        assertEquals(MENU, at(TapLayout.AUTO, 0.5f, 0.5f))
    }

    @Test fun `automatico en vertical usa franjas arriba y abajo`() {
        assertEquals(PREV, at(TapLayout.AUTO, 0.5f, 0.1f, vertical = true))
        assertEquals(NEXT, at(TapLayout.AUTO, 0.5f, 0.9f, vertical = true))
    }

    @Test fun `esquema en L kindle y bordes`() {
        assertEquals(listOf(listOf(PREV, PREV, PREV), listOf(PREV, MENU, NEXT), listOf(NEXT, NEXT, NEXT)), TapZones.preview(TapLayout.L, TapInvert.NONE, rtl = false, vertical = false))
        assertEquals(listOf(listOf(MENU, MENU, MENU), listOf(PREV, NEXT, NEXT), listOf(PREV, NEXT, NEXT)), TapZones.preview(TapLayout.KINDLE, TapInvert.NONE, rtl = false, vertical = false))
        assertEquals(listOf(listOf(NEXT, MENU, NEXT), listOf(NEXT, MENU, NEXT), listOf(NEXT, PREV, NEXT)), TapZones.preview(TapLayout.EDGE, TapInvert.NONE, rtl = false, vertical = false))
    }

    @Test fun `invertir y desactivar`() {
        assertEquals(NEXT, at(TapLayout.SIDES, 0.1f, 0.5f, invert = TapInvert.HORIZONTAL))
        assertEquals(PREV, at(TapLayout.L, 0.5f, 0.9f, invert = TapInvert.VERTICAL))
        assertEquals(MENU, at(TapLayout.OFF, 0.1f, 0.5f))
    }
}
