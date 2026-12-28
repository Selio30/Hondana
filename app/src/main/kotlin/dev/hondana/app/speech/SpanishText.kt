package dev.hondana.app.speech

/**
 * Escribe con letras lo que en español va con cifras o abreviado. La voz sabe leer «1995», pero calcula lo que dura por los signos que tiene
 * y lo dice atropellado.
 */
internal object SpanishText {

    fun spell(text: String): String = RULES.fold(text) { said, (what, how) -> what.replace(said, how) }

    private infix fun String.becomes(how: (MatchResult) -> String) = Pair(Regex(this), how)
    private infix fun String.becomes(words: String) = Pair(Regex(this)) { _: MatchResult -> words }
    private operator fun MatchResult.get(group: Int) = groupValues[group]

    /** Por orden: lo que lleva cifras y algo más, antes que las cifras solas. */
    private val RULES: List<Pair<Regex, (MatchResult) -> String>> by lazy {
        listOf(
            // Abreviaturas.
            "\\b[Ss]r\\." becomes "señor", "\\b[Ss]ra\\." becomes "señora", "\\b[Ss]rta\\." becomes "señorita", "\\b[Ss]res\\." becomes "señores",
            "\\b[Dd]r\\." becomes "doctor", "\\b[Dd]ra\\." becomes "doctora", "\\b[Pp]rof\\." becomes "profesor",
            "\\bEE\\. ?UU\\." becomes "Estados Unidos", "\\b[Pp]\\. ?ej\\." becomes "por ejemplo", "\\betc\\.(?=\\s*[\\p{Ll},;:)])" becomes "etcétera",
            "\\b[Cc]ap\\.(?=\\s*\\d)" becomes "capítulo", "\\b[Vv]ol\\.(?=\\s*\\d)" becomes "volumen", "\\b[Pp]ág\\.(?=\\s*\\d)" becomes "página",
            "\\b[Nn](?:\\.\\s?[º°]|[º°]|úm\\.)" becomes "número",
            // Números romanos: «Capítulo XIV», «Felipe II».
            "\\b((?i:capítulo|volumen|tomo|parte|libro|acto|siglo|nivel|fase|arco|episodio))\\s+([IVXLC]+)\\b" becomes { "${it[1]} ${cardinal(roman(it[2]))}" },
            "\\b(\\p{Lu}\\p{Ll}+)\\s+([IVX]{2,})\\b" becomes { m -> roman(m[2]).let { "${m[1]} ${ORDINALS.take(10).getOrNull(it - 1) ?: cardinal(it)}" } },
            // Los miles: «3.500» y, en muchas traducciones, «3,500».
            "(?<![\\d.,])\\d{1,3}(?:(?:\\.\\d{3})+|(?:,\\d{3})+)(?!\\d)" becomes { it.value.filter(Char::isDigit) },
            // Horas, ordinales, porcentajes, dinero, grados y medidas.
            "\\b([01]?\\d|2[0-4]):([0-5]\\d)\\b(?:\\s*h\\b\\.?)?" becomes { hour(it[1].toInt(), it[2].toInt()) },
            "\\b(\\d{1,2})\\.?\\s?(er|[ºª])(?!\\p{L})" becomes { ordinal(it[1].toInt(), it[2]) },
            "(\\d)\\s*%" becomes { "${it[1]} por ciento" },
            "\\b(\\d+)\\s*€" becomes { "${it[1]} ${counted(it[1], "euros")}" },
            "\\$\\s*(\\d+)\\b|\\b(\\d+)\\s*\\$" becomes { m -> (m[1] + m[2]).let { "$it ${if (it == "1") "dólar" else "dólares"}" } },
            "(\\d)\\s*°(?:\\s*[CF]\\b)?" becomes { "${it[1]} grados" },
            "\\b(\\d+)\\s*(km/h|km|kg|cm|mm|m|g|h|min)\\b(?!\\.\\d)" becomes { "${it[1]} ${counted(it[1], UNITS_OF.getValue(it[2]))}" },
            // Signos entre números o delante de ellos.
            "(\\d)\\s*/\\s*(?=\\d)" becomes { "${it[1]} de " },
            "(\\d)\\s*[-–]\\s*(?=\\d)" becomes { "${it[1]} a " },
            "(\\d)\\s*[x×]\\s*(?=\\d)" becomes { "${it[1]} por " },
            "(?<![\\p{L}\\d])[-−](?=\\d)" becomes "menos ",
            "\\s*\\+\\s*(?=\\d)" becomes " más ", "(?<=\\d)\\s*=\\s*" becomes " igual a ", "\\s&\\s" becomes " y ",
            "(\\d),(?=\\d{1,2}\\b(?![,.]?\\d))" becomes { "${it[1]} coma " },
            "(\\d)\\.(?=\\d{1,2}\\b(?![,.]?\\d))" becomes { "${it[1]} punto " },
            // Las cifras que queden, también las pegadas a letras: «Nv99».
            "(?<=\\p{L})(?=\\d)|(?<=\\d)(?=\\p{L})" becomes " ",
            "\\d+(?=(?:\\s+(\\p{L}+))?)" becomes { number(it.value, it[1].lowercase()) },
            // Siglas que no se pueden leer de corrido: «NPC», «VRMMORPG».
            "\\b(\\p{Lu}{2,9})s?\\b" becomes { m -> if (isSpelled(m[1])) m[1].map { LETTERS[it] ?: "$it" }.joinToString(" ") else m.value },
        )
    }

