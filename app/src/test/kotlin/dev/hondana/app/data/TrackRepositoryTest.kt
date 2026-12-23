package dev.hondana.app.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.Tracker
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class TrackRepositoryTest {

    private class FakeTracker(override val id: String, var entry: TrackEntry, var broken: Boolean = false) : Tracker {
        override val name = id
        override suspend fun isLoggedIn() = true
        override suspend fun search(query: String): List<TrackSearchResult> = emptyList()
        override suspend fun getEntry(remoteId: Long) = entry
        override suspend fun update(entry: TrackEntry, force: Boolean): TrackEntry {
            if (broken) throw IOException("sin conexión")
            return entry.also { this.entry = it }
        }
        override suspend fun logout() = Unit
    }

    private fun entry(chapters: Int, status: TrackStatus = TrackStatus.READING, total: Int? = null) =
        TrackEntry(1, "One Punch-Man", status, chapters, 22, 0, total, null, finishDate = "2026-01-01".takeIf { status == TrackStatus.COMPLETED })

    private lateinit var db: HondanaDatabase
    private val mal = FakeTracker("mal", entry(312))
    private val aniList = FakeTracker("anilist", entry(312))
    private val tracks by lazy { TrackRepository(db, listOf(mal, aniList)) }
    private var series = 0L

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HondanaDatabase::class.java).allowMainThreadQueries().build()
        series = db.seriesDao().insert(SeriesEntity(sourceId = "kavita", remoteId = "1", title = "One Punch-Man", kind = MediaKind.MANGA, coverUrl = null))
        db.chapterDao().insertAll(
            listOf(0f, 304f, 305.1f, 305.2f, 306f, 311f, 312f).map {
                ChapterEntity(
                    seriesId = series, sourceId = "kavita", remoteId = "$it", title = "Capítulo $it", number = it, volume = null,
                    pageCount = 10, isRead = true, lastPageRead = 10,
                )
            },
        )
        tracks.link("mal", series, 1)
        tracks.link("anilist", series, 1)
        Unit
    }

    @After fun tearDown() = db.close()

    private suspend fun chapters() = db.chapterDao().forSeries(series)

    @Test fun `corregir hacia atrás cambia todos los servicios, y no vuelve a subir lo de antes`() = runBlocking {
        tracks.setProgress(series, chapters = 305, volumes = null)
        assertEquals(listOf(305, 305), listOf(mal, aniList).map { it.entry.chaptersRead })
        assertEquals("los volúmenes no cambian", 22, mal.entry.volumesRead)
        assertEquals(305, db.trackLinkDao().get(series, "mal")!!.chaptersRead)

        val changes = TrackProgress.changes(chapters(), upTo = 305)
        assertEquals(listOf(306f, 311f, 312f), changes.extra.map { it.number }.sorted())
        db.chapterDao().setRead(changes.extra.map { it.id }, false)
        listOf("mal", "anilist").forEach { tracks.sync(it, series) }
        assertEquals(305, mal.entry.chaptersRead)

        // Y al acabar el siguiente capítulo, avanza como siempre.
        db.chapterDao().setRead(chapters().filter { it.number == 306f }.map { it.id }, true)
        listOf("mal", "anilist").forEach { tracks.sync(it, series) }
        assertEquals(listOf(306, 306), listOf(mal, aniList).map { it.entry.chaptersRead })
    }

    @Test fun `si un servicio falla se avisa, pero el otro queda corregido`() = runBlocking {
        mal.broken = true
        val error = runCatching { tracks.setProgress(series, 305, null) }.exceptionOrNull() as TrackersFailedException
        assertEquals("sin conexión" to listOf("mal"), error.message to error.names)
        assertEquals(listOf(312, 305), listOf(mal, aniList).map { it.entry.chaptersRead })
    }

    @Test fun `una serie completada vuelve a leyendo si ya no llega al final`() = runBlocking {
        mal.entry = entry(312, TrackStatus.COMPLETED, total = 312)
        tracks.setProgress(series, chapters = 305, volumes = null)
        assertEquals(TrackStatus.READING, mal.entry.status)
        assertNull(mal.entry.finishDate)
    }

    @Test fun `una pendiente pasa a leyendo al ponerle capítulos, y una en pausa sigue en pausa`() = runBlocking {
        mal.entry = entry(0, TrackStatus.PLAN_TO_READ)
        aniList.entry = entry(10, TrackStatus.ON_HOLD)
        tracks.setProgress(series, chapters = 12, volumes = null)
        assertEquals(listOf(TrackStatus.READING, TrackStatus.ON_HOLD), listOf(mal, aniList).map { it.entry.status })
    }
}
