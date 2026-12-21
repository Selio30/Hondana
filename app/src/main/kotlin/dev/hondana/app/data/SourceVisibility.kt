package dev.hondana.app.data

import kotlinx.serialization.Serializable
import java.text.Normalizer

/**
 * Qué series de Suwayomi se ven en la biblioteca. En un homelab donde Suwayomi descarga a la
 * carpeta que lee Kavita, cada serie aparece dos veces (y en Suwayomi una vez por cada fuente):
 * Kavita es la copia buena (agrupada, con ComicInfo y metadatos), así que por defecto se oculta Suwayomi.
 */
@Serializable
enum class SuwayomiVisibility {
    /** Solo Kavita y archivos del móvil. */
    HIDDEN,

    /** Las de Suwayomi que todavía no están en Kavita (p. ej. aún descargándose). */
    MISSING_IN_KAVITA,

    /** Todo, aunque se repita. */
    ALL,
}

object SourceVisibility {

    /** Título comparable: sin acentos, mayúsculas, signos ni espacios ("Dan·Da·Dan!" → "dandadan"). */
    fun normalize(title: String): String =
        Normalizer.normalize(title, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .filter { it.isLetterOrDigit() }

    /**
     * ¿Debe estar en la biblioteca una serie de Suwayomi con este título?
     * [kavitaTitles] son los títulos ya normalizados de Kavita.
     */
    fun showSuwayomi(title: String, mode: SuwayomiVisibility, kavitaTitles: Set<String>): Boolean = when (mode) {
        SuwayomiVisibility.ALL -> true
        SuwayomiVisibility.HIDDEN -> false
        SuwayomiVisibility.MISSING_IN_KAVITA -> normalize(title).let { it.isNotEmpty() && it !in kavitaTitles }
    }
}
