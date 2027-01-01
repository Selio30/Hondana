package dev.hondana.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SeriesDaoTest {

    private lateinit var db: HondanaDatabase
    private val dao get() = db.seriesDao()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HondanaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After fun tearDown() = db.close()

    private fun series(source: String, remote: String, title: String) =
        SeriesEntity(sourceId = source, remoteId = remote, title = title, kind = MediaKind.MANGA, coverUrl = null)

    @Test fun `syncSource conserva datos locales y saca lo que ya no esta`() = runTest {
        dao.syncSource("kavita", listOf(series("kavita", "1", "Frieren"), series("kavita", "2", "Mashle")))
        val frieren = dao.find("kavita", "1")!!
        dao.update(frieren.copy(favorite = true, notes = "Me gusta"))

        dao.syncSource("kavita", listOf(series("kavita", "1", "Frieren (nuevo título)")))

        val updated = dao.find("kavita", "1")!!
        assertEquals("Frieren (nuevo título)", updated.title)
        assertTrue(updated.favorite)
        assertEquals("Me gusta", updated.notes)
        assertFalse(dao.find("kavita", "2")!!.inLibrary)
        assertEquals(listOf("Frieren (nuevo título)"), dao.observeLibrary().first().map { it.series.title })
    }

    private fun found(remote: String, title: String, at: String, kind: MediaKind = MediaKind.MANGA) = series("kavita", remote, title).copy(identity = at, kind = kind)

    private suspend fun numbers() = dao.allForSource("kavita").associate { it.id to (if (it.isDetached) "sin número" else it.remoteId) }

    @Test fun `si otro servidor reparte los números, cada serie se reconoce por el título`() = runTest {
        dao.syncSource("kavita", listOf(found("1/1", "Frieren", "a"), found("1/2", "Overlord", "b"), found("2/3", "Overlord", "c", MediaKind.LIGHT_NOVEL), found("1/4", "Mashle", "d")))
        val (frieren, manga, novel, mashle) = listOf("1/1", "1/2", "2/3", "1/4").map { dao.find("kavita", it)!!.id }
        val read = chapter(frieren, "9/9", isRead = true, page = 40, locator = null)

        dao.syncSource("kavita", listOf(found("2/1", "Overlord", "e", MediaKind.LIGHT_NOVEL), found("1/2", "frieren ", "f"), found("1/4", "Dandadan", "g"), found("1/3", "Overlord", "h")))
        val new = dao.find("kavita", "1/4")!!.id
        assertEquals(mapOf(frieren to "1/2", manga to "1/3", novel to "2/1", mashle to "sin número", new to "1/4"), numbers())
        assertEquals(listOf("Dandadan", "frieren ", "Overlord", "Overlord"), dao.library().map { it.title }.sortedBy { it.lowercase() })
        assertTrue("sus capítulos tampoco tienen ya el de antes", db.chapterDao().get(read)!!.isDetached)
        assertEquals("hay que volver a pedirlos", null to null, dao.get(frieren)!!.run { revision to detailsSyncedAtEpochMs })

        dao.syncSource("kavita", listOf(found("2/1", "Overlord", "e", MediaKind.LIGHT_NOVEL), found("1/2", "Frieren: el viaje", "f"), found("1/9", "Mashle", "i")))
        assertEquals("el mismo servidor: cambiar un título no es cambiar de serie, y la que vuelve es la que era", listOf("1/2", "1/9"), listOf(frieren, mashle).map { dao.get(it)!!.remoteId })
    }

    @Test fun `al cambiarla de biblioteca en el servidor sigue siendo la misma`() = runTest {
        dao.syncSource("kavita", listOf(found("1/1", "Frieren", "a"), found("1/2", "Mashle", "b")))
        val id = dao.find("kavita", "1/2")!!.id
        dao.syncSource("kavita", listOf(found("1/1", "Frieren", "a"), found("3/2", "Mashle (color)", "b")))
        assertEquals("3/2", dao.get(id)!!.remoteId)
    }

    @Test fun `dos que se llaman igual se distinguen por la biblioteca, y si no hay manera no se confunden`() = runTest {
        dao.syncSource("kavita", listOf(found("1/1", "Overlord", "a"), found("3/2", "Overlord", "b"), found("1/3", "Dororo", "c"), found("1/4", "Dororo", "d")))
        val before = listOf("1/1", "3/2", "1/3", "1/4").map { dao.find("kavita", it)!!.id }
        dao.syncSource("kavita", listOf(found("3/1", "Overlord", "e"), found("1/2", "Overlord", "f"), found("1/3", "Dororo", "g")))
        assertEquals(listOf("1/2", "3/1", "sin número", "sin número"), before.map { numbers().getValue(it) })
        assertEquals("esa empieza de cero", 3, dao.library().size)
    }

    @Test fun `editar parte de lo que hay guardado, no de lo que había antes de pedir los datos`() = runTest {
        val id = dao.insert(series("kavita", "1", "Frieren"))
        dao.setFavorite(id, true) // la marcan mientras llega la respuesta del servidor
        dao.edit(id) { it.copy(summary = "Nueva sinopsis") }

        assertTrue(dao.get(id)!!.favorite)
        assertEquals("Nueva sinopsis", dao.get(id)!!.summary)
        dao.edit(999) { error("no existe, no hay nada que cambiar") }
    }

    @Test fun `la marca de solo para adultos sobrevive a la sincronización y se puede quitar`() = runTest {
        dao.syncSource("kavita", listOf(series("kavita", "1", "Frieren")))
        val id = dao.find("kavita", "1")!!.id
        assertEquals("sin marcar, deciden sus géneros", null, dao.get(id)!!.adult)

        dao.setAdult(listOf(id), true)
        dao.syncSource("kavita", listOf(series("kavita", "1", "Frieren")))
        assertEquals(true, dao.get(id)!!.adult)

        dao.setAdult(listOf(id), false)
        assertEquals(false, dao.get(id)!!.adult)
    }

    @Test fun `la nota es la más alta, propia o de un servicio, y sin nota no hay`() = runTest {
        val ids = listOf("1", "2", "3").map { dao.insert(series("kavita", it, "Serie $it")) }
        dao.edit(ids[0]) { it.copy(score = 6) }
        db.trackLinkDao().upsert(TrackLinkEntity(ids[0], "mal", 1, "READING", 3, 0, 8, 0))
        dao.edit(ids[1]) { it.copy(score = 6) }
        db.trackLinkDao().upsert(TrackLinkEntity(ids[2], "mal", 3, "READING", 3, 0, 0, 0))
        assertEquals(listOf(8, 6, null), dao.observeLibrary().first().map { it.trackScore })
    }

    @Test fun `la biblioteca sabe si algún seguimiento da la serie por completada`() = runTest {
        val ids = listOf("1", "2", "3").map { dao.insert(series("kavita", it, "Serie $it")) }
        db.trackLinkDao().upsert(TrackLinkEntity(ids[0], "mal", 1, "READING", 3, 0, 0, 0))
        db.trackLinkDao().upsert(TrackLinkEntity(ids[0], "anilist", 1, "COMPLETED", 3, 0, 0, 0))
        db.trackLinkDao().upsert(TrackLinkEntity(ids[1], "mal", 2, "READING", 3, 0, 0, 0))

        assertEquals(listOf(true, false, false), dao.observeLibrary().first().map { it.trackCompleted })
    }

    @Test fun `quita la API key de las portadas guardadas por versiones anteriores`() = runTest {
        dao.insert(series("kavita", "1", "Frieren").copy(coverUrl = "https://k/api/Image/series-cover?seriesId=1&apiKey=abc"))
        dao.insert(series("kavita", "2", "Mashle").copy(coverUrl = "https://k/api/Image/series-cover?seriesId=2"))
        dao.insert(series("local", "3", "Sin portada"))
        dao.setVolumeCover(dao.find("kavita", "2")!!.id, "https://k/api/Image/volume-cover?volumeId=7&apiKey=abc")

        dao.removeCoverKeys()

        assertEquals("https://k/api/Image/volume-cover?volumeId=7", dao.find("kavita", "2")!!.volumeCover)

        assertEquals("https://k/api/Image/series-cover?seriesId=1", dao.find("kavita", "1")!!.coverUrl)
        assertEquals("https://k/api/Image/series-cover?seriesId=2", dao.find("kavita", "2")!!.coverUrl)
        assertEquals(null, dao.find("local", "3")!!.coverUrl)
    }

    @Test fun `la portada elegida gana a la del volumen y esta a la de la serie`() = runTest {
        val id = dao.insert(series("kavita", "1", "Frieren").copy(coverUrl = "serie"))
        assertEquals("serie", dao.get(id)!!.cover)
        dao.setVolumeCover(id, "volumen")
        assertEquals("volumen", dao.get(id)!!.cover)
        dao.syncSource("kavita", listOf(series("kavita", "1", "Frieren").copy(coverUrl = "serie nueva")))
        assertEquals("sincronizar la biblioteca no la pierde", "volumen", dao.get(id)!!.cover)
        assertEquals("propia", dao.get(id)!!.copy(customCover = "propia").cover)
        dao.setVolumeCover(id, null)
        assertEquals("serie nueva", dao.get(id)!!.cover)
    }

    @Test fun `lo que sale de la biblioteca no aparece en seguir leyendo`() = runTest {
        dao.syncSource("kavita", listOf(series("kavita", "1", "Frieren")))
        dao.syncSource("suwayomi", listOf(series("suwayomi", "9", "Frieren")))
        val k = dao.find("kavita", "1")!!.id
        val s = dao.find("suwayomi", "9")!!.id
        dao.touchRead(k, 1_000)
        dao.touchRead(s, 2_000)
        assertEquals(listOf(s, k), dao.observeContinueReading().first().map { it.id })

        dao.setInLibrary(listOf(s), false)

        assertEquals(listOf(k), dao.observeContinueReading().first().map { it.id })
        assertEquals(listOf(k), dao.observeLibrary().first().map { it.series.id })
    }

    private suspend fun chapter(series: Long, remoteId: String, isRead: Boolean, page: Int, locator: String?): Long {
        db.chapterDao().insertAll(
            listOf(
                ChapterEntity(
                    seriesId = series, sourceId = "kavita", remoteId = remoteId, title = remoteId, number = 1f, volume = null, pageCount = 40,
                    isRead = isRead, lastPageRead = page, readAtEpochMs = 5_000, locator = locator,
                ),
            ),
        )
        return db.chapterDao().forSeries(series).first { it.remoteId == remoteId }.id
    }

    @Test fun `una serie leída entera deja de salir en seguir leyendo hasta que llega otro capítulo`() = runTest {
        val finished = dao.insert(series("kavita", "1", "Zombie 100"))
        val reading = dao.insert(series("kavita", "2", "Mashle"))
        val unknown = dao.insert(series("kavita", "3", "Sin capítulos aún"))
        chapter(finished, "zombie 1", isRead = true, page = 40, locator = null)
        chapter(reading, "mashle 1", isRead = true, page = 40, locator = null)
        chapter(reading, "mashle 2", isRead = false, page = 0, locator = null)
        dao.touchRead(unknown, 1_000); dao.touchRead(reading, 2_000); dao.touchRead(finished, 3_000)
        assertEquals(listOf(reading, unknown), dao.observeContinueReading().first().map { it.id })

        chapter(finished, "zombie 2", isRead = false, page = 0, locator = null)
        assertEquals(listOf(finished, reading, unknown), dao.observeContinueReading().first().map { it.id })
    }

    @Test fun `una serie que se deja sin nada leído no sale en seguir leyendo hasta que se vuelve a empezar`() = runTest {
        val id = dao.insert(series("kavita", "1", "Mashle"))
        val chapters = listOf(chapter(id, "mashle 1", isRead = true, page = 40, locator = null), chapter(id, "mashle 2", isRead = false, page = 3, locator = null))
        dao.touchRead(id, 1_000)
        assertEquals(listOf(id), dao.observeContinueReading().first().map { it.id })
        db.chapterDao().setRead(chapters, false)
        assertEquals(emptyList<Long>(), dao.observeContinueReading().first().map { it.id })
        db.chapterDao().updateProgress(chapters.first(), 0, false, 2_000) // el primer archivo de una novela: aún son 0 páginas
        assertEquals(listOf(id), dao.observeContinueReading().first().map { it.id })
    }

    @Test fun `olvidar una serie la quita del historial, de seguir leyendo y de las estadísticas, pero no lo leído`() = runTest {
        val id = dao.insert(series("kavita", "1", "Shimoneta"))
        val other = dao.insert(series("kavita", "2", "Mashle"))
        val read = chapter(id, "vol. 1", isRead = true, page = 40, locator = "fin")
        val started = chapter(id, "vol. 2", isRead = false, page = 14, locator = "a medias")
        val untouched = chapter(id, "vol. 3", isRead = false, page = 0, locator = "resto de antes")
        listOf(id, other).forEach { dao.touchRead(it, 5_000); db.readingLogDao().upsert(ReadingLogEntity(1, it, 60_000, 9)) }

        db.chapterDao().forget(id)

        assertEquals(listOf(other), dao.observeContinueReading().first().map { it.id })
        assertEquals(listOf(other), db.readingLogDao().all().map { it.seriesId })
        val after = db.chapterDao().forSeries(id).associateBy { it.id }
        assertTrue(after.values.all { it.readAtEpochMs == null })
        assertEquals(listOf(true, false, false), listOf(read, started, untouched).map { after.getValue(it).isRead })
        assertEquals(listOf("fin", "a medias", null), listOf(read, started, untouched).map { after.getValue(it).locator })
    }

    @Test fun `marcar como no leído deja el capítulo sin empezar`() = runTest {
        val id = dao.insert(series("kavita", "1", "No Game No Life"))
        val volume = chapter(id, "vol. 1", isRead = false, page = 14, locator = "a medias")
        db.chapterDao().setRead(listOf(volume), true)
        assertEquals("al marcarlo como leído no se pierde por dónde iba", "a medias", db.chapterDao().get(volume)!!.locator)
        db.chapterDao().setRead(listOf(volume), false)
        val after = db.chapterDao().get(volume)!!
        assertEquals(listOf(false, 0, null, null), listOf(after.isRead, after.lastPageRead, after.locator, after.readAtEpochMs))
    }
}
