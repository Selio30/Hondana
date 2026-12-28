package dev.hondana.app.speech

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.TextContentTokenizer
import org.readium.r2.shared.publication.services.content.content
import org.readium.r2.shared.util.Language
import org.readium.r2.shared.util.tokenizer.Tokenizer

/** Una frase del libro. [language]: si no es el del libro. */
internal data class Sentence(val text: String, val language: Language?, val endsParagraph: Boolean)

/**
 * Las frases que vienen detrás de la que se lee, para tener hecha su voz antes de que haga falta. Readium las pide de una en una y no dice
 * cuál es la siguiente, así que se recorre el libro por delante, partiéndolo igual que él.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class UpcomingSentences(
    private val publication: Publication,
    private val language: Language?,
    private val tokenizer: (Language?) -> Tokenizer<String, IntRange>,
) {
    private val lock = Mutex()
    private var content: Content.Iterator? = null
    private val next = ArrayDeque<Sentence>()

    /** La frase [spoken], que se está leyendo en [place], y las [count] que la siguen. Vacía si no se encuentra. */
    suspend fun from(spoken: String, place: Locator?, count: Int): List<Sentence> = withContext(Dispatchers.Default) {
        lock.withLock {
            if (!reach(spoken, near = SKIPS)) {
                content = place?.let { publication.content(it) }?.iterator()
                next.clear()
                if (!reach(spoken, near = PARAGRAPH)) return@withLock emptyList()
            }
            fill(count + 1)
            next.take(count + 1)
        }
    }

    /** Deja [spoken] la primera, si está entre las [near] que vienen. */
    private suspend fun reach(spoken: String, near: Int): Boolean {
        for (i in 0 until near) {
            fill(i + 1)
            if (i >= next.size) return false
            if (next[i].text == spoken) {
                repeat(i) { next.removeFirst() }
                return true
            }
        }
        return false
    }

    private suspend fun fill(count: Int) {
        val content = content ?: return
        while (next.size < count && content.hasNext()) next += sentences(content.next())
    }

    /** Lo mismo que hace Readium con cada elemento: las frases que tengan algo que decir. */
    private fun sentences(element: Content.Element): List<Sentence> {
        val texts = TextContentTokenizer(language, overrideContentLanguage = false, textTokenizerFactory = tokenizer).tokenize(element).flatMap { part ->
            when (part) {
                is Content.TextElement -> part.segments.map { it.text to it.language }
                is Content.TextualElement -> listOf(part.text.orEmpty() to null)
                else -> emptyList()
            }
        }.filter { (text) -> text.any(Char::isLetterOrDigit) }
        return texts.mapIndexed { i, (text, language) -> Sentence(text, language?.takeIf { it != publication.metadata.language }, i == texts.lastIndex) }
    }

    private companion object {
        /** Frases que se pueden haber saltado sin tener que volver a buscar el sitio. */
        const val SKIPS = 4

        /** Hasta dónde se busca desde el principio de su párrafo. */
        const val PARAGRAPH = 60
    }
}
