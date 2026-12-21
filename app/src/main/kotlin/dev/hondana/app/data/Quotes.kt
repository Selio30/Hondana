package dev.hondana.app.data

import dev.hondana.core.database.AnnotationWithContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Exportación de citas y marcadores a Markdown, agrupados por serie y volumen. */
object Quotes {

    const val BOOKMARK = "bookmark"
    const val HIGHLIGHT = "highlight"

    fun markdown(items: List<AnnotationWithContext>, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        append("# Citas de Hondana\n")
        val day = DateTimeFormatter.ISO_LOCAL_DATE
        items.groupBy { it.seriesTitle }.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (series, inSeries) ->
            append("\n## ").append(series).append('\n')
            inSeries.groupBy { it.chapterTitle }.forEach { (chapter, list) ->
                append("\n### ").append(chapter).append('\n')
                list.sortedBy { it.annotation.createdAtEpochMs }.forEach { item ->
                    val a = item.annotation
                    val date = Instant.ofEpochMilli(a.createdAtEpochMs).atZone(zone).format(day)
                    append('\n')
                    if (a.kind == BOOKMARK) {
                        append("- 🔖 Marcador").append(a.text.takeIf { it.isNotBlank() }?.let { ": «${it.oneLine()}»" }.orEmpty())
                        append(" (").append(date).append(")\n")
                    } else {
                        a.text.trim().lines().forEach { append("> ").append(it).append('\n') }
                        a.note?.takeIf { it.isNotBlank() }?.let { append("\n**Nota:** ").append(it.trim()).append('\n') }
                        append("\n_").append(date).append("_\n")
                    }
                }
            }
        }
    }

    private fun String.oneLine() = replace(Regex("\\s+"), " ").trim().take(120)
}
