package dev.hondana.app.data

import dev.hondana.core.database.DETACHED
import dev.hondana.core.database.SyncQueueEntity
import dev.hondana.core.model.runCatchingCancellable
import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.CategoryEntity
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.ReadingLogEntity
import dev.hondana.core.database.SeriesCategoryEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingMode
import dev.hondana.core.model.ReadingStatus
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Copia de seguridad de lo que es del usuario: biblioteca, progreso, estados, categorías, citas,
 * vínculos con MAL, estadísticas y ajustes de lectura. NO incluye API keys ni contraseñas, ni los
 * archivos descargados. Se guarda como JSON comprimido (.hondana).
 */
class Backup(private val context: Context, private val db: HondanaDatabase, private val settings: SettingsRepository) {

    data class Report(val series: Int, val chapters: Int, val skippedLocal: Int)

    /** Escribe la copia. Devuelve cuántas series lleva. */
    suspend fun export(out: OutputStream): Int = withContext(Dispatchers.IO) {
        val file = snapshot()
        GZIPOutputStream(out).use { it.write(JSON.encodeToString(BackupFile.serializer(), file).toByteArray()) }
        file.series.size
    }

    suspend fun restore(source: Uri): Report = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(source)?.use { input ->
            val buffered = input.buffered()
            buffered.mark(2)
            val gzip = buffered.read() == 0x1f && buffered.read() == 0x8b
            buffered.reset()
            (if (gzip) GZIPInputStream(buffered) else buffered).readBytes().decodeToString()
        } ?: throw IOException("No se pudo leer la copia")
        val file = runCatchingCancellable { JSON.decodeFromString(BackupFile.serializer(), text) }
            .getOrElse { throw IOException("No es una copia de Hondana válida") }
        if (file.version > VERSION) throw IOException("La copia es de una versión más nueva de Hondana")
        apply(file)
    }

    internal suspend fun snapshot(): BackupFile {
        val chapters = db.chapterDao().all().groupBy { it.seriesId }
        val categories = db.categoryDao().all()
        val links = db.categoryDao().allLinks().groupBy({ it.seriesId }, { it.categoryId })
        val annotations = db.annotationDao().all().groupBy { it.chapterId }
        val tracks = db.trackLinkDao().all().groupBy { it.seriesId }
        val logs = db.readingLogDao().all()
        // También las que ya no están en la biblioteca (las de Suwayomi, al ocultarlas) si guardan algo tuyo.
        val withLogs = logs.mapTo(HashSet()) { it.seriesId }
        val series = db.seriesDao().all().filter { s ->
            s.inLibrary || s.id in withLogs || s.id in tracks || chapters[s.id].orEmpty().any { it.isRead || it.lastPageRead > 0 || it.bookmarked || it.id in annotations }
        }
        val categoryName = categories.associate { it.id to it.name }
        val seriesKey = series.associate { it.id to "${it.sourceId}/${it.remoteId}" }
        return BackupFile(
            version = VERSION,
            createdAtEpochMs = System.currentTimeMillis(),
            categories = categories.sortedBy { it.position }.map { it.name },
            series = series.map { s ->
                val seriesChapters = chapters[s.id].orEmpty()
                BSeries(
                    sourceId = s.sourceId, remoteId = s.remoteId, title = s.title, kind = s.kind.name, coverUrl = s.coverUrl?.let(::withoutKey),
                    readingStatus = s.readingStatus?.name, favorite = s.favorite, readingMode = s.readingMode?.name,
                    addedAtEpochMs = s.addedAtEpochMs, lastReadAtEpochMs = s.lastReadAtEpochMs,
                    notes = s.notes, readerProfile = s.readerProfile, chapterPrefs = s.chapterPrefs, adult = s.adult, inLibrary = s.inLibrary,
                    score = s.score, startedOn = s.startedOn, finishedOn = s.finishedOn, identity = s.identity,
                    categories = links[s.id].orEmpty().mapNotNull(categoryName::get),
                    chapters = seriesChapters.map { c ->
                        BChapter(c.remoteId, c.title, c.number, c.volume, c.isRead, c.lastPageRead, c.readAtEpochMs, c.locator, c.format.name, c.pageCount, c.bookmarked)
                    },
                    annotations = seriesChapters.flatMap { c ->
                        annotations[c.id].orEmpty().map { a -> BAnnotation(c.remoteId, a.kind, a.locator, a.text, a.note, a.color, a.createdAtEpochMs) }
                    },
                    tracks = tracks[s.id].orEmpty().map { t ->
                        BTrack(t.tracker, t.remoteId, t.status, t.chaptersRead, t.volumesRead, t.score, t.title, t.totalChapters, t.totalVolumes, t.adopted)
                    },
                )
            },
            readingLog = logs.mapNotNull { l -> seriesKey[l.seriesId]?.let { BLog(l.day, it, l.durationMs, l.pages) } },
            settings = BSettings(
                book = JSON.encodeToString(BookSettings.serializer(), settings.book.first()),
                manga = JSON.encodeToString(MangaSettings.serializer(), settings.manga.first()),
                library = JSON.encodeToString(LibraryPrefs.serializer(), settings.library.first()),
                updates = JSON.encodeToString(UpdatePrefs.serializer(), settings.updates.first()),
                app = JSON.encodeToString(AppPrefs.serializer(), settings.app.first()),
                downloads = JSON.encodeToString(DownloadPrefs.serializer(), settings.downloads.first()),
                updatesCategories = settings.updates.first().includedCategoryIds.mapNotNull(categoryName::get),
            ),
        )
    }

    /** Fusiona la copia con lo que hay: no borra nada; lo leído en cualquiera de los dos queda leído, y lo que hayas elegido después manda. */
    internal suspend fun apply(file: BackupFile): Report {
        var seriesCount = 0
        var chapterCount = 0
        var skipped = 0
        db.withTransaction {
            val categoryIds = HashMap<String, Long>()
            db.categoryDao().all().forEach { categoryIds[it.name.lowercase()] = it.id }
            file.categories.forEachIndexed { i, name ->
                categoryIds.getOrPut(name.lowercase()) { db.categoryDao().insert(CategoryEntity(name = name, position = categoryIds.size + i)) }
            }
            val seriesIds = HashMap<String, Long>()
            val titles = db.seriesDao().all().groupBy { Triple(it.sourceId, it.kind.name, it.title.lowercase()) }
            val numbers = HashMap<String, HashSet<String>>()
            val untold = ArrayList<SyncQueueEntity>()
            for (b in file.series) {
                val isLocal = b.sourceId == LocalLibrary.SOURCE_ID
                val sameNumber = if (b.remoteId.startsWith(DETACHED)) null else db.seriesDao().find(b.sourceId, b.remoteId)
                // La que allí tenía otro número se reconoce por el título: un archivo del móvil vuelto a importar, o una serie de un servidor que es otro o
                // se ha instalado de cero.
                val sameTitle = titles[Triple(b.sourceId, b.kind, b.title.lowercase())]?.singleOrNull()
                val existing = sameNumber?.takeUnless { it.isOther(b, sameTitle) } ?: sameTitle
                // Los números de los capítulos solo valen si es seguro que es el mismo servidor.
                val sure = existing == null || existing.remoteId == b.remoteId && existing.identity != null && existing.identity == b.identity
                val moved = existing != null && (existing.remoteId != b.remoteId || existing.identity != null && b.identity != null && !sure)
                if (existing == null && isLocal) {
                    // Los archivos del móvil no viajan en la copia.
                    skipped++
                    continue
                }
                val kind = enumOrNull<MediaKind>(b.kind) ?: MediaKind.MANGA
                val seriesId = if (existing != null) {
                    db.seriesDao().update(
                        existing.copy(
                            inLibrary = existing.inLibrary || b.inLibrary,
                            readingStatus = existing.readingStatus ?: enumOrNull<ReadingStatus>(b.readingStatus),
                            favorite = existing.favorite || b.favorite,
                            readingMode = existing.readingMode ?: enumOrNull<ReadingMode>(b.readingMode),
                            lastReadAtEpochMs = maxOfNullable(existing.lastReadAtEpochMs, b.lastReadAtEpochMs),
                            addedAtEpochMs = existing.addedAtEpochMs ?: b.addedAtEpochMs,
                            notes = existing.notes ?: b.notes,
                            readerProfile = existing.readerProfile ?: b.readerProfile,
                            chapterPrefs = existing.chapterPrefs ?: b.chapterPrefs,
                            adult = existing.adult ?: b.adult,
                            score = existing.score.takeIf { it > 0 } ?: b.score,
                            startedOn = existing.startedOn ?: b.startedOn,
                            finishedOn = existing.finishedOn ?: b.finishedOn,
                            revision = null, // la copia puede traer capítulos que el servidor ya no tiene: que se vuelvan a mirar
                            detailsSyncedAtEpochMs = existing.detailsSyncedAtEpochMs.takeIf { sure || isLocal },
                        ),
                    )
                    existing.id
                } else {
                    db.seriesDao().insert(
                        SeriesEntity(
                            sourceId = b.sourceId, remoteId = b.remoteId.takeIf { sameNumber == null && !it.startsWith(DETACHED) } ?: detached(),
                            title = b.title, kind = kind, coverUrl = b.coverUrl?.let(::withoutKey), identity = b.identity,
                            readingStatus = enumOrNull<ReadingStatus>(b.readingStatus), favorite = b.favorite,
                            readingMode = enumOrNull<ReadingMode>(b.readingMode), addedAtEpochMs = b.addedAtEpochMs,
                            lastReadAtEpochMs = b.lastReadAtEpochMs, notes = b.notes,
                            readerProfile = b.readerProfile, chapterPrefs = b.chapterPrefs, adult = b.adult, inLibrary = b.inLibrary,
                            score = b.score, startedOn = b.startedOn, finishedOn = b.finishedOn,
                        ),
                    )
                }
                seriesIds["${b.sourceId}/${b.remoteId}"] = seriesId
                seriesCount++
                b.categories.forEach { name -> categoryIds[name.lowercase()]?.let { db.categoryDao().link(SeriesCategoryEntity(seriesId, it)) } }

                val here = db.chapterDao().everything(seriesId)
                val current = here.associateBy { it.remoteId }
                val places = here.groupBy { Triple(it.volume, it.number, it.format.name) }
                val used = numbers.getOrPut(b.sourceId) { db.chapterDao().numbers(b.sourceId).toHashSet() }
                val numberHere = HashMap<String, String>()
                val updates = ArrayList<ChapterEntity>()
                val inserts = ArrayList<ChapterEntity>()
                for (c in b.chapters) {
                    val same = places[Triple(c.volume, c.number, c.format)].orEmpty()
                    val have = current[c.remoteId]?.takeIf { sure || it in same } ?: same.singleOrNull()
                    if (have == null && isLocal) continue // ese archivo no se ha vuelto a importar
                    val number = have?.remoteId ?: c.remoteId.takeIf { sure && !it.startsWith(DETACHED) && used.add(it) } ?: detached()
                    numberHere[c.remoteId] = number
                    if (have != null) {
                        val merged = mergeChapter(have, c)
                        if (merged != have) updates += merged
                        if (moved && !isLocal && merged.isAheadOf(have)) untold += merged.forServer()
                    } else {
                        inserts += ChapterEntity(
                            seriesId = seriesId, sourceId = b.sourceId, remoteId = number, title = c.title, number = c.number,
                            volume = c.volume, pageCount = c.pageCount, isRead = c.isRead, lastPageRead = c.lastPageRead,
                            format = enumOrNull<ChapterFormat>(c.format) ?: ChapterFormat.IMAGES, readAtEpochMs = c.readAtEpochMs, locator = c.locator,
                            bookmarked = c.bookmarked,
                        )
                    }
                    chapterCount++
                }
                if (updates.isNotEmpty()) db.chapterDao().updateAll(updates)
                if (inserts.isNotEmpty()) db.chapterDao().insertAll(inserts)

                val ids = db.chapterDao().everything(seriesId).associate { it.remoteId to it.id }
                val chapterIds = numberHere.mapNotNull { (there, here) -> ids[here]?.let { there to it } }.toMap()
                val existingNotes = chapterIds.values.flatMap { db.annotationDao().observeForChapter(it).first() }
                    .mapTo(HashSet()) { it.chapterId to it.locator }
                for (a in b.annotations) {
                    val chapterId = chapterIds[a.chapterRemoteId] ?: continue
                    if ((chapterId to a.locator) in existingNotes) continue
                    db.annotationDao().insert(AnnotationEntity(chapterId = chapterId, kind = a.kind, locator = a.locator, text = a.text, note = a.note, color = a.color, createdAtEpochMs = a.createdAtEpochMs))
                }
                for (t in b.tracks) {
                    if (db.trackLinkDao().get(seriesId, t.tracker) == null) {
                        db.trackLinkDao().upsert(
                            TrackLinkEntity(seriesId, t.tracker, t.remoteId, t.status, t.chaptersRead, t.volumesRead, t.score, 0, t.title, t.totalChapters, t.totalVolumes, t.adopted),
                        )
                    }
                }
            }
            for (l in file.readingLog) {
                val seriesId = seriesIds[l.series] ?: continue
                val have = db.readingLogDao().get(l.day, seriesId)
                // Si ya hay registro de ese día (la misma copia restaurada dos veces), se queda el mayor.
                if (have == null || have.durationMs < l.durationMs) db.readingLogDao().upsert(ReadingLogEntity(l.day, seriesId, l.durationMs, l.pages))
            }
            db.syncQueueDao().enqueue(untold) // un servidor instalado de cero no sabe nada de lo leído
        }
        file.settings?.let { s ->
            runCatchingCancellable { settings.saveBook(JSON.decodeFromString(BookSettings.serializer(), s.book)) }
            runCatchingCancellable { settings.saveManga(JSON.decodeFromString(MangaSettings.serializer(), s.manga)) }
            runCatchingCancellable { settings.saveLibrary(JSON.decodeFromString(LibraryPrefs.serializer(), s.library)) }
            runCatchingCancellable {
                // Las categorías, por su nombre: al restaurar tienen otro número, y con uno que no es el suyo no se buscaría nada.
                val names = s.updatesCategories.orEmpty().mapTo(HashSet()) { it.lowercase() }
                val ids = db.categoryDao().all().filter { it.name.lowercase() in names }.mapTo(HashSet()) { it.id }
                settings.saveUpdates(JSON.decodeFromString(UpdatePrefs.serializer(), s.updates).copy(includedCategoryIds = ids))
            }
            s.app?.let { runCatchingCancellable { settings.saveApp(JSON.decodeFromString(AppPrefs.serializer(), it)) } }
            s.downloads?.let { runCatchingCancellable { settings.saveDownloads(JSON.decodeFromString(DownloadPrefs.serializer(), it)) } }
        }
        return Report(seriesCount, chapterCount, skipped)
    }

    companion object {
        const val VERSION = 2
        val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** Las copias no llevan claves: quita la API key de una dirección (las copias antiguas la incluían). */
        fun withoutKey(url: String): String =
            url.replace(Regex("([?&])apiKey=[^&]*&?", RegexOption.IGNORE_CASE), "$1").trimEnd('?', '&')

        /** Lo leído y la página más avanzada ganan. */
        fun mergeChapter(have: ChapterEntity, c: BChapter): ChapterEntity {
            val backupAhead = c.isRead && !have.isRead || (!have.isRead && c.lastPageRead > have.lastPageRead)
            return have.copy(
                isRead = have.isRead || c.isRead,
                lastPageRead = maxOf(have.lastPageRead, c.lastPageRead),
                readAtEpochMs = maxOfNullable(have.readAtEpochMs, c.readAtEpochMs),
                locator = if (backupAhead) c.locator ?: have.locator else have.locator ?: c.locator,
                bookmarked = have.bookmarked || c.bookmarked,
            )
        }

        /** ¿Es otra, aunque tenga su número? Si no se sabe cómo distinguirlas, lo es si hay una que se llama como la de la copia. */
        private fun SeriesEntity.isOther(b: BSeries, sameTitle: SeriesEntity?): Boolean =
            if (identity != null && b.identity != null) identity != b.identity else sameTitle != null && sameTitle.id != id

        /** Sin número, hasta que se sepa cuál tiene en el servidor. */
        private fun detached() = DETACHED + UUID.randomUUID()

        private fun maxOfNullable(a: Long?, b: Long?): Long? = if (a == null) b else if (b == null) a else maxOf(a, b)

        private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? = name?.let { n -> enumValues<T>().firstOrNull { it.name == n } }
    }
}

