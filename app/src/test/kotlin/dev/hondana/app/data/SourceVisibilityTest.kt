package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceVisibilityTest {

    @Test fun `normaliza acentos, signos y mayusculas`() {
        assertEquals("dandadan", SourceVisibility.normalize("Dan·Da·Dan!"))
        assertEquals("shingekinokyojin", SourceVisibility.normalize("Shingeki no Kyojin"))
        assertEquals("lacancionderaul", SourceVisibility.normalize("La canción de Raúl"))
    }

    @Test fun `modos de visibilidad`() {
        val kavita = setOf("chainsawman", "dandadan")
        assertFalse(SourceVisibility.showSuwayomi("Chainsaw Man", SuwayomiVisibility.HIDDEN, kavita))
        assertFalse(SourceVisibility.showSuwayomi("Mashle", SuwayomiVisibility.HIDDEN, kavita))
        assertFalse(SourceVisibility.showSuwayomi("Chainsaw-Man", SuwayomiVisibility.MISSING_IN_KAVITA, kavita))
        assertTrue(SourceVisibility.showSuwayomi("Mashle", SuwayomiVisibility.MISSING_IN_KAVITA, kavita))
        assertTrue(SourceVisibility.showSuwayomi("Chainsaw Man", SuwayomiVisibility.ALL, kavita))
    }
}
