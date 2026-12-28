package dev.hondana.app.speech

import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.util.Language
import org.readium.r2.shared.util.tokenizer.DefaultTextContentTokenizer
import org.readium.r2.shared.util.tokenizer.TextUnit
import org.readium.r2.shared.util.tokenizer.Tokenizer
import java.lang.Character.UnicodeScript

/** Prepara el texto de un libro para que lo diga una voz natural. */
internal object SpeechText {

    /** Guion de partir palabras, espacios de ancho cero y marcas de dirección. */
    private val INVISIBLE = Regex("[\\u00AD\\u200B-\\u200F\\u202A-\\u202E\\u2060\\uFEFF]")
    private val SPACES = Regex("[\\s\\p{Z}]+")
    private val APOSTROPHE = Regex("(?<=\\p{L})[’‘ʼ´`](?=\\p{L})")
    private val QUOTES = Regex("[«»“”„‟\"＂‘’‚‛「」『』〈〉《》【】]")
    private val DOTS = Regex("\\.{4,}|…+\\.*")

    /** El guion de los diálogos, aunque el libro use uno corto: «—¿Volverá? —preguntó Hana—. Han pasado…». El de «medio-dormido» se queda. */
    private val DASH = Regex("^\\s*[–-]+\\s*(?=\\D)|\\s*[—―]+\\s*|\\s+[–-]+(?:\\s+|(?=[\\p{L}¿¡(]))|[–-]+\\s*(?=[.,;:!?])|–\\s+")
    private val REPEATED = Regex("([!?¡¿,;:])\\1+")
    private val SPACE_BEFORE = Regex("\\s+(?=[,.;:!?])")

    /** Una coma pegada a otro signo, que ya hace la pausa. */
    private val EXTRA_COMMA = Regex(",(?=\\s*[.,;:!?])|(?<=[.;:!?¡¿])\\s*,")

    /**
     * Lo que hay que decir de [text]: sin comillas, guiones de diálogo ni símbolos, que se leerían mal, y en español con los números en letras.
     * Vacío si no hay nada que decir.
     */
    fun clean(text: String, language: String): String {
        val plain = text.replace(INVISIBLE, "").replace(SPACES, " ").replace(APOSTROPHE, "'").replace(QUOTES, "").replace(DOTS, "...")
        val said = DASH.replace(if (language == "es") SpanishText.spell(plain) else plain) { if (it.range.first == 0) "" else ", " }
            .filter { isSpoken(it, language) }
            .replace(SPACES, " ").replace(REPEATED, "$1").replace(SPACE_BEFORE, "").replace(EXTRA_COMMA, "")
            .trim(' ', ',', ';', ':')
        return if (said.any(Char::isLetterOrDigit)) said else ""
    }

    /** Letras, números, puntuación y los pocos símbolos que se dicen. Las japonesas solo las sabe leer hablando en japonés. */
    private fun isSpoken(c: Char, language: String): Boolean = when (c.category) {
        CharCategory.MATH_SYMBOL -> c in "+=×÷"
        CharCategory.OTHER_SYMBOL -> c == '°'
        CharCategory.MODIFIER_SYMBOL, CharCategory.SURROGATE, CharCategory.PRIVATE_USE, CharCategory.UNASSIGNED, CharCategory.FORMAT -> false
        CharCategory.CONTROL -> c.isWhitespace()
        else -> c !in "*_#|\\{}[]" && (language in ASIAN || UnicodeScript.of(c.code) !in EASTERN)
    }

    private val ASIAN = setOf("ja", "ko")
    private val EASTERN = setOf(UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.HANGUL)

    /**
     * Parte [text] en trozos de hasta [max] letras por donde se haría una pausa. Una frase larga tarda en hacerse, y cuando hace falta ya no
     * se puede esperar a tenerla entera.
     */
    fun pieces(text: String, max: Int): List<String> {
        val out = mutableListOf<String>()
        var rest = text
        while (rest.length > max) {
            val (start, end) = cut(rest, max, PAUSES + " ") ?: break
            out += start
            rest = end
        }
        return (out + rest).filter { it.any(Char::isLetterOrDigit) }
    }

    /** Separa el principio de [text], de hasta [max] letras, si hay un signo por donde cortarlo. Entre dos palabras no: se notaría. */
    fun start(text: String, max: Int): Pair<String, String>? = if (text.length > max) cut(text, max, PAUSES) else null

    private fun cut(text: String, max: Int, stops: List<String>): Pair<String, String>? {
        val window = text.substring(0, max)
        // Un trozo muy corto suena suelto.
        val at = stops.firstNotNullOfOrNull { signs -> window.indexOfLast { it in signs }.takeIf { it >= max / 3 } } ?: return null
        return text.substring(0, at + 1).trim() to text.substring(at + 1).trim()
    }

    /** Por dónde se corta, de mejor a peor. */
    private val PAUSES = listOf(".!?", ";:", ",")
}

/**
 * Parte los párrafos en frases como el de Readium, pero junta las muy cortas con la de al lado: «—¿Qué? —preguntó Hana—.» dicho en dos veces
 * suena cortado, y una frase de dos palabras cuesta casi lo mismo de hacer que una entera.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class SpeechTokenizer(language: Language?) : Tokenizer<String, IntRange> {
    private val sentences = DefaultTextContentTokenizer(TextUnit.Sentence, language)

    override fun tokenize(data: String): List<IntRange> = join(data, sentences.tokenize(data))

    companion object {
        /** Con menos letras, una frase no va sola. */
        private const val SHORT = 30

        /** Hasta donde se junta. */
        private const val LONG = 160

        /** Después de una abreviatura o una inicial no se acaba la frase. */
        private val ABBREVIATION = Regex("(?:^|[\\s¿¡(«“—])(?:(?i:Sra?|Srta|Sres|Dra?|Dña|Prof|St|Mrs?|Ms|vs|vol|cap|pág|núm)|\\p{Lu})\\.\\s*$")

        fun join(text: String, sentences: List<IntRange>): List<IntRange> {
            val out = mutableListOf<IntRange>()
            for (next in sentences) {
                val last = out.lastOrNull()
                if (last != null && belong(text, last, next)) out[out.lastIndex] = last.first..next.last else out += next
            }
            return out
        }

        private fun belong(text: String, a: IntRange, b: IntRange): Boolean {
            if (ABBREVIATION.containsMatchIn(text.substring(a))) return true
            return b.last - a.first < LONG && (letters(text, a) < SHORT || letters(text, b) < SHORT)
        }

        private fun letters(text: String, range: IntRange) = range.count { text[it].isLetterOrDigit() }
    }
}
