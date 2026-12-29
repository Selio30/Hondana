package dev.hondana.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkManager
import coil3.EventListener
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled
import coil3.map.Mapper
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.NullRequestDataException
import coil3.request.SuccessResult
import coil3.request.allowHardware
import dev.hondana.app.R
import dev.hondana.app.data.VoicesState
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.BookTheme
import dev.hondana.app.data.ChapterPrefs
import dev.hondana.app.data.HondanaFolder
import dev.hondana.app.data.LibraryDisplay
import dev.hondana.app.data.LibraryExplore
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.app.data.PlainCipher
import dev.hondana.app.data.SecretCipher
import dev.hondana.app.data.ServerSettings
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.ThemeMode
import dev.hondana.app.data.TriFilter
import dev.hondana.app.di.appModule
import dev.hondana.app.ui.components.ForgetDialog
import dev.hondana.app.ui.downloads.DownloadsScreen
import dev.hondana.app.ui.feed.QuotesScreen
import dev.hondana.app.ui.library.LibraryOptionsSheet
import dev.hondana.app.ui.reader.BookBottomBar
import dev.hondana.app.ui.reader.BookTopBar
import dev.hondana.app.ui.reader.BookUi
import dev.hondana.app.ui.reader.FloatingSettingsPanel
import dev.hondana.app.ui.reader.NaturalActions
import dev.hondana.app.ui.reader.ReaderScreen
import dev.hondana.app.ui.reader.ReaderViewModel
import dev.hondana.app.ui.reader.SpeechVoice
import dev.hondana.app.ui.reader.VoiceSheet
import dev.hondana.app.ui.reader.naturalId
import dev.hondana.app.ui.reader.palette
import dev.hondana.app.ui.series.ChapterSettingsSheet
import dev.hondana.app.ui.series.ProgressDialog
import dev.hondana.app.ui.series.SeriesScreen
import dev.hondana.app.ui.series.SeriesViewModel
import dev.hondana.app.ui.series.OwnProgress
import dev.hondana.app.ui.series.OwnTrackDetails
import dev.hondana.app.ui.series.TrackDetails
import dev.hondana.app.ui.settings.LoginDialog
import dev.hondana.app.ui.settings.FolderIntro
import dev.hondana.app.ui.settings.SettingsScreen
import dev.hondana.app.ui.stats.StatsScreen
import dev.hondana.app.ui.theme.HondanaTheme
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.ReadingLogEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesVolumesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingStatus
import dev.hondana.tracker.anilist.AniListTokenStore
import dev.hondana.tracker.mal.MalTokenStore
import dev.hondana.tracker.mal.MalTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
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
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.util.Url
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okio.Path as OkioPath
import dev.hondana.core.model.PublicationStatus

