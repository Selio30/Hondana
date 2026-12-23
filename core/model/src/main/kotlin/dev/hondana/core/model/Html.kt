package dev.hondana.core.model

/**
 * El texto de un resumen que puede venir en HTML: los EPUB suelen llevar así su descripción y Kavita la da tal cual. Solo quita lo que
 * parece una etiqueta de verdad: un «a < b» se queda.
 */
fun String.withoutHtml(): String {
    if ('<' !in this && '&' !in this) return trim()
    return replace(LINE_BREAK, "\n")
        .replace(BLOCK_END, "\n\n")
        .replace(TAG, "")
        .replace(ENTITY) { entity(it.groupValues[1]) ?: it.value }
        .lines().joinToString("\n") { it.trim() }
        .replace(BLANK_LINES, "\n\n")
        .trim()
}

private fun entity(name: String): String? = when {
    name.startsWith("#x", ignoreCase = true) -> name.drop(2).toIntOrNull(16)?.toText()
    name.startsWith("#") -> name.drop(1).toIntOrNull()?.toText()
    else -> ENTITIES[name]
}

private fun Int.toText(): String? = takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }

private val LINE_BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val BLOCK_END = Regex("</(?:p|div|li|h[1-6]|blockquote)\\s*>", RegexOption.IGNORE_CASE)
private val TAG = Regex("</?[a-zA-Z][^>]*>")
private val ENTITY = Regex("&(#?\\w+);")
private val BLANK_LINES = Regex("\n{3,}")
private val ENTITIES = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "hellip" to "…", "ndash" to "–", "mdash" to "—",
    "laquo" to "«", "raquo" to "»", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "iexcl" to "¡", "iquest" to "¿",
    "aacute" to "á", "eacute" to "é", "iacute" to "í", "oacute" to "ó", "uacute" to "ú", "ntilde" to "ñ", "uuml" to "ü",
    "Aacute" to "Á", "Eacute" to "É", "Iacute" to "Í", "Oacute" to "Ó", "Uacute" to "Ú", "Ntilde" to "Ñ",
)
