package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicInfoTest {

    @Test
    fun `lee los campos de ComicInfo`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <ComicInfo xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
              <Title>El comienzo</Title>
              <Series>Mi Manga</Series>
              <Number>12,5</Number>
              <Volume>3</Volume>
              <Summary>Resumen</Summary>
              <Writer>Autora</Writer>
              <Genre>Acción, Fantasía</Genre>
              <Manga>YesAndRightToLeft</Manga>
            </ComicInfo>
        """.trimIndent()
        val info = ComicInfo.parse(xml.byteInputStream())!!
        assertEquals("Mi Manga", info.series)
        assertEquals("El comienzo", info.title)
        assertEquals(12.5f, info.number)
        assertEquals(3, info.volume)
        assertEquals(listOf("Acción", "Fantasía"), info.genres)
        assertTrue(info.rightToLeft)
    }

    @Test
    fun `rechaza XML con entidades externas o roto`() {
        val evil = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><ComicInfo><Series>&e;</Series></ComicInfo>"""
        assertNull(ComicInfo.parse(evil.byteInputStream()))
        assertNull(ComicInfo.parse("no es xml".byteInputStream()))
    }

    @Test
    fun `saca el número del nombre del archivo`() {
        assertEquals(12.5f, ComicInfo.numberFromName("Mi Manga - Cap 12.5.cbz"))
        assertEquals(7f, ComicInfo.numberFromName("Vol.2 Ch.7 [grupo].cbz"))
        assertEquals(12f, ComicInfo.numberFromName("c012.cbz"))
        assertEquals(3f, ComicInfo.numberFromName("Serie 3.cbz"))
        assertNull(ComicInfo.numberFromName("Sin numero.cbz"))
        assertEquals("el año no es el número", 3f, ComicInfo.numberFromName("Serie v03 (2019).cbz"))
    }
}
