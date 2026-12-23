package dev.hondana.app.ui.series

import android.app.Application
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ComposeScreen
import dev.hondana.app.data.ChapterDisplay
import dev.hondana.app.data.SwipeAction
import dev.hondana.core.database.ChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class ChapterSwipeTest {

    @get:Rule val screen = ComposeScreen()

    @Test fun `deslizar otra vez deshace lo que hizo la primera`() {
        var chapter by mutableStateOf(
            ChapterEntity(id = 1, seriesId = 1, sourceId = "kavita", remoteId = "1", title = "Capítulo 1", number = 1f, volume = null, pageCount = 20, isRead = false, lastPageRead = 0),
        )
        val changes = ArrayList<Boolean>()
        screen.show {
            ChapterRow(
                Modifier.fillMaxWidth(), chapter, isNext = false, display = ChapterDisplay.TITLE, download = null, selected = false,
                swipeStart = SwipeAction.MARK_READ, swipeEnd = SwipeAction.MARK_READ,
                // Como la ficha: cambia al contrario de lo que tuviera el capítulo que se le dio.
                onToggleRead = { chapter = chapter.copy(isRead = !chapter.isRead); changes += chapter.isRead },
                onOpen = {}, onLongClick = {}, onToggleBookmark = {}, onDownload = {}, onCancelDownload = {}, onDeleteDownload = {},
            )
        }
        repeat(3) {
            screen.swipe(Offset(screen.width * 0.1f, 40f), Offset(screen.width * 0.9f, 40f))
            screen.frames(40)
        }
        assertEquals(listOf(true, false, true), changes)
    }
}
