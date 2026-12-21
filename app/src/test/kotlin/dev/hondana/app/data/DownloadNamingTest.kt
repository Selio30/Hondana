package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadNamingTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun `los ids remotos se convierten en nombres de carpeta seguros`() {
        assertEquals("12_345", DownloadRepository.safe("12/345"))
        assertEquals("abc-1.2_x", DownloadRepository.safe("abc-1.2_x"))
        assertEquals("a_b_c", DownloadRepository.safe("a:b?c"))
    }

    @Test fun `las paginas se numeran con ceros para ordenarse bien`() {
        assertEquals("0001", DownloadRepository.pageName(0))
        assertEquals("0120", DownloadRepository.pageName(119))
    }

    @Test fun `la extension sale del tipo de imagen`() {
        assertEquals("png", DownloadRepository.extensionFor("png"))
        assertEquals("webp", DownloadRepository.extensionFor("WEBP"))
        assertEquals("jpg", DownloadRepository.extensionFor("jpeg"))
        assertEquals("jpg", DownloadRepository.extensionFor(null))
    }

    @Test fun `las paginas locales se leen en orden y sin archivos vacios`() {
        val dir = tmp.newFolder("cap")
        listOf("0010.jpg", "0002.png", "0001.jpg").forEach { File(dir, it).writeText("x") }
        File(dir, "0003.jpg").createNewFile() // descarga interrumpida
        assertEquals(listOf("0001.jpg", "0002.png", "0010.jpg"), DownloadRepository.localPages(dir).map { it.name })
    }
}
