package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.dsl.module
import org.robolectric.annotation.Config

/** En el servidor se sustituyen o se quitan capítulos que ya se habían leído o descargado. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReplacedChaptersTest {

    /** Aquí las descargas no arrancan solas: cada prueba baja lo que quiere. */
    private val still = object : DownloadStarter {
        override suspend fun start() = Unit
        override fun stop() = Unit
    }

    @get:Rule val app = TestApp(module { single<DownloadStarter> { still } })

    private val files by lazy { app.get<ChapterDownloader>() }

    private fun daysAgo(days: Long) = Instant.now().minus(days, ChronoUnit.DAYS)

    /** Como la escribe Kavita. */
    private fun date(days: Long) = daysAgo(days).toString().removeSuffix("Z")

    private fun manga(count: Int): SeriesEntity =
        app.add(FakeKavita.Series(1, "One Punch-Man", (1..count).map { FakeKavita.Chapter(it, number = it.toFloat(), title = "Capítulo $it", pages = 3, created = date(30)) })).single()

    private fun server(change: (FakeKavita.Chapter) -> FakeKavita.Chapter?) = app.kavita.series.getValue(1).chapters.run {
        val now = mapNotNull(change)
        clear()
        addAll(now)
    }

    private fun refresh(series: SeriesEntity) = app.run { app.get<SeriesRepository>().refresh(series.id) }

    /** Descargado y leído hace [days] días. */
    private fun downloaded(chapter: ChapterEntity, days: Long) = File(app.context.filesDir, "Hondana/Descargas/Kavita/One Punch-Man/${chapter.title}").apply {
        mkdirs()
        File(this, "0001.jpg").writeText("x")
        assertTrue(setLastModified(daysAgo(days).toEpochMilli()))
        app.run { app.db.chapterDao().setDownloadedPath(chapter.id, path) }
    }

    private fun read(chapter: ChapterEntity, days: Long) = app.run { app.db.chapterDao().updateProgress(chapter.id, 3, completed = true, at = daysAgo(days).toEpochMilli()) }

    private fun queued() = app.run { app.db.downloadQueueDao().all().map { it.chapterId } }

    @Test fun `lo descargado del archivo de antes se vuelve a bajar, y lo leído se queda sin leer`() {
        val series = manga(3)
        val before = app.chapters(series)
        val folders = before.map { read(it, days = 10); downloaded(it, days = 10) }
        server { if (it.id == 1) it.copy(file = date(1)) else it.copy(read = 3) }
        refresh(series)

        val (one, two, three) = app.chapters(series)
        assertEquals(false to null, one.isRead to one.downloadedPath)
        assertEquals(listOf(one.id), queued())
        assertEquals("al abrir la app no se da por bueno lo antiguo", 0, app.run { files.relink() })
        assertTrue(two.isRead && three.isRead)
        assertEquals("el mismo de antes", before[0].id, one.id)

        app.run { files.download(one.id) { } }
        assertEquals("las del archivo de ahora", listOf("", "", ""), folders[0].listFiles()!!.map { it.readText() })
        read(one, days = 0)
        refresh(series)
        assertTrue("el de ahora ya se ha leído", app.chapters(series)[0].isRead)
        assertEquals(folders[0].path, app.chapters(series)[0].downloadedPath)
    }

    @Test fun `si el archivo nuevo trae otro nombre, la copia de antes se borra al llegar la de ahora`() {
        val series = manga(3)
        val folders = app.chapters(series).map { downloaded(it, days = 10) }
        server { if (it.id == 3) it else it.copy(file = date(1), title = "Vol.1 Ch.${it.id} - Más nítido") }
        refresh(series)
        app.run { files.deleteOldCopies() }
        assertEquals("aún no se ha bajado ninguno", listOf(true, true, true), folders.map { it.exists() })

        val one = app.chapters(series)[0]
        app.run { files.download(one.id) { } }
        assertEquals("la del segundo espera a la suya, y el tercero no ha cambiado", listOf(false, true, true), folders.map { it.exists() })
        val now = File(app.chapters(series)[0].downloadedPath!!)
        assertEquals("Vol.1 Ch.1 - Más nítido" to 3, now.name to now.listFiles()!!.size)
    }

    @Test fun `si el servidor vuelve al archivo de antes, tampoco se queda la copia que sobra`() {
        val series = manga(1)
        server { it.copy(file = date(2), title = "Capítulo 1.00", pages = 5) }
        refresh(series)
        val one = app.chapters(series).single()
        val copy = downloaded(one, days = 1)
        server { it.copy(file = null, title = "Capítulo 1", pages = 3) }
        refresh(series)
        app.run { files.download(one.id) { } }
        assertEquals("Capítulo 1", File(app.chapters(series).single().downloadedPath!!).name)
        assertFalse(copy.exists())
    }

    @Test fun `dos capítulos con el mismo número no se borran el uno al otro`() {
        val chapters = listOf("Capítulo 5", "Capítulo 5 - Extra").mapIndexed { i, title -> FakeKavita.Chapter(i + 1, number = 5f, title = title, pages = 3, created = date(30)) }
        val series = app.add(FakeKavita.Series(1, "One Punch-Man", chapters)).single()
        val (five, extra) = app.chapters(series).sortedBy { it.title }
        val (before, other) = downloaded(five, days = 10) to downloaded(extra, days = 10)
        app.run { app.db.chapterDao().setDownloadedPath(extra.id, File(other.parentFile, "CAPÍTULO 5 - EXTRA").path) } // la memoria del móvil no distingue mayúsculas
        server { if (it.id == 1) it.copy(file = date(1), title = "Capítulo 5 - Más nítido") else it }
        refresh(series)
        app.run { files.download(five.id) { } }
        assertEquals(false to true, before.exists() to other.exists())
    }

    @Test fun `lo que no es seguro que sea una copia de antes no se toca`() {
        val series = manga(2)
        val now = app.chapters(series).map { downloaded(it, days = 2) }
        server { it.copy(file = date(5)) }
        refresh(series)
        val folder = now[0].parentFile!!
        fun put(name: String, vararg inside: String, days: Long = 10) = File(folder, name).apply {
            mkdirs()
            inside.forEach { File(this, it).writeText("x") }
            assertTrue(setLastModified(daysAgo(days).toEpochMilli()))
        }
        File(folder, "Capítulo 1 por partes/0001").mkdirs()
        val mine = listOf(
            put("Capítulo 1 por partes"), put("Capítulo 1 traducido por mí", "0001.jpg", "notas.txt"), put("Capítulo 1 fotos", "playa.jpg"), put("Capítulo 1 a medias", "0003.jpg"), put("Capítulo 1 vacío"),
            put("Mis dibujos", "0001.jpg"), put("Capítulo 7", "0001.jpg"), put("Capítulo 2.part", "0001.jpg"),
            put("Capítulo 2 de ayer", "0001.jpg", days = 1), File(folder, "Capítulo 1.cbz").apply { writeText("x") },
        )
        val old = listOf(put("Cap. 1", "0001.webp", "0002.webp"), put("Chapter 2.00 - Otro título", "0001.jpg"), put("#1 - One Punch-Man", "0001.png"), put("2 [1_7]", "0001.jpg"))
        app.run { files.deleteOldCopies() }
        assertEquals(emptyList<String>(), old.filter { it.exists() }.map { it.name })
        assertEquals(emptyList<String>(), (mine + now).filterNot { it.exists() }.map { it.name })
    }

    @Test fun `si se quita de la cola lo que se iba a renovar, no se queda lo antiguo ocupando sitio`() {
        val series = manga(3)
        val folders = app.chapters(series).map { downloaded(it, days = 10) }
        server { it.copy(file = date(1), title = if (it.id == 1) "Capítulo 1 - Más nítido" else it.title) }
        refresh(series)
        val downloads = app.get<DownloadRepository>()
        app.run { downloads.cancel(app.db.chapterDao().forSeries(series.id).take(1)) }
        assertEquals(listOf(false, true, true), folders.map { it.exists() })
        app.run { downloads.cancelAll() }
        assertEquals(listOf(false, false, false), folders.map { it.exists() })
    }

    @Test fun `si al archivo le cambian las páginas se vuelve a bajar, y lo leído sigue leído`() {
        val series = manga(2)
        val folders = app.chapters(series).map { read(it, days = 0); downloaded(it, days = 0) }
        server { if (it.id == 1) it.copy(pages = 2, read = 2) else it.copy(read = 3) } // venía con páginas de más y se las han quitado
        refresh(series)
        val one = app.chapters(series)[0]
        assertEquals(listOf(null, folders[1].path), app.chapters(series).map { it.downloadedPath })
        assertEquals(listOf(one.id), queued())
        assertTrue(app.chapters(series).all { it.isRead })
        app.run { files.relink(); files.download(one.id) { } }
        assertEquals(2, folders[0].list()!!.size)
    }

    @Test fun `si se sale de la ficha mientras se renuevan, ninguna descarga se queda por el camino`() {
        val series = manga(200)
        app.chapters(series).forEach { downloaded(it, days = 10) }
        server { it.copy(file = date(1)) }
        val leaving = CoroutineScope(Dispatchers.IO).launch { app.get<SeriesRepository>().refresh(series.id) }
        runBlocking {
            app.db.chapterDao().observeForSeries(series.id).first { all -> all.any { it.downloadedPath == null } }
            leaving.cancelAndJoin()
        }
        val waiting = queued().toHashSet()
        assertEquals("ni descargados ni en la cola", emptyList<String>(), app.chapters(series).filter { it.downloadedPath == null && it.id !in waiting }.map { it.title })
    }

    @Test fun `lo que se quedó a medias con el archivo de antes se empieza de nuevo`() {
        val series = manga(1)
        val half = File(app.context.filesDir, "Hondana/Descargas/Kavita/One Punch-Man/Capítulo 1.part").apply {
            mkdirs()
            File(this, "0001.jpg").writeText("la de antes")
            assertTrue(setLastModified(daysAgo(10).toEpochMilli()))
        }
        server { it.copy(file = date(1)) }
        refresh(series)
        val chapter = app.chapters(series).single()
        app.run { files.download(chapter.id) { } }
        assertFalse(half.exists())
        assertTrue(File(app.chapters(series).single().downloadedPath!!).listFiles()!!.none { it.readText() == "la de antes" })
    }

    @Test fun `lo que el servidor ya no tiene sale aparte, no se intenta enviar y se borra con las descargas`() {
        val series = manga(3)
        val last = app.chapters(series).last()
        val folder = downloaded(last, days = 0)
        app.run { app.get<ProgressRepository>().save(last, 2, completed = false) }
        server { it.takeIf { c -> c.id != 3 } }
        refresh(series)
        val repository = app.get<SeriesRepository>()
        assertEquals(listOf(1f, 2f), app.chapters(series).map { it.number })
        assertEquals(listOf(last.id), app.run { repository.observeLeftovers(series.id).first() }.map { it.id })

        app.kavita.requests.clear()
        assertTrue(app.run { app.get<ProgressSync>().send() })
        assertEquals("no hay a quién", 0, app.kavita.requests.count { it == "Reader/progress" })
        assertEquals(0, app.run { app.db.syncQueueDao().pending(100) }.size)

        app.run { app.get<DownloadRepository>().delete(repository.observeLeftovers(series.id).first()) }
        assertFalse(folder.exists())
        assertEquals(0, app.run { repository.observeLeftovers(series.id).first() }.size)
    }
}
