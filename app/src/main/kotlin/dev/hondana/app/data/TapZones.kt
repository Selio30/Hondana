package dev.hondana.app.data

/** Esquemas de zonas de toque del lector de manga (los mismos que ofrece Mihon). */
enum class TapLayout { AUTO, L, KINDLE, EDGE, SIDES, OFF }

/** Invertir las zonas: cambia anterior por siguiente en horizontal, en vertical o en ambos. */
enum class TapInvert { NONE, HORIZONTAL, VERTICAL, BOTH }

enum class TapAction { PREV, NEXT, MENU }

/**
 * Qué hace un toque según el esquema elegido. Las coordenadas van de 0 a 1. En los esquemas
 * fijos, la lectura de derecha a izquierda refleja las zonas en horizontal (como pasar la
 * página de un manga). Lo que no cae en ninguna zona abre el menú.
 */
object TapZones {

    private data class Region(val left: Float, val top: Float, val right: Float, val bottom: Float, val action: TapAction) {
        /** El último borde también cuenta: al reflejar las zonas, el extremo izquierdo de la pantalla cae justo en 1. */
        fun contains(x: Float, y: Float) = x >= left && (x < right || right == 1f) && y >= top && (y < bottom || bottom == 1f)
    }

    private const val A = 1f / 3
    private const val B = 2f / 3

    private fun regions(layout: TapLayout, vertical: Boolean): List<Region> = when (layout) {
        TapLayout.AUTO -> if (vertical) {
            listOf(Region(0f, 0f, 1f, A, TapAction.PREV), Region(0f, B, 1f, 1f, TapAction.NEXT))
        } else {
            regions(TapLayout.SIDES, vertical = false)
        }
        // +---+---+---+
        // | P | P | P |
        // | P | M | N |
        // | N | N | N |
        TapLayout.L -> listOf(
            Region(0f, A, A, B, TapAction.PREV), Region(0f, 0f, 1f, A, TapAction.PREV),
            Region(B, A, 1f, B, TapAction.NEXT), Region(0f, B, 1f, 1f, TapAction.NEXT),
        )
        // | M | M | M |
        // | P | N | N |
        // | P | N | N |
        TapLayout.KINDLE -> listOf(
            Region(0f, 0f, 1f, A, TapAction.MENU),
            Region(A, A, 1f, 1f, TapAction.NEXT), Region(0f, A, A, 1f, TapAction.PREV),
        )
        // | N | N | N |
        // | N | M | N |
        // | N | P | N |
        TapLayout.EDGE -> listOf(
            Region(0f, 0f, A, 1f, TapAction.NEXT), Region(A, B, B, 1f, TapAction.PREV), Region(B, 0f, 1f, 1f, TapAction.NEXT),
        )
        // | P | M | N |
        TapLayout.SIDES -> listOf(Region(0f, 0f, A, 1f, TapAction.PREV), Region(B, 0f, 1f, 1f, TapAction.NEXT))
        TapLayout.OFF -> emptyList()
    }

    /**
     * @param rtl la página siguiente queda a la izquierda (refleja en horizontal).
     * @param vertical modos vertical y webtoon (en AUTO se usan franjas arriba/abajo).
     */
    fun actionAt(layout: TapLayout, invert: TapInvert, x: Float, y: Float, rtl: Boolean, vertical: Boolean): TapAction {
        var px = x
        var py = y
        if (rtl && !vertical) px = 1f - px
        if (invert == TapInvert.HORIZONTAL || invert == TapInvert.BOTH) px = 1f - px
        if (invert == TapInvert.VERTICAL || invert == TapInvert.BOTH) py = 1f - py
        return regions(layout, vertical).firstOrNull { it.contains(px, py) }?.action ?: TapAction.MENU
    }

    /** Rejilla 3×3 de acciones, para dibujar la vista previa en los ajustes. */
    fun preview(layout: TapLayout, invert: TapInvert, rtl: Boolean, vertical: Boolean): List<List<TapAction>> =
        (0..2).map { row -> (0..2).map { col -> actionAt(layout, invert, (col + 0.5f) / 3, (row + 0.5f) / 3, rtl, vertical) } }
}
