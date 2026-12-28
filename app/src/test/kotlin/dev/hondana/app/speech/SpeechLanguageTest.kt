package dev.hondana.app.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechLanguageTest {

    @Test fun `el idioma se reconoce por las palabras`() {
        assertEquals("es", SpeechLanguage.guess("La lluvia golpeaba los cristales de la posada mientras los viajeros apuraban su cena en silencio, y nadie decía nada."))
        assertEquals("en", SpeechLanguage.guess("The rain was falling on the roof of the old inn, and the travellers ate their dinner in silence."))
        assertEquals("pt", SpeechLanguage.guess("A chuva caía sobre o telhado e os viajantes jantavam em silêncio, mas ele não disse uma palavra."))
        assertEquals("fr", SpeechLanguage.guess("La pluie tombait sur le toit et les voyageurs dînaient dans le silence, mais elle ne disait pas un mot."))
        assertEquals("it", SpeechLanguage.guess("La pioggia cadeva sul tetto e i viaggiatori cenavano in silenzio, ma lui non era più nella stanza."))
        assertEquals("de", SpeechLanguage.guess("Der Regen fiel auf das Dach und die Reisenden aßen schweigend, aber er sagte nicht ein Wort."))
        assertEquals("ca", SpeechLanguage.guess("La pluja queia sobre els teulats i les viatgeres sopaven amb calma, però ella no deia res més."))
        assertEquals("ja", SpeechLanguage.guess("雨が屋根に降っていて、旅人たちは静かに夕食を食べていた。"))
    }

    @Test fun `con muy poco texto no se adivina`() {
        assertEquals(null, SpeechLanguage.guess("Capítulo 3"))
        assertEquals(null, SpeechLanguage.guess(""))
        assertEquals("nombres sueltos", null, SpeechLanguage.guess("Hana Ren Kuro Yuki Aoi Sora Haru Natsu"))
    }

    @Test fun `una frase marcada en otro idioma solo se lee en él si lo parece`() {
        val spanish = "La lluvia golpeaba los cristales y nadie decía una palabra de más."
        assertEquals("muchos libros dicen estar en inglés y no lo están", "es", SpeechLanguage.of(spanish, tagged = "en", book = "es"))
        assertEquals("en", SpeechLanguage.of("He was the king of the hill and she was not.", tagged = "en", book = "es"))
        assertEquals("es", SpeechLanguage.of(spanish, tagged = null, book = "es"))
    }
}
