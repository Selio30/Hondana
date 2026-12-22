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

    @Test fun `reconoce lo que es solo para adultos sin confundirlo con lo picante o lo violento`() {
        listOf("Hentai", "Acción, +18", "18+", "Comedy, Adult", "Erótico", "erotica", "Smut", "R-18").forEach { assertTrue(it, Genres.isAdult(it)) }
        listOf("", "Ecchi", "Mature, Seinen, Gore", "Adult Cast", "Young Adult", "Romance").forEach { assertFalse(it, Genres.isAdult(it)) }
    }
}
