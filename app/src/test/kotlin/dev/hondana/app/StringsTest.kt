package dev.hondana.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class StringsTest {

    /** Android recorta esos espacios, y al juntar dos textos salía «Capítulo12» o «~3m ·17:00». */
    @Test fun `ningún texto empieza ni acaba en espacio`() {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values/strings.xml")).getElementsByTagName("string")
        val wrong = (0 until nodes.length).map(nodes::item).filter { it.textContent != it.textContent.trim() }.map { it.attributes.getNamedItem("name").nodeValue }
        assertEquals(emptyList<String>(), wrong)
    }
}
