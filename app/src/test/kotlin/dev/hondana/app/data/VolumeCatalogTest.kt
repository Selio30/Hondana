package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesVolumesEntity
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
    private var others = ""
    private var coverCount = 0
    /** Lo último que se ha subido en cada idioma: capítulo y día. */
    private var uploads = emptyList<Triple<String, String, String>>()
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
                        "/manga" -> """{"data":[{"id":"otra","attributes":{"links":{"al":"1"}}},$others$work]}"""
                        "/manga/obra" -> """{"data":$work}"""
                        "/manga/obra/aggregate", "/manga/color/aggregate" -> """{"volumes":$volumes}"""
                        "/manga/obra/feed" -> """{"data":[${uploads.joinToString { (language, chapter, day) -> """{"attributes":{"translatedLanguage":"$language","chapter":"$chapter","createdAt":"${day}T10:00:00+00:00"}}""" }}]}"""
                        "/cover" -> if (url.queryParameter("locales[]") != "ja") """{"data":[]}""" else if (coverCount > 0) """{"data":[${(1..coverCount).joinToString { cover(it, "$it", 1) }}]}""" else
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
        assertEquals("sin empezar, la del primero", image("uno"), shown(s))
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

    @Test fun `si no se ponen de acuerdo en el tomo, vale el que más se repite`() = runBlocking {
        volumes = """{"1":{"volume":"1","chapters":{"1":{"chapter":"1","count":4},"2":{"chapter":"2","count":1}}},"2":{"volume":"2","chapters":{"2":{"chapter":"2","count":5},"3":{"chapter":"3","count":2}}}}"""
        val work = MangaDex(OkHttpClient(), "pruebas", server.url("/").toString().trimEnd('/'), waitMs = 0).volumes("x", 161741, null, null)!!
        assertEquals(listOf(1, 2, 2), work.chapters.map { it.volume })
        assertEquals("se piden también los retirados", "1", generateSequence { server.takeRequest(0, java.util.concurrent.TimeUnit.SECONDS) }.last().requestUrl!!.queryParameter("includeUnavailable"))
    }

    @Test fun `lo que se guardó sin los retirados se vuelve a pedir sin esperar al día siguiente`() {
        val s = series()
        app.run { app.db.seriesVolumesDao().save(SeriesVolumesEntity(s.id, """{"covers":{"1":"https://md/vieja"},"chapters":[],"last":1.0}""", clock)) }
        read(s, 2)
        assertEquals(image("dos"), shown(s))
        assertEquals(3, server.requestCount)
        read(s, 2)
        assertEquals("y ya no se repite", 3, server.requestCount)
    }

    @Test fun `de qué tomo es cada uno, para enseñarlo`() {
        fun places(vararg known: Pair<Float, Int>) = known.map { WorkVolumes.Place(it.first, it.second) }
        fun WorkVolumes.tomes(vararg chapters: Float, last: Float = 40f) = chapters.map { c -> tomeOf(c, last)?.let { "${it.volume}" + if (it.isExact) "" else "?" } }
        val work = WorkVolumes((1..3).associateWith { "$it" }, places(1f to 1, 9f to 1, 10f to 2, 20f to 3, 25f to 3), 40f)
        assertEquals("los de en medio también se saben; tras el último tomo, aún en ninguno", listOf("1", "1", "2", "2?", "3?", "3", "3", null, null), work.tomes(1f, 5.5f, 10f, 12f, 18f, 20f, 23f, 26f, 40f))
        assertEquals("sin nada más que las portadas, todo es calculado", listOf("1?", "2?", "3?"), WorkVolumes((1..3).associateWith { "$it" }).tomes(1f, 20f, 40f))
        assertEquals("sin portadas vale lo que diga el servidor", listOf("1?", "1", "2", null), WorkVolumes(emptyMap(), places(1f to 1, 4f to 1, 5f to 2)).tomes(0f, 3f, 5f, 6f))
        assertEquals(listOf(null), WorkVolumes().tomes(3f))
    }

    private fun volumes(title: String = "x", mal: Long? = null) =
        runBlocking { MangaDex(OkHttpClient(), "pruebas", server.url("/").toString().trimEnd('/'), waitMs = 0).volumes(title, 161741, mal, null)!! }

    @Test fun `la edición a color no se confunde con la normal`() {
        // Lleva la misma ficha de MyAnimeList, y MangaDex la da antes.
        others = """{"id":"color","attributes":{"originalLanguage":"ja","links":{"mal":"75989"},"tags":[{"attributes":{"name":{"en":"Official Colored"}}}]}},"""
        links = """{"al":"161741","mal":"75989"}"""
        assertEquals("https://uploads.mangadex.org/covers/obra/uno.jpg.512.jpg", volumes("Boku no Hero Academia", 75989).covers[1])
        assertEquals("salvo si es la que se tiene", "https://uploads.mangadex.org/covers/color/uno.jpg.512.jpg", volumes("One Piece Edición a Color", 75989).covers[1])
    }

    @Test fun `si solo la edición a color lleva la ficha, se va por ella a la normal`() {
        // Como Demon Slayer: de la edición a color solo hay portadas desde el tomo 16.
        others = """{"id":"color","attributes":{"originalLanguage":"ja","links":{"al":"161741"},"tags":[{"attributes":{"name":{"en":"Official Colored"}}}]},
            "relationships":[{"id":"otra","type":"manga","related":"doujinshi"},{"id":"obra","type":"manga","related":"monochrome"}]},"""
        links = "{}"
        assertEquals(image("uno"), volumes("Kimetsu no Yaiba").covers[1])
        assertEquals("salvo si es la que se tiene", "https://uploads.mangadex.org/covers/color/uno.jpg.512.jpg", volumes("Kimetsu no Yaiba (Full Color)").covers[1])
        others = others.replace("monochrome", "sequel")
        assertEquals("un webtoon solo existe a color", "https://uploads.mangadex.org/covers/color/uno.jpg.512.jpg", volumes("Kimetsu no Yaiba").covers[1])
    }

    /** Como One Punch-Man: en los tomos hay 180 capítulos, y en la web, 320. Hasta el 137 son los mismos. */
    private fun twoNumberings(): WorkVolumes {
        fun chapter(n: Int) = """"$n":{"chapter":"$n"}"""
        val tomes = (1..180).groupBy { (it + 4) / 5 }.map { (volume, all) -> """"$volume":{"volume":"$volume","chapters":{${all.joinToString { chapter(it) }}}}""" }
        volumes = """{${(tomes + """"none":{"volume":"none","chapters":{${(listOf(3) + (138..320)).joinToString { chapter(it) }}}}""").joinToString()}}"""
        coverCount = 36
        return volumes()
    }

    @Test fun `si la obra lleva otra numeración desde un punto, lo que se sabe de los tomos vale hasta ahí`() {
        val work = twoNumberings()
        fun tome(chapter: Int) = work.tomeOf(chapter.toFloat(), 313f)
        assertEquals(WorkVolumes.Tome(27, isExact = true), tome(135))
        assertEquals("los de después se reparten entre los tomos que quedan, sin que sobren", listOf(29, 32, 36, 36), listOf(150, 230, 306, 313).map { tome(it)?.volume })
        assertEquals(false, tome(160)?.isExact)
    }

    @Test fun `con dos numeraciones, los tomos llegan hasta donde acaba la que hay en casa`() {
        // En la web también hay dos formas de contar, y según el idioma el último es el 246 o el 320.
        uploads = listOf(Triple("vi", "320", "2026-12-21"), Triple("vi", "319", "2026-12-21"), Triple("es-la", "252", "2024-10-31"), Triple("tr", "251", "2026-12-01"), Triple("ar", "246", "2026-12-20"), Triple("ar", "245", "2026-12-03"), Triple("uk", "207", "2025-06-27"))
        val work = twoNumberings()
        assertEquals("los que se quedaron a medias no cuentan", listOf(246f, 251f, 320f), work.ends)
        fun volumes(inLibrary: Int, vararg chapters: Int) = chapters.map { work.volumeOf(it.toFloat(), inLibrary.toFloat()) }
        assertEquals("el último de casa va en el último tomo", listOf(27, 29, 33, 36), volumes(246, 135, 150, 200, 246))
        assertEquals("aunque se tenga alguno más que en ese idioma", listOf(36, 36), volumes(249, 246, 249))
        assertEquals("mientras se descarga, aún quedan tomos por delante", listOf(33), volumes(200, 200))
        assertEquals("contando de la otra forma, igual que antes", listOf(29, 32, 36, 36), volumes(313, 150, 230, 306, 313))
    }

    @Test fun `unos cuantos capítulos detrás del último tomo son lo normal`() {
        fun chapter(n: Int) = """"$n":{"chapter":"$n"}"""
        volumes = """{${((1..90).groupBy { (it + 8) / 9 }.map { (volume, all) -> """"$volume":{"volume":"$volume","chapters":{${all.joinToString { chapter(it) }}}}""" } + """"none":{"volume":"none","chapters":{${(80..115).joinToString { chapter(it) }}}}""").joinToString()}}"""
        coverCount = 10
        val work = volumes()
        assertEquals(listOf(9, 10, null, null), listOf(81f, 90f, 91f, 115f).map { work.tomeOf(it, 115f)?.volume })
        assertEquals(true, work.tomeOf(85f, 115f)?.isExact)
    }

    /** Una obra de tomos de nueve capítulos de la que faltan por saber los que diga [unknown]. */
    private fun nines(volumes: Int, covers: Int = volumes, unknown: (Int) -> Boolean) = WorkVolumes(
        (1..covers).associateWith { "$it" }, (1..volumes * 9).filterNot(unknown).map { WorkVolumes.Place(it.toFloat(), (it + 8) / 9) },
    )

    @Test fun `en un hueco se llenan los tomos como los demás de la obra`() {
        // Del 7 se conocen cinco y del 9, todos: los cuatro primeros que faltan son del 7 y los otros nueve, del 8.
        val gap = nines(12) { it in 60..72 }
        assertEquals((60..72).map { (it + 8) / 9 }, (60..72).map { gap.tomeOf(it.toFloat(), 108f)!!.volume })
        // Con huecos por los dos lados, lo que le falta se reparte.
        val both = nines(12) { it in 57..62 || it in 64..70 }
        assertEquals(7, both.tomeOf(62f, 108f)?.volume)
        assertEquals(8, both.tomeOf(65f, 108f)?.volume)
    }

    @Test fun `los que siguen al último tomo que ha salido aún no están en ninguno`() {
        // Hay portada de dos más de los que se conocen: diecisiete capítulos y medio después se acaban.
        val work = nines(10, covers = 12) { false }
        assertEquals(listOf(11, 11, 12, 12, null, null), listOf(91f, 99f, 100f, 108f, 109f, 115f).map { work.tomeOf(it, 115f)?.volume })
        assertEquals("para la portada vale la última", 12, work.volumeOf(115f, 115f))
    }

    @Test fun `si los tomos van a más, cuentan los de esa zona`() {
        val sizes = List(20) { if (it < 10) 4 else 10 }
        val all = sizes.flatMapIndexed { i, size -> List(size) { i + 1 } }.mapIndexed { i, volume -> WorkVolumes.Place(i + 1f, volume) }
        val known = all.filterNot { it.volume == 18 || it.volume in 19..20 }
        val work = WorkVolumes((1..20).associateWith { "$it" }, known)
        assertEquals(all.filter { it.volume >= 18 }.map { it.volume }, all.filter { it.volume >= 18 }.map { work.tomeOf(it.chapter, 150f)?.volume })
    }

    @Test fun `los que están mal puestos no cuentan`() {
        val volumes = listOf(1, 1, 2, 24, 2, 3, 3, 4, 1)
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 4), volumes.mapIndexed { i, v -> WorkVolumes.Place(i + 1f, v) }.consistent().map { it.volume })
        assertEquals(emptyList<WorkVolumes.Place>(), emptyList<WorkVolumes.Place>().consistent())
    }
}
