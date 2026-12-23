package dev.hondana.app.ui.components

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** Las opciones de un grupo que dependen de otra, con la pantalla abierta. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class OptionGroupTest {

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Main + clock + SupervisorJob())
    private val shown = sortedSetOf<String>()
    private var time = 0L

    private var automatic by mutableStateOf(false)
    private var hours by mutableIntStateOf(24)

    @After fun close() = scope.cancel()

    @Test fun `una opción que depende de otra sale y se va sin tener que volver a entrar`() {
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        activity.setContentView(ComposeView(activity).apply { setParentCompositionContext(recomposer); setContent { Copies(automatic, hours) } })
        assertEquals(listOf("carpeta", "copias"), rows())
        automatic = true
        assertEquals(listOf("cada 24 h", "carpeta", "copias"), rows())
        hours = 12
        assertEquals(listOf("cada 12 h", "carpeta", "copias"), rows())
        automatic = false
        assertEquals(listOf("carpeta", "copias"), rows())
    }

    @Composable
    private fun Copies(automatic: Boolean, hours: Int) = OptionGroup("Copias de seguridad") {
        row { Shown("copias") }
        if (automatic) row { Shown("cada $hours h") }
        row { Shown("carpeta") }
    }

    @Composable
    private fun Shown(name: String) = DisposableEffect(name) {
        shown += name
        onDispose { shown -= name }
    }

    /** Las filas que se ven tras un par de fotogramas. */
    private fun rows(): List<String> {
        repeat(3) {
            time += 8_000_000
            Snapshot.sendApplyNotifications()
            clock.sendFrame(time)
            shadowOf(Looper.getMainLooper()).idleFor(8, TimeUnit.MILLISECONDS)
        }
        return shown.toList()
    }
}
