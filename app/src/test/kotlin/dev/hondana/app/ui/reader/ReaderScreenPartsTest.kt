package dev.hondana.app.ui.reader

import android.app.Application
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalView
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ComposeScreen
import dev.hondana.app.data.ReaderOrientation
import dev.hondana.app.data.TapAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Piezas del lector: lo que cambia en la ventana, el zoom y los gestos. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class ReaderScreenPartsTest {

    @get:Rule val screen = ComposeScreen()

    @Test fun `al pasar de capítulo el lector que se va no deshace lo que ha puesto el nuevo`() {
        var readers by mutableStateOf(listOf(1))
        lateinit var view: android.view.View
        screen.show {
            view = LocalView.current
            readers.forEach { id ->
                key(id) {
                    ImmersiveMode(hideBars = true)
                    ReaderOrientationEffect(ReaderOrientation.LOCKED_LANDSCAPE)
                    WindowBrightness(0.4f)
                    VolumeKeyHandler { }
                }
            }
        }
        fun state() = listOf(view.keepScreenOn, VolumeKeys.enabled, screen.activity.requestedOrientation, screen.activity.window.attributes.screenBrightness)
        val reading = listOf(true, true, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, 0.4f)
        assertEquals(reading, state())
        readers = listOf(1, 2) // mientras dura la animación están los dos
        screen.frames(3)
        readers = listOf(2)
        screen.frames(3)
        assertEquals(reading, state())
        readers = emptyList()
        screen.frames(3)
        assertEquals(listOf(false, false, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE), state())
    }

    @Test fun `se amplía lo que hay entre los dedos, y al arrastrar la página va con el dedo`() {
        val zoom = ZoomState().apply { size = IntSize(1000, 2000) }
        val finger = Offset(800f, 400f)
        val before = zoom.toPage(finger)
        repeat(10) { zoom.gesture(finger, Offset.Zero, 1.1f) }
        assertEquals(before.x, zoom.toPage(finger).x, 0.5f)
        assertEquals(before.y, zoom.toPage(finger).y, 0.5f)
        val at = zoom.offset
        zoom.gesture(finger, Offset(-120f, 60f), 1f)
        assertEquals(at + Offset(-120f, 60f), zoom.offset)
        repeat(40) { zoom.gesture(finger, Offset(500f, 0f), 1f) }
        assertEquals("no se sale por el borde", 1000 * (zoom.zoom - 1) / 2, zoom.offset.x, 0.5f)
    }

    @Test fun `los gestos obedecen a los ajustes de ahora, no a los de al abrir`() {
        var action by mutableStateOf(TapAction.MENU)
        var menus = 0
        val turns = ArrayList<Int>()
        screen.show {
            ZoomablePage(Modifier.fillMaxSize(), onTapAction = { _, _ -> action }, onTurn = { turns += it }, onToggleMenu = { menus++ }) { Box(Modifier.fillMaxSize()) }
        }
        val at = Offset(screen.width / 2, screen.height / 2)
        screen.tap(at)
        screen.frames(30)
        action = TapAction.NEXT
        screen.frames(2)
        screen.tap(at)
        screen.frames(30)
        assertEquals(1 to listOf(1), menus to turns)
    }

    @Test fun `una página medio vacía no se recorta hasta dejarla apaisada`() {
        fun page(width: Int, height: Int, ink: (x: Int, y: Int) -> Boolean) = IntArray(width * height) { if (ink(it % width, it / width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val wide = page(300, 420) { x, y -> x in 10..290 && y in 20..240 }
        assertEquals(null, dev.hondana.app.data.CropBorders.contentBounds(wide, 300, 420))
        val normal = page(300, 420) { x, y -> x in 20..280 && y in 20..400 }
        assertTrue(dev.hondana.app.data.CropBorders.contentBounds(normal, 300, 420)!!.run { height > width })
    }

    @Test fun `el color del fondo automático es el que se ve, con los filtros puestos`() {
        val white = PageLook(dev.hondana.app.data.PageScale.FIT_SCREEN, false, null)
        assertEquals(Color.White, white.seen(Color.White))
        assertEquals(Color.Black, white.copy(invert = true).seen(Color.White))
        assertEquals(0.5f, white.copy(grayscale = true).seen(Color(0.5f, 0.5f, 0.5f)).red, 0.35f)
    }

    @Test fun `el nombre con el que se guarda una página conserva el capítulo y el número`() {
        val name = PageActions.fileName("Un título larguísimo ".repeat(10), "Capítulo 12: ¿Quién?", 7)
        assertTrue(name, name.endsWith(" - Capítulo 12_ ¿Quién_ - p7.jpg") && name.length <= 100)
        assertFalse(name.startsWith(" "))
        assertEquals("Berserk - 1 - p1.jpg", PageActions.fileName("Berserk", "1", 1))
    }
}
