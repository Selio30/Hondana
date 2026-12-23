package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.CategoryEntity
import org.junit.Assert.assertEquals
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

    private fun check() = app.run { updates.check() }.let { r -> r.newChapters.flatMap { it.chapters }.map { it.title } to r.checked }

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

    @Test fun `lo que el servidor quita se quita, menos lo que tiene citas`() {
        val s = series(1, chapter(1), chapter(2), chapter(3))
        val quoted = app.chapters(s).first()
        app.run { app.db.annotationDao().insert(AnnotationEntity(chapterId = quoted.id, kind = "highlight", locator = "{}", text = "cita", createdAtEpochMs = 1)) }
        app.kavita.series.getValue(1).chapters.run { removeAll { it.id != 3 } }
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals(listOf("Capítulo 1", "Capítulo 3"), app.chapters(s).map { it.title })
    }
}
