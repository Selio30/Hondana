package dev.hondana.app.ui.reader

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.EventListener
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.imageDecoderEnabled
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.PageScale
import dev.hondana.app.data.Spreads
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.ZoomStart
import dev.hondana.app.data.imageUrl
import dev.hondana.core.model.PageRef
import dev.hondana.core.model.ReadingMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Por dónde se empieza a ver una página que, ajustada a la altura, no cabe a lo ancho. */
@OptIn(DelicateCoilApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w400dp-h800dp-mdpi")
class PageStartTest {

    @get:Rule val tmp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Main + clock + SupervisorJob())
    private val loaded = AtomicInteger()
    private var time = 0L

    @Before fun setUp() = SingletonImageLoader.setUnsafe(
        ImageLoader.Builder(context).allowHardware(false).imageDecoderEnabled(false) // en el PC no hay ImageDecoder
            .eventListener(object : EventListener() {
                override fun onSuccess(request: ImageRequest, result: SuccessResult) { loaded.incrementAndGet() }
            }).build(),
    )

    @After fun tearDown() {
        scope.cancel()
        SingletonImageLoader.reset()
    }

    /** Roja a la izquierda, verde en medio y azul a la derecha, y el doble de ancha que de alta. */
    private fun page(name: String) = File(tmp.root, "$name.png").apply {
        val bitmap = Bitmap.createBitmap(1200, 600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        listOf(Color.RED, Color.GREEN, Color.BLUE).forEachIndexed { i, color -> canvas.drawRect(i * 400f, 0f, (i + 1) * 400f, 600f, Paint().apply { this.color = color }) }
        outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** El color que se ve en el centro de la pantalla nada más cargar la página. */
    private fun shown(start: ZoomStart, mode: ReadingMode = ReadingMode.PAGED_RTL): String {
        val settings = MangaSettings(scale = PageScale.FIT_HEIGHT, zoomStart = start)
        val item = ReaderItem.Page(chapterId = 1, index = 0, total = 1, ref = PageRef(0, page("$start-$mode").imageUrl()))
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        val before = loaded.get()
        activity.setContentView(
            ComposeView(activity).apply {
                setParentCompositionContext(recomposer)
                setContent {
                    PagedReader(
                        state = ReaderUi(items = listOf(item)), pager = rememberPagerState { 1 }, spreads = listOf(listOf(Spreads.Part(0))),
                        look = PageLook.from(settings), ink = androidx.compose.ui.graphics.Color.White, settings = settings, mode = mode, single = true,
                        onColor = null, onWide = { _, _ -> }, onLongPress = {}, onTurn = {}, onToggleMenu = {}, onRetryNext = {}, actionAt = { _, _ -> TapAction.MENU },
                    )
                }
            },
        )
        val root = activity.window.decorView
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        fun frames(count: Int) = repeat(count) {
            time += 16_000_000
            Snapshot.sendApplyNotifications()
            clock.sendFrame(time)
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
            root.draw(Canvas(picture)) // aquí la pantalla solo se mide al dibujarla
        }
        val end = System.currentTimeMillis() + 10_000
        while (loaded.get() == before && System.currentTimeMillis() < end) {
            frames(1)
            Thread.sleep(5)
        }
        frames(4)
        return when (picture.getPixel(root.width / 2, root.height / 2)) {
            Color.RED -> "izquierda"
            Color.GREEN -> "centro"
            Color.BLUE -> "derecha"
            else -> "otra cosa"
        }
    }

    @Test fun `en automático, el manga empieza por la derecha y el cómic por la izquierda`() {
        assertEquals("derecha", shown(ZoomStart.AUTO, ReadingMode.PAGED_RTL))
        assertEquals("deslizar al otro lado no cambia por dónde se lee", "derecha", shown(ZoomStart.AUTO, ReadingMode.PAGED_RTL_LEFT))
        assertEquals("izquierda", shown(ZoomStart.AUTO, ReadingMode.PAGED_LTR))
    }

    @Test fun `empieza por donde se elija, se lea como se lea`() {
        for (mode in listOf(ReadingMode.PAGED_RTL, ReadingMode.PAGED_LTR)) {
            assertEquals("$mode", "izquierda", shown(ZoomStart.LEFT, mode))
            assertEquals("$mode", "centro", shown(ZoomStart.CENTER, mode))
            assertEquals("$mode", "derecha", shown(ZoomStart.RIGHT, mode))
        }
    }
}
