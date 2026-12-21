package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DictionaryTest {

    @Test fun `una palabra en espanol va a la RAE sin signos y en minusculas`() {
        assertEquals("https://dle.rae.es/cong%C3%A9neres", Dictionary.urlFor(" «Congéneres», ", "es"))
    }

    @Test fun `otros idiomas van a Wiktionary`() {
        assertEquals("https://en.wiktionary.org/wiki/Special:Search?search=gamer", Dictionary.urlFor("Gamer.", "en-US"))
        assertEquals("https://ja.wiktionary.org/wiki/Special:Search?search=Old%20Deus", Dictionary.urlFor("Old Deus", "ja"))
    }

    @Test fun `sin idioma se usa espanol y sin letras no hay busqueda`() {
        assertEquals("https://dle.rae.es/sangre", Dictionary.urlFor("sangre", null))
        assertNull(Dictionary.urlFor(" 123 … ", "es"))
    }

    @Test fun `soporta proveedores de diccionario y traduccion`() {
        assertEquals(
            // Una frase conserva las mayúsculas; solo una palabra suelta se pasa a minúsculas.
            "https://translate.google.com/?sl=auto&tl=es&text=Hello%20world&op=translate",
            Dictionary.urlFor("Hello world", "en", DictionaryProvider.GOOGLE_TRANSLATE),
        )
        assertEquals(
            "https://www.deepl.com/translator#auto/es/hello",
            Dictionary.urlFor("Hello", "en", DictionaryProvider.DEEPL),
        )
        assertEquals(
            "https://www.google.com/search?q=nakama",
            Dictionary.urlFor("nakama", "ja", DictionaryProvider.WEB),
        )
        assertEquals(
            "https://translate.google.com/?sl=ja&tl=es&text=nakama&op=translate",
            Dictionary.translateUrlFor("nakama", "ja-JP"),
        )
    }
}
