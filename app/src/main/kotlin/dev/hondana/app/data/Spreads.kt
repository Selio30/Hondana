package dev.hondana.app.data

/**
 * Agrupa los elementos del lector en pliegos de una o dos páginas para la doble página.
 * Van solas: las pantallas de transición, las páginas apaisadas (ya son dobles) y, si se pide,
 * la primera de cada capítulo. Nunca se juntan páginas de capítulos distintos.
 */
object Spreads {

    /** [page] es el índice de la página dentro de su capítulo, o null si no es una página. */
    data class Slot(val chapterId: Long, val page: Int?, val wide: Boolean = false)

    fun build(slots: List<Slot>, coverAlone: Boolean): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        var i = 0
        while (i < slots.size) {
            val current = slots[i]
            val next = slots.getOrNull(i + 1)
            val canPair = current.page != null && !current.wide && !(coverAlone && current.page == 0) &&
                next != null && next.page != null && !next.wide && next.chapterId == current.chapterId
            if (canPair) {
                out += listOf(i, i + 1)
                i += 2
            } else {
                out += listOf(i)
                i++
            }
        }
        return out
    }

    /** Pliego que contiene el elemento [item], o el más cercano si no está. */
    fun indexOf(spreads: List<List<Int>>, item: Int): Int {
        val found = spreads.indexOfFirst { item in it }
        return if (found >= 0) found else spreads.indexOfLast { it.first() <= item }.coerceAtLeast(0)
    }
}
