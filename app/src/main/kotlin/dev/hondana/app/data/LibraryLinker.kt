package dev.hondana.app.data

import dev.hondana.app.data.SourceVisibility.normalize as comparable
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.tracker.anilist.Catalog
import dev.hondana.tracker.anilist.CatalogEntry
import dev.hondana.tracker.mangaupdates.MangaUpdatesTracker
import dev.hondana.tracker.mal.malIdFromUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Propuesta para vincular una serie de la biblioteca. [ids]: tracker → id de la obra en él, solo de los trackers
 * que le faltan. Vacío si no se ha encontrado.
 */
data class LinkProposal(
    val series: SeriesEntity,
    val match: Match,
    val ids: Map<String, Long> = emptyMap(),
    /** Ficha encontrada; null si solo se sabe el id. */
    val found: CatalogEntry? = null,
) {
    enum class Match {
        /** El servidor trae el enlace, o la serie ya está vinculada en el otro tracker. */
        EXACT,

        /** Hay una obra con el mismo título, sin contar signos ni mayúsculas. */
        SAME_TITLE,

        /** Lo más parecido que se ha encontrado: hay que mirarlo. */
        SIMILAR,
        NONE,
    }
}

/** Cuántas series se han vinculado, el título de las que no y por qué falló la primera. */
data class LinkReport(val linked: Int, val failed: List<String> = emptyList(), val reason: String? = null)

/**
 * Vincula de una vez las series de la biblioteca con los trackers que tengan sesión. Primero se proponen
 * ([propose]) y solo se vincula lo que se elija ([link]).
 */
