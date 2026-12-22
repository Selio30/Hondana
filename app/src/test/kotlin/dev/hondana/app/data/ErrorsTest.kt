package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.net.UnknownHostException

class ErrorsTest {

    @Test fun `sin red se detecta aunque venga envuelto`() {
        assertTrue(IOException("x", UnknownHostException("manga.example")).isOffline())
        assertFalse(IllegalStateException("otro").isOffline())
    }

    @Test fun `si el servidor corta la conexión es que está caído, pero un archivo a medias no`() {
        val cut = IOException("unexpected end of stream on https://servidor.ejemplo/...", EOFException("\\n not found"))
        assertTrue(cut.isServerDown())
        assertEquals("El servidor no responde: puede estar apagado o reiniciándose", cut.userMessage())
        assertFalse(EOFException("Unexpected end of ZLIB input stream").isServerDown())
    }

    @Test fun `el mensaje tecnico de DNS se sustituye`() {
        assertEquals("Sin conexión con el servidor", UnknownHostException("Unable to resolve host").userMessage())
        assertEquals("El servidor no responde: puede estar apagado o reiniciándose", IOException("Suwayomi HTTP 502").userMessage())
        assertEquals("HTTP 500", IOException("HTTP 500").userMessage())
        assertEquals("fallo", RuntimeException().userMessage("fallo"))
    }
}
