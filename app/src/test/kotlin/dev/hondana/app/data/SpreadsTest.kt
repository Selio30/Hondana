package dev.hondana.app.data

import dev.hondana.app.data.Spreads.Half
import dev.hondana.app.data.Spreads.Part
import dev.hondana.app.data.Spreads.Slot
import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadsTest {

    /** Pliegos como listas de índices, para comparar fácil. */
    private fun List<List<Part>>.items() = map { spread -> spread.map { it.item } }

    private fun chapter(id: Long, pages: Int, wide: Set<Int> = emptySet()) =
        (0 until pages).map { Slot(id, it, it in wide) } + Slot(id, null)

    @Test fun `la portada va sola y el resto de dos en dos`() {
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)), Spreads.build(chapter(1, 5), coverAlone = true).items())
    }

    @Test fun `sin portada sola se empareja desde la primera`() {
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4), listOf(5)), Spreads.build(chapter(1, 5), coverAlone = false).items())
    }

    @Test fun `una pagina apaisada va sola y no descuadra las siguientes`() {
        assertEquals(
            listOf(listOf(0), listOf(1), listOf(2, 3), listOf(4)),
            Spreads.build(chapter(1, 4, wide = setOf(1)), coverAlone = true).items(),
        )
    }

    @Test fun `no se juntan paginas de capitulos distintos`() {
        // 0-1: cap. 1 · 2: transición · 3-5: cap. 2 · 6: transición
        val slots = chapter(1, 2) + chapter(2, 3)
        assertEquals(
            listOf(listOf(0, 1), listOf(2), listOf(3, 4), listOf(5), listOf(6)),
            Spreads.build(slots, coverAlone = false).items(),
        )
    }

    @Test fun `busca el pliego de un elemento`() {
        val spreads = listOf(listOf(Part(0)), listOf(Part(1), Part(2)), listOf(Part(3)))
        assertEquals(1, Spreads.indexOf(spreads, 2))
        assertEquals(2, Spreads.indexOf(spreads, 9))
    }

    @Test fun `en una pagina las apaisadas se parten empezando por la derecha en manga`() {
        val slots = chapter(1, 3, wide = setOf(1))
        assertEquals(
            listOf(listOf(Part(0)), listOf(Part(1, Half.RIGHT)), listOf(Part(1, Half.LEFT)), listOf(Part(2)), listOf(Part(3))),
            Spreads.single(slots, WidePages.SPLIT, rtl = true),
        )
        assertEquals(Half.LEFT, Spreads.single(slots, WidePages.SPLIT, rtl = false)[1].single().half)
        assertEquals(listOf(Part(1, Half.ROTATED)), Spreads.single(slots, WidePages.ROTATE, rtl = true)[1])
        assertEquals(4, Spreads.single(slots, WidePages.KEEP, rtl = true).size)
        // Al buscar una página partida se va a su primera mitad.
        assertEquals(1, Spreads.indexOf(Spreads.single(slots, WidePages.SPLIT, rtl = true), 1))
    }
}
