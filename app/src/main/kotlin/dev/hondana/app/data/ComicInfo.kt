package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.model.synopsis
import org.w3c.dom.Element
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Metadatos de un CBZ (ComicInfo.xml, el formato de ComicRack que usan Mihon, Kavita y Komga).
 * Solo se leen los campos que usa Hondana.
 */
data class ComicInfo(
    val series: String? = null,
    val title: String? = null,
    val number: Float? = null,
    val volume: Int? = null,
    val summary: String? = null,
    val writer: String? = null,
    val genres: List<String> = emptyList(),
    /** "YesAndRightToLeft" = manga de derecha a izquierda. */
    val rightToLeft: Boolean = false,
) {
    companion object {
        const val FILE_NAME = "ComicInfo.xml"

        fun parse(input: InputStream): ComicInfo? = runCatchingCancellable {
            val bytes = input.readBytes()
            // Sin DOCTYPE ni entidades: el archivo viene de fuera. Se comprueba a mano porque el
            // parser de Android no admite la opción "disallow-doctype-decl" (lanza una excepción).
            if (Regex("<!DOCTYPE|<!ENTITY", RegexOption.IGNORE_CASE).containsMatchIn(bytes.decodeToString())) return null
            val factory = DocumentBuilderFactory.newInstance().apply { isExpandEntityReferences = false }
            val root = factory.newDocumentBuilder().parse(bytes.inputStream()).documentElement
            fun field(name: String): String? = (root.getElementsByTagName(name).item(0) as? Element)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
            ComicInfo(
                series = field("Series"),
                title = field("Title"),
                number = field("Number")?.replace(',', '.')?.toFloatOrNull(),
                volume = field("Volume")?.toIntOrNull(),
                summary = field("Summary")?.synopsis(),
                writer = field("Writer"),
                genres = field("Genre")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                rightToLeft = field("Manga") == "YesAndRightToLeft",
            )
        }.getOrNull()

        /** Número de capítulo a partir del nombre del archivo ("Cap 12.5", "c012", "Vol.2 Ch.7"). */
        fun numberFromName(name: String): Float? {
            // El año entre paréntesis no es el número: «Serie v03 (2019)».
            val base = name.substringBeforeLast('.').replace(Regex("\\(\\d{4}\\)"), "")
            Regex("(?i)(?:ch(?:apter)?|cap(?:[ií]tulo)?|c)\\.?\\s*(\\d+(?:[.,]\\d+)?)").find(base)?.let {
                return it.groupValues[1].replace(',', '.').toFloatOrNull()
            }
            return Regex("(\\d+(?:[.,]\\d+)?)(?!.*\\d)").find(base)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()
        }
    }
}
