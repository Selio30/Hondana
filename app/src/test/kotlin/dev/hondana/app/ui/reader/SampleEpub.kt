package dev.hondana.app.ui.reader

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Un EPUB pequeño y válido, con [chapters] capítulos de [paragraphs] párrafos («Capítulo 1, párrafo 2.»). [toc]: los que salen en el
 * índice, con su título.
 */
internal fun sampleEpub(file: File, chapters: Int = 1, paragraphs: Int = 1, toc: Map<Int, String> = emptyMap(), text: (Int, Int) -> String = { chapter, p -> "Capítulo $chapter,\n  <em>párrafo</em> $p." }): File {
    val ids = (1..chapters).map { "c$it" }
    val entries = buildMap {
        put("mimetype", "application/epub+zip")
        put(
            "META-INF/container.xml",
            """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/libro.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
        )
        put(
            "OEBPS/libro.opf",
            """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">prueba</dc:identifier><dc:title>Prueba</dc:title><dc:language>es</dc:language></metadata><manifest>${ids.joinToString("") { """<item id="$it" href="$it.xhtml" media-type="application/xhtml+xml"/>""" }}<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/></manifest><spine>${ids.joinToString("") { """<itemref idref="$it"/>""" }}</spine></package>""",
        )
        put(
            "OEBPS/nav.xhtml",
            """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol>${toc.entries.joinToString("") { (i, title) -> """<li><a href="c$i.xhtml">$title</a></li>""" }}</ol></nav></body></html>""",
        )
        ids.forEachIndexed { i, id ->
            val body = (1..paragraphs).joinToString("") { p -> "<p>${text(i + 1, p)}</p>" }
            put("OEBPS/$id.xhtml", """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>$id</title></head><body>$body</body></html>""")
        }
    }
    return file.apply {
        ZipOutputStream(outputStream()).use { zip ->
            entries.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
    }
}
