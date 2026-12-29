package dev.hondana.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Pasar a la carpeta «Hondana» lo que se descargó antes de tenerla, sin perder nada por el camino. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class DownloadMoverTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var db: HondanaDatabase
    private var allowed = true
    private var free = Long.MAX_VALUE / 2
    private var enqueued = 0
    private val shared by lazy { File(tmp.root, "Hondana") }
    private val private by lazy { File(tmp.root, "privada") }
    private val folder by lazy { HondanaFolder(shared, private) { allowed } }
    private val files by lazy {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val http = OkHttpClient()
        val sources = SourceManager(SettingsRepository(context, PlainCipher()), http)
        ChapterDownloader(folder, db, sources, BookRepository(context, http, sources), http)
    }

    /** Otro sobre los mismos datos: lo que queda si se cierra la app y se vuelve a abrir. */
    private fun mover() = DownloadMover(db, folder, files, freeBytes = { free }, enqueue = { enqueued++ })

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HondanaDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    private suspend fun series(title: String, remoteId: String) =
        db.seriesDao().insert(SeriesEntity(sourceId = "kavita", remoteId = remoteId, title = title, kind = MediaKind.MANGA, coverUrl = null))

    private suspend fun chapter(
        series: Long, remoteId: String, title: String, path: File?, format: ChapterFormat = ChapterFormat.IMAGES, since: Long? = null, source: String = "kavita",
    ): Long {
        db.chapterDao().insertAll(
            listOf(
                ChapterEntity(
                    seriesId = series, sourceId = source, remoteId = remoteId, title = title, number = 1f, volume = null, pageCount = 2,
                    isRead = false, lastPageRead = 0, format = format, downloadedPath = path?.path, fileSinceEpochMs = since,
                ),
            ),
        )
        return db.chapterDao().forSeries(series).first { it.remoteId == remoteId }.id
    }

    /** Un capítulo bajado con la 0.9.1: las carpetas son los ids del servidor. */
    private fun oldPages(series: String, chapter: String, vararg pages: String) = File(private, "kavita/$series/$chapter").apply {
        mkdirs()
        pages.forEachIndexed { i, text -> File(this, "000${i + 1}.webp").writeText(text) }
    }

    private suspend fun path(chapter: Long) = db.chapterDao().get(chapter)!!.downloadedPath

    @Test fun `manga y novela pasan a la carpeta, con sus nombres, y lo antiguo se borra al volver a abrir la app`() = runBlocking {
        val berserk = series("Berserk", "1/19")
        val old = oldPages("1_19", "27_1900", "uno", "dos y más")
        val manga = chapter(berserk, "27/1900", "Capítulo 1", old)
        val book = File(private, "kavita/2_43/5_9/book.epub").apply { parentFile!!.mkdirs(); writeText("un libro") }
        val novel = chapter(series("Re:Zero", "2/43"), "5/9", "Volumen 1", book, ChapterFormat.EPUB)

        mover().run {
            start()
            assertEquals(1, enqueued)
            assertEquals("se sabe cuánto falta antes de empezar", DownloadMover.State(total = 2), state.value)
            run()
            assertEquals("y al acabar ya no se está pasando nada", DownloadMover.State(), state.value)
        }

        assertEquals(File(shared, "Descargas/Kavita/Berserk/Capítulo 1").path, path(manga))
        assertEquals(listOf("uno", "dos y más"), DownloadRepository.localPages(File(path(manga)!!)).map { it.readText() })
        assertEquals(File(shared, "Descargas/Kavita/Re - Zero/Volumen 1.epub").path, path(novel))
        assertEquals("un libro", File(path(novel)!!).readText())
        assertTrue("un lector abierto aún puede estar leyéndolo", old.exists() && book.exists())
        assertTrue("la galería no debe enseñar las páginas", File(shared, ".nomedia").exists())

        mover().start()
        assertFalse(private.exists())
        assertEquals("ya no queda nada que pasar", 1, enqueued)
        assertTrue(File(path(manga)!!).isDirectory && File(path(novel)!!).isFile)
    }

    @Test fun `sin permiso todo sigue donde estaba`() = runBlocking {
        allowed = false
        val old = oldPages("1", "2", "uno")
        val id = chapter(series("Berserk", "1"), "2", "Capítulo 1", old)
        mover().run { start(); run() }
        assertEquals(old.path, path(id))
        assertTrue(old.exists())
        assertFalse(shared.exists())
        assertEquals(0, enqueued)
    }

    @Test fun `si no cabe no empieza, y dice cuánto falta`() = runBlocking {
        val old = oldPages("1", "2", "uno")
        val id = chapter(series("Berserk", "1"), "2", "Capítulo 1", old)
        free = 1024L * 1024 * 1024 // el margen, sin sitio para los tres bytes
        val mover = mover().apply { run() }
        assertEquals(3, mover.state.value.missingBytes)
        assertEquals(old.path, path(id))
    }

    @Test fun `si Android lo corta a medias se sigue viendo por dónde iba, y al seguir se acaba`() = runBlocking {
        val berserk = series("Berserk", "1")
        val ids = (1..3).map { chapter(berserk, "$it", "Capítulo $it", oldPages("1", "$it", "página $it")) }
        val seen = mutableListOf<DownloadMover.State>()
        var job: Job? = null
        lateinit var mover: DownloadMover
        mover = DownloadMover(db, folder, files, freeBytes = { seen += mover.state.value; job?.cancel(); free }, enqueue = {})
        job = launch { mover.run() }
        job.join()
        assertEquals("cortado no es terminado", DownloadMover.State(total = 3), mover.state.value)
        assertEquals("se sigue leyendo de donde estaba", File(private, "kavita/1/1").path, path(ids[0]))

        job = null
        db.chapterDao().setDownloadedPath(ids[0], null) // uno menos que pasar
        mover.run()
        assertEquals(DownloadMover.State(done = 1, total = 3), seen.last())
        assertEquals(DownloadMover.State(), mover.state.value)
        assertEquals(File(shared, "Descargas/Kavita/Berserk/Capítulo 3").path, path(ids[2]))
    }

    @Test fun `si la copia no es igual al volver a abrir la app, se sigue leyendo de lo antiguo y se repite`() = runBlocking {
        val old = oldPages("1", "2", "uno", "dos")
        val id = chapter(series("Berserk", "1"), "2", "Capítulo 1", old)
        mover().run()
        File(path(id)!!, "0002.webp").writeText("") // un apagón antes de que llegara al disco

        mover().start()
        assertEquals(old.path, path(id))
        assertTrue(old.exists())
        assertEquals(1, enqueued)
        mover().run()
        assertEquals("dos", File(path(id)!!, "0002.webp").readText())
    }

    @Test fun `lo que se borra mientras se pasa no reaparece`() = runBlocking {
        val old = oldPages("1", "2", "uno")
        val id = chapter(series("Berserk", "1"), "2", "Capítulo 1", old)
        // Como si se borrara la descarga justo al acabar de copiarla: la ruta que se quería cambiar ya no es esa.
        assertEquals(0, db.chapterDao().moveDownload(id, from = "/otra", to = "/nueva"))
        db.chapterDao().setDownloadedPath(id, null)
        mover().run()
        assertNull(path(id))
        assertFalse(File(shared, "Descargas/Kavita").exists())
    }

    @Test fun `lo que ya no está en el disco deja de contar como descargado`() = runBlocking {
        val id = chapter(series("Berserk", "1"), "2", "Capítulo 1", File(private, "kavita/1/2"))
        mover().run()
        assertNull(path(id))
    }

    @Test fun `tras reinstalar la app reconoce lo que ya estaba en la carpeta`() = runBlocking {
        val berserk = series("Berserk", "1")
        val one = chapter(berserk, "2", "Capítulo 1", null)
        val two = chapter(berserk, "3", "Capítulo 2", null)
        val half = chapter(berserk, "4", "Capítulo 3", null)
        File(shared, "Descargas/Kavita/Berserk/Capítulo 1").run { mkdirs(); File(this, "0001.webp").writeText("uno") }
        File(shared, "Descargas/Kavita/Berserk/Capítulo 3.part").run { mkdirs(); File(this, "0001.webp").writeText("a medias") }
        mover().start()
        assertEquals(File(shared, "Descargas/Kavita/Berserk/Capítulo 1").path, path(one))
        assertNull(path(two))
        assertNull(path(half))
    }

    @Test fun `al abrir la app se borran las copias de antes que se quedaron al lado, y no lo importado`() = runBlocking {
        val now = System.currentTimeMillis()
        val day = 24 * 60 * 60_000L
        fun pages(path: String, at: Long) = File(shared, path).apply { mkdirs(); File(this, "0001.jpg").writeText("x"); assertTrue(setLastModified(at)) }
        val current = pages("Descargas/Kavita/Berserk/Capítulo 1 - El espadachín", now)
        val before = pages("Descargas/Kavita/Berserk/Cap. 1", now - 10 * day)
        chapter(series("Berserk", "1"), "2", current.name, current, since = now - day)
        val mine = pages("Mis mangas/Berserk/Cap. 1 (en color)", now - 10 * day)
        chapter(series("Berserk", "3"), "4", "Cap. 1", pages("Mis mangas/Berserk/Cap. 1", now), since = now - day, source = LocalLibrary.SOURCE_ID)

        mover().start()
        assertEquals(listOf(true, false, true), listOf(current, before, mine).map { it.exists() })
    }

    @Test fun `borrar un capítulo quita las carpetas vacías, pero no lo que haya puesto el usuario`() = runBlocking {
        val chapter = File(shared, "Descargas/Kavita/Berserk/Capítulo 1").apply { mkdirs(); File(this, "0001.webp").writeText("uno") }
        files.delete(chapter)
        assertFalse(File(shared, "Descargas/Kavita").exists())
        assertTrue(File(shared, "Descargas").exists())
        chapter.mkdirs()
        val mine = File(shared, "Descargas/Kavita/Berserk/notas.txt").apply { writeText("mías") }
        files.delete(chapter)
        assertTrue(mine.exists())
    }
}
