package dev.hondana.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SynopsisTest {

    @Test fun `la nota, los seguidores y el año no son el argumento`() {
        for (before in listOf("★★★★✬ 9.4 (6907)\n🔖 68,962\n\n", "★★★★✬ 9.5 (19)\n2002\n\n", "★★★★★ 4.9 (5799)\n**Lanzado:** 2012\n\n", "★★✬☆☆ 5.5\n\n", "★★★☆☆ 6.5 (340)<br>🔖 4.104<br><br>")) {
            assertEquals(before, "Una joven lucha en el frente.\n\nEs Tanya.", "${before}Una joven lucha en el frente.\n\nEs Tanya.".synopsis())
        }
    }

    @Test fun `ni los otros títulos ni los enlaces`() {
        val story = "Akira trabaja en una empresa horrible."
        for (after in listOf(
            "\n\n**Alternative Names:**\n- ゾン100\n- Zom 100\n\n**Links:**\n- [MangaDex](https://ejemplo.invalid/1)", "\n\nAlternative Names: \n- Zom 100", "\n\n**Nombres alternativos:**\n- Zom 100",
            "\n___\nOfficial Release:\n- Indonesian release", "\n\n[Official Raw](https://ejemplo.invalid/2)", "\n\n**Final chapter:** Vol.7 Ch.43",
            "\n\n\\---\n\nOfficially Translated:\n\\- In French by Kazé\n\nYear: 2020", "\n\\_\\_\\_\nOfficial English Volumes: VIZ", "\n\nAño: 2010 · Final chapter: Vol.2 Ch.11",
        )) assertEquals(after, story, (story + after).synopsis())
        for (list in listOf("**Alternative Names:**\n- Uno\n- Otro", "Alt name(s): Uno · Otro")) assertNull("solo traía la lista", list.synopsis())
    }

    @Test fun `el formato se quita y el texto se queda`() {
        assertEquals("Kirito vuelve con Asuna y Alice.\n\nBasado en el quinto arco.", "Kirito vuelve con **Asuna** y [Alice](https://ejemplo.invalid/3).\n\n*Basado en el quinto arco.*".synopsis())
        assertEquals("[Para adultos]\n- Ganó un premio", "\\[Para adultos\\]\n\\- Ganó un premio".synopsis())
    }

    @Test fun `lo que ya es argumento no se toca`() {
        for (text in listOf("2012\n\nEl mundo se acaba.", "7 soldados.\n\n***\n\nY un perro.", "5 * 3 * 2 = 30, dice el profesor.", "Nota: ganó un premio.", "Año 2012: se acaba el mundo.", "¡★ Estrella ★ es una idol!")) assertEquals(text, text.synopsis())
        assertNull("  ".synopsis())
    }
}
