package dev.hondana.app.ui.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.TestApp
import dev.hondana.app.data.BookSettings
import dev.hondana.app.ui.reader.voiceFor
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class VoiceSettingTest {

    @get:Rule val app = TestApp()

    private fun settings(book: BookSettings): SettingsViewModel {
        app.run { app.settings.saveBook(book) }
        return app.get<SettingsViewModel>().also { vm -> app.waitFor("los ajustes") { vm.state.value.book == book } }
    }

    private fun SettingsViewModel.voice(language: String = "es") = state.value.book.voiceFor(language, natural = true)

    @Test fun `la elegida en los ajustes vale para todos los libros, también donde se había elegido otra`() {
        val vm = settings(BookSettings(ttsVoices = mapOf("es" to "natural-5", "en" to "en-us-x-iob-local")))
        assertEquals("se ve la que se oye en los libros en español", "natural-5", vm.voice())
        vm.setVoice("natural-3")
        app.waitFor("la voz nueva") { vm.voice() == "natural-3" }
        assertEquals("natural-3", vm.voice("en"))
        vm.setVoice(null)
        app.waitFor("la del móvil") { vm.voice() == null }
        assertEquals(null, vm.voice("en"))
    }

    @Test fun `al quitar las naturales no queda elegida ninguna`() {
        val vm = settings(BookSettings(ttsVoice = "natural-3", ttsVoices = mapOf("en" to "natural-1", "ca" to "ca-es-x-caf-local")))
        vm.deleteNaturalVoices()
        app.waitFor("sin naturales") { vm.state.value.book == BookSettings(ttsVoices = mapOf("ca" to "ca-es-x-caf-local")) }
    }
}
