package dev.hondana.app.data

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class NewChaptersTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val db = Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build()

    @After fun tearDown() = db.close()

    private fun series(id: Long, title: String) = SeriesEntity(id = id, sourceId = "kavita", remoteId = "$id", title = title, kind = MediaKind.MANGA, coverUrl = null)

    private fun chapter(series: Long, number: Int, read: Boolean = false, fetchedAt: Long? = 1) = ChapterEntity(
        id = series * 1000 + number, seriesId = series, sourceId = "kavita", remoteId = "$series-$number", title = "Capítulo $number",
        number = number.toFloat(), volume = null, pageCount = 20, isRead = read, lastPageRead = 0, fetchedAtEpochMs = fetchedAt,
    )

    private val found = listOf(
        NewChapters(series(1, "One Punch-Man"), listOf(chapter(1, 312))),
        NewChapters(series(2, "Dandadan"), listOf(chapter(2, 200), chapter(2, 201), chapter(2, 202))),
    )

    private fun notice(id: Int) = manager.activeNotifications.single { it.tag != null && it.id == id }.notification
    private fun Notification.text(key: String) = extras.getCharSequence(key).toString()
    private fun Notification.buttons() = actions.map { it.title.toString() }

    @Test fun `un aviso por serie con sus botones y un resumen`() = runTest {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        NewChapterNotices(context).show(found, offerDownload = true)
        assertEquals(3, manager.activeNotifications.size)
        assertEquals("One Punch-Man", notice(1).text(Notification.EXTRA_TITLE))
        assertEquals("Capítulo 312", notice(1).text(Notification.EXTRA_TEXT))
        assertEquals("3 capítulos nuevos", notice(2).text(Notification.EXTRA_TEXT))
        assertEquals(listOf("Marcar como leído", "Descargar"), notice(2).buttons())
        val summary = manager.activeNotifications.single { it.tag == null }.notification
        assertEquals("4 capítulos nuevos", summary.text(Notification.EXTRA_TITLE))
    }

    @Test fun `si ya se descargan solos no ofrece descargar`() = runTest {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        NewChapterNotices(context).show(found, offerDownload = false)
        assertEquals(listOf("Marcar como leído"), notice(1).buttons())
    }

    @Test fun `al atender el último se quita también el resumen`() = runTest {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        NewChapterNotices(context).show(found, offerDownload = true)
        NewChapterNotices.dismiss(context, 1)
        assertEquals(2, manager.activeNotifications.size)
        NewChapterNotices.dismiss(context, 2)
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test fun `sin permiso no hace nada`() = runTest {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        NewChapterNotices(context).show(found, offerDownload = true)
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test fun `las novedades del widget cuentan solo lo nuevo sin leer`() = runTest {
        listOf(series(1, "Vieja"), series(2, "Reciente"), series(3, "Leída"), series(4, "Sin novedades")).forEach { db.seriesDao().insert(it) }
        db.chapterDao().insertAll(
            listOf(
                chapter(1, 1, fetchedAt = null), chapter(1, 2, fetchedAt = 10),
                chapter(2, 1, fetchedAt = 20), chapter(2, 2, fetchedAt = 30), chapter(2, 3, read = true, fetchedAt = 30),
                chapter(3, 1, read = true, fetchedAt = 40), chapter(4, 1, fetchedAt = null),
            ),
        )
        assertEquals(listOf("Reciente" to 2, "Vieja" to 1), db.seriesDao().observeNews(limit = 12).first().map { it.series.title to it.news })
    }
}
