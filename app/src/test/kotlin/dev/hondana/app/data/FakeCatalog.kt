package dev.hondana.app.data

import dev.hondana.tracker.anilist.Catalog
import dev.hondana.tracker.anilist.CatalogEntry

/** Catálogo de pega: encuentra las obras cuyo título contiene la primera palabra de lo que se busca. */
internal class FakeCatalog(private val entries: List<CatalogEntry>) : Catalog {
    val searched = mutableListOf<String>()
    override suspend fun byAniListIds(ids: Collection<Long>) = entries.filter { it.aniListId in ids }
    override suspend fun byMalIds(ids: Collection<Long>) = entries.filter { it.malId in ids }
    override suspend fun search(titles: Collection<String>): Map<String, List<CatalogEntry>> {
        searched += titles
        return titles.associateWith { t -> entries.filter { t.substringBefore(' ').lowercase() in it.title.lowercase() } }
    }
}
