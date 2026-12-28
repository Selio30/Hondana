package dev.hondana.app.ui.reader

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
        assertEquals("natural-0", voiceFor(null, natural = true, "es"))
        assertEquals("sin bajar, la predeterminada", null, voiceFor(null, natural = false, "es"))
        assertEquals("no saben catalán", null, voiceFor(null, natural = true, "ca"))
        assertEquals("elegida a propósito", null, voiceFor(PHONE_DEFAULT, natural = true, "es"))
        assertEquals("natural-7", voiceFor("natural-7", natural = true, "es"))
        assertEquals("es-es-x-eea-local", voiceFor("es-es-x-eea-local", natural = true, "es"))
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
