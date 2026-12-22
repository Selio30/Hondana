package dev.hondana.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class CrashReportsTest {

    private val reports = CrashReports(ApplicationProvider.getApplicationContext<Context>())

    @After fun tearDown() = reports.delete()

    @Test fun `guarda la causa y lo enseña una sola vez`() {
        assertNull(reports.last())
        reports.save(IllegalStateException("algo ha ido mal"), "main")
        assertNotNull(reports.pending())
        assertTrue(reports.last()!!.contains("IllegalStateException: algo ha ido mal"))
        assertTrue(reports.last()!!.contains("Android 16"))
        reports.markSeen()
        assertNull("ya visto", reports.pending())
        assertNotNull("pero se puede compartir después", reports.last())
    }

    @Test fun `el informe no lleva claves`() {
        reports.save(IllegalStateException("fallo en https://kavita.casa/api/image?chapterId=5&apiKey=abc123-secreto&x=1 con Bearer eyJhbGci.secreto"), "main")
        val text = reports.last()!!
        assertFalse(text.contains("secreto"))
        assertTrue(text.contains("chapterId=5&apiKey=***&x=1"))
    }

    @Test fun `tapa cookies y otras cabeceras`() {
        assertEquals("Cookie: ***", CrashReports.hideSecrets("Cookie: sesion=1234"))
        assertEquals("?token=***&page=2", CrashReports.hideSecrets("?token=1234&page=2"))
        assertEquals("una clave normal no se toca", CrashReports.hideSecrets("una clave normal no se toca"))
    }
}
