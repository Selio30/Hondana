package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.PublicationStatus
import dev.hondana.core.model.ReadingStatus
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** El seguimiento que lleva la propia app, sin ningún servicio. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class OwnTrackingTest {

    @get:Rule val app = TestApp()

    private val own by lazy { app.get<OwnTracking>() }
    private val progress by lazy { app.get<ProgressRepository>() }
    private val today = LocalDate.now().toString()

    private fun series(chapters: Int = 3, read: Int = 0) =
        app.add(FakeKavita.Series(1, "Makotadas", (1..chapters).map { FakeKavita.Chapter(it, number = it.toFloat(), title = "Capítulo $it", read = if (it <= read) 20 else 0) })).single()

    private fun now(s: SeriesEntity) = app.run { app.db.seriesDao().get(s.id)!! }

    private fun ends(s: SeriesEntity) = app.run { app.db.seriesDao().edit(s.id) { it.copy(status = PublicationStatus.COMPLETED) } }

    private fun read(chapter: ChapterEntity, pages: Int = 20) = app.run { progress.save(chapter, pages, completed = pages == 20) }

    @Test fun `al leer se pone el estado y la fecha, y al terminar la obra se completa sola`() {
        val s = series()
        ends(s)
        val (one, two, three) = app.chapters(s)
        read(one, pages = 2)
        assertEquals(ReadingStatus.READING to today, now(s).run { readingStatus to startedOn })
        read(one); read(two)
        assertNull(now(s).finishedOn)
        read(three)
        assertEquals(ReadingStatus.COMPLETED to today, now(s).run { readingStatus to finishedOn })
    }

    @Test fun `estar al día de una que sigue saliendo no es terminarla`() {
        val s = series()
        app.run { app.db.seriesDao().edit(s.id) { it.copy(status = PublicationStatus.ONGOING) } }
        app.chapters(s).forEach { read(it) }
        assertEquals(ReadingStatus.READING to null, now(s).run { readingStatus to finishedOn })
    }

    /** Llegan capítulos nuevos a la biblioteca y se traen, como al abrir la ficha o al buscarlos. */
    private fun arrive(s: SeriesEntity, vararg numbers: Int) {
        numbers.forEach { app.kavita.series.getValue(1).chapters += FakeKavita.Chapter(it, number = it.toFloat(), title = "Capítulo $it") }
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        ends(s)
    }

    @Test fun `una obra acabada que se va bajando poco a poco vuelve a estar en curso al llegar más capítulos`() {
        val s = series()
        ends(s)
        app.chapters(s).forEach { read(it) }
        assertEquals(ReadingStatus.COMPLETED, now(s).readingStatus)
        arrive(s, 4, 5)
        assertEquals(ReadingStatus.READING to null, now(s).run { readingStatus to finishedOn })
        val item = app.run { app.get<LibraryRepository>().observeLibrary().first() }.single()
        assertEquals("se vería aunque se oculten las completadas", false, LibraryFilter.hidden(item, LibraryPrefs(hideCompleted = true)))
        app.chapters(s).filter { !it.isRead }.forEach { read(it) }
        assertEquals("y al terminar lo que ha llegado, completada otra vez", ReadingStatus.COMPLETED to today, now(s).run { readingStatus to finishedOn })
    }

    @Test fun `si se dio por completada a mano sin leerla entera, lo que llegue no la reabre`() {
        val s = series()
        read(app.chapters(s).first())
        app.run { own.setStatus(listOf(s.id), ReadingStatus.COMPLETED) }
        arrive(s, 4)
        assertEquals(ReadingStatus.COMPLETED, now(s).readingStatus)
    }

    @Test fun `si un servicio dice que faltan capítulos por llegar, estar al día no es terminarla`() {
        val s = series()
        ends(s)
        app.mal.loggedIn = true
        app.mal.list(7, chapters = 0, total = 5)
        app.run { app.get<TrackRepository>().link("mal", s.id, 7) }
        app.chapters(s).forEach { read(it) }
        assertEquals(ReadingStatus.READING to null, now(s).run { readingStatus to finishedOn })
        arrive(s, 4, 5)
        app.chapters(s).filter { !it.isRead }.forEach { read(it) }
        assertEquals(ReadingStatus.COMPLETED to today, now(s).run { readingStatus to finishedOn })
    }

    /** Marcar toda la serie como leída, como desde su menú. */
    private fun markAll(s: SeriesEntity) = app.run { app.get<SeriesRepository>().setRead(app.db.chapterDao().forSeries(s.id).filter { !it.isRead }, true) }

    private fun link(s: SeriesEntity, total: Int?, chapters: Int = 0) {
        app.mal.loggedIn = true
        app.mal.list(7, chapters = chapters, total = total)
        app.run { app.get<TrackRepository>().link("mal", s.id, 7) }
    }

    @Test fun `Kavita no sabe que la obra ha terminado, pero un servicio dice de cuántos capítulos es`() {
        val s = series()
        app.kavita.series.getValue(1).publication = 0
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals("es lo que pone cuando no lo sabe", PublicationStatus.ONGOING, now(s).status)
        link(s, total = 3)
        markAll(s)
        assertEquals(ReadingStatus.COMPLETED to null, now(s).run { readingStatus to finishedOn })
    }

    @Test fun `una obra acabada que en el servidor no está entera no se completa sola`() {
        val s = series()
        app.kavita.series.getValue(1).publication = 4
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        markAll(s)
        assertEquals(PublicationStatus.ENDED to ReadingStatus.READING, now(s).run { status to readingStatus })
        app.kavita.series.getValue(1).publication = 2 // ya han llegado los que faltaban
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals(ReadingStatus.COMPLETED, now(s).readingStatus)
    }

    @Test fun `si el servicio tampoco lo dice, sigue abierta`() {
        val s = series()
        link(s, total = null)
        markAll(s)
        assertEquals(ReadingStatus.READING, now(s).readingStatus)
    }

    @Test fun `los extras que cuenta un servicio no dejan la serie sin terminar, ni allí tampoco`() {
        // Demon Slayer: acaba en el 205 y AniList dice que son 207; aquí están los enteros y varios sueltos.
        val numbers = (1..20).map { it.toFloat() } + listOf(4.5f, 11.5f, 20.5f)
        val s = app.add(FakeKavita.Series(1, "Kimetsu", numbers.mapIndexed { i, n -> FakeKavita.Chapter(i + 1, number = n, title = "Capítulo $n") })).single()
        link(s, total = 22)
        markAll(s)
        assertEquals(ReadingStatus.COMPLETED, now(s).readingStatus)
        app.run { app.get<TrackRepository>().sync("mal", s.id) }
        assertEquals(dev.hondana.tracker.api.TrackStatus.COMPLETED to 22, app.mal.entries.getValue(7).run { status to chaptersRead })
    }

    @Test fun `un servicio cuenta uno de más, y el servidor dice que están todos`() {
        // Sword Art Online: Aincrad, que tiene 11 y AniList dice 12.
        val s = series(chapters = 11)
        link(s, total = 12)
        markAll(s)
        assertEquals("podría faltar el último", ReadingStatus.READING, now(s).readingStatus)
        app.kavita.series.getValue(1).publication = 2
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals(ReadingStatus.COMPLETED, now(s).readingStatus)
    }

    @Test fun `con todos los capítulos en partes no se da por terminada antes de tiempo`() {
        val s = app.add(FakeKavita.Series(1, "Por partes", (0..9).map { FakeKavita.Chapter(it + 1, number = 1 + it / 2 + 0.1f + it % 2 * 0.1f, title = "Parte $it") })).single()
        link(s, total = 8)
        markAll(s)
        assertEquals("son diez partes, pero llegan al 5 de 8", ReadingStatus.READING, now(s).readingStatus)
    }

    @Test fun `si se sabe después que ha terminado, la que ya estaba leída entera se completa`() {
        val s = series()
        markAll(s)
        assertEquals(ReadingStatus.READING, now(s).readingStatus)
        app.kavita.series.getValue(1).publication = 2
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals(ReadingStatus.COMPLETED to null, now(s).run { readingStatus to finishedOn })

        app.run { own.setStatus(listOf(s.id), ReadingStatus.READING) }
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals("se está releyendo: ya se sabía", ReadingStatus.READING, now(s).readingStatus)
    }

    @Test fun `si ya se terminó en un servicio, lo que llegue no la reabre`() {
        val s = series(read = 3)
        app.mal.loggedIn = true
        app.mal.list(7, chapters = 5, status = dev.hondana.tracker.api.TrackStatus.COMPLETED, total = 5)
        app.run { app.get<TrackRepository>().link("mal", s.id, 7) }
        assertEquals(ReadingStatus.COMPLETED, now(s).readingStatus)
        arrive(s, 4)
        assertEquals(ReadingStatus.COMPLETED, now(s).readingStatus)
    }

    @Test fun `lo que ya iba empezado o se marca de golpe no lleva la fecha de hoy`() {
        val s = series(chapters = 5, read = 2)
        read(app.chapters(s)[2])
        assertEquals("no se sabe cuándo se empezó", ReadingStatus.READING to null, now(s).run { readingStatus to startedOn })
        ends(s)
        app.run { app.get<SeriesRepository>().setRead(app.db.chapterDao().forSeries(s.id).filter { !it.isRead }, true) }
        assertEquals(ReadingStatus.COMPLETED to null, now(s).run { readingStatus to finishedOn })
    }

    @Test fun `en incógnito no se apunta nada`() {
        val s = series()
        progress.incognito = true
        read(app.chapters(s).first())
        assertEquals(null to null, now(s).run { readingStatus to startedOn })
    }

    @Test fun `lo elegido a mano manda`() {
        val s = series()
        app.run { own.setStatus(listOf(s.id), ReadingStatus.DROPPED) }
        read(app.chapters(s).first())
        assertEquals(ReadingStatus.DROPPED, now(s).readingStatus)

        app.run { own.setDates(s.id, "2024-03-07", null); own.setScore(s.id, 9) }
        app.run { own.setStatus(listOf(s.id), ReadingStatus.COMPLETED) }
        assertEquals(listOf("2024-03-07", today, 9), now(s).run { listOf(startedOn, finishedOn, score) })
        app.run { own.setStatus(listOf(s.id), ReadingStatus.READING) }
        assertNull("no estaba terminada", now(s).finishedOn)
        assertEquals(9, app.run { app.get<LibraryRepository>().observeLibrary().first() }.single().trackScore)
    }

    @Test fun `si un servicio ya la da por completada, releer un capítulo no la devuelve a la biblioteca`() {
        val s = series(read = 3)
        app.mal.loggedIn = true
        app.mal.list(7, chapters = 3, status = dev.hondana.tracker.api.TrackStatus.COMPLETED, total = 3)
        app.run { app.get<TrackRepository>().link("mal", s.id, 7) }
        read(app.chapters(s).first(), pages = 5)
        assertEquals("ha cogido lo que dice el servicio", ReadingStatus.COMPLETED, now(s).readingStatus)
        app.run { own.setStatus(listOf(s.id), null) }
        read(app.chapters(s).first(), pages = 6)
        assertNull(now(s).readingStatus)
    }

    @Test fun `volver a leer una terminada conserva cuándo se terminó`() {
        val chapter = ChapterEntity(id = 1, seriesId = 1, sourceId = "kavita", remoteId = "1", title = "1", number = 1f, volume = null, pageCount = 20, isRead = true, lastPageRead = 20)
        val s = SeriesEntity(id = 1, sourceId = "kavita", remoteId = "1", title = "X", kind = MediaKind.MANGA, coverUrl = null, readingStatus = ReadingStatus.COMPLETED, finishedOn = "2025-01-02")
        assertEquals("2025-01-02", OwnTracking.choose(s, listOf(chapter), ReadingStatus.READING, today, dated = true).finishedOn)
        assertNull(OwnTracking.choose(s, listOf(chapter, chapter.copy(id = 2, isRead = false)), ReadingStatus.READING, today, dated = true).finishedOn)
    }

    @Test fun `por leer quita lo leído, también en el servidor, y las fechas`() {
        val s = series(read = 3)
        val repo = app.get<SeriesRepository>()
        app.run { own.setDates(s.id, "2024-03-07", "2024-05-01"); repo.setStatus(listOf(s.id), ReadingStatus.PLAN_TO_READ); app.get<ProgressSync>().send() }
        assertEquals(listOf(ReadingStatus.PLAN_TO_READ, null, null), now(s).run { listOf(readingStatus, startedOn, finishedOn) })
        assertEquals(emptyList<Int>(), app.chapters(s).filter { it.isRead || it.lastPageRead > 0 }.map { it.number.toInt() })
        app.run { repo.refresh(s.id) }
        assertEquals("el servidor no lo vuelve a poner", 0, app.chapters(s).count { it.isRead })
        read(app.chapters(s).first())
        assertEquals(ReadingStatus.READING to today, now(s).run { readingStatus to startedOn })
    }

    @Test fun `corregir por dónde se va marca y desmarca, y una completada vuelve a estar en curso`() {
        val s = series(chapters = 5)
        val repo = app.get<SeriesRepository>()
        ends(s)
        app.run { repo.setProgress(s.id, 5) }
        assertEquals(ReadingStatus.COMPLETED, now(s).readingStatus)
        app.run { repo.setProgress(s.id, 2) }
        assertEquals(listOf(1, 2), app.chapters(s).filter { it.isRead }.map { it.number.toInt() }.sorted())
        assertEquals(ReadingStatus.READING to null, now(s).run { readingStatus to finishedOn })
        app.run { own.setStatus(listOf(s.id), ReadingStatus.DROPPED); repo.setProgress(s.id, 3) }
        assertEquals("lo elegido a mano manda", ReadingStatus.DROPPED, now(s).readingStatus)
    }

    @Test fun `corregir al volumen de antes deja el siguiente por donde se iba`() {
        val volumes = listOf(10, 4, 2).mapIndexed { i, read -> FakeKavita.Chapter(i + 1, volume = i + 1f, pages = 10, read = read) }
        val s = app.add(FakeKavita.Series(1, "Cuaderno", volumes, novel = true)).single()
        app.chapters(s).forEach { app.run { app.db.chapterDao().updateLocator(it.id, "aquí") } }
        fun places() = app.chapters(s).map { it.lastPageRead to it.locator }
        val before = places()
        app.run { app.get<SeriesRepository>().setProgress(s.id, 1) }
        assertEquals("el tercero sí se quita", before.take(2) + (0 to null), places())
    }

    @Test fun `la nota y las fechas van en la copia, y lo que ya hubiera puesto manda`() {
        val s = series()
        app.run { own.setDates(s.id, "2024-03-07", "2024-05-01"); own.setScore(s.id, 9) }
        val backup = app.get<Backup>()
        val copy = app.run { backup.snapshot() }
        app.run { own.setDates(s.id, null, "2025-05-05"); own.setScore(s.id, 0) }
        app.run { backup.apply(copy) }
        assertEquals(listOf("2024-03-07", "2025-05-05", 9), now(s).run { listOf(startedOn, finishedOn, score) })
    }
}
