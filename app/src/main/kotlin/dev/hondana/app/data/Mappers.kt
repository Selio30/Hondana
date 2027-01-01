package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.isDetached
import dev.hondana.core.model.Chapter
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingMode
import dev.hondana.core.model.RemoteKey
import dev.hondana.core.model.Series
import kotlin.math.floor

val SeriesEntity.key: RemoteKey get() = RemoteKey(sourceId, remoteId)

fun Series.toEntity(): SeriesEntity = SeriesEntity(
    sourceId = key.sourceId,
    remoteId = key.remoteId,
    title = title,
    kind = kind,
    coverUrl = coverUrl,
    summary = summary,
    authors = authors.joinToString(", "),
    genres = genres.joinToString(", "),
    status = status,
    externalLinks = externalLinks.joinToString("\n"),
    remoteUnread = unreadCount,
    identity = identity,
)

fun Chapter.toEntity(seriesId: Long): ChapterEntity = ChapterEntity(
    seriesId = seriesId,
    sourceId = key.sourceId,
    remoteId = key.remoteId,
    title = title,
    number = number,
    volume = volume,
    pageCount = pageCount,
    isRead = isRead,
    lastPageRead = lastPageRead,
    format = format,
    uploadedAtEpochMs = uploadedAtEpochMs,
    fileSinceEpochMs = fileSinceEpochMs,
)

/** Lo que pueden no cuadrar los relojes del servidor y del móvil. */
internal const val CLOCK_MARGIN_MS = 5 * 60_000L

/**
 * ¿Es otro archivo el que tiene ahora el servidor ([remote])? Tiene que haber llegado después de mirarlo por última vez y de leerlo. Si es otro el
 * capítulo (Kavita lo ha creado de nuevo), consta sin leer porque ha perdido lo leído, no porque sea distinto: no se sabe.
 */
private fun ChapterEntity.isReplacedBy(remote: ChapterEntity): Boolean {
    val since = remote.fileSinceEpochMs?.takeIf { remoteId == remote.remoteId } ?: return false
    val known = fileSinceEpochMs ?: uploadedAtEpochMs ?: return false
    return since - maxOf(known, readAtEpochMs ?: 0) > CLOCK_MARGIN_MS
}

/** Para pedírselo al servidor, que tiene que saber cuál es: ver [OtherServerException]. */
fun ChapterEntity.toModel(series: SeriesEntity): Chapter = Chapter(
    key = if (isDetached || series.isDetached) throw OtherServerException() else RemoteKey(sourceId, remoteId),
    seriesKey = series.key,
    title = title,
    number = number,
    volume = volume,
    pageCount = pageCount,
    isRead = isRead,
    lastPageRead = lastPageRead,
    uploadedAtEpochMs = uploadedAtEpochMs,
    format = format,
    fileSinceEpochMs = fileSinceEpochMs,
)

/**
 * Combina un capítulo local con su versión remota.
 * - Si hay un cambio local pendiente de enviar, manda el local.
 * - Si en el servidor hay otro archivo y consta sin leer, manda el servidor: lo que se leyó era el de antes.
 * - Si no, gana el progreso más avanzado (puede venir de otro dispositivo).
 * Los demás datos solo locales (descarga, locator) se conservan siempre.
 */
fun mergeChapter(local: ChapterEntity, remote: ChapterEntity, hasPendingLocalChange: Boolean): ChapterEntity {
    val base = remote.copy(
        id = local.id,
        seriesId = local.seriesId,
        locator = local.locator,
        downloadedPath = local.downloadedPath,
        readAtEpochMs = local.readAtEpochMs,
        bookmarked = local.bookmarked,
        pageCount = remote.pageCount?.takeIf { it > 0 } ?: local.pageCount,
    )
    return when {
        hasPendingLocalChange -> base.copy(isRead = local.isRead, lastPageRead = local.lastPageRead)
        !remote.isRead && remote.lastPageRead == 0 && local.isReplacedBy(remote) -> base.copy(isRead = false, lastPageRead = 0, locator = null, readAtEpochMs = null)
        else -> base.copy(
            isRead = local.isRead || remote.isRead,
            lastPageRead = maxOf(local.lastPageRead, remote.lastPageRead),
        )
    }
}

/** ¿Se ha leído más de este capítulo que de [other]? */
fun ChapterEntity.isAheadOf(other: ChapterEntity): Boolean = isRead && !other.isRead || lastPageRead > other.lastPageRead

/** Cómo se lee una serie: como se haya elegido en ella o, si no, según su tipo. [default]: el elegido en Ajustes para el manga. */
fun SeriesEntity.effectiveReadingMode(default: ReadingMode = ReadingMode.PAGED_RTL): ReadingMode = readingMode ?: when {
    kind == MediaKind.LIGHT_NOVEL -> ReadingMode.VERTICAL
    WEBTOON_HINTS.any { genres.contains(it, ignoreCase = true) } -> ReadingMode.WEBTOON
    else -> default
}

/** Lo que se guarda al elegir [mode] en una serie: nada si es el que ya le tocaba, para que siga lo que se cambie en Ajustes. */
fun SeriesEntity.ownReadingMode(mode: ReadingMode, default: ReadingMode): ReadingMode? =
    mode.takeIf { it != copy(readingMode = null).effectiveReadingMode(default) }

private val WEBTOON_HINTS = listOf("webtoon", "manhwa", "manhua", "long strip", "full color")

/** Capítulo por el que continuar: el primero en curso o, si no, el primero sin leer. */
fun List<ChapterEntity>.nextToRead(): ChapterEntity? =
    firstOrNull { !it.isRead && it.lastPageRead > 0 } ?: firstOrNull { !it.isRead } ?: lastOrNull()

/**
 * Sin los extras que se han marcado de paso con otros capítulos y no dicen por dónde se va, como el 113.5 yendo por el 51: el 113 está sin leer
 * o, si aún no ha llegado, queda muy lejos de lo leído. Un capítulo que va por partes no es un extra, porque no hay un entero con su número.
 */
fun List<ChapterEntity>.withoutStrayExtras(): List<ChapterEntity> {
    val unread = filterNot { it.isRead }.mapTo(HashSet()) { it.number }
    val sensible = filterNot { it.isRead && it.isPart && floor(it.number) in unread }
    var reached = sensible.filter { it.isRead && !it.isPart }.maxOfOrNull { it.number } ?: return sensible
    val far = sensible.filter { it.isRead && it.number > reached }.sortedBy { it.number }
        .dropWhile { part -> (part.number - reached <= MAX_EXTRA_JUMP).also { if (it) reached = part.number } }
    return sensible - far.toSet()
}

private val ChapterEntity.isPart get() = number % 1 != 0f
private const val MAX_EXTRA_JUMP = 10f
