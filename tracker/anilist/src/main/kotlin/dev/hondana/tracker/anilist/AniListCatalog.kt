package dev.hondana.tracker.anilist

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient

/** Ficha pública de una obra, con su equivalente en MyAnimeList. */
data class CatalogEntry(
    val aniListId: Long,
    val malId: Long?,
    val title: String,
    /** Los demás nombres de la obra: romaji, inglés, japonés y sinónimos. */
    val otherTitles: List<String>,
    val isNovel: Boolean,
    val year: Int?,
    val coverUrl: String?,
)

/** Consulta de obras para reconocer las de la biblioteca. */
interface Catalog {
    suspend fun byAniListIds(ids: Collection<Long>): List<CatalogEntry>
    suspend fun byMalIds(ids: Collection<Long>): List<CatalogEntry>

    /** Resultados de cada título, de más a menos parecido. */
    suspend fun search(titles: Collection<String>): Map<String, List<CatalogEntry>>
}

/** Catálogo público de AniList: no necesita sesión y conoce también los ids de MyAnimeList. */
class AniListCatalog(private val client: OkHttpClient, private val endpoint: String = AniListTracker.ENDPOINT) : Catalog {

    override suspend fun byAniListIds(ids: Collection<Long>) = byIds("id_in", ids)

    override suspend fun byMalIds(ids: Collection<Long>) = byIds("idMal_in", ids)

    private suspend fun byIds(filter: String, ids: Collection<Long>): List<CatalogEntry> = ids.distinct().chunked(PAGE).flatMap { page ->
        client.aniList(
            endpoint,
            "query (${'$'}ids: [Int]) { Page(perPage: $PAGE) { media($filter: ${'$'}ids, type: MANGA) { $FIELDS } } }",
            buildJsonObject { put("ids", JsonArray(page.map(::JsonPrimitive))) },
        ).entries("Page")
    }

    /** Varios títulos en cada petición: AniList solo admite unas decenas de peticiones por minuto. */
    override suspend fun search(titles: Collection<String>) = titles.distinct().chunked(SEARCHES).flatMap { group ->
        val params = group.indices.joinToString { "${'$'}q$it: String" }
        val searches = group.indices.joinToString(" ") { "q$it: Page(perPage: 10) { media(search: ${'$'}q$it, type: MANGA) { $FIELDS } }" }
        val variables = buildJsonObject { group.forEachIndexed { i, title -> put("q$i", JsonPrimitive(title.take(MAX_QUERY))) } }
        val data = client.aniList(endpoint, "query ($params) { $searches }", variables)
        group.mapIndexed { i, title -> title to data.entries("q$i") }
    }.toMap()

    private fun JsonObject.entries(page: String): List<CatalogEntry> =
        this[page]!!.jsonObject["media"]!!.jsonArray.map { it.jsonObject.toEntry() }

    private fun JsonObject.toEntry(): CatalogEntry {
        val titles = this["title"]?.obj()
        val names = listOf("userPreferred", "romaji", "english", "native").mapNotNull { titles?.string(it) } +
            this["synonyms"]?.jsonArray.orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        return CatalogEntry(
            aniListId = int("id")!!.toLong(),
            malId = int("idMal")?.toLong(),
            title = names.firstOrNull() ?: "Sin título",
            otherTitles = names.drop(1).distinct(),
            isNovel = string("format") == "NOVEL",
            year = this["startDate"]?.obj()?.int("year"),
            coverUrl = this["coverImage"]?.obj()?.string("medium"),
        )
    }

    private companion object {
        const val PAGE = 50
        const val SEARCHES = 10
        const val MAX_QUERY = 100
        const val FIELDS = "id idMal format title { userPreferred romaji english native } synonyms startDate { year } coverImage { medium }"
    }
}
