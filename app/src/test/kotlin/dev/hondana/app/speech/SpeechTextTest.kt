package dev.hondana.app.speech

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechTextTest {

    private fun clean(text: String, language: String = "es") = SpeechText.clean(text, language)

    @Test fun `los guiones de un diálogo son pausas, no se dicen`() {
        assertEquals("¿De verdad volverá? preguntó Hana. Han pasado doce años.", clean("—¿De verdad volverá? —preguntó Hana—. Han pasado 12 años."))
        assertEquals("La espada, su espada, brilló.", clean("La espada —su espada— brilló."))
        assertEquals("No puede", clean("—No puede—"))
        assertEquals("con guiones cortos", "Hola, dijo Ren. Ven aquí.", clean("-Hola -dijo Ren-. Ven aquí."))
        assertEquals("Hola, dijo Ren. Ven aquí.", clean("– Hola – dijo Ren –. Ven aquí."))
    }

    @Test fun `los guiones que no son de diálogo se quedan`() {
        assertEquals("Medio-dormido, Hana-san contó diez.", clean("Medio-dormido, Hana-san contó 10."))
        assertEquals("From 10-12, at -5 degrees", clean("From 10-12, at -5 degrees", "en"))
    }

    @Test fun `las comillas y los símbolos no se dicen, y los apóstrofos se quedan`() {
        assertEquals("Vete, dijo ella.", clean("«Vete», dijo “ella”."))
        assertEquals("Una canción suena", clean("♪ Una canción ★ suena ♥"))
        assertEquals("I don't know", clean("“I don’t know”", "en"))
        assertEquals("25% is $875 at 10 °C", clean("25% is $875 at 10 °C", "en"))
    }

    @Test fun `lo invisible y los espacios raros no parten palabras`() {
        assertEquals("camino largo y recto", clean("ca\u00ADmi\u00ADno\u00A0largo\n  y\u200B recto"))
    }

    @Test fun `los signos repetidos se quedan en uno y los puntos suspensivos en tres`() {
        assertEquals("¡No! ¿Qué? Espera... ya", clean("¡¡¡No!!! ¿¿Qué??  Espera…… ya"))
        assertEquals("Ah... dijo.", clean("Ah… —dijo."))
    }

    @Test fun `lo que no tiene letras no se dice, ni lo japonés cuando se habla en otro idioma`() {
        assertEquals("", clean("* * *"))
        assertEquals("", clean("—…"))
        assertEquals("Dijo hola", clean("Dijo 「こんにちは」 hola"))
        assertEquals("こんにちは", clean("「こんにちは」", "ja"))
    }

    @Test fun `una frase larga se parte por donde se haría una pausa`() {
        val text = "Cuando la guardiana levantó el farol, vio que el puente había desaparecido; en su lugar, una escalera bajaba hacia el mar, tan larga que la luz no llegaba al final."
        assertEquals(listOf(text), SpeechText.pieces(text, 200))
        assertEquals(
            listOf("Cuando la guardiana levantó el farol, vio que el puente había desaparecido;", "en su lugar, una escalera bajaba hacia el mar,", "tan larga que la luz no llegaba al final."),
            SpeechText.pieces(text, 80),
        )
        assertEquals("sin signos, entre palabras", listOf("uno dos tres", "cuatro cinco"), SpeechText.pieces("uno dos tres cuatro cinco", 14))
        assertEquals("una palabra enorme no se parte", listOf("a".repeat(50)), SpeechText.pieces("a".repeat(50), 20))
        assertEquals(emptyList<String>(), SpeechText.pieces("", 80))
    }

    @Test fun `para empezar antes se separa el principio, pero nunca entre dos palabras`() {
        val text = "Cuando la guardiana levantó el farol, vio que el puente había desaparecido y que una escalera bajaba hacia el mar."
        assertEquals("Cuando la guardiana levantó el farol," to "vio que el puente había desaparecido y que una escalera bajaba hacia el mar.", SpeechText.start(text, 80))
        assertEquals(null, SpeechText.start(text.replace(",", ""), 80))
        assertEquals("ya es corta", null, SpeechText.start("No, no lo sé.", 80))
        assertEquals("«No,» suelto sonaría raro", null, SpeechText.start("No, " + text.replace(",", ""), 80))
    }

    /** Parte [text] por las barras y dice cómo quedan las frases después de juntar las cortas. */
    private fun join(text: String): List<String> {
        val parts = text.split("|")
        val whole = parts.joinToString("")
        var at = 0
        val ranges = parts.map { part -> (at until at + part.length).also { at += part.length } }
        return SpeechTokenizer.join(whole, ranges).map { whole.substring(it) }
    }

    @Test fun `las frases muy cortas van con la de al lado`() {
        assertEquals(listOf("—¿Qué? —preguntó Hana—. No lo sé."), join("—¿Qué? |—preguntó Hana—. |No lo sé."))
        val a = "La lluvia golpeaba los cristales de la posada mientras cenaban. "
        val b = "Nadie se atrevía a decir en voz alta lo que todos pensaban."
        assertEquals("dos normales, cada una por su lado", listOf(a, b), join("$a|$b"))
        val long = "Una frase tan larga que ya no cabe nada más a su lado, porque de otro modo tardaría demasiado en hacerse su voz y habría que esperar a que terminara de prepararse entera. "
        assertEquals(listOf(long, "Sí."), join("$long|Sí."))
    }

    @Test fun `una abreviatura no acaba la frase`() {
        val start = "Ayer por la tarde, al volver de la estación, me crucé con el Sr. "
        assertEquals(listOf(start + "Tanaka, que paseaba al perro de su hermana por la orilla del río."), join("$start|Tanaka, que paseaba al perro de su hermana por la orilla del río."))
        assertEquals(1, join("Se había pasado la noche entera leyendo a J. |R. |R. |Tolkien junto a la ventana abierta.").size)
    }

    @Test fun `se quita el silencio de los lados y los bordes no chasquean`() {
        val rate = 1000
        val sound = FloatArray(600) + FloatArray(400) { 0.5f } + FloatArray(600)
        val out = trimmed(sound, rate)
        assertEquals("los 400 ms de voz y 30 de margen a cada lado", 460, out.size)
        assertEquals(0, out.first().toInt())
        assertEquals(0, out.last().toInt())
        assertEquals(0.5f * Short.MAX_VALUE, out[230].toFloat(), 1f)
        assertArrayEquals(ShortArray(0), trimmed(FloatArray(500), rate))
        assertEquals("lo que se pasa de volumen no da la vuelta", Short.MAX_VALUE, trimmed(FloatArray(300) { 1.7f }, rate)[150])
    }
}
