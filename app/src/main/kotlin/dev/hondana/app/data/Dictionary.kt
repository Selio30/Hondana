package dev.hondana.app.data

import java.net.URLEncoder

/** Dónde buscar o traducir una palabra/frase seleccionada en el lector. */
object Dictionary {

    /**
     * URL del diccionario/buscador para [selection] según [provider] e idioma del libro.
     * Devuelve null si la selección no tiene letras.
     */
    fun urlFor(
        selection: String,
        language: String?,
        provider: DictionaryProvider = DictionaryProvider.AUTO,
    ): String? {
        val text = clean(selection) ?: return null
        val lang = language?.substringBefore('-')?.lowercase()?.takeIf { it.length == 2 } ?: "es"
        val encoded = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        return when (provider) {
            DictionaryProvider.AUTO -> if (lang == "es") "https://dle.rae.es/$encoded" else "https://$lang.wiktionary.org/wiki/Special:Search?search=$encoded"
            DictionaryProvider.RAE -> "https://dle.rae.es/$encoded"
            DictionaryProvider.WIKTIONARY -> "https://$lang.wiktionary.org/wiki/Special:Search?search=$encoded"
            DictionaryProvider.GOOGLE_TRANSLATE -> "https://translate.google.com/?sl=auto&tl=es&text=$encoded&op=translate"
            DictionaryProvider.DEEPL -> "https://www.deepl.com/translator#auto/es/$encoded"
            DictionaryProvider.WEB -> "https://www.google.com/search?q=$encoded"
        }
    }

    /** URL directa de traducción para la acción rápida «Traducir». */
    fun translateUrlFor(selection: String, language: String?): String? {
        val text = clean(selection) ?: return null
        val encoded = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        // En un libro en español lo que se quiere traducir es justo lo que no lo está.
        val src = language?.substringBefore('-')?.lowercase()?.takeIf { it.length == 2 && it != "es" } ?: "auto"
        return "https://translate.google.com/?sl=$src&tl=es&text=$encoded&op=translate"
    }

    /** Quita signos y espacios de los extremos; una sola palabra va en minúsculas. */
    fun clean(selection: String): String? {
        val trimmed = selection.trim().trim { !it.isLetterOrDigit() }
        if (trimmed.none { it.isLetter() }) return null
        val words = trimmed.split(Regex("\\s+"))
        return if (words.size == 1) trimmed.lowercase() else words.joinToString(" ")
    }
}
