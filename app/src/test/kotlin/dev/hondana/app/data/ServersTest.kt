package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.ui.settings.SettingsViewModel
import java.util.concurrent.TimeUnit
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Los servidores que se ponen en Ajustes. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ServersTest {

    @get:Rule val app = TestApp()

    private val sources by lazy { app.get<SourceManager>() }

    private fun SettingsViewModel.test(change: (ServerSettings) -> ServerSettings): String {
        edit(change)
        clearStatus()
        saveAndTest()
        app.waitFor("el resultado") { state.value.status.let { it != null && it != "Probando conexión…" } }
        return state.value.status!!
    }

    private fun settings(): SettingsViewModel = app.get<SettingsViewModel>().also { vm -> app.waitFor("los ajustes") { vm.state.value.form.kavitaUrl.isNotEmpty() } }

    @Test fun `una dirección mal escrita no cierra la app`() {
        app.run { app.settings.save(ServerSettings(kavitaUrl = "https://kavita. casa", kavitaApiKey = "clave", suwayomiUrl = "https://suwa..casa")) }
        assertEquals(emptyList<String>(), app.run { sources.sourcesFor(app.settings.current()) }.map { it.id })
        app.run { app.settings.save(ServerSettings(kavitaUrl = FakeKavita.URL, kavitaApiKey = "clave")) }
        assertEquals("y al corregirla vuelve", listOf("kavita"), app.run { sources.sourcesFor(app.settings.current()) }.map { it.id })
    }

    @Test fun `guardar una dirección mal escrita lo dice y no guarda nada`() {
        val status = settings().test { it.copy(kavitaUrl = "https://kavita.casa:50x0") }
        assertEquals("La dirección de Kavita no es válida: «https://kavita.casa:50x0». No se ha guardado nada.", status)
        assertEquals(FakeKavita.URL, app.run { app.settings.current() }.kavitaUrl)
    }

    @Test fun `se prueba la configuración que se acaba de guardar, no la anterior`() {
        app.kavita.status = { path, request -> if (path == "Plugin/authenticate" && request.url.queryParameter("apiKey") != "buena") 401 else 200 }
        val vm = settings()
        repeat(5) {
            assertEquals("✓ Kavita: conectado", vm.test { it.copy(kavitaApiKey = "buena") })
            assertEquals("✗ Kavita: API key de Kavita no válida", vm.test { it.copy(kavitaApiKey = "mala") })
        }
    }

    @Test fun `cambiar otro ajuste no crea servidores nuevos, que perderían la sesión`() {
        val before = app.run { sources.awaitSources() }.single()
        app.run { app.settings.saveManga(MangaSettings(dim = 0.3f)) }
        TimeUnit.MILLISECONDS.sleep(100)
        assertSame(before, app.run { sources.awaitSources() }.single())
        app.run { app.settings.save(app.settings.current().copy(kavitaApiKey = "otra")) }
        assertNotSame(before, app.run { sources.sourcesFor(app.settings.current()) }.single())
    }

    @Test fun `una respuesta que no se entiende se explica sin tecnicismos`() {
        val message = java.io.IOException("x", SerializationException("Unexpected JSON token at offset 0")).userMessage()
        assertTrue(message, message.startsWith("El servidor ha contestado algo que no se entiende"))
    }
}
