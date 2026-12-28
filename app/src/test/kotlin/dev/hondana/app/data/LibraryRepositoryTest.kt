package dev.hondana.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Cifrado de pega: Robolectric no tiene Android Keystore. */
internal class PlainCipher : SecretCipher {
    override fun encrypt(plain: String) = SecretCipher.PREFIX + plain
    override fun decrypt(stored: String) = stored.removePrefix(SecretCipher.PREFIX)
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class LibraryRepositoryTest {

    private lateinit var db: HondanaDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var repo: LibraryRepository

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build()
        settings = SettingsRepository(context, PlainCipher())
        repo = LibraryRepository(db, SourceManager(settings, OkHttpClient()), settings)
        // DataStore es un único archivo por proceso: cada test parte de los ajustes por defecto.
        kotlinx.coroutines.runBlocking {
            settings.saveLibrary(LibraryPrefs())
            settings.save(ServerSettings(kavitaUrl = "https://kavita.example.com", kavitaApiKey = "clave"))
        }
    }

    @After fun tearDown() {
        kotlinx.coroutines.runBlocking { settings.save(ServerSettings()) }
        db.close()
    }

    private fun s(source: String, remote: String, title: String) =
        SeriesEntity(sourceId = source, remoteId = remote, title = title, kind = MediaKind.MANGA, coverUrl = null)

    private suspend fun visibleTitles() =
        db.seriesDao().observeLibrary().first().map { "${it.series.sourceId}:${it.series.title}" }.sorted()

    private suspend fun seed() {
        db.seriesDao().syncSource(SourceManager.KAVITA_ID, listOf(s("kavita", "1", "Chainsaw Man"), s("kavita", "2", "Dandadan")))
        db.seriesDao().syncSource(
            SourceManager.SUWAYOMI_ID,
            listOf(s("suwayomi", "10", "Chainsaw Man"), s("suwayomi", "11", "Dan Da Dan"), s("suwayomi", "12", "Mashle")),
        )
    }

    @Test fun `por defecto solo se ve Kavita`() = runTest {
        seed()
        repo.applySourceVisibility()
        assertEquals(listOf("kavita:Chainsaw Man", "kavita:Dandadan"), visibleTitles())
    }

    @Test fun `sin Kavita se ve Suwayomi, aunque no se haya tocado el ajuste`() = runTest {
        settings.save(ServerSettings(suwayomiUrl = "https://suwayomi.example.com"))
        db.seriesDao().syncSource(SourceManager.SUWAYOMI_ID, listOf(s("suwayomi", "12", "Mashle")))
        repo.applySourceVisibility()
        assertEquals(listOf("suwayomi:Mashle"), visibleTitles())
    }

    @Test fun `solo lo que falta en Kavita`() = runTest {
        seed()
        settings.saveLibrary(settings.library.first().copy(suwayomi = SuwayomiVisibility.MISSING_IN_KAVITA))
        repo.applySourceVisibility()
        assertEquals(listOf("kavita:Chainsaw Man", "kavita:Dandadan", "suwayomi:Mashle"), visibleTitles())
    }

    @Test fun `mostrar todo no oculta nada`() = runTest {
        seed()
        settings.saveLibrary(settings.library.first().copy(suwayomi = SuwayomiVisibility.ALL))
        repo.applySourceVisibility()
        assertEquals(5, visibleTitles().size)
    }
}
