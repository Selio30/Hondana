package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.isDetached
import java.io.File
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.dsl.module
import org.robolectric.annotation.Config

/** Un Kavita instalado de cero vuelve a numerar las series y los capítulos desde el 1, y no sabe nada de lo leído. Las obras son las mismas. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReinstalledServerTest {

    /** Aquí las descargas no arrancan solas. */
    private val still = object : DownloadStarter {
        override suspend fun start() = Unit
        override fun stop() = Unit
    }

    @get:Rule val app = TestApp(module { single<DownloadStarter> { still } })

    private val repository by lazy { app.get<SeriesRepository>() }

    /**
     * El día [day] de diciembre se instala un Kavita que encuentra estas series por este orden, cada una con tres capítulos de 20 páginas. Da otra clave, y
     * se pone en Ajustes.
     */
    private fun install(vararg names: String, day: Int = 1, tells: Boolean = true) {
        app.kavita.series.clear()
        app.kavita.sent.clear()
        names.forEachIndexed { i, name -> arrive(i + 1, name, "2026-12-%02dT10:00:%02d".format(day, i), tells) }
        app.run {
            val servers = app.settings.current().copy(kavitaApiKey = "clave del día $day")
            app.settings.save(servers)
            app.get<SourceManager>().sourcesFor(servers)
        }
    }

    private fun arrive(id: Int, name: String, at: String, tells: Boolean = true) {
        val chapters = (1..3).map { FakeKavita.Chapter((id - 1) * 3 + it, number = it.toFloat(), title = "Capítulo $it", created = at) }
        app.kavita.series[id] = FakeKavita.Series(id, name, chapters, created = "$at.1234567".takeIf { tells })
    }

    /** Lo que hace la biblioteca al abrir la app. */
    private fun refresh() = app.run { assertEquals(emptyList<String>(), app.get<LibraryRepository>().refresh()); repository.loadNew() }

    private fun series(name: String): SeriesEntity = app.run { app.db.seriesDao().all() }.single { it.title == name }

    private fun chapters(name: String) = app.chapters(series(name))

    /** Por dónde va cada capítulo: la página, o «leído». */
    private fun progress(name: String) = chapters(name).map { if (it.isRead) "leído" else "${it.lastPageRead}" }

    private fun read(name: String, chapter: Int, pages: Int = 20) = chapters(name)[chapter - 1].let { app.run { app.get<ProgressRepository>().save(it, pages, completed = pages == 20) } }

    private fun refresh(name: String) = series(name).let { app.run { repository.refresh(it.id) } }

    private fun quote(name: String) = chapters(name)[0].let { chapter ->
        app.run { app.db.annotationDao().insert(AnnotationEntity(chapterId = chapter.id, kind = "highlight", locator = "{}", text = "cita", createdAtEpochMs = 1)) }
    }

    /** Las series que tienen citas. */
    private fun quoted() = app.run { app.db.annotationDao().observeAll().first() }.map { it.seriesTitle }

    private fun send() = app.run { app.get<ProgressSync>().send() }

    private fun waiting() = app.run { app.db.syncQueueDao().pending(1_000) }.size

    private fun visible() = app.run { app.db.seriesDao().library() }.map { it.title }.sorted()

    @Before fun setUp() {
        install("Berserk", "Monster", "Naruto")
        refresh()
    }

    @Test fun `cada serie sigue con lo suyo, se actualiza y lo leído vuelve al servidor`() {
        val before = listOf("Berserk", "Monster", "Naruto").map(::series)
        read("Berserk", 1)
        read("Berserk", 2, pages = 7)
        read("Naruto", 3)
        quote("Berserk")
        app.run { app.db.seriesDao().edit(before[1].id) { it.copy(favorite = true, notes = "La siguiente", score = 9) } }
        assertTrue(send())

        install("Naruto", "Vinland Saga", "Berserk", "Monster", day = 20)
        refresh()
        assertEquals(listOf("Berserk", "Monster", "Naruto", "Vinland Saga"), visible())
        assertEquals("son las mismas de antes", before.map { it.id }, listOf("Berserk", "Monster", "Naruto").map { series(it).id })
        assertEquals(listOf("1/3", "1/4", "1/1", "1/2"), listOf("Berserk", "Monster", "Naruto", "Vinland Saga").map { series(it).remoteId })
        assertEquals(listOf("leído", "7", "0"), progress("Berserk"))
        assertEquals(listOf("0", "0", "0"), progress("Monster"))
        assertEquals(listOf("0", "0", "leído"), progress("Naruto"))
        assertEquals("la nueva está sin empezar", listOf("0", "0", "0"), progress("Vinland Saga"))
        assertEquals(Triple(true, "La siguiente", 9), series("Monster").run { Triple(favorite, notes, score) })
        assertEquals(listOf("Berserk"), quoted())

        assertTrue(send())
        assertEquals("con los números de ahora; Kavita cuenta las páginas desde 0", setOf(7 to 20, 8 to 6, 3 to 20), app.kavita.sent.toSet())
        assertEquals(0, waiting())
        app.kavita.sent.clear()
        listOf("Berserk", "Monster", "Naruto").forEach(::refresh)
        assertTrue(send())
        assertEquals("una sola vez", emptyList<Pair<Int, Int>>(), app.kavita.sent.toList())
    }

    @Test fun `lo que esperaba para enviarse no se apunta en otra serie`() {
        read("Berserk", 1)
        install("Monster", "Berserk", day = 20)
        assertFalse("aún no se sabe cuál es", send())
        assertEquals(emptyList<Pair<Int, Int>>(), app.kavita.sent.toList())
        assertEquals(1, waiting())

        refresh()
        assertTrue(send())
        assertEquals(listOf(4 to 20), app.kavita.sent.toList())
        assertEquals(0, waiting())
    }

    @Test fun `se encuentra también al abrir la serie o al buscar capítulos nuevos`() {
        read("Berserk", 1)
        install("Monster", "Berserk", day = 20)
        refresh("Berserk")
        assertEquals("1/2" to listOf("leído", "0", "0"), series("Berserk").remoteId to progress("Berserk"))

        install("Naruto", "Monster", "Berserk", day = 25)
        val outcome = app.run { app.get<LibraryUpdates>().check() }
        assertEquals("no hay nada nuevo", emptyList<String>() to 0, outcome.newChapters.map { it.series.title } to outcome.errors)
        assertEquals("1/3" to listOf("leído", "0", "0"), series("Berserk").remoteId to progress("Berserk"))
    }

    @Test fun `la que ya no está sale de la biblioteca sin dejar lo suyo a otra, y al volver lo trae`() {
        val berserk = series("Berserk").id
        read("Berserk", 1)
        install("Vagabond", "Monster", day = 20)
        refresh()
        assertEquals(listOf("Monster", "Vagabond"), visible())
        assertEquals(listOf("0", "0", "0"), progress("Vagabond"))
        assertEquals("Ya no está en el servidor", runCatching { app.run { repository.refresh(berserk) } }.exceptionOrNull()?.message)

        arrive(3, "Berserk", "2026-12-21T09:00:00")
        refresh()
        assertEquals(listOf("Berserk", "Monster", "Vagabond"), visible())
        assertEquals(berserk to listOf("leído", "0", "0"), series("Berserk").id to progress("Berserk"))
    }

    @Test fun `las descargas siguen en su sitio, y solo se repiten si no tienen las mismas páginas`() {
        fun download(chapter: ChapterEntity) = File(app.context.filesDir, "Hondana/Descargas/Kavita/Berserk/${chapter.title}").apply {
            mkdirs()
            File(this, "0001.jpg").writeText("x")
            assertTrue(setLastModified(java.time.Instant.parse("2026-12-02T00:00:00Z").toEpochMilli()))
            app.run { app.db.chapterDao().setDownloadedPath(chapter.id, path) }
        }
        val folders = chapters("Berserk").take(2).map(::download)
        install("Monster", "Berserk", day = 20)
        app.kavita.series.getValue(2).chapters.run { set(1, get(1).copy(pages = 25)) }
        refresh()
        val (one, two) = chapters("Berserk")
        assertEquals(folders[0].path to null, one.downloadedPath to two.downloadedPath)
        assertEquals(listOf(two.id), app.run { app.db.downloadQueueDao().all() }.map { it.chapterId })
        app.run { repository.refresh(one.seriesId) }
        assertEquals("tampoco la próxima vez", folders[0].path, chapters("Berserk")[0].downloadedPath)
    }

    @Test fun `sin saber aún cómo distinguirlas, se nota en que han cambiado de sitio`() {
        app.run { app.db.clearAllTables() }
        install("Berserk", "Monster", "Naruto", tells = false)
        refresh()
        read("Berserk", 1)
        install("Monster", "Naruto", "Berserk", day = 20)
        refresh()
        assertEquals("1/3" to listOf("leído", "0", "0"), series("Berserk").remoteId to progress("Berserk"))
        assertEquals(listOf("0", "0", "0"), progress("Monster"))
    }

    @Test fun `una portada con la dirección que tenía otra se pide de nuevo`() {
        assertEquals(listOf(false, false, false), listOf("Berserk", "Monster", "Naruto").map { '#' in series(it).coverUrl!! })
        install("Monster", "Berserk", day = 20)
        refresh()
        assertEquals(listOf(true, true), listOf("Berserk", "Monster").map { Regex(".*seriesId=\\d#\\d+").matches(series(it).coverUrl!!) })
    }

    // ---- Copias de seguridad ----

    private val backup by lazy { app.get<Backup>() }

    /** Una copia del Kavita de antes, con algo leído y una cita. */
    private fun copy(): BackupFile {
        read("Berserk", 1)
        read("Berserk", 2, pages = 7)
        quote("Berserk")
        return app.run { backup.snapshot() }
    }

    private fun assertRestored(copy: BackupFile, then: () -> Unit) {
        repeat(2) { app.run { backup.apply(copy) } }
        then()
        assertEquals(listOf("leído", "7", "0"), progress("Berserk"))
        assertEquals(listOf("0", "0", "0"), progress("Monster"))
        assertEquals(listOf("Berserk"), quoted())
        assertFalse("todos saben cuál es el suyo", (chapters("Berserk") + chapters("Monster")).any { it.isDetached })
        assertEquals(listOf("Berserk", "Monster"), visible())
        assertTrue(send())
        assertEquals("el servidor también se entera", setOf(4 to 20, 5 to 6), app.kavita.sent.toSet())
    }

    @Test fun `una copia del Kavita de antes encuentra sus series en el nuevo`() {
        val copy = copy()
        for (old in listOf(copy, copy.copy(series = copy.series.map { it.copy(identity = null) }))) { // las antiguas no dicen cómo distinguirlas
            app.run { app.db.clearAllTables() }
            install("Monster", "Berserk", day = 20)
            refresh()
            assertRestored(old) { refresh() }
        }
    }

    @Test fun `también si se recupera antes de conectar con el nuevo, o sin haber visto sus capítulos`() {
        val copy = copy()
        app.run { app.db.clearAllTables() }
        install("Monster", "Berserk", day = 20)
        assertRestored(copy) { refresh() }

        app.run { app.db.clearAllTables() }
        install("Monster", "Berserk", day = 21)
        app.run { app.get<LibraryRepository>().refresh() }
        assertRestored(copy) { refresh() }
    }

    @Test fun `en el mismo Kavita, una copia se queda como estaba`() {
        val copy = copy()
        val before = chapters("Berserk")
        app.run { backup.apply(copy) }
        assertEquals(before, chapters("Berserk"))
        app.run { app.db.clearAllTables(); backup.apply(copy) }
        assertEquals("con sus números, sin esperar a nada", before.map { it.remoteId }, chapters("Berserk").map { it.remoteId })
        refresh()
        assertEquals(listOf("leído", "7", "0"), progress("Berserk"))
    }
}
