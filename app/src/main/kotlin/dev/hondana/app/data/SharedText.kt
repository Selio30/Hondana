package dev.hondana.app.data

import dev.hondana.app.data.SourceVisibility.normalize
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.tracker.anilist.Catalog
import dev.hondana.tracker.anilist.CatalogEntry
import dev.hondana.tracker.mal.malIdFromUrl
import java.net.URLDecoder

/** Qué hacer con lo que se comparte con Hondana desde otra app. */
sealed interface Shared {
    /** Ya está en la biblioteca: se abre su ficha. */
    data class InLibrary(val seriesId: Long) : Shared

    /**
     * Buscarlo para añadirlo. [sure]: el título es de fiar y se busca sin preguntar; si no, antes se puede corregir.
     * [title] vacío: el enlace no dice de qué obra es.
     */
    data class Find(val title: String, val novel: Boolean = false, val sure: Boolean = false) : Shared
}

/** Reconoce la obra de un texto o un enlace compartido (MyAnimeList, AniList, una web de mangas, un mensaje…). */
class SharedText(private val db: HondanaDatabase, private val catalog: Catalog) {

    suspend fun resolve(text: String, subject: String? = null): Shared {
        // Sin conexión queda el título que se pueda sacar del propio texto.
        val entry = runCatchingCancellable { lookup(text) }.getOrNull()
        val titles = entry?.let { listOf(it.title) + it.otherTitles } ?: listOf(guessTitle(text, subject))
        inLibrary(entry, titles)?.let { return Shared.InLibrary(it) }
        return Shared.Find(titles.first(), novel = entry?.isNovel == true, sure = entry != null)
    }

    private suspend fun lookup(text: String): CatalogEntry? =
        AniListLoginCoordinator.idFromUrl(text)?.let { catalog.byAniListIds(listOf(it)).firstOrNull() }
            ?: malIdFromUrl(text)?.let { catalog.byMalIds(listOf(it)).firstOrNull() }

    private suspend fun inLibrary(entry: CatalogEntry?, titles: List<String>): Long? {
        val library = db.seriesDao().library()
        if (entry != null) {
            val linked = db.trackLinkDao().all().filter {
                it.tracker == TrackRepository.ANILIST && it.remoteId == entry.aniListId || it.tracker == TrackRepository.MAL && it.remoteId == entry.malId
            }.mapTo(HashSet()) { it.seriesId }
            library.firstOrNull { it.id in linked }?.let { return it.id }
        }
        val wanted = titles.map(::normalize).filterTo(HashSet()) { it.isNotEmpty() }
        return library.firstOrNull { normalize(it.title) in wanted && (entry == null || entry.isNovel == (it.kind == MediaKind.LIGHT_NOVEL)) }?.id
    }

    companion object {
        private const val MAX_TITLE = 100
        private val URL = Regex("""https?://\S+""")
        private val SEPARATOR = Regex("""\s+[|·•–—-]\s+""")

        /** Trozos de un título de página que hablan de la web y no de la obra: «Berserk | Manga - MyAnimeList.net». */
        private val ABOUT_SITE = Regex(
            """(?i)\b(manga\w*|manhwa|leer|read|online|gratis|free|webtoons?|myanimelist\S*|anilist|novelas?|light novels?|cap[ií]tulos?|chapters?|scans?|oficial|official|amazon\S*|wikipedia|reddit|tmo\w*)\b""",
        )

        /** Redes donde la dirección no lleva el nombre de la obra, sino el de quien lo publica. */
        private val NO_TITLE = Regex("""(?i)^(www\.|m\.|mobile\.)?(x|twitter|t|youtube|youtu|instagram|facebook|tiktok|telegram|whatsapp)\.\w+$""")
        private val GENERIC = setOf("manga", "mangas", "title", "titles", "series", "serie", "comic", "comics", "list", "viewer", "read", "comments", "library", "biblioteca", "novel", "novela")

        /** El título más probable: lo escrito, el título de la página o, si solo hay un enlace, lo que diga su dirección. */
        fun guessTitle(text: String, subject: String?): String {
            val written = text.replace(URL, " ").lines().map(String::trim).firstOrNull { it.isNotEmpty() }
            val title = clean(written ?: subject.orEmpty()).ifEmpty { URL.find(text)?.value?.let(::fromUrl).orEmpty() }
            return title.take(MAX_TITLE).trim()
        }

        private fun clean(title: String): String =
            title.split(SEPARATOR).dropLastWhile { ABOUT_SITE.containsMatchIn(it) }.joinToString(" - ").trim(' ', '"', '«', '»', '“', '”', ':')

        private fun fromUrl(url: String): String {
            val path = url.substringAfter("://").substringBefore('?').substringBefore('#').split('/')
            if (NO_TITLE.matches(path.first())) return ""
            return path.drop(1)
                .map { part -> runCatching { URLDecoder.decode(part, "UTF-8") }.getOrDefault(part).replace(Regex("[-_+]+"), " ").trim() }
                .lastOrNull { part -> part.count(Char::isLetter) > 2 && part.lowercase() !in GENERIC && !Regex("""[0-9a-f ]{20,}""").matches(part) }
                .orEmpty()
        }
    }
}
