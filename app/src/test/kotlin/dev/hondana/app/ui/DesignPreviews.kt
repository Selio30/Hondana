package dev.hondana.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.view.View.MeasureSpec
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.PlainCipher
import dev.hondana.app.data.SecretCipher
import dev.hondana.app.data.ServerSettings
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.ThemeMode
import dev.hondana.app.di.appModule
import dev.hondana.app.ui.series.SeriesScreen
import dev.hondana.app.ui.series.SeriesViewModel
import dev.hondana.app.ui.series.TrackDetails
import dev.hondana.app.ui.settings.SettingsScreen
import dev.hondana.app.ui.theme.HondanaTheme
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.tracker.anilist.AniListTokenStore
import dev.hondana.tracker.mal.MalTokenStore
import dev.hondana.tracker.mal.MalTokens
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext.get
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Dibuja las pantallas con datos inventados en `app/build/previews`, para ver cómo quedan sin el móvil. No comprueba
 * nada, así que solo se ejecuta con la variable de entorno `HONDANA_PREVIEWS=1`. Las que cargan
 * datos después de abrirse (la ficha) hay que lanzarlas de una en una: tras la primera, Compose deja de recomponer.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "es-rES-w400dp-h869dp-night-xhdpi")
class DesignPreviews {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val series = 1L

    @Before fun setUp() {
        assumeTrue("solo con HONDANA_PREVIEWS=1", System.getenv("HONDANA_PREVIEWS") == "1")
        startKoin {
            allowOverride(true)
            androidContext(context)
            modules(
                appModule,
                module {
                    single<SecretCipher> { PlainCipher() }
                    single { OkHttpClient.Builder().addInterceptor { throw IOException("sin red en las pruebas") }.build() }
                    single<HondanaDatabase> { Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build() }
                    single<MalTokenStore> {
                        object : MalTokenStore {
                            override suspend fun load() = MalTokens("a", "b", Long.MAX_VALUE)
                            override suspend fun save(tokens: MalTokens?) = Unit
                        }
                    }
                    single<AniListTokenStore> {
                        object : AniListTokenStore {
                            override suspend fun load() = "a"
                            override suspend fun save(token: String?) = Unit
                        }
                    }
                },
            )
        }
        runBlocking {
            get().get<SettingsRepository>().save(
                ServerSettings(kavitaUrl = "https://kavita.ejemplo.com", kavitaApiKey = "clave", suwayomiUrl = "https://suwayomi.ejemplo.com", suwayomiUser = "yo", suwayomiPassword = "x", finderUrl = "https://buscador.ejemplo.com", finderUser = "yo", finderPassword = "x"),
            )
            val db = get().get<HondanaDatabase>()
            db.seriesDao().insert(
                SeriesEntity(
                    id = series, sourceId = "local", remoteId = "1", title = "Berserk", kind = MediaKind.MANGA, coverUrl = cover(), authors = "Kentaro Miura",
                    genres = "Acción, Fantasía, Drama", summary = "Guts, un guerrero marcado, busca venganza en un mundo de demonios.",
                ),
            )
            db.chapterDao().insertAll(
                (1..380).map {
                    ChapterEntity(seriesId = series, sourceId = "local", remoteId = "$it", title = "Capítulo $it", number = it.toFloat(), volume = null, pageCount = 20, isRead = it <= 364, lastPageRead = 0)
                },
            )
            val synced = System.currentTimeMillis() - 5 * 60_000
            db.trackLinkDao().upsert(TrackLinkEntity(series, "mal", 2, "READING", 364, 41, 9, synced, "Berserk", null, null))
            db.trackLinkDao().upsert(TrackLinkEntity(series, "anilist", 30002, "READING", 364, 41, 0, synced, "Berserk", null, null))
        }
    }

    @After fun tearDown() = stopKoin()

    private fun cover(): String {
        val file = File(context.cacheDir, "portada.png")
        Bitmap.createBitmap(300, 450, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 300f, 450f, Color.rgb(120, 25, 35), Color.rgb(25, 20, 45), Shader.TileMode.CLAMP) })
            file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return file.toURI().toString()
    }

    /** [ready]: ya han llegado los datos que se quieren ver. */
    private fun shoot(name: String, height: Int = 869, ready: () -> Boolean = { true }, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("+h${height}dp")
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent { HondanaTheme(AppPrefs(themeMode = ThemeMode.DARK)) { Surface { content() } } }
        fun frames(count: Int) = repeat(count) {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            Thread.sleep(25)
        }
        repeat(20) { if (!ready()) frames(10) }
        frames(30)
        val view = activity.window.decorView
        view.measure(MeasureSpec.makeMeasureSpec(view.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(view.height, MeasureSpec.EXACTLY))
        view.layout(0, 0, view.width, view.height)
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        File("build/previews").apply { mkdirs() }.resolve("$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        controller.pause().stop().destroy()
    }

    @Test fun ajustes() = shoot("ajustes") { SettingsScreen(onBack = {}, onLinkLibrary = {}) }

    @Test fun servidores() = shoot("servidores", height = 1500) { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "SERVERS") }

    @Test fun biblioteca() = shoot("biblioteca", height = 1100) { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "LIBRARY") }

    @Test fun apariencia() = shoot("apariencia") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "APPEARANCE") }

    @Test fun ficha() {
        val vm = get().get<SeriesViewModel> { parametersOf(series) }
        shoot("ficha", ready = { vm.state.value.series != null && vm.links.value.isNotEmpty() }) {
            SeriesScreen(seriesId = series, onBack = {}, onRead = { _, _ -> }, onGenreClick = {}, vm = vm)
        }
    }

    @Test fun lector() = shoot("lector") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "READER") }

    @Test fun descargas() = shoot("descargas") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "DOWNLOADS") }

    @Test fun datos() = shoot("datos") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "DATA") }

    @Test fun acerca() = shoot("acerca") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "ABOUT") }

    @Test fun mas() = shoot("mas") { MoreScreen(onDownloads = {}, onQuotes = {}, onStats = {}, onSettings = {}, update = null, onUpdate = {}) }

    @Test fun seguimiento() {
        val vm = get().get<SeriesViewModel> { parametersOf(series) }
        shoot("seguimiento", ready = { vm.links.value.isNotEmpty() }) {
            val links by vm.links.collectAsState()
            val ui by vm.track.collectAsState()
            links["mal"]?.let { TrackDetails(it, "MyAnimeList", latestChapter = 380, ui = ui, vm = vm, onUnlinked = {}) }
        }
    }
}
