package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLibraryTest {

    @Test fun `las paginas se ordenan de forma natural`() {
        val names = listOf("c1/p10.jpg", "c1/p2.jpg", "c1/p1.jpg", "c1/p02b.jpg", "c2/p1.jpg")
        assertEquals(
            listOf("c1/p1.jpg", "c1/p2.jpg", "c1/p02b.jpg", "c1/p10.jpg", "c2/p1.jpg"),
            names.sortedWith(LocalLibrary::naturalCompare),
        )
    }

    @Test fun `reconoce EPUB, CBZ y PDF por extension o tipo`() {
        assertEquals(LocalLibrary.Type.EPUB, LocalLibrary.typeOf("Libro.EPUB", null))
        assertEquals(LocalLibrary.Type.CBZ, LocalLibrary.typeOf("tomo 1.cbz", "application/octet-stream"))
        assertEquals(LocalLibrary.Type.EPUB, LocalLibrary.typeOf("descarga", "application/epub+zip"))
        assertEquals(LocalLibrary.Type.PDF, LocalLibrary.typeOf("notas.pdf", "application/pdf"))
        assertNull(LocalLibrary.typeOf("foto.jpg", "image/jpeg"))
    }

    @Test fun `titulo e imagenes`() {
        assertEquals("Mi manga vol 1", LocalLibrary.titleFrom("Mi_manga_vol_1.cbz"))
        assertTrue(LocalLibrary.isImage("x/001.WEBP"))
        assertFalse(LocalLibrary.isImage("ComicInfo.xml"))
    }
}
