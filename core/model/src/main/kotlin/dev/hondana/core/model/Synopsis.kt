package dev.hondana.core.model

/**
 * El argumento de una serie, sin lo que algunas webs le añaden: delante, la nota, cuántos la siguen y el año («★★★★✬ 9.4 (6907)», «🔖 68,962»);
 * detrás, sus otros títulos, dónde se publica y los enlaces. Con eso en las primeras líneas, en la ficha no se veía de qué va. null si no
 * queda nada.
 */
fun String.synopsis(): String? {
    var lines = withoutHtml().replace(ESCAPED, "$1").lines().map(String::trim)
    if (RATING.matches(lines.first())) lines = lines.drop(1).dropWhile { it.isEmpty() || FIGURES.matches(it) }
    lines.indexOfFirst(EXTRAS::matches).takeIf { it >= 0 }?.let { lines = lines.take(it) }
    return lines.filterNot(ONLY_LINK::matches)
        .dropLastWhile { it.isEmpty() || RULE.matches(it) }
        .joinToString("\n")
        .replace(LINK, "$1").replace(BOLD, "$1").replace(ITALIC, "$1")
        .trim().ifEmpty { null }
}

private val RATING = Regex("[★☆✬✫✭⭐]{3,}.*")
private val FIGURES = Regex("""\p{So}?\s*\d[\d.,]*|\W*(?:lanzado|publicado|año|released|year)\W+\d{4}""", RegexOption.IGNORE_CASE)
private val EXTRAS = Regex(
    """\W*(?:alt(?:ernative)?\b[\w ()]{0,30}|(?:nombres|t[ií]tulos) alternativos|official(?:ly)?\b[\w ]{0,30}|links|enlaces|final chapter|(?:año|year)(?=\W+\d{4}))\s*:.*""",
    RegexOption.IGNORE_CASE,
)
private val ESCAPED = Regex("""\\([\\`*_\{\}\[\]()#+\-.!~>|])""")
private val RULE = Regex("[_*-]{3,}")
private val LINK = Regex("""\[([^\]\n]+)\]\(https?://[^)\s]+\)""")
private val ONLY_LINK = Regex("""(?:- )?\[[^\]\n]+\]\(https?://[^)\s]+\)""")
private val BOLD = Regex("""\*\*([^\s*](?:[^*\n]*[^\s*])?)\*\*""")
private val ITALIC = Regex("""(?<![\w*])\*([^\s*](?:[^*\n]*[^\s*])?)\*(?![\w*])""")
