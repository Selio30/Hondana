package dev.hondana.core.model

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ResultsTest {

    @Test fun `devuelve el valor o el error`() {
        assertEquals(3, runCatchingCancellable { 1 + 2 }.getOrNull())
        val error = runCatchingCancellable<Int> { throw IllegalStateException("x") }
        assertTrue(error.exceptionOrNull() is IllegalStateException)
    }

    @Test fun `deja pasar la cancelacion`() {
        try {
            runCatchingCancellable { throw CancellationException("cancelado") }
            fail("La cancelación no debe capturarse")
        } catch (e: CancellationException) {
            assertEquals("cancelado", e.message)
        }
    }
}
