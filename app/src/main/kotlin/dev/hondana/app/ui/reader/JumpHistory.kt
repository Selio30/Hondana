package dev.hondana.app.ui.reader

import kotlin.math.abs

/** Cómo se ha saltado a otra parte del libro. */
internal enum class JumpKind {
    /** Índice, búsqueda, marcadores o barra de progreso: se va ahí a propósito. */
    MOVE,

    /** Enlace del propio libro, casi siempre a una nota: se mira y se vuelve. */
    LINK,

    /** El libro se ha abierto por una cita: se echa un vistazo. */
    QUOTE,
}

/** Una página del libro: el recurso y por dónde va dentro de él. */
internal data class Place<out T>(val chapter: String, val offset: Double, val value: T) {
    fun samePage(other: Place<*>): Boolean = chapter == other.chapter && abs(offset - other.offset) < 1e-4
}

/**
 * Páginas desde las que se ha saltado a otra parte del libro, para poder volver a ellas.
 *
 * Un salto se olvida al volver (con el botón o con el enlace «↩» de la propia nota), al descartarlo o al
 * pasar de [PAGES] páginas en el destino: se da por hecho que se sigue leyendo ahí.
 *
 * Mientras se mira una nota o una cita no se mueve el punto de lectura ([holdsPlace]) ni se envía progreso
 * ([holdsProgress]). Y caer al final por un salto no da el volumen por leído ([holdsEnd]): las notas suelen
 * estar ahí, y los trackers no retroceden.
 */
internal class JumpHistory<T : Any> {

    private class Jump<T>(val from: Place<T>?, var kind: JumpKind, var to: String?, var askedAt: Long?) {
        /** Última página vista en el destino; null mientras no se ha salido de la de origen. */
        var last: Place<T>? = null
        var settledAt = 0L
        var pages = 0
    }

    private val jumps = ArrayList<Jump<T>>()

    /** Página a la que se puede volver ahora mismo, o null. */
    val origin: T? get() = jumps.lastOrNull()?.takeIf { it.last != null }?.from?.value

    /** «Atrás» deshace un enlace recién seguido; si ya se ha pasado página, sale del libro como siempre. */
    val undoneByBackKey: Boolean
        get() = origin != null && jumps.last().let { it.kind == JumpKind.LINK && it.pages == 0 }

    /** El punto de lectura guardado no debe moverse. */
    val holdsPlace: Boolean
        get() = jumps.any { it.kind == JumpKind.QUOTE || it.kind == JumpKind.LINK && it.pages == 0 }

    /** No se debe enviar progreso al servidor ni a los trackers. */
    val holdsProgress: Boolean get() = jumps.any { it.kind != JumpKind.MOVE }

    /** Llegar al final no significa haber terminado el volumen: se ha saltado hasta ahí. */
    val holdsEnd: Boolean get() = jumps.any { it.kind != JumpKind.MOVE || it.pages == 0 }

    /**
     * Se va a saltar desde [from] (null si el libro no tenía punto de lectura) al recurso [to].
     */
    fun jump(from: Place<T>?, kind: JumpKind, to: String?, now: Long) {
        val top = jumps.lastOrNull()
        if (kind == JumpKind.MOVE && top?.from != null && top.pages == 0) {
            // Varios saltos sin leer nada entre medias (mover la barra dos veces…): se vuelve al primero.
            top.kind = kind
            top.to = to
            top.askedAt = now
            top.last = null
            return
        }
        // Al abrir por una cita la espera empieza cuando el libro ya se ve, no al pedirlo.
        jumps += Jump(from, kind, to, askedAt = now.takeIf { kind != JumpKind.QUOTE })
    }

    /** El lector ha cambiado de página, por un salto o pasándola. */
    fun onMove(place: Place<T>, now: Long) {
        val top = jumps.lastOrNull() ?: return
        if (top.last == null && top.from?.samePage(place) == true) {
            if (top.askedAt == null) top.askedAt = now
            return
        }
        val returned = jumps.indexOfFirst { it.from?.samePage(place) == true }
        if (returned >= 0) {
            while (jumps.size > returned) jumps.removeAt(jumps.lastIndex)
            jumps.lastOrNull()?.settledAt = now + SETTLE_MS
            return
        }
        if (top.last == null) {
            val asked = top.askedAt
            if (asked != null && now - asked > LAND_MS && top.to == top.from?.chapter) {
                // El destino estaba en la misma página y esto ya es pasar página: no hay nada que deshacer.
                jumps.removeAt(jumps.lastIndex)
                onMove(place, now)
                return
            }
            top.last = place
            top.settledAt = now + SETTLE_MS
            return
        }
        if (top.last?.samePage(place) == true) return
        top.last = place
        // Al llegar a otro recurso el lector avisa dos veces: del principio y de la página buena.
        if (now < top.settledAt) return
        if (++top.pages > PAGES) clear()
    }

    /** Deshace el último salto y devuelve la página a la que hay que ir. */
    fun back(now: Long): T? {
        val to = origin ?: return null
        jumps.removeAt(jumps.lastIndex)
        jumps.lastOrNull()?.settledAt = now + SETTLE_MS
        return to
    }

    /** El lector se queda donde está. */
    fun clear() = jumps.clear()

    companion object {
        const val PAGES = 5

        /** Lo que tarda como mucho un salto dentro del mismo recurso. */
        const val LAND_MS = 1_500L

        /** Tras llegar, los cambios de este tiempo son la propia llegada y no pasar página. */
        const val SETTLE_MS = 1_000L
    }
}
