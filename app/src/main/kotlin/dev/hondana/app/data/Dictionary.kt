package dev.hondana.app.data

import java.net.URLEncoder

/** Dónde buscar una palabra seleccionada en el lector. */
object Dictionary {

    /**
     * URL del diccionario para [selection] en el idioma del libro: la RAE para español y Wiktionary
     * para el resto. Devuelve null si la selección no tiene letras.
     */
    fun urlFor(selection: String, language: String?): String? {
        val text = clean(selection) ?: return null
        val lang = language?.substringBefore('-')?.lowercase()?.takeIf { it.length == 2 } ?: "es"
        val encoded = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        return if (lang == "es") "https://dle.rae.es/$encoded" else "https://$lang.wiktionary.org/wiki/Special:Search?search=$encoded"
    }

    /** Quita signos y espacios de los extremos; una sola palabra va en minúsculas. */
    fun clean(selection: String): String? {
        val trimmed = selection.trim().trim { !it.isLetterOrDigit() }
        if (trimmed.none { it.isLetter() }) return null
        val words = trimmed.split(Regex("\\s+"))
        return if (words.size == 1) trimmed.lowercase() else words.joinToString(" ")
    }
}
