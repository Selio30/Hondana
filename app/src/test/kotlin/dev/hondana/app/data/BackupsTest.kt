package dev.hondana.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class BackupsTest {

    @get:Rule val tmp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = SettingsRepository(context, PlainCipher())
    private lateinit var db: HondanaDatabase
    private var allowed = true
    private val copies by lazy { File(tmp.root, "Hondana/Copias") }
    private val backups by lazy { Backups(context, Backup(context, db, settings), settings, HondanaFolder(File(tmp.root, "Hondana"), File(tmp.root, "privada")) { allowed }) }

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build()
        db.seriesDao().insert(SeriesEntity(sourceId = "kavita", remoteId = "1", title = "Berserk", kind = MediaKind.MANGA, coverUrl = null, inLibrary = true))
        settings.saveAutoBackup(AutoBackupPrefs())
    }

    @After fun tearDown() = db.close()

    private fun names() = copies.list().orEmpty().sorted()

    @Test fun `sin elegir nada, la copia va a la carpeta Hondana y se puede leer`() = runBlocking {
        assertEquals(1, backups.save())
        val file = copies.listFiles()!!.single()
        assertTrue(file.name, file.name.matches(Regex("""hondana-\d{4}-\d\d-\d\d-\d{4}\.hondana""")))
        assertTrue(GZIPInputStream(file.inputStream()).readBytes().decodeToString().contains("Berserk"))
        assertTrue(settings.autoBackup.first().lastBackupEpochMs != null)
    }

    @Test fun `la primera automática no espera, y no se repite cada vez que se abre la app`() = runBlocking {
        backups.saveFirst()
        assertTrue(names().single().startsWith("hondana-auto-"))
        copies.deleteRecursively()
        backups.saveFirst()
        assertEquals(emptyList<String>(), names())
    }

    @Test fun `con las automáticas quitadas no se hace ninguna`() = runBlocking {
        settings.saveAutoBackup(AutoBackupPrefs(intervalHours = 0))
        backups.saveFirst()
        assertEquals(emptyList<String>(), names())
    }

    @Test fun `solo se guardan las últimas automáticas, y las hechas a mano no se tocan`() = runBlocking {
        copies.mkdirs()
        val old = listOf("hondana-auto-2026-12-20-0900.hondana", "hondana-auto-2026-12-21-0900.hondana", "hondana-auto-2026-12-22-0900.hondana", "hondana-2020-01-01-0900.hondana")
        old.forEach { File(copies, it).writeText("x") }
        settings.saveAutoBackup(AutoBackupPrefs(maxBackups = 2))
        backups.saveAutomatic()
        assertEquals(3, names().size)
        assertTrue(old[3] in names() && old[2] in names())
    }

    @Test fun `las automáticas de antes de reinstalar no se borran, que son las que hay que recuperar`() = runBlocking {
        copies.mkdirs()
        val before = (20..22).map { "hondana-auto-2026-12-$it-0900.hondana" }
        before.forEach { File(copies, it).writeText("x") }
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).firstInstallTime = System.currentTimeMillis()
        settings.saveAutoBackup(AutoBackupPrefs(maxBackups = 2))
        backups.saveAutomatic()
        assertEquals(before, names().dropLast(1))
        assertEquals(4, names().size)
    }

    @Test fun `sin permiso avisa si se pide a mano, y las automáticas esperan`() = runBlocking {
        allowed = false
        val error = runCatching { backups.save() }.exceptionOrNull()
        assertTrue("$error", error is IOException)
        backups.saveFirst()
        assertNull("no cuenta como hecha: se hará al dar el permiso", settings.autoBackup.first().lastBackupEpochMs)
        assertEquals(false, copies.exists())
    }
}
