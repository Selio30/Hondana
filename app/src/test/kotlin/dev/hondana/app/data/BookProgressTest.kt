package dev.hondana.app.data

import dev.hondana.app.data.BookProgress.Resume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookProgressTest {

    @Test fun `con el mismo numero de paginas el indice es la pagina de Kavita`() {
        assertEquals(7, BookProgress.toServerPage(7, 20, 20))
        assertEquals(7, BookProgress.toReadingOrderIndex(7, 20, 20))
    }

    @Test fun `sin total en el servidor se usa el indice tal cual`() {
        assertEquals(3, BookProgress.toServerPage(3, 10, null))
        assertEquals(3, BookProgress.toReadingOrderIndex(3, 10, 0))
    }

    @Test fun `con totales distintos se reparte de forma proporcional`() {
        // 10 recursos en el EPUB, 40 páginas en Kavita.
        assertEquals(20, BookProgress.toServerPage(5, 10, 40))
        assertEquals(5, BookProgress.toReadingOrderIndex(20, 10, 40))
    }

    @Test fun `los valores se recortan a rangos validos`() {
        assertEquals(19, BookProgress.toServerPage(99, 20, 20))
        assertEquals(19, BookProgress.toReadingOrderIndex(99, 20, 20))
        assertEquals(0, BookProgress.toServerPage(-3, 20, 20))
        assertEquals(0, BookProgress.toServerPage(4, 0, 20))
    }

    @Test fun `el volumen se da por terminado al llegar casi al final`() {
        assertTrue(BookProgress.isCompleted(0.995))
        assertTrue(BookProgress.isCompleted(1.0))
        assertFalse(BookProgress.isCompleted(0.9))
        assertFalse(BookProgress.isCompleted(null))
    }

    @Test fun `se retoma la posicion local si no va por detras del servidor`() {
        assertEquals(Resume.Local, BookProgress.resume(localIndex = 5, serverIndex = 5, isRead = false))
        assertEquals(Resume.Local, BookProgress.resume(localIndex = 6, serverIndex = 2, isRead = false))
    }

    @Test fun `si se leyo mas en otro dispositivo se salta a ese recurso`() {
        assertEquals(Resume.ServerResource(9), BookProgress.resume(localIndex = 3, serverIndex = 9, isRead = false))
        assertEquals(Resume.ServerResource(4), BookProgress.resume(localIndex = null, serverIndex = 4, isRead = false))
    }

    @Test fun `un volumen ya leido que se relee sigue por donde se relee`() {
        assertEquals(Resume.Local, BookProgress.resume(localIndex = 2, serverIndex = 19, isRead = true))
    }

    @Test fun `un volumen nuevo o ya leido sin posicion se abre desde el principio`() {
        assertEquals(Resume.Start, BookProgress.resume(localIndex = null, serverIndex = 0, isRead = false))
        assertEquals(Resume.Start, BookProgress.resume(localIndex = null, serverIndex = 30, isRead = true))
    }

    @Test fun `lo leído de un volumen es lo que esté más adelante, el móvil o el servidor`() {
        val here = """{"href":"c4.xhtml","type":"application/xhtml+xml","locations":{"progression":0.2,"totalProgression":0.4}}"""
        assertEquals(0.4, BookProgress.fraction(here, lastPageRead = 1, pageCount = 10), 1e-9)
        assertEquals(0.7, BookProgress.fraction(here, lastPageRead = 7, pageCount = 10), 1e-9)
        assertEquals("un archivo del móvil: no se sabe cuántos trozos tiene", 0.4, BookProgress.fraction(here, lastPageRead = 2, pageCount = null), 1e-9)
        assertEquals(0.0, BookProgress.fraction(null, lastPageRead = 0, pageCount = null), 1e-9)
        assertEquals(0.0, BookProgress.fraction("roto", lastPageRead = 0, pageCount = 10), 1e-9)
    }
}