/**
 * Dibuja las pantallas con datos inventados en `app/build/previews`, para ver cómo quedan sin el móvil. No comprueba
 * nada, así que solo se ejecuta con la variable de entorno `HONDANA_PREVIEWS=1`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "es-rES-w400dp-h869dp-night-xhdpi")
class DesignPreviews {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val series = 1L

    /** Portadas que aún se están cargando. */
    private val images = AtomicInteger()

    @Before fun setUp() {
        assumeTrue("solo con HONDANA_PREVIEWS=1", System.getenv("HONDANA_PREVIEWS") == "1")
        runCatching { WorkManager.initialize(context, Configuration.Builder().build()) } // en la app lo hace HondanaApp; aquí vale el de la primera prueba
        startKoin {
            allowOverride(true)
            androidContext(context)
            modules(
                appModule,
                module {
                    single<SecretCipher> { PlainCipher() }
                    single { HondanaFolder(File(context.filesDir, "Hondana"), File(context.filesDir, "privada")) { true } }
                    single {
                        // Un servidor que no contesta: mientras espera, no sale ningún aviso de conexión en las fotos.
                        OkHttpClient.Builder().addInterceptor { Thread.sleep(20_000); throw IOException("sin red en las pruebas") }.build()
                    }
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
            SingletonImageLoader.setUnsafe(
                ImageLoader.Builder(context).allowHardware(false).imageDecoderEnabled(false) // en el PC no hay imágenes de hardware ni ImageDecoder
                    .components { add(Mapper<String, OkioPath> { data, _ -> if (data.startsWith("file:")) File(URI(data)).toOkioPath() else null }) }
                    .eventListener(object : EventListener() {
                        override fun onStart(request: ImageRequest) { images.incrementAndGet() }
                        override fun onCancel(request: ImageRequest) { images.decrementAndGet() }
                        override fun onSuccess(request: ImageRequest, result: SuccessResult) { images.decrementAndGet() }
                        override fun onError(request: ImageRequest, result: ErrorResult) { if (result.throwable !is NullRequestDataException) images.decrementAndGet() }
                    }).build(),
            )
            get().get<SettingsRepository>().run { save(ServerSettings()); saveLibrary(LibraryPrefs()) } // los ajustes sobreviven de una prueba a otra
            seed(get().get<HondanaDatabase>())
        }
    }

    private fun configureServers() = runBlocking {
        get().get<SettingsRepository>().save(
            ServerSettings(kavitaUrl = "https://kavita.ejemplo.com", kavitaApiKey = "clave", suwayomiUrl = "https://suwayomi.ejemplo.com", suwayomiUser = "yo", suwayomiPassword = "x", finderUrl = "https://buscador.ejemplo.com", finderUser = "yo", finderPassword = "x", registryUrl = "http://192.168.1.50:8092", registryKey = "x"),
        )
    }

    private suspend fun seed(db: HondanaDatabase) {
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        SAMPLES.forEachIndexed { i, sample ->
            val id = i + 1L
            db.seriesDao().insert(
                SeriesEntity(
                    id = id, sourceId = if (i == 4) "local" else "kavita", remoteId = "1/$id", title = sample.title, authors = sample.author, coverUrl = cover(i, sample.title),
                    kind = if (sample.novel) MediaKind.LIGHT_NOVEL else MediaKind.MANGA, genres = "Aventura, Fantasía, Drama, Misterio", favorite = i == 1, adult = i == 3, status = if (i == 0) PublicationStatus.ONGOING else PublicationStatus.UNKNOWN,
                    summary = "Tras años de guerra, un viajero sin nombre recorre un mundo en ruinas en busca de la ciudad que nadie recuerda.",
                    lastReadAtEpochMs = if (sample.read > 0) now - (i * 7 + 1) * hour else null, detailsSyncedAtEpochMs = now, addedAtEpochMs = now - i * hour,
                ),
            )
            db.chapterDao().insertAll(
                (1..sample.total).map { n ->
                    ChapterEntity(
                        seriesId = id, sourceId = "kavita", remoteId = "$id-$n", title = if (sample.novel) "Volumen $n" else "Capítulo $n", number = n.toFloat(),
                        volume = if (sample.novel) n.toFloat() else null, pageCount = 20, isRead = n <= sample.read, lastPageRead = if (n == sample.read + 1) 8 else 0,
                        readAtEpochMs = if (n == sample.read) now - (i * 7 + 1) * hour else null, uploadedAtEpochMs = now - (sample.total - n) * 7 * 24 * hour,
                        fetchedAtEpochMs = if (n > sample.total - sample.new) now - (i * 9 + 2) * hour else null, downloadedPath = if (n in sample.read + 1..sample.read + 3) "/x" else null,
                    )
                },
            )
            val today = java.time.LocalDate.now().toEpochDay()
            repeat(14) { d -> if ((d * 7 + i * 5) % 4 != 0 && i < 6) db.readingLogDao().upsert(ReadingLogEntity(today - d, id, (300_000L + (d * 31 + i * 17) % 40 * 45_000L), 40 + d * 3)) }
        }
        val read = db.chapterDao().forSeries(2).first { it.isRead }
        listOf(
            Triple("highlight", "Nadie recuerda el nombre de la ciudad porque nadie volvió para contarlo.", 0xFFFFEB3B.toInt()),
            Triple("highlight", "La ceniza no pesa: lo que pesa es saber de qué era.", 0xFF80CBC4.toInt()),
            Triple("bookmark", "El puente roto", null),
        ).forEachIndexed { i, (kind, text, color) ->
            db.annotationDao().insert(AnnotationEntity(chapterId = read.id, kind = kind, locator = "{}", text = text, color = color, note = if (i == 0) "Comparar con el final" else null, createdAtEpochMs = now - i * hour))
        }
        val synced = now - 5 * 60_000
        db.trackLinkDao().upsert(TrackLinkEntity(series, "mal", 2, "READING", SAMPLES[0].read, 0, 9, synced, SAMPLES[0].title, null, null))
        db.trackLinkDao().upsert(TrackLinkEntity(series, "anilist", 30002, "READING", SAMPLES[0].read, 0, 0, synced, SAMPLES[0].title, null, null))
    }

    private class Sample(val title: String, val author: String, val read: Int, val total: Int, val new: Int = 0, val novel: Boolean = false)

    @After fun tearDown() = stopKoin()

    /** Portada inventada: un paisaje de colores con el título. */
    private fun cover(index: Int, title: String): String {
        val file = File(context.cacheDir, "portada$index.png")
        val (w, h) = 400f to 600f
        Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888).also { b ->
            val canvas = Canvas(b)
            val hue = index * 47f % 360
            fun color(s: Float, v: Float, shift: Float = 0f) = Color.HSVToColor(floatArrayOf((hue + shift) % 360, s, v))
            canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, color(0.75f, 0.28f), color(0.55f, 0.85f, 30f), Shader.TileMode.CLAMP) })
            canvas.drawCircle(w * (0.3f + index % 3 * 0.2f), h * 0.52f, 80f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color(0.18f, 0.98f, 40f) })
            for (layer in 0..2) {
                val path = Path().apply {
                    moveTo(0f, h)
                    for (x in 0..8) lineTo(w * x / 8, h * (0.62f + layer * 0.11f) + (if ((x + layer + index) % 2 == 0) -38f else 26f))
                    lineTo(w, h); close()
                }
                canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color(0.8f, 0.34f - layer * 0.1f) })
            }
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE; textSize = 46f; typeface = Typeface.DEFAULT_BOLD }
            title.split(' ').chunked(2).take(3).forEachIndexed { i, words -> canvas.drawText(words.joinToString(" "), 24f, 146f + i * 50f, text) }
            file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return file.toURI().toString()
    }

    /**
     * Los fotogramas se dan aquí a mano: con el reloj de la pantalla, Compose solo recompone en la primera prueba.
     * [ready]: ya han llegado los datos que se quieren ver. [tap]: tocar en el centro antes de la foto.
     */
    private fun shoot(name: String, height: Int = PhoneScreen.HEIGHT, dark: Boolean = true, ready: () -> Boolean = { true }, before: () -> Unit = {}, tap: Boolean = false, content: @Composable () -> Unit) {
        before()
        RuntimeEnvironment.setQualifiers("+h${height}dp")
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Main + clock + SupervisorJob())
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        val view = ComposeView(activity).apply {
            setParentCompositionContext(recomposer)
            setContent { HondanaTheme(AppPrefs(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)) { Surface(Modifier.fillMaxSize()) { content() } } }
        }
        val phone = PhoneScreen(activity.resources.displayMetrics.density)
        view.setOnApplyWindowInsetsListener { _, _ -> phone.insets } // las barras y las esquinas del móvil, no las del simulador
        activity.setContentView(view)
        var time = 0L
        fun frames(count: Int) = repeat(count) {
            time += 16_000_000
            Snapshot.sendApplyNotifications()
            clock.sendFrame(time)
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
            Thread.sleep(6)
        }
        frames(30)
        val root = activity.window.decorView
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        // Aquí la pantalla solo se mide al dibujarla, y hasta entonces las listas no piden sus portadas.
        repeat(4) {
            view.dispatchApplyWindowInsets(phone.insets)
            root.draw(Canvas(picture))
            frames(15)
            repeat(30) { if (!ready() || images.get() > 0) frames(10) }
        }
        if (tap) {
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val now = SystemClock.uptimeMillis()
                view.dispatchTouchEvent(MotionEvent.obtain(now, now, action, root.width / 2f, root.height / 2f, 0))
                frames(2)
            }
            repeat(3) {
                frames(20)
                view.dispatchApplyWindowInsets(phone.insets)
                root.draw(Canvas(picture))
            }
        }
        root.draw(Canvas(picture))
        // Las hojas y los diálogos van en su propia ventana, encima de la pantalla.
        ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window?.decorView?.let { sheet ->
            repeat(3) {
                sheet.dispatchApplyWindowInsets(phone.insets)
                sheet.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
                sheet.layout(0, 0, root.width, root.height)
                frames(30)
            }
            sheet.draw(Canvas(picture))
        }
        val shown = if (height == PhoneScreen.HEIGHT) phone.frame(picture, dark) else picture
        File("build/previews").apply { mkdirs() }.resolve("$name.png").outputStream().use { shown.compress(Bitmap.CompressFormat.PNG, 100, it) }
        scope.cancel()
    }

    private fun home(tab: HomeTab): @Composable () -> Unit {
        OpenRequests.tab.value = tab
        return { HondanaNavHost() }
    }

    @Test fun biblioteca() = shoot("inicio-biblioteca", ready = { OpenRequests.tab.value == null }, content = home(HomeTab.LIBRARY))

    @Test fun novedades() = shoot("inicio-novedades", ready = { OpenRequests.tab.value == null }, content = home(HomeTab.UPDATES))

    @Test fun historial() = shoot("inicio-historial", ready = { OpenRequests.tab.value == null }, content = home(HomeTab.HISTORY))

    @Test fun fichaCapitulos() {
        val vm = get().get<SeriesViewModel> { parametersOf(series) }
        shoot("ficha-capitulos", height = 2100, ready = { vm.state.value.series != null }) { SeriesScreen(seriesId = series, onBack = {}, onRead = { _, _ -> }, vm = vm) }
    }

    /** Por tomos: de los del final aún no se sabe cuál es. */
    @Test fun fichaTomos() {
        runBlocking {
            val total = SAMPLES[0].total
            val covers = (1..total / 9).joinToString { "\"$it\":\"${cover(20 + it, "Tomo $it")}\"" }
            val places = (1..total / 9 * 9).filter { it < 60 || it > 72 }.joinToString { """{"chapter":$it.0,"volume":${(it + 8) / 9}}""" }
            get().get<HondanaDatabase>().seriesVolumesDao().save(SeriesVolumesEntity(series, """{"covers":{$covers},"chapters":[$places],"format":1}""", System.currentTimeMillis()))
        }
        for (dark in listOf(true, false)) {
            val vm = get().get<SeriesViewModel> { parametersOf(series) }
            shoot(if (dark) "ficha-tomos" else "clara-ficha-tomos", height = 2100, dark = dark, ready = { vm.state.value.series != null }) { SeriesScreen(seriesId = series, onBack = {}, onRead = { _, _ -> }, vm = vm) }
        }
    }

    @Test fun filtrosDeCapitulos() = shoot("filtros-capitulos") { ChapterSettingsSheet(ChapterPrefs(), hasTomes = true, onChange = {}, onSetDefault = {}, onReset = {}, onDismiss = {}) }

    @Test fun bibliotecaLista() = shoot("biblioteca-lista", ready = { OpenRequests.tab.value == null }, before = { show(LibraryDisplay.LIST) }, content = home(HomeTab.LIBRARY))

    @Test fun bibliotecaCompacta() = shoot("biblioteca-compacta", ready = { OpenRequests.tab.value == null }, before = { show(LibraryDisplay.COMPACT) }, content = home(HomeTab.LIBRARY))

    private fun show(display: LibraryDisplay) = runBlocking { get().get<SettingsRepository>().saveLibrary(LibraryPrefs(display = display, showContinue = false)) }

    /** Con dos filtros puestos: se ven debajo del tipo, y se quitan ahí mismo. */
    @Test fun bibliotecaFiltrada() = shoot(
        "biblioteca-filtrada", ready = { OpenRequests.tab.value == null },
        before = { runBlocking { get().get<SettingsRepository>().saveLibrary(LibraryPrefs(onlyUnread = true, tracked = TriFilter.EXCLUDE)) } }, content = home(HomeTab.LIBRARY),
    )

    @Test fun bibliotecaClara() = shoot("clara-biblioteca", dark = false, ready = { OpenRequests.tab.value == null }, content = home(HomeTab.LIBRARY))

    @Test fun fichaClara() {
        val vm = get().get<SeriesViewModel> { parametersOf(series) }
        shoot("clara-ficha", dark = false, ready = { vm.state.value.series != null }) { SeriesScreen(seriesId = series, onBack = {}, onRead = { _, _ -> }, vm = vm) }
    }

    @Test fun estadisticas() = shoot("estadisticas") { StatsScreen(onBack = {}) }

    @Test fun filtros() = shoot("filtros", ready = { OpenRequests.tab.value == null }) {
        home(HomeTab.LIBRARY)()
        LibraryOptionsSheet(
            prefs = LibraryPrefs(hideCompleted = true), explore = LibraryExplore.SERIES, sources = listOf("kavita" to "Kavita", "local" to "Local"),
            onExplore = {}, onChange = {}, onDismiss = {},
        )
    }

    /** El menú del lector de novelas con lo peor que puede pasarle: título largo, ilustraciones y varios volúmenes. */
    @Test fun menuNovela() = shoot("menu-novela") { BookMenu("La increíble travesía del farero que no sabía nadar", brightness = null) }

    @Test fun menuNovelaClaro() = shoot("menu-novela-claro", dark = false) { BookMenu("Cuaderno de tormentas", brightness = 0.7f) }

    @Test fun voces() = shoot("voces", height = 1500) { Voices(VoicesState.Ready, voice = naturalId(0)) }

    @Test fun vocesPorBajar() = shoot("voces-por-bajar") { Voices(VoicesState.Absent(NATURAL_SIZE)) }

    @Test fun vocesBajando() = shoot("voces-bajando") { Voices(VoicesState.Downloading(0.43f)) }

    @Test fun vocesFallidas() = shoot("voces-fallidas", dark = false) { Voices(VoicesState.Failed("Sin conexión con el servidor")) }

    @Composable
    private fun Voices(natural: VoicesState, voice: String? = null) {
        val phone = (1..3).flatMap { n -> listOf(true, false).map { SpeechVoice("es-es-x-$n-$it", "es-ES", n, "España", needsNetwork = it) } }
        VoiceSheet(
            "Toca una voz para oírla con la frase actual. Se recuerda para los libros en este idioma.", voice, phone, natural, NATURAL_SIZE, NaturalActions({}, {}, {}, { false }),
            onSelect = {}, onMore = {}, onDismiss = {},
        )
    }

    /** El panel de ajustes sobre el libro: el texto de detrás no debe estorbar. */
    @Test fun ajustesDelLibro() = shoot("ajustes-libro") {
        val palette = BookTheme.SEPIA.palette()
        Box(Modifier.fillMaxSize().background(palette.background).padding(24.dp)) {
            Text("La primera tormenta del año entró en el pueblo por la puerta de atrás, como entran los gatos y las malas noticias. ".repeat(14), color = palette.content, style = MaterialTheme.typography.bodyLarge)
            FloatingSettingsPanel(BookSettings(), onImportFont = {}, onChange = {}, onDismiss = {}, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }

    @Composable
    private fun BookMenu(title: String, brightness: Float?) {
        fun volume(n: Int) = ChapterEntity(id = n.toLong(), seriesId = 1, sourceId = "x", remoteId = "$n", title = "Volumen $n", number = n.toFloat(), volume = n.toFloat(), pageCount = null, isRead = false, lastPageRead = 0)
        val state = BookUi(
            series = SeriesEntity(sourceId = "x", remoteId = "1", title = title, kind = MediaKind.LIGHT_NOVEL, coverUrl = null),
            chapter = volume(2), previous = volume(1), next = volume(3), settings = BookSettings(brightness = brightness), progression = 0.35, currentPage = 119, totalPages = 340,
            chapterMarks = listOf(0f, 0.12f, 0.3f, 0.48f, 0.7f, 0.86f), illustrations = listOf(Link(Url("lamina.jpg")!!)), sectionTitle = "Capítulo 3: la libreta azul",
        )
        Box(Modifier.fillMaxSize().background(BookTheme.SEPIA.palette().background)) {
            BookTopBar(state, onBack = {}, onIllustrations = {}, onSpeak = {})
            Box(Modifier.align(Alignment.BottomCenter)) {
                BookBottomBar(
                    state, bookmarked = true, compact = false, onBookmark = {}, onOrientation = {}, onSeek = {}, onOpenChapter = {}, onBrightness = {},
                    onToc = {}, onSearch = {}, onNotes = {}, onSettings = {},
                )
            }
        }
    }

    @Test fun lectorManga() {
        val pages = File(context.cacheDir, "paginas").apply { mkdirs() }
        SamplePage.draw().let { page -> repeat(20) { n -> File(pages, "%03d.png".format(n)).outputStream().use { page.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
        val chapter = runBlocking {
            val dao = get().get<HondanaDatabase>().chapterDao()
            dao.forSeries(series).first { !it.isRead }.also { dao.updateAll(listOf(it.copy(downloadedPath = pages.path))) }
        }
        val vm = get().get<ReaderViewModel> { parametersOf(series, chapter.id) }
        shoot("lector-manga", ready = { vm.state.value.items.isNotEmpty() }, tap = true) { ReaderScreen(seriesId = series, chapterId = chapter.id, onBack = {}, onOpenChapter = {}, vm = vm) }
    }

    /** El icono de la app, para el README. */
    @Test fun icono() {
        val size = 256
        val icon = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(icon)
        canvas.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.24f, size * 0.24f, Path.Direction.CW) })
        // De los 108 dp de cada capa se ven los 72 del centro.
        val margin = size / 4
        for (layer in listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
            context.getDrawable(layer)!!.apply { setBounds(-margin, -margin, size + margin, size + margin) }.draw(canvas)
        }
        File("build/previews").apply { mkdirs() }.resolve("icono.png").outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun citas() = shoot("citas") { QuotesScreen(onBack = {}, onOpen = { _, _, _ -> }) }

    @Test fun descargasVacia() = shoot("descargas-vacia") { DownloadsScreen(onBack = {}) }

    @Test fun ajustes() = shoot("ajustes", before = ::configureServers) { SettingsScreen(onBack = {}, onLinkLibrary = {}) }

    @Test fun servidores() = shoot("servidores", height = 1500, before = ::configureServers) { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "SERVERS") }

    @Test fun ajustesBiblioteca() = shoot("ajustes-biblioteca", height = 1100) { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "LIBRARY") }

    @Test fun apariencia() = shoot("apariencia") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "APPEARANCE") }

    @Test fun ficha() {
        configureServers() // antes que nada: al crearse ya intenta actualizar la serie
        val vm = get().get<SeriesViewModel> { parametersOf(series) }
        shoot("ficha", ready = { vm.state.value.series != null && vm.links.value.isNotEmpty() }) {
            SeriesScreen(seriesId = series, onBack = {}, onRead = { _, _ -> }, onGenreClick = {}, vm = vm)
        }
    }

    /** La voz para escuchar, desde los ajustes: sin bajar las naturales y con la hoja abierta. */
    @Test fun vocesEnAjustes() = shoot("voces-ajustes") {
        SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "READER")
        VoiceSheet(
            "Toca una voz para oír una muestra. Se usará en todos los libros, y mientras escuchas uno puedes elegir otra.", naturalId(0), emptyList(), VoicesState.Ready, NATURAL_SIZE,
            NaturalActions({}, {}, {}, { false }), onSelect = {}, onMore = {}, onDismiss = {},
        )
    }

    @Test fun lector() = shoot("lector") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "READER") }

    @Test fun ajustesDescargas() = shoot("descargas") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "DOWNLOADS") }

    @Test fun datos() = shoot("datos") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "DATA") }

    /** El aviso de la primera vez, sin el permiso dado. */
    @Test fun carpeta() = shoot("carpeta") { FolderIntro(folder = HondanaFolder(File(context.filesDir, "a"), File(context.filesDir, "b")) { false }) }

    @Test fun corregirProgreso() = shoot("corregir-progreso") { ProgressDialog("Capítulos leídos", value = 312, max = null, inApp = true, onDismiss = {}) { _, _ -> } }

    @Test fun quitarDelHistorial() = shoot("quitar-del-historial") { ForgetDialog("Cuaderno de tormentas", onForget = {}, onDismiss = {}) }

    @Test fun acerca() = shoot("acerca") { SettingsScreen(onBack = {}, onLinkLibrary = {}, initialSection = "ABOUT") }

    @Test fun mas() = shoot("mas") { MoreScreen(onDownloads = {}, onQuotes = {}, onStats = {}, onSettings = {}, update = null, badKey = false, onUpdate = {}) }

    @Test fun seguimiento() {
        val vm = get().get<SeriesViewModel> { parametersOf(series) }
        shoot("seguimiento", ready = { vm.links.value.isNotEmpty() }) {
            val links by vm.links.collectAsState()
            val ui by vm.track.collectAsState()
            links["mal"]?.let { TrackDetails(it, "MyAnimeList", latestChapter = 380, ui = ui, vm = vm, onUnlinked = {}) }
        }
    }

    @Test fun seguimientoPropio() = shoot("seguimiento-propio") {
        val s = SeriesEntity(id = 1, sourceId = "kavita", remoteId = "1", title = "El último faro", kind = MediaKind.MANGA, coverUrl = null, readingStatus = ReadingStatus.READING, score = 8, startedOn = "2026-12-03")
        OwnTrackDetails(s, OwnProgress(82, 96, volumes = false, read = 82), onStatus = {}, onProgress = {}, onScore = {}, onDates = { _, _ -> })
    }

    @Test fun entrarEnMangaUpdates() = shoot("entrar-mangaupdates") { LoginDialog("MangaUpdates", onDismiss = {}) { _, _ -> } }

    private companion object {
        const val NATURAL_SIZE = 145_295_768L
        val SAMPLES = listOf(
            Sample("El último faro", "Marta Quiroga", read = 82, total = 96, new = 2), Sample("Ceniza y sal", "Iván Rueda", read = 14, total = 40),
            Sample("La ciudad sin nombre", "Noa Ferrer", read = 5, total = 12, novel = true), Sample("Bajo la luna roja", "Teo Salas", read = 120, total = 122, new = 1),
            Sample("Guardianes del norte", "Lía Montes", read = 33, total = 210), Sample("Cuaderno de tormentas", "Nora Vidal", read = 2, total = 8, novel = true),
            Sample("Hijos del trueno", "Ada Vela", read = 0, total = 64, new = 3), Sample("El jardín de hierro", "Bruno Lago", read = 0, total = 25),
            Sample("Niebla", "Carla Oses", read = 7, total = 7, novel = true), Sample("Trece campanas", "Leo Mira", read = 0, total = 31),
            Sample("Mareas de cristal", "Eva Soler", read = 0, total = 18), Sample("La herrera", "Pau Rius", read = 0, total = 52),
        )
    }
}
