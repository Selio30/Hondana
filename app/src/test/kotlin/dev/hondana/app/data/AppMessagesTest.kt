package dev.hondana.app.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class AppMessagesTest {

    private val messages = AppMessages()

    @Test fun `lo que pasa sin la app a la vista se cuenta al volver`() = runBlocking {
        messages.show("No se pudo importar")
        assertEquals("No se pudo importar", withTimeout(1_000) { messages.messages.first() })
    }

    @Test fun `si se juntan muchos se quedan los últimos`() = runBlocking {
        repeat(20) { messages.show("$it") }
        assertEquals((12..19).map { "$it" }, withTimeout(1_000) { messages.messages.take(8).toList() })
    }
}
