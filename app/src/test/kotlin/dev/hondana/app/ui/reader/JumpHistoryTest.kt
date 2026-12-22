package dev.hondana.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JumpHistoryTest {

    private val history = JumpHistory<String>()
    private var now = 0L

    private fun page(chapter: String, n: Int) = Place(chapter, n / 100.0, "$chapter:$n")

    /** El lector avisa de una página nueva tras [wait] ms (por defecto, lo que se tarda en leerla). */
    private fun see(chapter: String, n: Int, wait: Long = 20_000) {
        now += wait
        history.onMove(page(chapter, n), now)
    }

    private fun follow(chapter: String, n: Int, to: String, kind: JumpKind = JumpKind.LINK) =
        history.jump(page(chapter, n), kind, to, now)

    @Test fun `tras seguir una nota se vuelve a la página del enlace`() {
        see("c1", 12)
        follow("c1", 12, to = "notas")
        assertNull("el botón no sale hasta haber saltado", history.origin)
        see("notas", 0, wait = 300)
        see("notas", 40, wait = 200)

        assertEquals("c1:12", history.origin)
        assertTrue(history.undoneByBackKey)
        assertEquals("c1:12", history.back(now))
        assertNull(history.origin)
        assertFalse(history.holdsPlace || history.holdsProgress)
    }

    @Test fun `mirar una nota no mueve el punto de lectura ni termina el volumen`() {
        follow("c1", 12, to = "notas")
        see("notas", 40, wait = 300)
        assertTrue(history.holdsPlace)
        assertTrue(history.holdsProgress)

        // Al pasar página ya se está leyendo ahí, pero aún no se da el volumen por leído.
        see("notas", 41)
        assertFalse(history.holdsPlace)
        assertTrue(history.holdsProgress)
        assertFalse("«Atrás» vuelve a salir del libro", history.undoneByBackKey)
        assertEquals("c1:12", history.origin)
    }

    @Test fun `el enlace de vuelta de la nota también deshace el salto`() {
        follow("c1", 12, to = "notas")
        see("notas", 40, wait = 300)
        follow("notas", 40, to = "c1")
        see("c1", 12, wait = 300)
        assertNull(history.origin)
        assertFalse(history.holdsProgress)
    }

    @Test fun `un enlace a la misma página no deja botón al pasarla`() {
        follow("c1", 12, to = "c1")
        see("c1", 13)
        assertNull(history.origin)
        assertFalse(history.holdsPlace || history.holdsProgress)
    }

    @Test fun `un salto lento a otro capítulo sigue siendo un salto`() {
        follow("c1", 12, to = "c9")
        see("c9", 0, wait = 8_000)
        assertEquals("c1:12", history.origin)
    }

    @Test fun `al leer varias páginas en el destino se olvida el salto`() {
        follow("c1", 12, to = "c5")
        see("c5", 0, wait = 300)
        repeat(JumpHistory.PAGES) { see("c5", it + 1) }
        assertEquals("c1:12", history.origin)
        see("c5", 50)
        assertNull(history.origin)
        assertFalse(history.holdsProgress)
    }

    @Test fun `índice, búsqueda y barra no retienen el progreso`() {
        follow("c1", 12, to = "c5", kind = JumpKind.MOVE)
        see("c5", 0, wait = 300)
        assertEquals("c1:12", history.origin)
        assertFalse(history.holdsPlace || history.holdsProgress)
        assertFalse(history.undoneByBackKey)
    }

    @Test fun `saltar al final no termina el volumen hasta que se pasa página ahí`() {
        follow("c1", 12, to = "c9", kind = JumpKind.MOVE)
        see("c9", 98, wait = 300)
        assertTrue(history.holdsEnd)
        see("c9", 99)
        assertFalse(history.holdsEnd)

        follow("c9", 99, to = "notas")
        see("notas", 0, wait = 300)
        see("notas", 1)
        assertTrue("una nota no lo termina nunca", history.holdsEnd)
    }

    @Test fun `varios saltos seguidos vuelven a donde se estaba leyendo`() {
        follow("c1", 12, to = "c5", kind = JumpKind.MOVE)
        see("c5", 0, wait = 300)
        follow("c5", 0, to = "c7", kind = JumpKind.MOVE)
        see("c7", 30, wait = 300)
        assertEquals("c1:12", history.back(now))
        assertNull(history.origin)
    }

    @Test fun `una nota vista tras ir a otro capítulo vuelve primero a ese capítulo`() {
        follow("c1", 12, to = "c5", kind = JumpKind.MOVE)
        see("c5", 0, wait = 300)
        see("c5", 1)
        follow("c5", 1, to = "notas")
        see("notas", 0, wait = 300)

        assertEquals("c5:1", history.back(now))
        see("c5", 0, wait = 200)
        see("c5", 1, wait = 200)
        assertEquals("c1:12", history.origin)
        assertFalse(history.holdsPlace)
        assertEquals("c1:12", history.back(now))
    }

    @Test fun `notas enlazadas se deshacen una a una, también con Atrás`() {
        follow("c1", 12, to = "notas")
        see("notas", 0, wait = 300)
        follow("notas", 0, to = "mapa")
        see("mapa", 0, wait = 300)
        assertEquals("notas:0", history.back(now))
        see("notas", 0, wait = 300)
        assertTrue(history.undoneByBackKey)
        assertEquals("c1:12", history.back(now))
    }

    @Test fun `abrir por una cita permite volver a donde se leía`() {
        history.jump(page("c3", 5), JumpKind.QUOTE, "c1", now)
        see("c1", 0, wait = 4_000)
        see("c1", 2, wait = 200)
        assertEquals("c3:5", history.origin)
        assertFalse(history.undoneByBackKey)

        // Hojear alrededor de la cita no mueve el punto de lectura; seguir leyendo, sí.
        repeat(JumpHistory.PAGES) { see("c1", 10 + it) }
        assertTrue(history.holdsPlace && history.holdsProgress)
        see("c1", 50)
        assertFalse(history.holdsPlace || history.holdsProgress)
    }

    @Test fun `una cita de un libro sin empezar no guarda progreso ni ofrece volver`() {
        history.jump(null, JumpKind.QUOTE, "c1", now)
        see("c1", 2, wait = 4_000)
        assertNull(history.origin)
        assertTrue(history.holdsPlace && history.holdsProgress)
    }

    @Test fun `si la cita está en la página que se leía no hay nada que deshacer`() {
        history.jump(page("c1", 2), JumpKind.QUOTE, "c1", now)
        see("c1", 2, wait = 4_000)
        see("c1", 3)
        assertNull(history.origin)
        assertFalse(history.holdsPlace || history.holdsProgress)
    }

    @Test fun `quedarse en el destino libera el progreso`() {
        follow("c1", 12, to = "c5")
        see("c5", 0, wait = 300)
        history.clear()
        assertNull(history.origin)
        assertFalse(history.holdsPlace || history.holdsProgress)
        assertNull(history.back(now))
    }
}
