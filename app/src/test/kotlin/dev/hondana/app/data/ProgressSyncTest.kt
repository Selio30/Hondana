package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.tracker.api.TrackStatus
import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ProgressSyncTest {

    @get:Rule val app = TestApp()

    private val sync by lazy { app.get<ProgressSync>() }
    private val progress by lazy { app.get<ProgressRepository>() }

    private fun series(chapters: Int = 3): SeriesEntity =
        app.add(FakeKavita.Series(1, "Berserk", (1..chapters).map { FakeKavita.Chapter(it, number = it.toFloat()) })).single()

    private fun read(chapter: ChapterEntity, pages: Int = 20) = runBlocking { progress.save(chapter, pages, completed = pages == 20) }

    private fun queued() = runBlocking { app.db.syncQueueDao().pending(1_000).map { it.target } }

    @Test fun `un capítulo que el servidor rechaza no impide enviar los demás`() = runBlocking {
        val chapters = app.chapters(series(chapters = 61))
        chapters.forEach { read(it) }
        app.kavita.status = { path, _ -> if (path == "Reader/progress" && app.kavita.requests.count { it == path } <= 60) 400 else 200 }
        assertFalse("queda algo por enviar", sync.send())
        assertEquals(listOf(61 to 20), app.kavita.sent.toList())
        assertEquals(60, queued().size)

        app.kavita.status = { _, _ -> 200 }
        assertTrue(sync.send())
        assertEquals(emptyList<String>(), queued())
    }

    @Test fun `lo que el servidor lleva días rechazando se deja de intentar`() = runBlocking {
        read(app.chapters(series()).first())
        app.kavita.status = { path, _ -> if (path == "Reader/progress") 400 else 200 }
        repeat(6) { sync.send() }
        assertEquals("aún puede ser cosa de un momento", 1, queued().size)
        val later = ProgressSync(app.db, app.get(), app.get()) { System.currentTimeMillis() + 4 * 24 * 60 * 60_000L }
        later.send()
        assertEquals(0, queued().size)
        assertTrue(sync.send())
    }

    @Test fun `con el servidor apagado no se prueba capítulo a capítulo ni se pierde nada`() = runBlocking {
        app.chapters(series(chapters = 30)).forEach { read(it) }
        app.kavita.requests.clear()
        app.kavita.status = { _, _ -> 502 }
        assertFalse(sync.send())
        assertEquals("con un intento basta", 1, app.kavita.requests.count { it == "Reader/progress" })
        assertEquals(30, queued().size)
    }

    @Test fun `si quien falla es el servidor, lo leído espera los días que haga falta`() = runBlocking {
        read(app.chapters(series()).first())
        val later = ProgressSync(app.db, app.get(), app.get()) { System.currentTimeMillis() + 4 * 24 * 60 * 60_000L }
        // Con el certificado caducado; y apagado detrás de Cloudflare, que contesta 530.
        for (answer in listOf<() -> Int>({ throw SSLHandshakeException("certificate expired") }, { 530 })) {
            app.kavita.status = { _, _ -> answer() }
            repeat(6) { sync.send() }
            later.send()
            assertEquals(1, queued().size)
        }
        app.kavita.status = { _, _ -> 200 }
        assertTrue(sync.send())
        assertEquals(listOf(1 to 20), app.kavita.sent.toList())
    }

    @Test fun `lo desmarcado no vuelve a salir leído si se envía mientras contesta el servidor`() = runBlocking {
        val series = app.add(FakeKavita.Series(1, "Berserk", listOf(FakeKavita.Chapter(1, number = 1f, read = 20)))).single()
        app.get<SeriesRepository>().setRead(app.chapters(series), false)
        Thread.sleep(10) // se desmarcó antes de preguntar
        app.kavita.before = { path -> if (path == "Series/volumes") { app.kavita.before = { }; runBlocking { sync.send() } } }
        app.get<SeriesRepository>().refresh(series.id)
        assertEquals("ya se ha enviado", emptyList<String>(), queued())
        assertFalse(app.chapters(series).single().isRead)
    }

    @Test fun `con el servidor quitado de Ajustes lo leído espera a que vuelva`() = runBlocking {
        val series = series()
        read(app.chapters(series).first())
        app.settings.save(ServerSettings())
        app.waitFor("los ajustes") { runBlocking { app.get<SourceManager>().awaitSources().isEmpty() } }
        assertTrue("no es un fallo: no hay nada que reintentar", sync.send())
        assertEquals(1, queued().size)
    }

    @Test fun `lo terminado sin sesión se envía al volver a entrar`() = runBlocking {
        val series = series()
        app.mal.list(7)
        app.aniList.list(9)
        app.mal.loggedIn = true
        app.aniList.loggedIn = true
        app.get<TrackRepository>().run { link("mal", series.id, 7); link("anilist", series.id, 9) }

        app.mal.loggedIn = false // ha caducado
        read(app.chapters(series).first())
        assertTrue(sync.send())
        assertEquals("AniList no espera a MyAnimeList", 1 to 0, app.aniList.entries[9]!!.chaptersRead to app.mal.entries[7]!!.chaptersRead)
        assertEquals(listOf("mal"), queued())

        app.mal.loggedIn = true
        assertTrue(sync.send())
        assertEquals(1, app.mal.entries[7]!!.chaptersRead)
        assertEquals(emptyList<String>(), queued())
    }

    @Test fun `solo se avisa a los servicios en los que está la serie`() = runBlocking {
        val series = series()
        app.mal.list(7)
        app.get<TrackRepository>().link("mal", series.id, 7)
        read(app.chapters(series).first())
        assertEquals(setOf("server", "mal"), queued().toSet())
        app.get<TrackRepository>().unlink("mal", series.id)
        app.mal.broken = IOException("no se debería llamar")
        assertTrue(sync.send())
        assertEquals(emptyList<String>(), queued())
    }

    @Test fun `al abrir la app se retoma lo pendiente`() = runBlocking {
        val chapters = app.chapters(series())
        progress.resume()
        assertEquals("no hay nada que enviar", 0, app.syncs)
        read(chapters.first())
        app.syncs = 0
        progress.resume()
        assertEquals(1, app.syncs)
    }

    @Test fun `una relectura en AniList no se toca`() = runBlocking {
        val series = series()
        app.aniList.loggedIn = true
        app.aniList.entries[9] = dev.hondana.tracker.api.TrackEntry(9, "Berserk", TrackStatus.READING, 0, 0, 0, null, null, rereading = true)
        app.get<TrackRepository>().link("anilist", series.id, 9)
        read(app.chapters(series)[2])
        assertTrue(sync.send())
        assertEquals(0, app.aniList.entries[9]!!.chaptersRead)
    }
}
