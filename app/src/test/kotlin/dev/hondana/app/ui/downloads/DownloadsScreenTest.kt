package dev.hondana.app.ui.downloads

import android.net.ConnectivityManager
import android.net.NetworkInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ComposeScreen
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.data.DownloadPrefs
import dev.hondana.core.database.DownloadQueueEntity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowNetworkInfo

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class)
class DownloadsScreenTest {

    @get:Rule(order = 0) val app = TestApp()
    @get:Rule(order = 1) val screen = ComposeScreen()

    private fun waitsFor(network: Int, onlyWifi: Boolean): String {
        val info = ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, network, 0, true, NetworkInfo.State.CONNECTED)
        shadowOf(app.context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(info)
        app.run { app.settings.saveDownloads(DownloadPrefs(onlyWifi = onlyWifi)) }
        screen.show { DownloadsScreen(onBack = {}) }
        screen.framesUntil("la cola") { screen.texts().any { it.first == "Capítulo 1" } }
        repeat(20) { screen.frames(1); Thread.sleep(3) }
        return screen.texts().map { it.first }.single { it in listOf("En cola…", "Esperando a la Wi-Fi") }
    }

    @Test fun `con datos móviles, lo que solo se baja por Wi-Fi lo dice`() {
        val chapters = app.chapters(app.add(FakeKavita.Series(1, "Berserk", listOf(FakeKavita.Chapter(1, number = 1f)))).single())
        app.run { app.db.downloadQueueDao().add(chapters.map { DownloadQueueEntity(chapterId = it.id) }) }
        assertEquals("Esperando a la Wi-Fi", waitsFor(ConnectivityManager.TYPE_MOBILE, onlyWifi = true))
        assertEquals("En cola…", waitsFor(ConnectivityManager.TYPE_MOBILE, onlyWifi = false))
        assertEquals("En cola…", waitsFor(ConnectivityManager.TYPE_WIFI, onlyWifi = true))
    }
}
