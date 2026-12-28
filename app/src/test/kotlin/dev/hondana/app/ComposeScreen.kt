package dev.hondana.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.fragment.app.FragmentActivity
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.rules.ExternalResource
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/** Una pantalla de Compose: los fotogramas se dan a mano y se toca con un dedo de mentira. */
class ComposeScreen : ExternalResource() {

    private lateinit var controller: ActivityController<FragmentActivity>
    val activity: FragmentActivity get() = controller.get()
    private val clock = BroadcastFrameClock()
    private lateinit var scope: CoroutineScope
    private var time = 0L
    private var down = 0L

    lateinit var picture: Bitmap
        private set
    val width get() = picture.width.toFloat()
    val height get() = picture.height.toFloat()

    override fun before() {
        controller = Robolectric.buildActivity(FragmentActivity::class.java).setup()
        scope = CoroutineScope(Dispatchers.Main + clock + SupervisorJob())
        picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
    }

    override fun after() = scope.cancel()

    private val root: View get() = activity.window.decorView

    fun show(content: @Composable () -> Unit) {
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        activity.setContentView(ComposeView(activity).apply { setParentCompositionContext(recomposer); setContent(content) })
        frames(4)
    }

    /** Deja pasar [count] fotogramas de 16 ms. */
    fun frames(count: Int) = repeat(count) {
        time += FRAME_MS * 1_000_000
        Snapshot.sendApplyNotifications()
        clock.sendFrame(time)
        shadowOf(Looper.getMainLooper()).idleFor(FRAME_MS, TimeUnit.MILLISECONDS)
        root.draw(Canvas(picture)) // aquí la pantalla solo se mide al dibujarla
    }

    /** Fotogramas hasta que se cumpla [condition]; las imágenes se leen en otro hilo. */
    fun framesUntil(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "no llegó: $what" }
            frames(1)
            Thread.sleep(3)
        }
    }

    /** Los textos que hay en la pantalla, de arriba abajo, y dónde está cada uno. */
    fun texts(): List<Pair<String, Rect>> {
        val compose = (activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup).getChildAt(0) as RootForTest
        return compose.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            .flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text to node.boundsInWindow } }.sortedBy { it.second.top }
    }

    /** Dónde está el texto [text]. */
    fun find(text: String): Offset = texts().firstOrNull { it.first == text }?.second?.center ?: error("no está «$text»: ${texts().map { it.first }}")

    fun press(at: Offset) {
        down = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, at)
    }

    fun move(to: Offset) = send(MotionEvent.ACTION_MOVE, to)

    fun release(at: Offset) = send(MotionEvent.ACTION_UP, at)

    fun tap(at: Offset) {
        press(at)
        release(at)
    }

    fun swipe(from: Offset, to: Offset, steps: Int = 10) {
        press(from)
        repeat(steps) { move(from + (to - from) * ((it + 1f) / steps)) }
        release(to)
    }

    private fun send(action: Int, at: Offset) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.x, at.y, 0)
        root.dispatchTouchEvent(event)
        event.recycle()
        frames(1)
    }

    private companion object {
        const val FRAME_MS = 16L
    }
}
