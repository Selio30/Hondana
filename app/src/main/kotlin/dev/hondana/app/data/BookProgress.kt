package dev.hondana.app.data

import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Traducción entre la posición en un EPUB y el progreso que guarda Kavita.
 *
 * Kavita cuenta las "páginas" de un libro como sus documentos HTML (`pageNum` es el índice del que se
 * está leyendo y `pageCount` el total). Readium recorre el orden de lectura del EPUB, que normalmente
 * coincide; si los totales difieren se reparte de forma proporcional.
 */
object BookProgress {

    /** Por encima de este avance total el volumen cuenta como terminado. */
    const val COMPLETED_THRESHOLD = 0.99

    /** Página de Kavita para el recurso [index] (0-based) de un orden de lectura de [readingOrderSize]. */
    fun toServerPage(index: Int, readingOrderSize: Int, pageCount: Int?): Int {
        if (readingOrderSize <= 0) return 0
        val i = index.coerceIn(0, readingOrderSize - 1)
        val total = pageCount?.takeIf { it > 0 } ?: return i
        if (total == readingOrderSize) return i
        return (i.toDouble() * total / readingOrderSize).roundToInt().coerceIn(0, total - 1)
    }

    /** Inverso de [toServerPage]: recurso del EPUB en el que retomar una página de Kavita. */
    fun toReadingOrderIndex(serverPage: Int, readingOrderSize: Int, pageCount: Int?): Int {
        if (readingOrderSize <= 0) return 0
        val total = pageCount?.takeIf { it > 0 }
        val i = if (total == null || total == readingOrderSize) {
            serverPage
        } else {
            (serverPage.toDouble() * readingOrderSize / total).roundToInt()
        }
        return i.coerceIn(0, readingOrderSize - 1)
    }

    /**
     * Si se ha llegado al final. El avance de Readium no llega nunca a 1: es el principio de la posición en la que se está. En un volumen
     * corto la última empieza bastante antes del 99 %, así que también cuenta estar en ella ([position] de [positions]).
     */
    fun isCompleted(totalProgression: Double?, position: Int? = null, positions: Int? = null): Boolean =
        (totalProgression ?: 0.0) >= COMPLETED_THRESHOLD || position != null && positions != null && positions > 1 && position >= positions

    /** Lo que se lleva leído de un volumen, de 0 a 1: por donde se vaya en el móvil ([locator]) o en el servidor, lo que esté más adelante. */
    fun fraction(locator: String?, lastPageRead: Int, pageCount: Int?): Double {
        val here = locator?.let { saved ->
            runCatching { Json.parseToJsonElement(saved).jsonObject["locations"]?.jsonObject?.get("totalProgression")?.jsonPrimitive?.doubleOrNull }.getOrNull()
        }
        val server = pageCount?.takeIf { it > 0 }?.let { lastPageRead.toDouble() / it }
        return maxOf(here ?: 0.0, server ?: 0.0).coerceIn(0.0, 1.0)
    }

    /**
     * Dónde abrir el libro.
     * - Si hay posición exacta guardada en el móvil y no va por detrás del servidor, se usa esa.
     * - Si el servidor va por delante (se leyó en otro dispositivo), se abre al principio de ese recurso.
     * - Un volumen ya leído se abre por donde se esté releyendo o, si no, desde el principio: su página en el servidor es la última.
     */
    fun resume(localIndex: Int?, serverIndex: Int, isRead: Boolean): Resume = when {
        isRead -> if (localIndex != null) Resume.Local else Resume.Start
        localIndex != null && localIndex >= serverIndex -> Resume.Local
        serverIndex > 0 -> Resume.ServerResource(serverIndex)
        localIndex != null -> Resume.Local
        else -> Resume.Start
    }

    sealed interface Resume {
        data object Local : Resume
        data object Start : Resume
        data class ServerResource(val index: Int) : Resume
    }
}