class LibraryLinker(
    private val db: HondanaDatabase,
    private val tracks: TrackRepository,
    private val catalog: Catalog,
    /** Trae del servidor la ficha (con sus enlaces) y los capítulos leídos de una serie. */
    private val load: suspend (seriesId: Long) -> Unit,
) {
    private data class Pending(
        val series: SeriesEntity,
        val missing: List<String>,
        val aniListId: Long?,
        val malId: Long?,
        /** Solo si el servidor trae su enlace: por el título no se busca, que admite dos búsquedas por segundo. */
        val mangaUpdatesId: Long?,
    ) {
        val known get() = aniListId != null || malId != null
    }

    /** Busca cada serie a la que le falte algún tracker. No cambia nada en las listas. */
    suspend fun propose(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<LinkProposal> {
        val loggedIn = tracks.loggedIn()
        val links = db.trackLinkDao().all().groupBy { it.seriesId }
        val incomplete = db.seriesDao().library().filter { s -> links[s.id].orEmpty().count { it.tracker in loggedIn } < loggedIn.size }
        val pending = checked(loaded(incomplete, onProgress).map { pending(it, links[it.id].orEmpty(), loggedIn) })

        val byAniList = catalog.byAniListIds(pending.mapNotNull { it.aniListId }).associateBy { it.aniListId }
        val byMal = catalog.byMalIds(pending.filter { it.aniListId == null }.mapNotNull { it.malId }).associateBy { it.malId }
        val byTitle = catalog.search(pending.filterNot { it.known }.map { it.series.title })
        return pending.map { p ->
            if (p.known) p.exact(p.aniListId?.let(byAniList::get) ?: p.malId?.let(byMal::get))
            else p.byTitle(byTitle[p.series.title].orEmpty())
        }.sortedBy { comparable(it.series.title) }
    }

    /** El enlace a MangaUpdates de una novela suele llevar a su manga, y allí son dos obras: se mira de qué es, de pocos en pocos. */
    private suspend fun checked(pending: List<Pending>): List<Pending> = coroutineScope {
        pending.chunked(PARALLEL).flatMap { group ->
            group.map { p ->
                async {
                    val id = p.mangaUpdatesId?.takeIf { TrackRepository.MANGAUPDATES in p.missing } ?: return@async p.copy(mangaUpdatesId = null)
                    val found = tracks.lookup(TrackRepository.MANGAUPDATES, id)
                    p.copy(mangaUpdatesId = id.takeIf { found != null && (found.mediaType == NOVEL) == p.series.isNovel })
                }
            }.awaitAll()
        }
    }

    /** Las que nunca se han abierto no tienen aún ni enlaces ni capítulos: se piden antes, de pocas en pocas. */
    private suspend fun loaded(series: List<SeriesEntity>, onProgress: (Int, Int) -> Unit): List<SeriesEntity> = coroutineScope {
        val (new, known) = series.partition { it.detailsSyncedAtEpochMs == null }
        var done = 0
        known + new.chunked(PARALLEL).flatMap { group ->
            group.map { s ->
                async {
                    // Si el servidor no responde se buscará por el título.
                    runCatchingCancellable { load(s.id) }
                    db.seriesDao().get(s.id) ?: s
                }
            }.awaitAll().also { done += group.size; onProgress(done, new.size) }
        }
    }

    private fun pending(series: SeriesEntity, links: List<TrackLinkEntity>, loggedIn: List<String>): Pending {
        val linked = links.associate { it.tracker to it.remoteId }
        val urls = series.externalLinks.lines()
        return Pending(
            series = series,
            missing = loggedIn - linked.keys,
            aniListId = linked[TrackRepository.ANILIST] ?: urls.firstNotNullOfOrNull(AniListLoginCoordinator::idFromUrl),
            malId = linked[TrackRepository.MAL] ?: urls.firstNotNullOfOrNull(::malIdFromUrl),
            mangaUpdatesId = urls.firstNotNullOfOrNull(MangaUpdatesTracker::idFromUrl),
        )
    }

    private fun Pending.exact(found: CatalogEntry?): LinkProposal {
        // Un enlace al manga en una novela (o al revés) está mal puesto: que lo decida el usuario.
        val match = if (found == null || found.isNovel == series.isNovel) LinkProposal.Match.EXACT else LinkProposal.Match.SIMILAR
        return proposal(match, found, aniListId ?: found?.aniListId, malId ?: found?.malId)
    }

    private fun Pending.byTitle(results: List<CatalogEntry>): LinkProposal {
        val (found, match) = bestMatch(series, results) ?: return proposal(LinkProposal.Match.EXACT, null, null, null)
        return proposal(match, found, found.aniListId, found.malId)
    }

    private fun Pending.proposal(match: LinkProposal.Match, found: CatalogEntry?, aniListId: Long?, malId: Long?): LinkProposal {
        val ids = buildMap {
            if (malId != null) put(TrackRepository.MAL, malId)
            if (aniListId != null) put(TrackRepository.ANILIST, aniListId)
            if (mangaUpdatesId != null) put(TrackRepository.MANGAUPDATES, mangaUpdatesId)
        }.filterKeys { it in missing }
        return if (ids.isEmpty()) LinkProposal(series, LinkProposal.Match.NONE) else LinkProposal(series, match, ids, found)
    }

    /** Vincula lo elegido. Sube lo que ya se hubiera leído si va por delante del tracker, como al vincular a mano. */
    suspend fun link(chosen: List<LinkProposal>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): LinkReport {
        val failed = mutableListOf<String>()
        var reason: String? = null
        chosen.forEachIndexed { i, proposal ->
            val results = proposal.ids.map { (tracker, id) -> runCatchingCancellable { tracks.link(tracker, proposal.series.id, id) } }
            results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { error ->
                failed += proposal.series.title
                reason = reason ?: error.userMessage()
            }
            onProgress(i + 1, chosen.size)
        }
        return LinkReport(linked = chosen.size - failed.size, failed = failed, reason = reason)
    }

    companion object {
        private const val PARALLEL = 4
        private const val NOVEL = "novel"

        private val SeriesEntity.isNovel get() = kind == MediaKind.LIGHT_NOVEL

        /** La obra que mejor encaja con la serie: un manga no se vincula con la novela del mismo título ni al revés. */
        fun bestMatch(series: SeriesEntity, results: List<CatalogEntry>): Pair<CatalogEntry, LinkProposal.Match>? {
            val sameKind = results.filter { it.isNovel == series.isNovel }
            val wanted = comparable(series.title)
            val same = sameKind.firstOrNull { entry -> (entry.otherTitles + entry.title).any { comparable(it) == wanted } }
            return if (same != null) same to LinkProposal.Match.SAME_TITLE
            else sameKind.firstOrNull()?.let { it to LinkProposal.Match.SIMILAR }
        }
    }
}
