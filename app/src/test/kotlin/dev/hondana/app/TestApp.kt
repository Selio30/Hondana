package dev.hondana.app

import android.app.Application
import android.os.Looper
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.hondana.app.data.CoverLoader
import dev.hondana.app.data.HondanaFolder
import dev.hondana.app.data.LibraryRepository
import dev.hondana.app.data.PlainCipher
import dev.hondana.app.data.SecretCipher
import dev.hondana.app.data.SeriesRepository
import dev.hondana.app.data.ServerSettings
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SyncScheduler
import dev.hondana.app.data.TrackRepository
import dev.hondana.app.data.VolumeCovers
import dev.hondana.app.data.settingsStore
import dev.hondana.app.di.appModule
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.Tracker
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.Module
import org.koin.dsl.module
import org.robolectric.Shadows.shadowOf

/**
 * La app con sus piezas de verdad, para probar flujos enteros: la base de datos va en memoria, contesta un Kavita de pega
 * y MyAnimeList y AniList son dos listas que se pueden mirar.
 */
class TestApp(private val more: Module = module { }) : ExternalResource() {

    val context: Application by lazy { ApplicationProvider.getApplicationContext() }
    val kavita = FakeKavita()
    val mal = FakeTracker("mal")
    val aniList = FakeTracker("anilist")

    /** Las portadas que ya están en el móvil. Con el servidor sin red no llega ninguna más. */
    val images: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val coverWork = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Veces que se ha pedido enviar el progreso. Aquí no lo envía nadie: ver [dev.hondana.app.data.ProgressSync]. */
    @Volatile var syncs = 0

    val db: HondanaDatabase get() = get()
    val settings: SettingsRepository get() = get()

    override fun before() {
        stopKoin() // si la prueba anterior no llegó a empezar, se quedó sin cerrar
        startKoin {
            allowOverride(true)
            androidContext(context)
            modules(
                appModule,
                module {
                    single<SecretCipher> { PlainCipher() }
                    single { HondanaFolder(File(context.filesDir, "Hondana"), File(context.filesDir, "privada")) { true } }
                    single { OkHttpClient.Builder().addInterceptor(kavita).build() }
                    single<HondanaDatabase> { Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build() }
                    single { TrackRepository(get(), listOf(mal, aniList), get()) }
                    single<SyncScheduler> { SyncScheduler { syncs++ } }
                    single { CoverLoader { url -> url in images || !kavita.offline && images.add(url) } }
                    single { VolumeCovers(get(), get(), get(), coverWork) }
                },
                more,
            )
        }
        // Los ajustes son un único archivo por proceso: cada prueba parte de los de fábrica.
        run {
            clearSettings()
            settings.save(ServerSettings(kavitaUrl = FakeKavita.URL, kavitaApiKey = "clave"))
        }
    }

    /** En Windows el antivirus puede tener abierto el archivo justo cuando hay que cambiarlo de nombre: se vuelve a probar. */
    private suspend fun clearSettings() {
        repeat(5) {
            if (runCatching { context.settingsStore.edit { it.clear() } }.isSuccess) return
            delay(100)
        }
        context.settingsStore.edit { it.clear() }
    }

    override fun after() {
        run { clearSettings() }
        get<CoroutineScope>().cancel()
        coverWork.cancel()
        stopKoin()
    }

    /**
     * Ejecuta algo que espera, sin parar el hilo principal: con runBlocking se quedaría colgado si lo que se espera depende de algo
     * que tiene que pasar en él.
     */
    fun <T> run(block: suspend () -> T): T {
        val work = CoroutineScope(Dispatchers.IO).async { block() }
        waitFor("el trabajo") { work.isCompleted }
        return runBlocking { work.await() }
    }

    inline fun <reified T : Any> get(): T = GlobalContext.get().get()

    /** Añade series al servidor y las trae al móvil, con sus capítulos. */
    fun add(vararg series: FakeKavita.Series): List<SeriesEntity> = run {
        series.forEach { kavita.series[it.id] = it }
        get<LibraryRepository>().refresh()
        series.map { one ->
            val local = db.seriesDao().all().first { it.remoteId == one.remoteId }
            get<SeriesRepository>().refresh(local.id)
            db.seriesDao().get(local.id)!!
        }
    }

    /** Espera a que lleguen las portadas que se hayan pedido. */
    fun awaitCovers() = run { coverWork.coroutineContext.job.children.forEach { it.join() } }

    fun chapters(series: SeriesEntity): List<ChapterEntity> = run { db.chapterDao().forSeries(series.id) }

    /** Como si la ficha se hubiera mirado por última vez hace días. */
    fun forgetSync(series: SeriesEntity) = run { db.seriesDao().update(db.seriesDao().get(series.id)!!.copy(detailsSyncedAtEpochMs = 0)) }

    /** Deja pasar el tiempo en el hilo principal: retardos, animaciones… */
    fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    /** Deja pasar [ms] y termina lo que haya quedado a medias: la base de datos contesta en otro hilo. */
    fun settle(ms: Long = 2_000) {
        advance(ms)
        repeat(20) { Thread.sleep(8); shadowOf(Looper.getMainLooper()).idle() }
    }

    /** Espera, sin adelantar el reloj de la app, a que se cumpla la condición. */
    fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            assertTrue("no llegó: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** Un servicio de seguimiento de pega. */
    class FakeTracker(override val id: String) : Tracker {
        override val name = if (id == "mal") "MyAnimeList" else "AniList"
        @Volatile var loggedIn = false
        @Volatile var broken: IOException? = null
        val entries = java.util.concurrent.ConcurrentHashMap<Long, TrackEntry>()
        @Volatile var results: suspend (String) -> List<TrackSearchResult> = { emptyList() }

        fun list(remoteId: Long, chapters: Int = 0, volumes: Int = 0, status: TrackStatus = TrackStatus.READING, total: Int? = null) {
            entries[remoteId] = TrackEntry(remoteId, "Obra $remoteId", status, chapters, volumes, 0, total, null)
        }

        override suspend fun isLoggedIn() = loggedIn
        override suspend fun search(query: String): List<TrackSearchResult> = results(query)
        override suspend fun getEntry(remoteId: Long): TrackEntry? = broken?.let { throw it } ?: entries[remoteId]
        override suspend fun update(entry: TrackEntry, force: Boolean): TrackEntry {
            broken?.let { throw it }
            return entry.also { entries[it.remoteId] = it }
        }
        override suspend fun logout() { loggedIn = false }
    }
}
