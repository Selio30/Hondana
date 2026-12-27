package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.ReadingStatus
import dev.hondana.tracker.api.TrackStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** El seguimiento propio coge lo que dicen los servicios vinculados. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class TrackAdoptionTest {

    @get:Rule val app = TestApp()

    private val tracks by lazy { app.get<TrackRepository>() }
    private val repo by lazy { app.get<SeriesRepository>() }

    private fun series(chapters: Int = 10, read: Int = 0, novel: Boolean = false): SeriesEntity {
        app.mal.loggedIn = true; app.aniList.loggedIn = true
        return app.add(FakeKavita.Series(1, "Obra", (1..chapters).map { FakeKavita.Chapter(it, number = if (novel) FakeKavita.LOOSE else it.toFloat(), volume = if (novel) it.toFloat() else FakeKavita.LOOSE, read = if (it <= read) 20 else 0) }, novel = novel)).single()
    }

    private fun now(s: SeriesEntity) = app.run { app.db.seriesDao().get(s.id)!! }
    private fun read(s: SeriesEntity) = app.chapters(s).count { it.isRead }
    private fun state(s: SeriesEntity) = read(s) to now(s).readingStatus

    /** Lo que se cambia en la web del servicio. */
    private fun web(chapters: Int, status: TrackStatus = TrackStatus.READING, score: Int = 0, start: String? = null, finish: String? = null, volumes: Int = 0, total: Int? = null) {
        app.mal.list(7, chapters, volumes, status, total)
        app.mal.entries[7] = app.mal.entries.getValue(7).copy(score = score, startDate = start, finishDate = finish)
    }

    @Test fun `al vincular coge por dónde se va, el estado, la nota y las fechas`() {
        val s = series()
        web(6, TrackStatus.ON_HOLD, score = 8, start = "2025-02-03", finish = "2025-04")
        app.run { tracks.link("mal", s.id, 7) }
        assertEquals(6 to ReadingStatus.ON_HOLD, state(s))
        assertEquals(listOf(8, "2025-02-03", null), now(s).run { listOf(score, startedOn, finishedOn) })
        assertEquals("también en el servidor", 6, app.run { app.db.syncQueueDao().pending(100) }.count { it.target == "server" && it.completed })
        assertEquals("y al registro", listOf(s.id), app.run { app.settings.save(app.settings.current().copy(registryUrl = "https://r", registryKey = "k")); app.get<Registry>().mark(listOf(s.id)); app.db.registryQueueDao().pending() }.map { it.seriesId })
    }

    @Test fun `lo que se corrige en Hondana se queda, hasta que cambie en el servicio`() {
        val s = series()
        web(6, score = 8)
        app.run { tracks.link("mal", s.id, 7) }
        app.run { repo.setStatus(listOf(s.id), ReadingStatus.PLAN_TO_READ); app.get<OwnTracking>().setScore(s.id, 5) }
        app.run { tracks.refresh("mal", s.id) }
        assertEquals(0 to ReadingStatus.PLAN_TO_READ, state(s))
        assertEquals(5, now(s).score)

        web(7, score = 8)
        app.run { tracks.refresh("mal", s.id) }
        assertEquals("ha avanzado allí", 7, read(s))
        assertEquals("la nota no ha cambiado allí", 5, now(s).score)
        web(3, score = 9)
        app.run { tracks.refresh("mal", s.id) }
        assertEquals("solo avanza", 7, read(s))
        assertEquals(9, now(s).score)
    }

    @Test fun `si aquí se va por delante, manda lo de aquí`() {
        val s = series(read = 5)
        app.run { app.db.seriesDao().edit(s.id) { it.copy(readingStatus = ReadingStatus.READING) } }
        web(0, TrackStatus.PLAN_TO_READ)
        app.run { tracks.link("mal", s.id, 7) }
        assertEquals(5 to ReadingStatus.READING, state(s))
        assertEquals("y allí se pone al día", 5, app.mal.entries.getValue(7).chaptersRead)
    }

    @Test fun `una terminada solo se reabre si se reabre allí`() {
        val s = series(read = 9)
        app.run { app.db.seriesDao().edit(s.id) { it.copy(readingStatus = ReadingStatus.COMPLETED) } }
        web(9)
        app.run { tracks.link("mal", s.id, 7) }
        assertEquals(ReadingStatus.COMPLETED, now(s).readingStatus)
        web(9, TrackStatus.COMPLETED, finish = "2026-05-06"); app.run { tracks.refresh("mal", s.id) }
        assertEquals("2026-05-06", now(s).finishedOn)
        web(9, TrackStatus.READING); app.run { tracks.refresh("mal", s.id) }
        assertEquals(ReadingStatus.READING, now(s).readingStatus)
    }

    @Test fun `las que ya estaban vinculadas se cogen una vez, y lo de uno llega al otro`() {
        val s = series()
        web(4)
        app.aniList.list(8, 2)
        app.run {
            app.db.trackLinkDao().upsert(TrackLinkEntity(s.id, "mal", 7, "READING", 4, 0, 0, 0))
            app.db.trackLinkDao().upsert(TrackLinkEntity(s.id, "anilist", 8, "READING", 2, 0, 0, 0))
            tracks.adoptPending()
        }
        assertEquals(4 to ReadingStatus.READING, state(s))
        assertEquals("queda en la cola para AniList", true, app.run { app.db.syncQueueDao().pending(100) }.any { it.target == "anilist" })
        app.run { repo.setProgress(s.id, 1); tracks.adoptPending() }
        assertEquals("ya se habían cogido", 1, read(s))
    }

    @Test fun `en una novela cuentan los tomos, y al releer no se toca nada`() {
        val s = series(novel = true)
        web(40, volumes = 3)
        app.run { tracks.link("mal", s.id, 7) }
        assertEquals(3, read(s))
        app.mal.entries[7] = app.mal.entries.getValue(7).copy(volumesRead = 6, rereading = true)
        app.run { tracks.refresh("mal", s.id) }
        assertEquals(3, read(s))
    }

    @Test fun `el primer tomo que pone MangaUpdates por su cuenta no cuenta`() {
        val s = series(novel = true)
        web(0, volumes = 1)
        app.run { app.get<TrackAdoption>().adopt(s.id, TrackRepository.MANGAUPDATES, app.mal.entries.getValue(7), null) }
        assertEquals(0 to ReadingStatus.READING, state(s))
    }
}
