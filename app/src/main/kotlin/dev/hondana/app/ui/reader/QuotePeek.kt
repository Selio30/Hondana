package dev.hondana.app.ui.reader

import kotlin.math.abs

/**
 * Abrir un libro desde una cita para echar un vistazo no debe mover el punto de lectura ni marcar el
 * volumen como leído. Mientras está [active] no se guarda el progreso; se da por hecho que se sigue
 * leyendo desde ahí al pasar de [PAGES] páginas.
 */
internal class QuotePeek(active: Boolean) {
    var active: Boolean = active
        private set
    private var last: Pair<String, Double>? = null
    private var moves = 0

    fun onMove(href: String, progression: Double) {
        if (!active) return
        val before = last
        last = href to progression
        if (before == null || (before.first == href && abs(before.second - progression) < SAME_PLACE)) return
        if (++moves > PAGES) stop()
    }

    fun stop() {
        active = false
    }

    companion object {
        const val PAGES = 5
        private const val SAME_PLACE = 1e-4
    }
}
