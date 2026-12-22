package dev.hondana.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.tracker.anilist.CatalogEntry
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class SharedTextTest {

    private lateinit var db: HondanaDatabase
    private lateinit var shared: SharedText

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HondanaDatabase::class.java).allowMainThreadQueries().build()
        shared = SharedText(
            db,
            FakeCatalog(
                listOf(
                    CatalogEntry(118586, 126287, "Sousou no Frieren", listOf("Frieren: Beyond Journey’s End"), isNovel = false, year = 2020, coverUrl = null),
                    CatalogEntry(85564, 70259, "Mushoku Tensei", emptyList(), isNovel = true, year = 2012, coverUrl = null),
                ),
            ),
        )
    }

    @After fun tearDown() = db.close()

    private suspend fun add(title: String, kind: MediaKind = MediaKind.MANGA) =
        db.seriesDao().insert(SeriesEntity(sourceId = "kavita", remoteId = title, title = title, kind = kind, coverUrl = null))

    @Test fun `un enlace de MyAnimeList o AniList da el título exacto y se busca sin preguntar`() = runTest {
        assertEquals(Shared.Find("Sousou no Frieren", sure = true), shared.resolve("https://myanimelist.net/manga/126287/Sousou_no_Frieren"))
        assertEquals(Shared.Find("Mushoku Tensei", novel = true, sure = true), shared.resolve("Mira esta: https://anilist.co/manga/85564/x/"))
    }

    @Test fun `si ya está en la biblioteca abre su ficha`() = runTest {
        val frieren = add("Frieren - Beyond Journey's End")
        assertEquals(Shared.InLibrary(frieren), shared.resolve("https://anilist.co/manga/118586"))
        val berserk = add("Berserk")
        assertEquals(Shared.InLibrary(berserk), shared.resolve("BERSERK"))
    }

    @Test fun `la reconoce por su vínculo aunque se llame de otra forma`() = runTest {
        val id = add("El fin del viaje")
        db.trackLinkDao().upsert(TrackLinkEntity(id, TrackRepository.MAL, 126287, "READING", 0, 0, 0, 0))
        assertEquals(Shared.InLibrary(id), shared.resolve("https://anilist.co/manga/118586"))
    }

    @Test fun `un manga no se confunde con la novela del mismo título`() = runTest {
        add("Mushoku Tensei", MediaKind.MANGA)
        assertEquals(Shared.Find("Mushoku Tensei", novel = true, sure = true), shared.resolve("https://anilist.co/manga/85564"))
    }

    @Test fun `del título de una página quita lo que habla de la web`() {
        assertEquals("Berserk", SharedText.guessTitle("https://ejemplo.com/a", "Berserk | Manga - Leer online gratis"))
        assertEquals("Sousou no Frieren", SharedText.guessTitle("https://mangadex.org/title/x", "Sousou no Frieren - MangaDex"))
        assertEquals("Re:Zero - Empezar de cero en otro mundo", SharedText.guessTitle("Re:Zero - Empezar de cero en otro mundo", null))
    }

    @Test fun `si solo hay un enlace lo saca de la dirección`() {
        assertEquals("sousou no frieren", SharedText.guessTitle("https://mangadex.org/title/b0b721ff-c388-4486-aa0f-c2b0bb321512/sousou-no-frieren", null))
        assertEquals("tower of god", SharedText.guessTitle("https://www.webtoons.com/es/fantasy/tower-of-god/list?title_no=95", null))
    }

    @Test fun `un mensaje de una red social sin texto no dice de qué obra es`() {
        assertEquals("", SharedText.guessTitle("https://x.com/alguien/status/18273645?s=46", null))
        assertEquals("Dandadan", SharedText.guessTitle("Dandadan https://x.com/alguien/status/18273645", null))
    }
}
