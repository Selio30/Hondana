package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HondanaFolderTest {

    private fun names(vararg titles: String) = fileNames(titles.withIndex().toList(), { "1/${it.index}" }, { it.value }).values.toList()

    @Test fun `los nombres se entienden y valen también en Windows`() {
        assertEquals("Re - Zero", fileName("Re:Zero"))
        assertEquals("Fate - stay night", fileName("Fate/stay night"))
        assertEquals("¿Qué es esto", fileName("¿Qué es esto?"))
        assertEquals("Zombie 100 ~Zombie ni Naru Made~", fileName("Zombie 100  ~Zombie ni Naru Made~ "))
        assertEquals("Capítulo 0 — Prólogo -- 'Leyendas'", fileName("Capítulo 0 — Prólogo -- \"Leyendas\""))
        assertEquals("sin puntos al final ni al principio", fileName("...sin puntos al final ni al principio..."))
    }

    @Test fun `siempre queda algún nombre`() {
        assertEquals("Sin título", fileName(" ... "))
        assertEquals("Sin título", fileName("???"))
    }

    @Test fun `un título larguísimo se acorta sin partir letras`() {
        val japanese = fileName("異世界".repeat(60))
        assertTrue("${japanese.toByteArray().size} bytes", japanese.toByteArray().size <= 180)
        assertTrue(japanese.all { it in "異世界" })
        val emoji = fileName("📚".repeat(80))
        assertEquals(0, emoji.toByteArray().size % 4)
    }

    @Test fun `dos que se llaman igual llevan detrás su id`() {
        assertEquals(listOf("Berserk", "Vagabond"), names("Berserk", "Vagabond"))
        assertEquals(listOf("Capítulo 1 [1_0]", "capítulo 1 [1_1]", "Capítulo 2"), names("Capítulo 1", "capítulo 1", "Capítulo 2"))
        assertEquals("también si solo coinciden al limpiarlos", listOf("A - B [1_0]", "A - B [1_1]"), names("A/B", "A:B"))
    }
}
