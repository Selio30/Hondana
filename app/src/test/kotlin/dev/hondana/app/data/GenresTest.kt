package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenresTest {

    @Test fun `el mismo género escrito de varias formas sale una vez`() {
        assertEquals(listOf("Acción", "Aventura", "Ciencia ficción"), Genres.of("Accion, Acción, Action, Adventure, Sci-Fi, Science Fiction, aventura"))
    }

    @Test fun `los que no conoce se quedan como están`() {
        assertEquals(listOf("Isekai", "Seinen"), Genres.of(" Isekai ,Seinen, isekai,"))
    }

    @Test fun `se filtra por cualquiera de sus formas`() {
        assertTrue(Genres.same("Action", "Acción"))
        assertFalse(Genres.same("Action", "Adventure"))
    }
}
