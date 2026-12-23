package dev.hondana.app.ui.series

import android.app.Application
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.data.HondanaFolder
import dev.hondana.app.data.PlainCipher
import dev.hondana.app.data.SecretCipher
import dev.hondana.app.data.ServerSettings
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.di.appModule
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.tracker.anilist.AniListTokenStore
import java.io.File
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext.get
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SeriesViewModelTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val answer = CountDownLatch(1)
    private val scope = MainScope()

    @Before fun setUp() {
        startKoin {
            allowOverride(true)
            androidContext(context)
            modules(
                appModule,
                module {
                    single<SecretCipher> { PlainCipher() }
                    single { HondanaFolder(File(context.filesDir, "Hondana"), File(context.filesDir, "privada")) { true } }
                    single { OkHttpClient.Builder().addInterceptor { answer.await(20, TimeUnit.SECONDS); throw UnknownHostException("sin red en las pruebas") }.build() }
                    single<HondanaDatabase> { Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build() }
                    single<AniListTokenStore> {
                        object : AniListTokenStore {
                            override suspend fun load() = "sesión"
                            override suspend fun save(token: String?) = Unit
                        }
                    }
                },
            )
        }
    }

    @After fun tearDown() {
        answer.countDown()
        scope.cancel()
        runBlocking { get().get<SettingsRepository>().save(ServerSettings()) }
        stopKoin()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            assertTrue("no llegó: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test fun `el seguimiento sale sin esperar a que conteste el servidor`() {
        val id = runBlocking {
            get().get<SettingsRepository>().save(ServerSettings(kavitaUrl = "https://kavita.ejemplo.com", kavitaApiKey = "clave"))
            get().get<HondanaDatabase>().seriesDao().insert(SeriesEntity(sourceId = "kavita", remoteId = "1/1", title = "Serie", kind = MediaKind.MANGA, coverUrl = null))
        }
        val vm = get().get<SeriesViewModel> { parametersOf(id) }
        vm.state.launchIn(scope)

        waitFor("el seguimiento") { vm.track.value.loggedIn }
        assertEquals(listOf("anilist"), vm.track.value.available.map { it.first })
        assertTrue("el servidor aún no ha contestado", vm.state.value.refreshing)

        answer.countDown()
        waitFor("el final de la actualización") { !vm.state.value.refreshing }
        assertEquals("Sin conexión: se muestran los datos guardados", vm.state.value.error)
    }
}
