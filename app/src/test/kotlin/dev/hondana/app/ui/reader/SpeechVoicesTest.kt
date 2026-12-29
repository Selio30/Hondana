package dev.hondana.app.ui.reader

import dev.hondana.app.data.BookSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.readium.navigator.media.tts.android.AndroidTtsEngine.Voice
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.util.Language
import java.util.Locale

@OptIn(ExperimentalReadiumApi::class)
class SpeechVoicesTest {

    private val spain = Locale.forLanguageTag("es-ES")

    private fun voice(id: String, language: String, network: Boolean = false) = Voice(Voice.Id(id), Language(language), requiresNetwork = network)

    private fun list(vararg voices: Voice, languages: Set<String> = setOf("es")) =
        speechVoices(voices.toList(), languages, spain).map { Triple(it.number, it.region, it.needsNetwork) }

    @Test fun `numera las voces de Google y pone antes las de España y las de más calidad`() {
        assertEquals(
            listOf(
                Triple(1, "España", true), Triple(1, "España", false), Triple(2, "España", false),
                Triple(1, "Estados Unidos", false),
            ),
            list(
                voice("es-us-x-sfb-local", "es-US"),
                voice("es-es-x-eec-local", "es-ES"),
                voice("es-es-x-eea-local", "es-ES"),
                voice("es-es-x-eea-network", "es-ES", network = true),
            ),
        )
    }

    @Test fun `solo las del idioma del libro, sin repetir la predeterminada`() {
        assertEquals(
            listOf(Triple(1, "España", false)),
            list(voice("es-ES-language", "es-ES"), voice("es-es-x-eea-local", "es-ES"), voice("en-us-x-iob-local", "en-US")),
        )
    }

    @Test fun `las de otros motores conservan su nombre`() {
        val voices = speechVoices(listOf(voice("davefx", "es-ES"), voice("carlfm", "es-ES")), setOf("es"), spain)
        assertEquals(listOf("carlfm" to null, "davefx" to null), voices.map { it.id to it.number })
    }

    @Test fun `con las naturales en el móvil lee la primera, salvo que se elija otra`() {
        fun voice(chosen: String?, natural: Boolean, language: String = "es") =
            BookSettings(ttsVoices = if (chosen != null) mapOf(language to chosen) else emptyMap()).voiceFor(language, natural)
        assertEquals("natural-0", voice(null, natural = true))
        assertEquals("sin bajar, la predeterminada", null, voice(null, natural = false))
        assertEquals("no saben catalán", null, voice(null, natural = true, "ca"))
        assertEquals("elegida a propósito", null, voice(PHONE_DEFAULT, natural = true))
        assertEquals("natural-7", voice("natural-7", natural = true))
        assertEquals("es-es-x-eea-local", voice("es-es-x-eea-local", natural = true))
    }

    @Test fun `la de los ajustes vale para todos los libros, menos en el idioma en el que se elija otra`() {
        val general = BookSettings(ttsVoice = "natural-3", ttsVoices = mapOf("en" to "natural-7"))
        assertEquals("natural-3", general.voiceFor("es", natural = true))
        assertEquals("natural-7", general.voiceFor("en", natural = true))
        assertEquals("no saben catalán: la del móvil, sin protestar", null, general.voiceFor("ca", natural = true))
        assertEquals("ya no están en el móvil", null, general.voiceFor("es", natural = false))
        assertEquals("la del móvil, aunque estén las naturales", null, BookSettings(ttsVoice = PHONE_DEFAULT).voiceFor("es", natural = true))
    }

    @Test fun `al bajarlas leen ellas, y al quitarlas no queda elegida ninguna`() {
        val before = BookSettings(ttsVoice = PHONE_DEFAULT, ttsVoices = mapOf("es" to "es-es-x-eea-local", "ca" to "ca-es-x-caf-local"))
        val ready = before.withNaturalVoices()
        assertEquals("natural-0", ready.voiceFor("es", natural = true))
        assertEquals("en catalán sigue la suya", "ca-es-x-caf-local", ready.voiceFor("ca", natural = true))
        val chosen = ready.copy(ttsVoice = "natural-4", ttsVoices = ready.ttsVoices + ("en" to "natural-2"))
        assertEquals("natural-4", chosen.withNaturalVoices().voiceFor("fr", natural = true))
        assertEquals(BookSettings(ttsVoices = mapOf("ca" to "ca-es-x-caf-local")), chosen.withoutNaturalVoices())
    }

    @Test fun `las naturales se reconocen por su nombre`() {
        assertEquals(0, naturalNumber(naturalId(0)))
        assertEquals(9, naturalNumber("natural-9"))
        assertEquals(listOf(null, null, null, null), listOf(null, "", "natural-10", "es-es-x-eea-local").map(::naturalNumber))
    }

    @Test fun `una voz sin región dice su idioma`() {
        assertEquals(listOf(Triple(null, "español", false)), list(voice("mi voz", "es")))
    }
}