@Serializable
data class BackupFile(
    val version: Int,
    val createdAtEpochMs: Long,
    val categories: List<String> = emptyList(),
    val series: List<BSeries> = emptyList(),
    val readingLog: List<BLog> = emptyList(),
    val settings: BSettings? = null,
)

@Serializable
data class BSeries(
    val sourceId: String,
    val remoteId: String,
    val title: String,
    val kind: String,
    val coverUrl: String? = null,
    val readingStatus: String? = null,
    val favorite: Boolean = false,
    val readingMode: String? = null,
    val addedAtEpochMs: Long? = null,
    val lastReadAtEpochMs: Long? = null,
    val notes: String? = null,
    val readerProfile: String? = null,
    val chapterPrefs: String? = null,
    val adult: Boolean? = null,
    val inLibrary: Boolean = true,
    val score: Int = 0,
    val startedOn: String? = null,
    val finishedOn: String? = null,
    /** null en las copias antiguas. */
    val identity: String? = null,
    val categories: List<String> = emptyList(),
    val chapters: List<BChapter> = emptyList(),
    val annotations: List<BAnnotation> = emptyList(),
    val tracks: List<BTrack> = emptyList(),
)

@Serializable
data class BChapter(
    val remoteId: String,
    val title: String,
    val number: Float,
    val volume: Float? = null,
    val isRead: Boolean = false,
    val lastPageRead: Int = 0,
    val readAtEpochMs: Long? = null,
    val locator: String? = null,
    val format: String = "IMAGES",
    val pageCount: Int? = null,
    val bookmarked: Boolean = false,
)

@Serializable
data class BAnnotation(
    val chapterRemoteId: String,
    val kind: String,
    val locator: String,
    val text: String,
    val note: String? = null,
    val color: Int? = null,
    val createdAtEpochMs: Long,
)

@Serializable
data class BTrack(
    val tracker: String,
    val remoteId: Long,
    val status: String,
    val chaptersRead: Int,
    val volumesRead: Int,
    val score: Int,
    val title: String = "",
    val totalChapters: Int? = null,
    val totalVolumes: Int? = null,
    val adopted: Boolean = false,
)

@Serializable
data class BLog(val day: Long, val series: String, val durationMs: Long, val pages: Int)

@Serializable
data class BSettings(
    val book: String,
    val manga: String,
    val library: String,
    val updates: String,
    val app: String? = null,
    val downloads: String? = null,
    /** Nombres de [UpdatePrefs.includedCategoryIds]. */
    val updatesCategories: List<String>? = null,
)
