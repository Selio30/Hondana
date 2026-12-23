package dev.hondana.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechStartTest {

    private val chapter = listOf("Capítulo 1", "Érase una vez, un faro.", "—¿Quién va?", "Nadie respondió.", "—¿Quién va?", "Fin.")

    @Test fun `empieza por el párrafo que se ve`() {
        assertEquals(1, SpeechStart.pick(chapter, "Érase una vez, un faro.", progression = 0.0))
        // El lector y el motor de voz no parten igual los espacios ni los signos.
        assertEquals(3, SpeechStart.pick(chapter, "  Nadie\n respondió ", progression = 0.0))
    }

    @Test fun `si el texto se repite elige el más cercano al punto de lectura`() {
        assertEquals(2, SpeechStart.pick(chapter, "—¿Quién va?", progression = 0.2))
        assertEquals(4, SpeechStart.pick(chapter, "—¿Quién va?", progression = 0.8))
    }

    @Test fun `lo visible puede ser un bloque con varios párrafos`() {
        val block = chapter.subList(1, 5).joinToString("\n")
        assertEquals("dentro del bloque decide el avance", 3, SpeechStart.pick(chapter, block, progression = 0.5))
        assertEquals("sin salirse de él", 1, SpeechStart.pick(chapter, block, progression = 0.0))
        assertEquals(4, SpeechStart.pick(chapter, block, progression = 1.0))
    }

    @Test fun `por la frase en la que se quedó, aunque esté a mitad de un párrafo`() {
        assertEquals(1, SpeechStart.pick(chapter, "un faro.", progression = 0.9))
        assertEquals("las palabras pueden seguir en el siguiente", 1, SpeechStart.pick(chapter, "un faro. —¿Quién va? Nadie", progression = 0.9))
        assertEquals(4, SpeechStart.pick(chapter, "va?", progression = 0.8))
    }

    @Test fun `si no se encuentra el texto se guía por el avance`() {
        assertEquals(3, SpeechStart.pick(chapter, "Esto no está", progression = 0.5))
        assertEquals(3, SpeechStart.pick(chapter, null, progression = 0.5))
        assertEquals(0, SpeechStart.pick(chapter, null, progression = null))
        assertEquals(5, SpeechStart.pick(chapter, null, progression = 1.0))
        assertEquals(null, SpeechStart.pick(emptyList(), "algo", progression = 0.5))
    }
}
