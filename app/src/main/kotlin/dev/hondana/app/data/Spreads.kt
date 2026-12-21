package dev.hondana.app.data

/**
 * Agrupa los elementos del lector en pliegos de una o dos páginas.
 *
 * En doble página van solas las pantallas de transición, las páginas apaisadas (ya son dobles) y,
 * si se pide, la primera de cada capítulo. Nunca se juntan páginas de capítulos distintos.
 * En una sola página, las apaisadas pueden partirse en dos mitades o girarse.
 */
object Spreads {

    /** [page] es el índice de la página dentro de su capítulo, o null si no es una página. */
    data class Slot(val chapterId: Long, val page: Int?, val wide: Boolean = false)

    /** Qué parte de la imagen se muestra. */
    enum class Half { FULL, LEFT, RIGHT, ROTATED }

    /** Un elemento del lector ([item] es su índice) y la parte que se ve de él. */
    data class Part(val item: Int, val half: Half = Half.FULL)

    fun build(slots: List<Slot>, coverAlone: Boolean): List<List<Part>> {
        val out = ArrayList<List<Part>>()
        var i = 0
        while (i < slots.size) {
            val current = slots[i]
            val next = slots.getOrNull(i + 1)
            val canPair = current.page != null && !current.wide && !(coverAlone && current.page == 0) &&
                next != null && next.page != null && !next.wide && next.chapterId == current.chapterId
            if (canPair) {
                out += listOf(Part(i), Part(i + 1))
                i += 2
            } else {
                out += listOf(Part(i))
                i++
            }
        }
        return out
    }

    /** Una página por pantalla; las apaisadas, según [wide]. En RTL se lee primero la mitad derecha. */
    fun single(slots: List<Slot>, wide: WidePages, rtl: Boolean): List<List<Part>> = slots.flatMapIndexed { i, slot ->
        when {
            !slot.wide || slot.page == null || wide == WidePages.KEEP -> listOf(listOf(Part(i)))
            wide == WidePages.ROTATE -> listOf(listOf(Part(i, Half.ROTATED)))
            rtl -> listOf(listOf(Part(i, Half.RIGHT)), listOf(Part(i, Half.LEFT)))
            else -> listOf(listOf(Part(i, Half.LEFT)), listOf(Part(i, Half.RIGHT)))
        }
    }

    /** Pliego que contiene el elemento [item] (su primera parte), o el más cercano si no está. */
    fun indexOf(spreads: List<List<Part>>, item: Int): Int {
        val found = spreads.indexOfFirst { spread -> spread.any { it.item == item } }
        return if (found >= 0) found else spreads.indexOfLast { it.first().item <= item }.coerceAtLeast(0)
    }
}
