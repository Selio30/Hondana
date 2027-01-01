package dev.hondana.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Lo que pasa en el móvil cuando cambian los capítulos del servidor. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ChapterSyncTest {

    private lateinit var db: HondanaDatabase
    private val dao get() = db.chapterDao()
    private var series = 0L

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HondanaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        series = runBlocking { db.seriesDao().insert(SeriesEntity(sourceId = "kavita", remoteId = "1/4", title = "One Punch-Man", kind = MediaKind.MANGA, coverUrl = null)) }
    }

    @After fun tearDown() = db.close()

    /** El servidor contesta que tiene estos capítulos, y ninguno más. */
    private suspend fun server(vararg numbers: Int) = dao.syncSeries(
        series,
        numbers.map {
            ChapterEntity(
                seriesId = series, sourceId = "kavita", remoteId = "8/$it", title = "$it", number = it.toFloat(), volume = null,
                pageCount = 20, isRead = false, lastPageRead = 0,
            )
        },
    ) { local, remote -> remote.copy(id = local.id, isRead = local.isRead, downloadedPath = local.downloadedPath) }

    private suspend fun id(number: Int) = dao.everything(series).first { it.number == number.toFloat() }.id

    private fun numbers(chapters: List<ChapterEntity>) = chapters.map { it.number.toInt() }

    private suspend fun listed() = numbers(dao.forSeries(series))

    private suspend fun leftovers() = numbers(dao.observeLeftovers(series).first())

    @Test fun `lo que quita el servidor se quita, y lo que sigue descargado va aparte y no cuenta`() = runTest {
        server(1, 2, 3, 4)
        dao.setDownloadedPath(id(1), "/1")
        dao.setDownloadedPath(id(3), "/3")
        server(1, 2)
        assertEquals(listOf(1, 2), listed())
        assertEquals(listOf(3), leftovers())
        val inLibrary = db.seriesDao().observeLibrary().first().single()
        assertEquals(2 to 2, inLibrary.chapterCount to inLibrary.unreadCount)

        assertEquals("se puede leer, pero no va detrás de los demás", listOf(3), numbers(dao.alongside(series, id(3))))
        assertEquals(listOf(1, 2), numbers(dao.alongside(series, id(1))))
    }

    @Test fun `si vuelve al servidor vuelve a su sitio, con su descarga`() = runTest {
        server(1, 2, 3)
        dao.setDownloadedPath(id(3), "/3")
        val before = id(3)
        server(1, 2)
        server(1, 2, 3)
        assertEquals(listOf(1, 2, 3), listed())
        assertEquals(emptyList<Int>(), leftovers())
        assertEquals(before to "/3", dao.get(before)!!.run { id to downloadedPath })
    }

    @Test fun `si el servidor los recrea todos, los que tienen el mismo número se distinguen por el título`() = runTest {
        fun five(number: Int, title: String) = ChapterEntity(
            seriesId = series, sourceId = "kavita", remoteId = "8/$number", title = title, number = 5f, volume = null, pageCount = 20, isRead = false, lastPageRead = 0,
        )
        suspend fun sync(vararg chapters: ChapterEntity) = dao.syncSeries(series, chapters.toList()) { local, remote -> remote.copy(id = local.id) }
        sync(five(1, "Capítulo 5"), five(2, "Capítulo 5 - Extra"), five(3, "Nota"))
        val before = dao.everything(series).associate { it.title to it.id }
        sync(five(11, "Nota"), five(12, "Capítulo 5"), five(13, "Capítulo 5 (nueva edición)"))
        val now = dao.everything(series).associate { it.title to it.id }
        assertEquals(listOf(before["Nota"], before["Capítulo 5"]), listOf(now["Nota"], now["Capítulo 5"]))
        assertEquals("el que queda es el que falta", before["Capítulo 5 - Extra"], now["Capítulo 5 (nueva edición)"])
    }

    @Test fun `al borrarlo del móvil desaparece, salvo que tenga citas`() = runTest {
        server(1, 2, 3)
        val (two, three) = id(2) to id(3)
        listOf(two, three).forEach { dao.setDownloadedPath(it, "/$it") }
        db.annotationDao().insert(AnnotationEntity(chapterId = three, kind = "highlight", locator = "{}", text = "cita", createdAtEpochMs = 1))
        server(1)
        assertEquals(listOf(2, 3), leftovers())
        listOf(two, three).forEach { dao.setDownloadedPath(it, null) }
        assertEquals(listOf(3), leftovers())
        server(1)
        assertNull(dao.get(two))
        assertNotNull(dao.get(three))
        assertEquals(listOf(1), listed())
    }

    @Test fun `lo que ya no está en el servidor no es una novedad ni deja la serie a medias`() = runTest {
        server(1)
        server(1, 2) // el 2 llega después: es una novedad
        dao.setDownloadedPath(id(2), "/2")
        dao.updateProgress(id(1), 20, completed = true, at = 5)
        db.seriesDao().run { update(get(series)!!.copy(lastReadAtEpochMs = 5)) }
        assertEquals(listOf(1, 1, 1), listOf(dao.observeUpdates().first().size, db.seriesDao().observeNews().first().size, db.seriesDao().observeContinueReading().first().size))
        server(1)
        assertEquals(listOf(0, 0, 0), listOf(dao.observeUpdates().first().size, db.seriesDao().observeNews().first().size, db.seriesDao().observeContinueReading().first().size))
    }
}
