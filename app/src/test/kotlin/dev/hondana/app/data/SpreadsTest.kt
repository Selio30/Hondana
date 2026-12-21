package dev.hondana.app.data

import dev.hondana.app.data.Spreads.Slot
import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadsTest {

    private fun chapter(id: Long, pages: Int, wide: Set<Int> = emptySet()) =
        (0 until pages).map { Slot(id, it, it in wide) } + Slot(id, null)

    @Test fun `la portada va sola y el resto de dos en dos`() {
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)), Spreads.build(chapter(1, 5), coverAlone = true))
    }

    @Test fun `sin portada sola se empareja desde la primera`() {
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4), listOf(5)), Spreads.build(chapter(1, 5), coverAlone = false))
    }

    @Test fun `una pagina apaisada va sola y no descuadra las siguientes`() {
        assertEquals(
            listOf(listOf(0), listOf(1), listOf(2, 3), listOf(4)),
            Spreads.build(chapter(1, 4, wide = setOf(1)), coverAlone = true),
        )
    }

    @Test fun `no se juntan paginas de capitulos distintos`() {
        // 0-1: cap. 1 · 2: transición · 3-5: cap. 2 · 6: transición
        val slots = chapter(1, 2) + chapter(2, 3)
        assertEquals(
            listOf(listOf(0, 1), listOf(2), listOf(3, 4), listOf(5), listOf(6)),
            Spreads.build(slots, coverAlone = false),
        )
    }

    @Test fun `busca el pliego de un elemento`() {
        val spreads = listOf(listOf(0), listOf(1, 2), listOf(3))
        assertEquals(1, Spreads.indexOf(spreads, 2))
        assertEquals(2, Spreads.indexOf(spreads, 9))
    }
}
