package dev.hondana.app.ui.library

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ComposeScreen
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class)
class ContinueReadingTest {

    @get:Rule val screen = ComposeScreen()

    private fun series(id: Long) = SeriesEntity(id = id, sourceId = "kavita", remoteId = "1/$id", title = "Serie $id", kind = MediaKind.MANGA, coverUrl = null)

    @Test fun `lo último que se ha leído se ve en la fila, y no escondido a la izquierda`() {
        var recent by mutableStateOf((1..9L).map(::series))
        var opened = 0L
        screen.show { MaterialTheme { ContinueReading(recent, emptyMap(), onContinue = { opened = it }, onForget = {}) } }
        val firstInRow = Offset(40f, 184f + 16f + 60f)
        screen.tap(firstInRow)
        assertEquals("en grande, la 1", 2L, opened)
        recent = listOf(series(10)) + recent
        screen.frames(10)
        screen.tap(firstInRow)
        assertEquals("ahora la grande es la 10, y la 1 va detrás", 1L, opened)
    }
}
