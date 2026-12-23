package dev.hondana.app.ui.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ui.PhoneScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.TimeUnit

/** La hoja, con las barras del móvil y un dedo que la arrastra. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w400dp-h${PhoneScreen.HEIGHT}dp-xhdpi")
class HondanaSheetTest {

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val phone = PhoneScreen(activity.resources.displayMetrics.density)
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Main + clock + SupervisorJob())
    private val screen = Bitmap.createBitmap(activity.window.decorView.width, activity.window.decorView.height, Bitmap.Config.ARGB_8888)
    private var time = 0L

    private var open by mutableStateOf(true)
    private var filler by mutableStateOf(0.dp)
    private var option = Offset.Zero
    private var taps = 0

    @After fun close() = scope.cancel()

    @Test fun `se abre entera, con la última opción por encima de los botones de Android`() {
        show(filler = 600.dp, last = true)
        val buttons = screen.height - phone.insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        val bottom = option.y + px(OPTION) / 2
        assertTrue("la opción acaba en $bottom y los botones empiezan en $buttons", bottom <= buttons)
        assertEquals("y justo encima, sin dejar hueco", buttons.toFloat(), bottom, 2f)
        tap()
        assertEquals("la opción no responde", 1, taps)
    }

    @Test fun `la de los ajustes del lector deja ver la página y tampoco llega a los botones`() {
        show(filler = ALMOST_FULL * 2, lowered = true)
        assertTrue("empieza en ${option.y} de ${screen.height}", option.y > screen.height * 0.4f)
        tap()
        assertEquals("la opción no responde", 1, taps)
    }

    @Test fun `bajarla un poco y volver a subirla no la bloquea`() {
        show(filler = ALMOST_FULL)
        val top = option.y
        press(top)
        repeat(8) { move(top + it * 20f) }
        repeat(20) { move(top + 140f - it * 30f) }
        release(top - 430f)
        frames(SETTLE)
        assertEquals("vuelve a su sitio", top, option.y, 2f)
        tap()
        assertEquals("la opción no responde", 1, taps)
    }

    @Test fun `subida despacio, responde en cuanto llega`() {
        show(filler = ALMOST_FULL)
        val finger = option.y
        press(finger)
        repeat(25) { move(finger - it * 24f) }
        frames(40)
        release(finger - 24 * 24f)
        frames(SETTLE)
        tap()
        assertEquals("la opción no responde", 1, taps)
    }

    @Test fun `arriba del todo no tapa la hora`() {
        show(filler = ALMOST_FULL * 2)
        val top = option.y - px(HANDLE + OPTION / 2)
        assertEquals(phone.insets.getInsets(WindowInsets.Type.statusBars()).top.toFloat(), top, 2f)
    }

    @Test fun `una hoja que crece mientras se sube tampoco se bloquea`() {
        show(filler = 500.dp)
        drag(from = option.y, by = -150f) { filler += 6.dp }
        tap()
        assertEquals("la opción no responde", 1, taps)
    }

    @Test fun `si crece con el dedo encima, no se escapa del dedo`() {
        show(filler = 500.dp)
        val finger = option.y
        press(finger)
        repeat(15) {
            filler += 2.dp
            move(finger - it * 10f)
        }
        frames(4)
        val held = option.y
        frames(40)
        assertEquals("se ha movido sola", held, option.y, 1f)
        release(finger - 14 * 10f)
        frames(2 * SETTLE)
        tap()
        assertEquals("la opción no responde", 1, taps)
    }

    @Test fun `se cierra tirando hacia abajo`() {
        show(filler = ALMOST_FULL)
        drag(from = option.y, by = 1200f)
        assertFalse("tenía que cerrarse", open)
    }

    /** [last]: la opción va al final de la hoja en vez de al principio. */
    private fun show(filler: Dp, last: Boolean = false, lowered: Boolean = false) {
        this.filler = filler
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        activity.setContentView(
            ComposeView(activity).apply {
                setParentCompositionContext(recomposer)
                setContent {
                    if (open) {
                        HondanaSheet({ open = false }, lowered) {
                            if (last) Spacer(Modifier.height(this@HondanaSheetTest.filler))
                            Box(Modifier.fillMaxWidth().height(OPTION).onGloballyPositioned { option = it.boundsInWindow().center }.clickable { taps++ })
                            if (!last) Spacer(Modifier.height(this@HondanaSheetTest.filler))
                        }
                    }
                }
            },
        )
        frames(SETTLE)
        assertTrue("la hoja no se ha abierto", option.y > 0)
    }

    /** Arrastra como un dedo que coge impulso, y espera a que la hoja se pare. */
    private fun drag(from: Float, by: Float, each: () -> Unit = {}) {
        press(from)
        repeat(12) {
            each()
            move(from + by * (it + 1) / 12)
        }
        release(from + by)
        frames(SETTLE)
    }

    private fun tap() {
        press(option.y)
        frames(3)
        release(option.y)
        frames(6)
    }

    private fun px(size: Dp) = size.value * activity.resources.displayMetrics.density

    private var down = 0L

    private fun press(y: Float) {
        down = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, y)
    }

    private fun move(y: Float) = send(MotionEvent.ACTION_MOVE, y)

    private fun release(y: Float) = send(MotionEvent.ACTION_UP, y)

    private fun send(action: Int, y: Float) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, screen.width / 2f, y, 0)
        ShadowDialog.getLatestDialog().window!!.decorView.dispatchTouchEvent(event)
        event.recycle()
        frames(1)
    }

    /** Los fotogramas se dan a mano; la ventana de la hoja solo se mide y se dibuja si se le pide. */
    private fun frames(count: Int) = repeat(count) {
        time += FRAME_MS * 1_000_000
        Snapshot.sendApplyNotifications()
        clock.sendFrame(time)
        shadowOf(Looper.getMainLooper()).idleFor(FRAME_MS, TimeUnit.MILLISECONDS)
        val window = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView ?: return@repeat
        window.dispatchApplyWindowInsets(phone.insets)
        window.measure(exactly(screen.width), exactly(screen.height))
        window.layout(0, 0, screen.width, screen.height)
        window.draw(Canvas(screen))
    }

    private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

    private companion object {
        const val FRAME_MS = 8L

        /** Fotogramas de sobra para que la hoja llegue a su sitio. */
        const val SETTLE = 90

        /** Lo que mide la barra por la que se arrastra, con sus márgenes. */
        val HANDLE = 48.dp
        val OPTION = 56.dp

        /** Relleno con el que la hoja llega a la altura de la hora sin pasar del borde de la pantalla. */
        val ALMOST_FULL = 690.dp
    }
}