    /** El número [digits] delante de [next]: «veintiún años», «doscientas monedas», «el veintiuno de mayo». */
    private fun number(digits: String, next: String): String {
        if (digits.length > 12 || digits.length > 1 && digits[0] == '0') return digits.map { UNITS[it.digitToInt()] }.joinToString(" ")
        val n = digits.toLong()
        val said = cardinal(n)
        return when {
            next.isEmpty() || next in LINKS || n != 1L && !next.endsWith('s') -> said
            isFeminine(next.removeSuffix("s")) -> said.replace("cientos", "cientas").replace("quinientos", "quinientas").replace(ONE, "una")
            else -> short(said)
        }
    }

    private fun isFeminine(word: String): Boolean =
        word in FEMININE || word !in MASCULINE && (word.endsWith("a") || word.endsWith("ión") || word.endsWith("ione") || word.endsWith("dad") || word.endsWith("dade"))

    private val ONE = Regex("uno$")

    /** «Veintiún» y «un», que es como se dice delante de lo que se cuenta. */
    private fun short(said: String) = said.replace(Regex("veintiuno$"), "veintiún").replace(ONE, "un")

    private fun cardinal(n: Int): String = cardinal(n.toLong())

    fun cardinal(n: Long): String {
        fun rest(of: Long) = if (of > 0) " ${cardinal(of)}" else ""
        return when {
            n < 30 -> UNITS[n.toInt()]
            n < 100 -> TENS[(n / 10).toInt() - 3] + if (n % 10 > 0) " y ${cardinal(n % 10)}" else ""
            n == 100L -> "cien"
            n < 1_000 -> HUNDREDS[(n / 100).toInt() - 1] + rest(n % 100)
            n < 1_000_000 -> (if (n < 2_000) "mil" else "${short(cardinal(n / 1_000))} mil") + rest(n % 1_000)
            else -> (if (n < 2_000_000) "un millón" else "${short(cardinal(n / 1_000_000))} millones") + rest(n % 1_000_000)
        }
    }

    private fun ordinal(n: Int, mark: String): String {
        val said = ORDINALS.getOrNull(n - 1) ?: return cardinal(n)
        return when (mark) {
            "ª" -> said.dropLast(1) + "a"
            "er" -> said.dropLast(1)
            else -> said
        }
    }

    private fun hour(hours: Int, minutes: Int): String {
        val said = cardinal(hours).replace(ONE, "una")
        return when (minutes) {
            0 -> said
            15 -> "$said y cuarto"
            30 -> "$said y media"
            else -> "$said y ${cardinal(minutes)}"
        }
    }

    /** «1 kilómetro por hora», «2 kilómetros por hora». */
    private fun counted(amount: String, plural: String) = if (amount == "1") plural.replaceFirst(Regex("s\\b"), "") else plural

    private fun roman(text: String): Int {
        val values = text.map { ROMAN.getValue(it) }
        return values.indices.sumOf { i -> if (i < values.lastIndex && values[i] < values[i + 1]) -values[i] else values[i] }
    }

    /** «ESPADA» se lee; «NPC» y «VRMMORPG», letra a letra. */
    private fun isSpelled(word: String) = word in GAMES || word.none { it in VOWELS } || word.windowed(4).any { four -> four.none { it in VOWELS } }

    private const val VOWELS = "AEIOUÁÉÍÓÚÜY"
    private val GAMES = setOf("MMO", "MMORPG")
    private val LINKS = setOf(
        "a", "al", "con", "coma", "de", "del", "después", "e", "el", "en", "entonces", "entre", "era", "es", "fue", "igual", "jamás", "la", "las", "lo", "los",
        "más", "menos", "ni", "no", "o", "para", "pero", "por", "pues", "punto", "que", "se", "sin", "su", "sus", "tras", "tres", "u", "y", "ya",
    )
    private val MASCULINE = setOf("día", "mapa", "planeta", "idioma", "guardia", "centinela", "problema", "tema", "sistema", "poema", "programa", "kilograma")
    private val FEMININE = setOf("vez", "vece", "noche", "tarde", "mujer", "mujere", "calle", "clase", "parte", "torre", "nave", "llave", "base", "muerte", "flore", "voce", "luce")
    private val UNITS = (
        "cero uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciséis diecisiete dieciocho diecinueve " +
            "veinte veintiuno veintidós veintitrés veinticuatro veinticinco veintiséis veintisiete veintiocho veintinueve"
        ).split(' ')
    private val TENS = "treinta cuarenta cincuenta sesenta setenta ochenta noventa".split(' ')
    private val HUNDREDS = "ciento doscientos trescientos cuatrocientos quinientos seiscientos setecientos ochocientos novecientos".split(' ')
    private val ORDINALS = (
        "primero segundo tercero cuarto quinto sexto séptimo octavo noveno décimo undécimo duodécimo decimotercero decimocuarto " +
            "decimoquinto decimosexto decimoséptimo decimoctavo decimonoveno vigésimo"
        ).split(' ')
    private val ROMAN = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100)
    private val UNITS_OF = mapOf(
        "km/h" to "kilómetros por hora", "km" to "kilómetros", "kg" to "kilos", "cm" to "centímetros", "mm" to "milímetros",
        "m" to "metros", "g" to "gramos", "h" to "horas", "min" to "minutos",
    )
    private val LETTERS = (
        "A a B be C ce D de E e F efe G ge H hache I i J jota K ka L ele M eme N ene Ñ eñe O o P pe Q cu R erre S ese T te U u V uve " +
            "W uve_doble X equis Y i_griega Z zeta"
        ).split(' ').chunked(2).associate { (letter, name) -> letter[0] to name.replace('_', ' ') }
}
