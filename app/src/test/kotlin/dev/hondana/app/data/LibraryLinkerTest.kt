package dev.hondana.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.data.LinkProposal.Match
import dev.hondana.app.data.TrackRepository.Companion.ANILIST
import dev.hondana.app.data.TrackRepository.Companion.MAL
import dev.hondana.app.data.TrackRepository.Companion.MANGAUPDATES
import dev.hondana.app.ui.link.LinkLibraryViewModel
import dev.hondana.app.ui.link.LinkStep
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.tracker.anilist.CatalogEntry
import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.Tracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class LibraryLinkerTest {

    private class FakeTracker(override val id: String, var session: Boolean = true) : Tracker {
        override val name = id
        val sent = mutableListOf<TrackEntry>()
        var broken = setOf<Long>()
        override suspend fun isLoggedIn() = session
        override suspend fun search(query: String): List<TrackSearchResult> = error("se busca en el catálogo")
        override suspend fun getEntry(remoteId: Long): TrackEntry {
            if (remoteId in broken) throw IOException("fallo")
            return TrackEntry(remoteId, "#$remoteId", TrackStatus.NOT_IN_LIST, 0, 0, 0, null, null)
        }

        override suspend fun update(entry: TrackEntry, force: Boolean) = entry.also { sent += it }
        override suspend fun logout() = Unit
    }

    private val mal = FakeTracker(MAL)
    private val aniList = FakeTracker(ANILIST)
    private val catalog = FakeCatalog(
        listOf(
            entry(30002, 2, "Berserk"),
            entry(85470, 70261, "Mushoku Tensei: Isekai Ittara Honki Dasu"),
            entry(85564, 73833, "Mushoku Tensei: Isekai Ittara Honki Dasu", novel = true),
            entry(118586, 126287, "Sousou no Frieren", "Frieren: Beyond Journey’s End"),
        ),
    )
    private lateinit var db: HondanaDatabase
    private lateinit var tracks: TrackRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HondanaDatabase::class.java).allowMainThreadQueries().build()
        tracks = TrackRepository(db, listOf(mal, aniList))
    }

    @After fun tearDown() = db.close()

    private fun entry(aniList: Long, mal: Long?, title: String, other: String? = null, novel: Boolean = false) =
        CatalogEntry(aniList, mal, title, listOfNotNull(other), novel, null, null)

    private suspend fun add(title: String, links: String = "", novel: Boolean = false, opened: Boolean = true) = db.seriesDao().insert(
        SeriesEntity(
            sourceId = "kavita", remoteId = title, title = title, coverUrl = null, inLibrary = true,
            kind = if (novel) MediaKind.LIGHT_NOVEL else MediaKind.MANGA,
            externalLinks = links, detailsSyncedAtEpochMs = if (opened) 1 else null,
        ),
    )

    private fun linker(load: suspend (Long) -> Unit = { error("ya estaba cargada") }) = LibraryLinker(db, tracks, catalog, load)

    @Test fun `un enlace del servidor basta para los dos trackers`() = runTest {
        add("Berserk", "https://anilist.co/manga/30002/Berserk/")
        val found = linker().propose().single()
        assertEquals(Match.EXACT, found.match)
        assertEquals(mapOf(MAL to 2L, ANILIST to 30002L), found.ids)
        assertEquals(emptyList<String>(), catalog.searched)
    }

    @Test fun `solo propone los trackers con sesión y que falten`() = runTest {
        val berserk = add("Berserk")
        tracks.link(MAL, berserk, 2)
        assertEquals(mapOf(ANILIST to 30002L), linker().propose().single().ids)
        aniList.session = false
        assertEquals(emptyList<LinkProposal>(), linker().propose())
    }

    @Test fun `sin enlace busca el título y no confunde la novela con el manga`() = runTest {
        add("Mushoku Tensei - Isekai Ittara Honki Dasu", novel = true)
        val found = linker().propose().single()
        assertEquals(Match.SAME_TITLE, found.match)
        assertEquals(85564L, found.ids[ANILIST])
    }

    @Test fun `reconoce el título en otro idioma y deja por confirmar lo que solo se parece`() = runTest {
        add("Frieren - Beyond Journey's End")
        add("Berserk of Gluttony")
        add("Una que no existe")
        assertEquals(listOf(Match.SIMILAR, Match.SAME_TITLE, Match.NONE), linker().propose().map { it.match })
    }

    @Test fun `un enlace a la novela en un manga lo decide el usuario`() = runTest {
        add("Mushoku Tensei", "https://myanimelist.net/manga/73833")
        assertEquals(Match.SIMILAR, linker().propose().single().match)
    }

    @Test fun `carga antes las que nunca se han abierto y envía lo que ya se había leído`() = runTest {
        add("Berserk", opened = false)
        val linker = linker { id ->
            val series = db.seriesDao().get(id)!!
            db.seriesDao().update(series.copy(externalLinks = "https://myanimelist.net/manga/2/Berserk", detailsSyncedAtEpochMs = 1))
            db.chapterDao().insertAll(
                listOf(ChapterEntity(seriesId = id, sourceId = "kavita", remoteId = "c12", title = "Capítulo 12", number = 12f, volume = null, pageCount = 20, isRead = true, lastPageRead = 20)),
            )
        }
        val proposals = linker.propose()
        assertEquals(Match.EXACT, proposals.single().match)
        assertTrue("proponer no toca las listas", mal.sent.isEmpty() && aniList.sent.isEmpty())

        assertEquals(LinkReport(1), linker.link(proposals))
        assertEquals(listOf(12, 12), (mal.sent + aniList.sent).map { it.chaptersRead })
        assertEquals(emptyList<LinkProposal>(), linker.propose())
    }

    /** Un MangaUpdates en el que el 1 es un manga y el 2, una novela. */
    private class FakeMangaUpdates(private val tracker: FakeTracker = FakeTracker(MANGAUPDATES)) : Tracker by tracker {
        val sent get() = tracker.sent
        override suspend fun find(remoteId: Long) = TrackSearchResult(remoteId, "#$remoteId", if (remoteId == 2L) "novel" else "manga", null, null, null, null)
    }

    @Test fun `MangaUpdates sale del enlace del servidor, y el del manga no vale para la novela`() = runTest {
        val mu = FakeMangaUpdates()
        tracks = TrackRepository(db, listOf(mal, aniList, mu))
        add("Berserk", "https://anilist.co/manga/30002\nhttps://www.mangaupdates.com/series/1/berserk")
        add("Una que no existe", "https://www.mangaupdates.com/series/1/x")
        add("Otra que no existe", "https://www.mangaupdates.com/series/1/x", novel = true)
        add("Otra novela que no existe", "https://www.mangaupdates.com/series/2/x", novel = true)
        val found = linker().propose().associateBy { it.series.title }
        assertEquals(mapOf(MAL to 2L, ANILIST to 30002L, MANGAUPDATES to 1L), found.getValue("Berserk").ids)
        assertEquals(Match.EXACT to mapOf(MANGAUPDATES to 1L), found.getValue("Una que no existe").run { match to ids })
        assertEquals(Match.NONE, found.getValue("Otra que no existe").match)
        assertEquals(mapOf(MANGAUPDATES to 2L), found.getValue("Otra novela que no existe").ids)
    }

    @Test fun `si una falla sigue con las demás y dice cuál`() = runTest {
        add("Berserk", "https://anilist.co/manga/30002")
        add("Sousou no Frieren", "https://anilist.co/manga/118586")
        mal.broken = setOf(2L)
        val linker = linker()
        assertEquals(LinkReport(1, listOf("Berserk"), reason = "fallo"), linker.link(linker.propose()))
        assertEquals("queda pendiente solo lo que falló", mapOf(MAL to 2L), linker.propose().single().ids)
    }

    @Test fun `solo van marcadas las seguras y se vincula lo que se elija`() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            runBlocking {
                val berserk = add("Berserk", "https://anilist.co/manga/30002")
                val frieren = add("Sousou no Frieren")
                val vm = LinkLibraryViewModel(linker())
                vm.search()
                val review = vm.state.first { it.step is LinkStep.Review }.step as LinkStep.Review
                assertEquals(setOf(berserk), review.selected)
                vm.toggle(berserk)
                vm.toggleAll(setOf(frieren))
                vm.link()
                val done = vm.state.first { it.step is LinkStep.Done }.step as LinkStep.Done
                assertEquals(LinkReport(1), done.report)
                assertEquals(setOf(frieren), db.trackLinkDao().all().map { it.seriesId }.toSet())
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
