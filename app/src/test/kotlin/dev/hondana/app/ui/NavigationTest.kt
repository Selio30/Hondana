package dev.hondana.app.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ComposeScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class)
class NavigationTest {

    @get:Rule val screen = ComposeScreen()
    private lateinit var nav: NavHostController
    private val middle = Offset(100f, 200f)

    private fun show() = screen.show {
        nav = rememberNavController()
        NavHost(nav, "inicio", enterTransition = { fadeIn(tween(250)) }, exitTransition = { fadeOut(tween(250)) }) {
            composable("inicio") { entry -> Box(Modifier.fillMaxSize().clickable { entry.go { nav.navigate("ficha") } }) }
            composable("ficha") { entry -> Box(Modifier.fillMaxSize().clickable { entry.go { nav.popBackStack() } }) }
        }
    }

    private fun where() = nav.currentBackStack.value.mapNotNull { it.destination.route }

    @Test fun `dos toques seguidos en volver no dejan la app en blanco`() {
        show()
        screen.tap(middle)
        screen.frames(30)
        assertEquals(listOf("inicio", "ficha"), where())
        screen.tap(middle)
        screen.frames(4)
        screen.tap(middle)
        screen.frames(30)
        assertEquals(listOf("inicio"), where())
    }

    @Test fun `dos toques seguidos en una serie la abren una vez`() {
        show()
        screen.tap(middle)
        screen.frames(2)
        screen.tap(middle)
        screen.frames(30)
        assertEquals(listOf("inicio", "ficha"), where())
    }
}
