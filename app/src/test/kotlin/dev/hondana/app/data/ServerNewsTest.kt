package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.CategoryEntity
import java.net.SocketTimeoutException
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Lo que cambia en el servidor: capítulos nuevos, y los que quita y vuelve a crear. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ServerNewsTest {

    @get:Rule val app = TestApp()

    private val updates by lazy { app.get<LibraryUpdates>() }

    private fun chapter(id: Int, read: Int = 0) = FakeKavita.Chapter(id, number = id.toFloat(), title = "Capítulo $id", read = read)

    private fun series(id: Int, vararg chapters: FakeKavita.Chapter) = app.add(FakeKavita.Series(id, "Serie $id", chapters.toList())).single()

    private fun check() = app.run { updates.check().also { updates.notify(it) } }.let { r -> r.newChapters.flatMap { it.chapters }.map { it.title } to r.checked }

    private fun asked() = app.kavita.requests.count { it == "Series/volumes" }

    @Test fun `solo se piden los capítulos de las series que han cambiado`() {
        series(1, chapter(1))
        series(2, chapter(11))
        val read = series(3, chapter(21))
        app.kavita.requests.clear()
        assertEquals("nada ha cambiado", emptyList<String>() to 3, check())
        assertEquals(0, asked())

        app.kavita.series.getValue(1).chapters += chapter(2)
        app.kavita.read(21, 20)
        assertEquals(listOf("Capítulo 2") to 3, check())
        assertEquals("la del capítulo nuevo y la leída en la web", 2, asked())
        assertEquals(true, app.chapters(read).single().isRead)
        check()
        assertEquals("ya estaban al día", 2, asked())
    }

    @Test fun `de vez en cuando se pide todo, y también si no se sabe qué ha cambiado`() {
        val s = series(1, chapter(1))
        app.kavita.requests.clear()
        app.forgetSync(s)
        check()
        assertEquals("hacía mucho que no se pedía", 1, asked())
        app.kavita.status = { path, _ -> if (path == "Series/v2") 500 else 200 }
        app.kavita.series.getValue(1).chapters += chapter(2)
        assertEquals(listOf("Capítulo 2") to 1, check())
        assertEquals(2, asked())
    }

    @Test fun `si se corta antes de traer los capítulos, la próxima vez se vuelven a pedir`() {
        series(1, chapter(1))
        app.kavita.series.getValue(1).chapters += chapter(2)
        app.kavita.status = { path, _ -> if (path == "Series/volumes") 500 else 200 }
        assertEquals(1, app.run { updates.check() }.errors)
        app.kavita.status = { _, _ -> 200 }
        assertEquals(listOf("Capítulo 2"), check().first)
    }

    @Test fun `con el servidor caído no se prueba serie a serie`() {
        app.add(*(1..30).map { FakeKavita.Series(it, "Serie $it", listOf(chapter(it))) }.toTypedArray())
        app.kavita.requests.clear()
        app.kavita.status = { _, _ -> 502 }
        assertEquals(30, app.run { updates.check() }.errors)
        assertTrue("con las tres primeras basta: ${app.kavita.requests}", app.kavita.requests.size <= 7)
    }

    @Test fun `que una serie tarde demasiado no da por caído el servidor`() {
        val all = app.add(*(1..6).map { FakeKavita.Series(it, "Serie $it", listOf(chapter(it))) }.toTypedArray())
        all.forEach(app::forgetSync)
        app.kavita.status = { _, request -> if (request.url.toString().endsWith("seriesId=1")) throw SocketTimeoutException("timeout") else 200 }
        assertEquals(1, app.run { updates.check() }.errors)
    }

    @Test fun `lo que trae una copia y ya no está en el servidor se quita, aunque allí nada haya cambiado`() {
        val s = series(1, chapter(1), chapter(2))
        val backup = app.get<Backup>()
        val copy = app.run { backup.snapshot() }
        app.kavita.series.getValue(1).chapters.removeAll { it.id == 2 }
        check()
        app.run { backup.apply(copy) }
        assertEquals(2, app.chapters(s).size)
        check()
        assertEquals(listOf("Capítulo 1"), app.chapters(s).map { it.title })
    }

    @Test fun `una categoría borrada no deja de buscar capítulos nuevos`() {
        series(1, chapter(1))
        val id = app.run { app.db.categoryDao().insert(CategoryEntity(name = "X", position = 0)) }
        app.run { app.settings.saveUpdates(UpdatePrefs(includedCategoryIds = setOf(id))) }
        assertEquals("la categoría está vacía", 0, check().second)
        app.run { app.db.categoryDao().remove(id) }
        app.kavita.series.getValue(1).chapters += chapter(2)
        assertEquals(listOf("Capítulo 2") to 1, check())
    }

    @Test fun `un capítulo nuevo que ya se ha leído en la web no se avisa`() {
        series(1, chapter(1))
        app.kavita.series.getValue(1).chapters.run { add(chapter(2, read = 20)); add(chapter(3)) }
        assertEquals(listOf("Capítulo 3"), check().first)
    }

    @Test fun `las empezadas en la web cuentan como empezadas`() {
        series(1, chapter(1, read = 5))
        series(2, chapter(11))
        app.run { app.settings.saveUpdates(UpdatePrefs(onlyStarted = true)) }
        assertEquals(1, check().second)
    }

    @Test fun `si el servidor recrea un capítulo se conservan sus citas y lo leído`() {
        val s = series(1, chapter(1), chapter(2))
        val old = app.chapters(s).first()
        app.run {
            app.db.chapterDao().updateProgress(old.id, 7, false, 1L)
            app.db.annotationDao().insert(AnnotationEntity(chapterId = old.id, kind = "highlight", locator = "{}", text = "cita", note = null, color = null, createdAtEpochMs = 1))
        }
        app.kavita.series.getValue(1).chapters.run { removeAt(0); add(0, chapter(1).copy(id = 50)) }
        assertEquals("no es un capítulo nuevo", emptyList<String>(), check().first)
        val now = app.chapters(s).first()
        assertEquals(old.id to 7, now.id to now.lastPageRead)
        assertEquals("1050/50", now.remoteId)
        assertEquals(1, app.run { app.db.annotationDao().all().size })
    }

    @Test fun `lo que el servidor quita se quita, menos lo que tiene citas, que va aparte`() {
        val s = series(1, chapter(1), chapter(2), chapter(3))
        val quoted = app.chapters(s).first()
        app.run { app.db.annotationDao().insert(AnnotationEntity(chapterId = quoted.id, kind = "highlight", locator = "{}", text = "cita", createdAtEpochMs = 1)) }
        app.kavita.series.getValue(1).chapters.run { removeAll { it.id != 3 } }
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals(listOf("Capítulo 3"), app.chapters(s).map { it.title })
        assertEquals(listOf("Capítulo 1"), app.run { app.get<SeriesRepository>().observeLeftovers(s.id).first() }.map { it.title })
        assertEquals("se abre desde sus citas", listOf(quoted.id), app.run { app.db.chapterDao().alongside(s.id, quoted.id) }.map { it.id })
    }

    @Test fun `si Android corta la búsqueda antes de avisar, lo nuevo sale en la siguiente, y una sola vez`() {
        series(1, chapter(1))
        app.kavita.series.getValue(1).chapters += chapter(2)
        app.run { updates.check() } // trae el capítulo, y ahí se queda: no llega a avisar
        series(2, chapter(11))
        app.kavita.status = { path, _ -> if (path == "Series/volumes") 500 else 200 }
        assertEquals("aunque ahora falle el servidor", listOf("Capítulo 2"), check().first)
        app.kavita.status = { _, _ -> 200 }
        assertEquals(emptyList<String>(), check().first)
    }
}
