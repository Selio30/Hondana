package dev.hondana.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class HtmlTest {

    @Test fun `la descripción de un EPUB se lee sin etiquetas`() {
        assertEquals(
            "Un chico & su dragón.\n\nSegunda parte,\ncon salto.",
            "<div><p>Un chico &amp; su <i>drag&oacute;n</i>.</p>\n<p>Segunda parte,<br/>con salto.</p></div>".withoutHtml(),
        )
    }

    @Test fun `un texto normal se queda igual`() {
        assertEquals("Si a < b y b > c, AT&T.", " Si a < b y b > c, AT&T. ".withoutHtml())
        assertEquals("«Hola»", "&#171;Hola&#xBB;".withoutHtml())
    }
}
