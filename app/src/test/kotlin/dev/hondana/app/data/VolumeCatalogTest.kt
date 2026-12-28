package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** La portada del tomo por el que se va, en las series que en el servidor van por capítulos sueltos. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class VolumeCatalogTest {

    @get:Rule val app = TestApp()

    private val server = MockWebServer()
    private var links = """{"al":"161741"}"""
    private var volumes = """{"1":{"volume":"1","chapters":{"1":{"chapter":"1"},"2":{"chapter":"2"}}},"2":{"volume":"2","chapters":[{"chapter":"3"},{"chapter":"4.5"}]},"none":{"volume":"none","chapters":{"9":{"chapter":"9"}}}}"""
    private val day = 24 * 60 * 60_000L
    private var clock = 1_000 * day
    private val catalog by lazy { VolumeCatalog(app.db, app.get(), MangaDex(OkHttpClient(), "pruebas", server.url("/").toString().trimEnd('/'), waitMs = 0)) { clock } }

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val work = """{"id":"obra","attributes":{"originalLanguage":"ja","links":$links}}"""
                return MockResponse().setBody(
                    when (url.encodedPath) {
                        "/manga" -> """{"data":[{"id":"otra","attributes":{"links":{"al":"1"}}},$work]}"""
                        "/manga/obra/aggregate" -> """{"volumes":$volumes}"""
                        "/cover" -> if (url.queryParameter("locales[]") != "ja") """{"data":[]}""" else
                            """{"data":[${cover(1, "uno", 1)},${cover(2, "otra-edicion", 9)},${cover(2, "dos", 2)},${cover(3, "tres", 3)}]}"""
                        else -> return MockResponse().setResponseCode(404)
                    },
                )
            }
        }
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    private fun cover(volume: Int, file: String, year: Int) = """{"attributes":{"volume":"$volume","fileName":"$file.jpg","createdAt":"200$year-01-01"}}"""
    private fun image(file: String) = "https://uploads.mangadex.org/covers/obra/$file.jpg.512.jpg"

    private fun series(): SeriesEntity {
        val s = app.add(FakeKavita.Series(1, "Tsuihou Sareta: ~x~", (1..10).map { FakeKavita.Chapter(it, number = it.toFloat()) })).single()
        app.run { app.db.seriesDao().edit(s.id) { it.copy(externalLinks = "https://anilist.co/manga/161741") } }
        return s
    }

    private fun read(s: SeriesEntity, upTo: Int) = app.run { app.get<SeriesRepository>().setProgress(s.id, upTo); catalog.update(app.db.seriesDao().library()) }
    private fun shown(s: SeriesEntity) = app.awaitCovers().let { app.run { app.db.seriesDao().get(s.id)!!.volumeCover } }

    @Test fun `cambia de portada al pasar de tomo, y vuelve si se corrige`() {
        val s = series()
        read(s, 0)
        assertNull("sin empezar, la de la serie", shown(s))
        assertEquals("ni se pregunta", 0, server.requestCount)
        read(s, 1)
        assertEquals(image("uno"), shown(s))
        read(s, 2)
        assertEquals(image("dos"), shown(s))
        app.run { app.get<ProgressRepository>().save(app.db.chapterDao().forSeries(s.id).first().copy(isRead = false), 3, completed = false); app.db.chapterDao().setRead(listOf(app.db.chapterDao().forSeries(s.id).first().id), false) }
        app.run { app.get<VolumeCovers>().refresh(s.id) }
        assertEquals("aunque se vuelva a abrir uno de antes", image("dos"), shown(s))
        read(s, 9)
        assertEquals("lo que aún no está en ningún tomo, con el último", image("tres"), shown(s))
        read(s, 1)
        assertEquals(image("uno"), shown(s))
        assertEquals("una vez al día", 3, server.requestCount)
        clock += 2 * day
        read(s, 1)
        assertEquals(6, server.requestCount)
    }

    @Test fun `al acabar los tomos enteros se pregunta por los capítulos sueltos que siguen`() {
        val s = app.add(FakeKavita.Series(1, "Tsuihou Sareta", listOf(FakeKavita.Chapter(1, volume = 1f), FakeKavita.Chapter(2, number = 3f), FakeKavita.Chapter(3, number = 9f)))).single()
        app.run { app.db.seriesDao().edit(s.id) { it.copy(externalLinks = "https://anilist.co/manga/161741") }; catalog.update(app.db.seriesDao().library()) }
        assertEquals("mientras tanto no hace falta", 0, server.requestCount)
        app.run { app.get<SeriesRepository>().setRead(app.db.chapterDao().forSeries(s.id).take(1), true); catalog.update(app.db.seriesDao().library()) }
        assertEquals(image("dos"), shown(s))
    }

    @Test fun `al vincular la serie se busca sin esperar al día siguiente`() {
        val s = app.add(FakeKavita.Series(1, "Tsuihou Sareta", (1..10).map { FakeKavita.Chapter(it, number = it.toFloat()) })).single()
        read(s, 2)
        assertEquals("sin ninguna ficha no se puede reconocer", 0, server.requestCount)
        app.run { app.db.trackLinkDao().upsert(TrackLinkEntity(s.id, "anilist", 161741, "READING", 2, 0, 0, 0, "Obra")) }
        read(s, 2)
        assertEquals(image("dos"), shown(s))
    }

    @Test fun `si no es la misma obra se queda la de la serie`() {
        links = """{"al":"2"}"""
        val s = series()
        read(s, 3)
        assertNull(shown(s))
    }

    @Test fun `sin saber de qué tomo es cada capítulo se reparten`() = runBlocking {
        volumes = "[]"
        val work = MangaDex(OkHttpClient(), "pruebas", server.url("/").toString().trimEnd('/'), waitMs = 0).volumes("x", 161741, null, null)!!
        assertEquals(listOf(1, 1, 1, 2, 2, 2, 3, 3, 3), (1..9).map { work.volumeOf(it.toFloat(), 9f) })
    }

    @Test fun `entre los que se saben se calcula, sin pasarse de ellos`() {
        val work = WorkVolumes((1..45).associateWith { "$it" }, listOf(WorkVolumes.Place(1f, 1), WorkVolumes.Place(2f, 1), WorkVolumes.Place(200f, 23), WorkVolumes.Place(402f, 45)), 402f)
        assertEquals(listOf(1, 1, 12, 23, 23, 45, 45), listOf(0f, 2f, 101f, 199f, 200f, 401f, 410f).map { work.volumeOf(it, 402f) })
        assertNull(WorkVolumes().volumeOf(3f, 9f))
    }

    @Test fun `los que están mal puestos no cuentan`() {
        val volumes = listOf(1, 1, 2, 24, 2, 3, 3, 4, 1)
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 4), volumes.mapIndexed { i, v -> WorkVolumes.Place(i + 1f, v) }.consistent().map { it.volume })
        assertEquals(emptyList<WorkVolumes.Place>(), emptyList<WorkVolumes.Place>().consistent())
    }
}
