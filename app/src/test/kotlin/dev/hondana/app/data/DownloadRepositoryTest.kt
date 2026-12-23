package dev.hondana.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class DownloadRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = SettingsRepository(context, PlainCipher())
    private lateinit var db: HondanaDatabase
    private var starts = 0

    private val jobs = object : DownloadStarter {
        override suspend fun start() { starts++ }
        override fun stop() = Unit
    }

    /** Otro repositorio sobre los mismos datos: lo que queda si Android cierra la app y se vuelve a abrir. */
    private fun repository(download: suspend (Long) -> Unit = {}): Pair<DownloadRepository, DownloadRunner> {
        val runner = DownloadRunner(db.downloadQueueDao(), maxConcurrent = { 1 }, isPaused = { settings.downloadsPaused.first() }, retryDelayMs = 1) { id, _ -> download(id) }
        val http = OkHttpClient()
        val sources = SourceManager(settings, http)
        val files = ChapterDownloader(HondanaFolder(File(tmp.root, "Hondana"), File(tmp.root, "privada")) { true }, db, sources, BookRepository(context, http, sources), http)
        return DownloadRepository(db, settings, files, runner, jobs, DownloadNotices(context)) to runner
    }

    private suspend fun chapters(vararg numbers: Int, source: String = "kavita"): List<ChapterEntity> {
        val series = db.seriesDao().insert(SeriesEntity(sourceId = source, remoteId = "1", title = "Berserk", kind = MediaKind.MANGA, coverUrl = null))
        db.chapterDao().insertAll(
            numbers.map {
                ChapterEntity(
                    seriesId = series, sourceId = source, remoteId = "$it", title = "Capítulo $it", number = it.toFloat(), volume = null,
                    pageCount = 10, isRead = false, lastPageRead = 0,
                )
            },
        )
        return db.chapterDao().forSeries(series)
    }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build()
        runBlocking { settings.setDownloadsPaused(false) }
    }

    @After fun tearDown() = db.close()

    @Test fun `la cola y la pausa sobreviven a que se cierre la app`() = runBlocking {
        val all = chapters(1, 2, 3)
        repository().first.run { enqueue(all); setPaused(true) }

        val (reopened, _) = repository()
        assertEquals(true, reopened.paused.first())
        assertEquals(all.map { it.id }, reopened.observeQueue().first().map { it.chapter.id })
        val before = starts
        reopened.resume()
        assertEquals("en pausa no arranca sola", before, starts)
        reopened.setPaused(false)
        assertEquals(before + 1, starts)
    }

    @Test fun `al abrir la app sigue con lo que quedara pendiente`() = runBlocking {
        repository().first.resume()
        assertEquals("sin nada en la cola no arranca", 0, starts)
        repository().first.enqueue(chapters(1))
        starts = 0
        repository().first.resume()
        assertEquals(1, starts)
    }

    @Test fun `enseña lo que falló, por qué, y deja reintentarlo`() = runBlocking {
        val (one, two) = chapters(1, 2)
        var broken = true
        val (downloads, runner) = repository { if (broken && it == one.id) throw IOException("El capítulo no tiene páginas") }
        downloads.enqueue(listOf(one, two))
        runner.run()
        assertEquals(listOf(DownloadState.Failed("El capítulo no tiene páginas")), downloads.observeQueue().first().map { it.state })
        broken = false
        downloads.enqueue(listOf(one))
        assertEquals(mapOf(one.id to DownloadState.Queued), downloads.observeStates().first())
        runner.run()
        assertEquals(emptyMap<Long, DownloadState>(), downloads.observeStates().first())
    }

    @Test fun `no pone en cola lo repetido, lo ya descargado ni los archivos del móvil`() = runBlocking {
        val (downloads, _) = repository()
        val (one, two) = chapters(1, 2)
        db.chapterDao().setDownloadedPath(two.id, "/ya")
        downloads.enqueue(listOf(one, db.chapterDao().get(two.id)!!))
        downloads.enqueue(listOf(one))
        downloads.enqueue(chapters(1, source = LocalLibrary.SOURCE_ID))
        assertEquals(listOf(one.id), downloads.observeQueue().first().map { it.chapter.id })
    }

    @Test fun `cancelar todo vacía la cola y quita la pausa`() = runBlocking {
        val (downloads, _) = repository()
        downloads.enqueue(chapters(1, 2))
        downloads.setPaused(true)
        downloads.cancelAll()
        assertEquals(emptyList<QueueItem>(), downloads.observeQueue().first())
        assertFalse(downloads.paused.first())
    }

    @Test fun `una serie se puede bajar antes o dejar para el final`() = runBlocking {
        val (downloads, _) = repository()
        val berserk = chapters(1, 2)
        val frieren = chapters(3, 4, source = "suwayomi")
        downloads.enqueue(berserk + frieren)
        suspend fun order() = downloads.observeQueue().first().map { it.chapter.number.toInt() }

        downloads.move(frieren.map { it.id }, first = true)
        assertEquals(listOf(3, 4, 1, 2), order())
        downloads.move(listOf(berserk[1].id), first = true)
        assertEquals(listOf(2, 3, 4, 1), order())
        downloads.move(frieren.map { it.id }, first = false)
        assertEquals(listOf(2, 1, 3, 4), order())
        // Lo que se añade después sigue yendo al final.
        val more = chapters(5, source = "otro")
        downloads.enqueue(more)
        assertEquals(listOf(2, 1, 3, 4, 5), order())
    }
}
