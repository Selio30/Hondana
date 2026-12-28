package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import java.util.Date
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** La dirección de una portada de Kavita no cambia aunque cambie la imagen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class CoverUpdatesTest {

    @get:Rule val app = TestApp()

    private val base = "${FakeKavita.URL}/api/Image/series-cover?seriesId=1"
    private val loaded = mutableListOf<String>()
    private var works = true

    /** Cada uno es una visita distinta a la app: dentro de la misma no se vuelve a preguntar enseguida. */
    private fun update() = app.run { CoverUpdates(app.db, app.get(), app.get(), app.get(), app.get(), CoverLoader { loaded += it; works }).update() }
    private fun cover() = app.run { app.db.seriesDao().all().single().coverUrl }
    private fun date(seconds: Long) { app.kavita.coverDate = Date(seconds * 1000) }

    @Test fun `al cambiar la portada en el servidor se carga la nueva, y solo entonces`() {
        app.add(FakeKavita.Series(1, "Tsuihou Sareta", listOf(FakeKavita.Chapter(1, number = 1f))))
        date(100); update()
        assertEquals("$base#100", cover())
        update()
        assertEquals("sigue siendo la misma", listOf("$base#100"), loaded)

        date(200); update()
        assertEquals("$base#200", cover())
        app.run { app.get<LibraryRepository>().refresh(); app.get<SeriesRepository>().refresh(app.db.seriesDao().all().single().id) }
        assertEquals("el servidor da la dirección sin versión: no se pierde", "$base#200", cover())
    }

    @Test fun `si la nueva no se puede traer, o no hay red, se sigue viendo la de antes`() {
        app.add(FakeKavita.Series(1, "Tsuihou Sareta", listOf(FakeKavita.Chapter(1, number = 1f))))
        date(100); update()
        works = false; date(200); update()
        app.kavita.offline = true; update()
        assertEquals("$base#100", cover())
    }

    @Test fun `que un servidor no conteste no deja sin mirar lo de los demás`() {
        app.run {
            app.settings.save(ServerSettings(FakeKavita.URL, "clave", suwayomiUrl = "https://suwayomi.pruebas"))
            app.settings.saveLibrary(LibraryPrefs(suwayomi = SuwayomiVisibility.ALL))
            (1..8).forEach { app.db.seriesDao().insert(SeriesEntity(sourceId = "suwayomi", remoteId = "$it", title = "S$it", kind = MediaKind.MANGA, coverUrl = "https://suwayomi.pruebas/$it")) }
        }
        app.kavita.series[1] = FakeKavita.Series(1, "Tsuihou Sareta", listOf(FakeKavita.Chapter(1, number = 1f)))
        app.run { app.get<LibraryRepository>().refresh(); app.get<SeriesRepository>().loadNew() }
        val kavita = app.run { app.db.seriesDao().allForSource("kavita").single() }
        assertEquals("sus capítulos", 1, app.chapters(kavita).size)
        date(100); update()
        assertEquals("$base#100", app.run { app.db.seriesDao().get(kavita.id)!!.coverUrl })
    }

    @Test fun `la serie que se abre no espera a que se miren los tomos de todas`() {
        val (slow, opened) = app.add(
            FakeKavita.Series(1, "Lenta", listOf(FakeKavita.Chapter(1, number = 1f, read = 20))), FakeKavita.Series(2, "Abierta", listOf(FakeKavita.Chapter(2, number = 1f))),
        )
        app.run { listOf(slow, opened).forEach { s -> app.db.seriesDao().edit(s.id) { it.copy(externalLinks = "https://anilist.co/manga/${s.id}") } } }
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.requestUrl!!.queryParameter("title") == "Lenta") { asked.countDown(); answer.await(10, TimeUnit.SECONDS) }
                return MockResponse().setBody("""{"data":[]}""")
            }
        }
        server.start()
        val catalog = VolumeCatalog(app.db, app.get(), MangaDex(OkHttpClient(), "pruebas", server.url("/").toString().trimEnd('/'), waitMs = 0))
        val updates = CoverUpdates(app.db, app.get(), catalog, app.get(), app.get(), CoverLoader { true })
        updates.soon()
        app.waitFor("la pregunta de la lenta") { asked.count == 0L }
        updates.soon(opened.id)
        app.waitFor("lo de la abierta") { app.run { app.db.seriesVolumesDao().get(opened.id) } != null }
        assertNull("la otra sigue sin contestar", app.run { app.db.seriesVolumesDao().get(slow.id) })
        answer.countDown()
        server.shutdown()
    }

    @Test fun `la de un tomo también`() {
        app.add(FakeKavita.Series(1, "Novela", listOf(FakeKavita.Chapter(1, volume = 1f), FakeKavita.Chapter(2, volume = 2f)), novel = true))
        app.awaitCovers()
        date(100); update()
        assertEquals("${FakeKavita.URL}/api/Image/volume-cover?volumeId=1001#100", app.run { app.db.seriesDao().all().single().volumeCover })
    }
}
