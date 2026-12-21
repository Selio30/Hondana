package dev.hondana.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechTest {

    @Test fun `la velocidad se muestra con coma decimal y sin ceros sobrantes`() {
        assertEquals("1", speedLabel(1.0))
        assertEquals("1,25", speedLabel(1.25))
        assertEquals("0,8", speedLabel(0.8))
    }

    @Test fun `el boton de velocidad recorre las opciones y vuelve al principio`() {
        assertEquals(1.25, BookSpeech.nextSpeed(1.0), 0.0)
        assertEquals(0.8, BookSpeech.nextSpeed(2.0), 0.0)
    }
}
