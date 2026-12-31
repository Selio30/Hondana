package dev.hondana.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class SourceManagerTest {

    private val settings = SettingsRepository(ApplicationProvider.getApplicationContext<Context>(), PlainCipher())

    @Before fun setUp() = runBlocking {
        settings.save(ServerSettings(kavitaUrl = "https://kavita.casa", kavitaApiKey = "clave", suwayomiUrl = "https://suwa.casa", suwayomiUser = "yo", suwayomiPassword = "x", suwayomiAuth = "BASIC_AUTH"))
    }

    @After fun tearDown() = runBlocking { settings.save(ServerSettings()) }

    private fun authorized(url: String) =
        // Recién creado aún no ha leído los ajustes, como cuando el widget arranca el proceso.
        SourceManager(settings, OkHttpClient()).authorizeImage(Request.Builder().url(url).build())

    @Test fun `la portada de Kavita se pide con la clave aunque no este en la direccion`() {
        assertEquals(
            "https://kavita.casa/api/Image/series-cover?seriesId=1&apiKey=clave",
            authorized("https://kavita.casa/api/Image/series-cover?seriesId=1").url.toString(),
        )
    }

    @Test fun `Suwayomi recibe su cabecera y los demas sitios nada`() {
        val suwayomi = authorized("https://suwa.casa/api/v1/manga/5/thumbnail")
        assertEquals("https://suwa.casa/api/v1/manga/5/thumbnail", suwayomi.url.toString())
        assertEquals(true, suwayomi.header("Authorization")?.startsWith("Basic "))

        val other = authorized("https://cdn.myanimelist.net/images/1.jpg")
        assertEquals("https://cdn.myanimelist.net/images/1.jpg", other.url.toString())
        assertEquals(null, other.header("Authorization"))
    }

    @Test fun `con los dos en la misma dirección cada uno recibe lo suyo, y otra que empieza igual, nada`() = runBlocking {
        for (suwayomi in listOf("https://nas.casa:8443", "https://nas.casa/suwayomi")) {
            settings.save(ServerSettings(kavitaUrl = "https://nas.casa", kavitaApiKey = "clave", suwayomiUrl = suwayomi, suwayomiUser = "yo", suwayomiPassword = "x", suwayomiAuth = "BASIC_AUTH"))
            assertEquals(suwayomi, true, authorized("$suwayomi/api/v1/manga/5/thumbnail").header("Authorization")?.startsWith("Basic "))
            for (other in listOf("$suwayomi.otro.sitio/1.jpg", "$suwayomi@otro.sitio/1.jpg", "${suwayomi}2/1.jpg").filter { it.toHttpUrlOrNull() != null }) {
                assertEquals(other, null, authorized(other).header("Authorization"))
            }
        }
    }
}
