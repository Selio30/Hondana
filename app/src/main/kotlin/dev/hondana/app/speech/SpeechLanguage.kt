package dev.hondana.app.speech

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.content
import org.readium.r2.shared.util.Language
import java.lang.Character.UnicodeScript
import java.util.Locale

/**
 * En qué idioma hay que decir un libro. El que pone en su ficha no siempre es verdad: las traducciones de aficionados se quedan a menudo con el
 * del original, y una voz que habla todos los idiomas leería el español con acento inglés.
 */
internal object SpeechLanguage {

    /** Los que saben las voces naturales. */
    val SPOKEN = setOf(
        "ar", "bg", "cs", "da", "de", "el", "en", "es", "et", "fi", "fr", "hi", "hr", "hu", "id", "it",
        "ja", "ko", "lt", "lv", "nl", "pl", "pt", "ro", "ru", "sk", "sl", "sv", "tr", "uk", "vi",
    )

    /**
     * El de [publication], que se va a leer desde [from], o null si las voces naturales no lo saben. Al de la ficha solo se le lleva la contraria
     * si el texto lo hace en dos sitios: un libro en español puede empezar con una página de créditos en inglés.
     */
    suspend fun of(publication: Publication, from: Locator?): String? = withContext(Dispatchers.Default) {
        val declared = (publication.metadata.language ?: Language(Locale.getDefault())).removeRegion().code
        val middle = publication.readingOrder.getOrNull(publication.readingOrder.size / 2)?.let(publication::locatorFromLink)
        val seen = guess(sample(publication, from))
        val language = if (seen != null && seen != declared && guess(sample(publication, middle)) == seen) seen else declared
        language.takeIf { it in SPOKEN }
    }

    @OptIn(ExperimentalReadiumApi::class)
    private suspend fun sample(publication: Publication, from: Locator?): String = buildString {
        val content = publication.content(from)?.iterator() ?: return@buildString
        while (length < SAMPLE && content.hasNext()) (content.next() as? Content.TextElement)?.text?.let { append(it).append('\n') }
    }

    /** El idioma que se ve en [text], o null si no está claro. «ca» no lo saben las voces, pero hay que distinguirlo del español. */
    fun guess(text: String): String? {
        val script = text.filter(Char::isLetter).groupingBy { UnicodeScript.of(it.code) }.eachCount().maxByOrNull { it.value }?.key ?: return null
        SCRIPTS[script]?.let { return it }
        if (script != UnicodeScript.LATIN) return null
        val words = text.lowercase().split(NOT_LETTER).filter(String::isNotEmpty)
        val hits = COMMON.mapValues { (_, common) -> words.count { it in common } }.entries.sortedByDescending { it.value }
        val (best, second) = hits
        return best.key.takeIf { words.size >= FEW && best.value * 12 >= words.size && best.value * 2 >= second.value * 3 }
    }

    /** Una frase marcada en el libro como de otro idioma: se le hace caso solo si lo parece. */
    fun of(text: String, tagged: String?, book: String): String = tagged?.takeIf { it != book && it in SPOKEN && guess(text) == it } ?: book

    private val NOT_LETTER = Regex("[^\\p{L}\\p{M}]+")
    private const val SAMPLE = 4_000
    private const val FEW = 6

    private val SCRIPTS = mapOf(UnicodeScript.HIRAGANA to "ja", UnicodeScript.KATAKANA to "ja", UnicodeScript.HANGUL to "ko", UnicodeScript.GREEK to "el")

    /** Palabras de las que más salen en cada idioma y no en los parecidos. */
    private val COMMON = mapOf(
        "es" to "el los las y una del con pero qué más muy era está había lo su sus al él ella yo cuando porque también",
        "en" to "the and of to was that with his her you it for had not she he they is my",
        "pt" to "o os e um uma do da dos das em não com mas mais ele ela seu sua você foi eu no na",
        "fr" to "le les des et une est dans pas il elle qui pour du avec sur je vous au mais était",
        "it" to "il gli e di che non è della per sono una un ma si più lui lei era io nel",
        "de" to "der die und das nicht ist ein eine ich sie mit den zu er war auf es dem sich",
        "ca" to "els les i amb és però més una del seu seva què no per això ell ella perquè",
    ).mapValues { (_, words) -> words.split(' ').toSet() }
}
