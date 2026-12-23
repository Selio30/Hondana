package dev.hondana.app.ui.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.content
import kotlin.math.abs

/**
 * Por dónde empezar a leer en voz alta.
 *
 * El motor de voz no entiende la posición del lector y arrancaba al principio del capítulo. Aquí se busca,
 * entre los párrafos del capítulo tal como los ve el motor, el que está en pantalla.
 */
@OptIn(ExperimentalReadiumApi::class)
internal object SpeechStart {

    /** [visible] es lo primero que se ve; [current], la posición de lectura. */
    suspend fun find(publication: Publication, visible: Locator?, current: Locator?): Locator? = withContext(Dispatchers.Default) {
        val base = visible ?: current ?: return@withContext null
        val chapter = base.href.removeFragment()
        val fromStart = base.copy(locations = Locator.Locations(), text = Locator.Text())
        val content = publication.content(fromStart)?.iterator() ?: return@withContext base
        val paragraphs = ArrayList<Content.TextElement>()
        while (content.hasNext()) {
            val element = content.next()
            if (element.locator.href.removeFragment() != chapter) break
            if (element is Content.TextElement) paragraphs += element
        }
        val progression = current?.takeIf { it.href.removeFragment() == chapter }?.locations?.progression
        val index = pick(paragraphs.map { it.text.orEmpty() }, visible?.text?.highlight, progression)
        index?.let { paragraphs[it].locator } ?: base
    }

    /**
     * Párrafo que corresponde a [visible], o null si no hay ninguno. Lo visible puede ser un bloque con
     * varios párrafos seguidos. Si el texto se repite (o no aparece) decide el avance en el capítulo.
     */
    fun pick(paragraphs: List<String>, visible: String?, progression: Double?): Int? {
        if (paragraphs.isEmpty()) return null
        val expected = ((progression ?: 0.0) * paragraphs.size).toInt().coerceIn(paragraphs.indices)
        val wanted = letters(visible.orEmpty())
        if (wanted.isEmpty()) return expected
        val texts = paragraphs.map(::letters)
        return texts.indices.mapNotNull { first -> blockEnd(texts, first, wanted)?.let { last -> expected.coerceIn(first, last) } }
            .minByOrNull { abs(it - expected) } ?: holding(texts, wanted.take(ENOUGH), expected) ?: expected
    }

    /** El párrafo en el que empiezan esas palabras: por dónde se quedó la voz o la primera línea de una página. */
    private fun holding(texts: List<String>, words: String, expected: Int): Int? {
        val all = texts.joinToString("")
        val starts = texts.runningFold(0) { at, text -> at + text.length }
        return generateSequence(all.indexOf(words)) { all.indexOf(words, it + 1) }.takeWhile { it >= 0 }
            .map { at -> texts.indices.last { starts[it] <= at && texts[it].isNotEmpty() } }
            .minByOrNull { abs(it - expected) }
    }

    /** Último párrafo del bloque que empieza en [first] y cuyo texto es exactamente [wanted], o null. */
    private fun blockEnd(texts: List<String>, first: Int, wanted: String): Int? {
        if (texts[first].isEmpty()) return null
        var matched = 0
        for (i in first..texts.lastIndex) {
            if (!wanted.startsWith(texts[i], matched)) return null
            matched += texts[i].length
            if (matched == wanted.length) return i
        }
        return null
    }

    /** Solo letras y números: el lector y el motor no parten igual los espacios ni los signos. */
    private fun letters(text: String) = text.filter(Char::isLetterOrDigit)

    /** Letras que bastan para reconocer un sitio: con más, una llamada a una nota ya no dejaría encontrarlo. */
    private const val ENOUGH = 40
}
