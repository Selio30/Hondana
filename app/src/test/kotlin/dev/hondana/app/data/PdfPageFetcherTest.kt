package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPageFetcherTest {

    @Test fun `las páginas normales salen al ancho pedido`() {
        assertEquals(1440, (595 * PdfPageFetcher.scale(595, 842, 1440)).toInt())
        assertEquals("sin agrandar más del triple", 3f, PdfPageFetcher.scale(100, 150, 1440))
    }

    @Test fun `una larguísima sale más pequeña, que Android cierra la app si pasa de 100 MB`() {
        for ((width, height) in listOf(720 to 20_000, 1_080 to 15_000, 595 to 14_400, 60 to 100_000)) {
            val scale = PdfPageFetcher.scale(width, height, 1440)
            val (w, h) = (width * scale).toInt() to (height * scale).toInt()
            assertTrue("$width × $height sale a $w × $h", w > 0 && h <= 16_384 && w * h * 4 <= 100_000_000)
        }
    }
}
