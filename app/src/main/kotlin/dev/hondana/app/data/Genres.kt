package dev.hondana.app.data

import dev.hondana.app.data.SourceVisibility.normalize
import dev.hondana.core.database.SeriesEntity

/** Géneros tal como se enseñan. Cada fuente los escribe a su manera («Action», «Accion», «Acción»): aquí son el mismo. */
object Genres {

    /** Los de una serie, sin repetir. */
    fun of(genres: String): List<String> = genres.split(',').map(String::trim).filter(String::isNotEmpty).map(::canonical).distinctBy(::normalize)

    /** El nombre en español si es de los habituales; si no, tal cual. */
    fun canonical(genre: String): String = SPANISH[normalize(genre)] ?: genre.trim()

    fun same(a: String, b: String): Boolean = normalize(canonical(a)) == normalize(canonical(b))

    /** Si alguno dice que es solo para adultos. «Ecchi» o «Mature» no bastan: los llevan series como Berserk. */
    fun isAdult(genres: String): Boolean = genres.split(',').any { normalize(it) in ADULT }

    private val ADULT = listOf(
        "+18", "R18", "NSFW", "Hentai", "Adult", "Adulto", "Adults", "Adultos", "Adults Only", "Solo adultos",
        "Erotic", "Erotica", "Erótico", "Porn", "Porno", "Pornographic", "Pornográfico", "Smut",
    ).mapTo(HashSet(), ::normalize)

    private val SPANISH: Map<String, String> = listOf(
        "Acción" to "Action", "Aventura" to "Adventure", "Comedia" to "Comedy", "Drama" to "Drama", "Fantasía" to "Fantasy",
        "Terror" to "Horror", "Misterio" to "Mystery", "Psicológico" to "Psychological", "Romance" to "Romance",
        "Ciencia ficción" to "Sci-Fi", "Ciencia ficción" to "Science Fiction", "Recuentos de la vida" to "Slice of Life", "Deportes" to "Sports",
        "Sobrenatural" to "Supernatural", "Suspense" to "Thriller", "Suspense" to "Suspenso", "Tragedia" to "Tragedy", "Vida escolar" to "School Life",
        "Artes marciales" to "Martial Arts", "Histórico" to "Historical", "Música" to "Music", "Magia" to "Magic", "Militar" to "Military",
        "Superpoderes" to "Super Power", "Demonios" to "Demons", "Vampiros" to "Vampires", "Samuráis" to "Samurai", "Juegos" to "Games",
    ).flatMap { (spanish, english) -> listOf(normalize(english) to spanish, normalize(spanish) to spanish) }.toMap()
}

/** Solo para adultos: lo que haya dicho el usuario y, si no ha dicho nada, lo que indiquen sus géneros. */
val SeriesEntity.isAdult: Boolean get() = adult ?: Genres.isAdult(genres)
