package dev.hondana.app.data

import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.AnnotationWithContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class QuotesTest {

    private fun quote(id: Long, kind: String, text: String, note: String? = null, series: String = "Serie", chapter: String = "Vol. 1", at: Long = 0) =
        AnnotationWithContext(AnnotationEntity(id, 1, kind, "{}", text, note, null, at), 1, series, chapter)

    @Test
    fun `agrupa por serie y volumen con citas, notas y marcadores`() {
        val md = Quotes.markdown(
            listOf(
                quote(1, Quotes.HIGHLIGHT, "Primera línea\nSegunda", note = "Me gusta", at = 86_400_000),
                quote(2, Quotes.BOOKMARK, "  texto   largo "),
                quote(3, Quotes.HIGHLIGHT, "Otra", series = "Alfa"),
            ),
            ZoneOffset.UTC,
        )
        assertTrue(md.indexOf("## Alfa") < md.indexOf("## Serie"))
        assertTrue("> Primera línea\n> Segunda" in md)
        assertTrue("**Nota:** Me gusta" in md)
        assertTrue("_1970-01-02_" in md)
        assertTrue("- 🔖 Marcador: «texto largo» (1970-01-01)" in md)
    }

    @Test
    fun `el cambio rápido de tema alterna el par día-noche configurado`() {
        val night = BookSettings(theme = BookTheme.SEPIA).toggleNight()
        assertEquals(BookTheme.DARK, night.theme)
        assertEquals(BookTheme.SEPIA, night.toggleNight().theme)
        val custom = BookSettings(theme = BookTheme.LIGHT, dayTheme = BookTheme.LIGHT, nightTheme = BookTheme.BLACK)
        assertEquals(BookTheme.BLACK, custom.toggleNight().theme)
        assertEquals(BookTheme.LIGHT, custom.toggleNight().toggleNight().theme)
        assertEquals(BookTheme.LIGHT, custom.toggleNight().previousTheme)
    }
}
