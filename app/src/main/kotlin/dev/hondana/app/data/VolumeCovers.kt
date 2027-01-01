package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.isDetached
import dev.hondana.core.database.keepingVersion
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.RemoteKey
import dev.hondana.core.model.runCatchingCancellable
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Deja una portada guardada en el móvil, si no lo estaba ya. false si no se ha podido traer. */
fun interface CoverLoader {
    suspend fun load(url: String): Boolean
}

/**
 * Portada del tomo por el que se va: en «Seguir leyendo», en la biblioteca y en los widgets sale ese y no siempre el primero.
 *
 * - Si lo que toca es un tomo entero, la suya: la da el servidor o, si es un libro importado, el propio libro.
 * - Por capítulos sueltos, la del tomo en el que está el capítulo ([LooseVolumes]).
 * - Sin empezar, la del primero. La que da el servidor para la serie es a menudo la del último.
 * - Si no se sabe cuál es, o si lo que queda es un extra, la última que se supiera: al avanzar no se vuelve a la del principio.
 *
 * No cambia hasta tener la imagen en el móvil: sin red se sigue viendo la de antes, y no un hueco. Las de los tomos siguientes se traen
 * por adelantado, así que casi siempre cambia igual.
 */
class VolumeCovers(private val db: HondanaDatabase, private val sources: SourceManager, private val loader: CoverLoader, private val scope: CoroutineScope) {

    private val working = ConcurrentHashMap.newKeySet<String>()
    private val turns = Semaphore(PARALLEL)

    /** Recalcula la portada de una serie. Llamar cuando cambian sus capítulos o lo leído. No espera a que llegue la imagen. */
    suspend fun refresh(seriesId: Long) {
        val shelf = shelf(seriesId)
        val shown = db.seriesDao().get(seriesId)?.volumeCover
        val url = shelf.current.keepingVersion(shown)
        if (url == null || url.isFile()) {
            db.seriesDao().setVolumeCover(seriesId, url)
        } else if (url != shown) {
            // Mientras llega se puede pasar a otro tomo, o corregir por dónde se va.
            later("$seriesId $url") { if (loader.load(url) && shelf(seriesId).current == url) db.seriesDao().setVolumeCover(seriesId, url) }
        }
        val next = shelf.upcoming()
        if (next.isNotEmpty()) later("$seriesId") { next.all { loader.load(it) } }
    }

    suspend fun refreshAll() = db.seriesDao().library().forEach { refresh(it.id) }

    /** En segundo plano, de pocos en pocos, y sin repetir lo que ya esté en marcha. */
    private fun later(what: String, work: suspend () -> Unit) {
        if (!working.add(what)) return
        scope.launch {
            runCatchingCancellable { turns.withPermit { work() } }
            working.remove(what)
        }
    }

    /** La portada de cada capítulo de una serie, y por cuál se va (-1, por ninguno). */
    private class Shelf(private val chapters: List<ChapterEntity>, private val at: Int, private val cover: (ChapterEntity) -> String?) {
        val current: String? get() = (at downTo 0).firstNotNullOfOrNull { cover(chapters[it]) }

        /** Las de los tomos que vienen después, por orden. Sin empezar no hacen falta. */
        fun upcoming(): List<String> {
            if (chapters.none { it.isStarted }) return emptyList()
            val now = current
            return chapters.asSequence().drop(at + 1).mapNotNull(cover).filter { it != now && !it.isFile() }.distinct().take(AHEAD).toList()
        }
    }

    private suspend fun shelf(seriesId: Long): Shelf {
        val chapters = db.chapterDao().forSeries(seriesId)
        val source = chapters.firstOrNull()?.let { sources.await(it.sourceId) }
        val loose = db.seriesVolumesDao().get(seriesId)?.let(VolumeCatalog::read)?.let { LooseVolumes(chapters.filter(::isNumbered), it) }
        return Shelf(chapters, chapters.indexOf(place(chapters))) { chapter ->
            val key = RemoteKey(chapter.sourceId, chapter.remoteId)
            when {
                isNumbered(chapter) -> loose?.coverOf(chapter)
                !isWhole(chapter) || chapter.isDetached -> null
                chapter.sourceId == LocalLibrary.SOURCE_ID -> chapter.downloadedPath?.let { File(it).resolveSibling(LocalLibrary.COVER) }?.takeIf { it.exists() }?.imageUrl()
                // Los especiales van todos en el mismo volumen. Uno solo es la propia serie.
                isSpecial(chapter) -> source?.chapterCoverUrl(key)?.takeIf { chapters.size > 1 }
                else -> source?.volumeCoverUrl(key)
            }
        }
    }

    companion object {
        /** A partir de aquí, Kavita guarda los especiales. */
        private const val MAX_VOLUME = 10_000f
        private const val PARALLEL = 4

        /** De cuántos tomos más se trae la portada por adelantado. */
        private const val AHEAD = 3

        private fun String.isFile() = startsWith("file:")

        private val ChapterEntity.isStarted get() = isRead || lastPageRead > 0

        private fun isSpecial(chapter: ChapterEntity) = (chapter.volume ?: 0f) >= MAX_VOLUME

        /** Un tomo entero, con su propia portada: un libro, o un CBZ sin capítulos sueltos (Kavita le pone un número de capítulo negativo). */
        private fun isWhole(chapter: ChapterEntity): Boolean = when {
            chapter.sourceId == LocalLibrary.SOURCE_ID -> chapter.format == ChapterFormat.EPUB
            chapter.volume == null -> false
            else -> chapter.format == ChapterFormat.EPUB || !isSpecial(chapter) && chapter.number < 0f
        }

        /** Un capítulo suelto. También el 0, que suele ser el prólogo. */
        fun isNumbered(chapter: ChapterEntity): Boolean =
            chapter.format != ChapterFormat.EPUB && !isSpecial(chapter) && chapter.number >= 0f && chapter.number < MAX_VOLUME

        /** Por dónde se va. Sin empezar, por el primero. */
        fun place(chapters: List<ChapterEntity>): ChapterEntity? {
            val next = chapters.nextToRead()
            if (next == null || isWhole(next)) return next
            // El que sigue al más avanzado de los leídos, aunque otro de antes se haya quedado a medias.
            val loose = chapters.filter(::isNumbered).withoutStrayExtras()
            val last = loose.indexOfLast { it.isStarted }
            return when {
                last < 0 -> next
                loose[last].isRead -> loose.getOrNull(last + 1) ?: loose[last]
                else -> loose[last]
            }
        }
    }
}
