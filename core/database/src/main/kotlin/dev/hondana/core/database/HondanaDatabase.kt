package dev.hondana.core.database

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.PublicationStatus
import dev.hondana.core.model.ReadingMode
import dev.hondana.core.model.ReadingStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Serie cacheada localmente. La UI observa esta tabla (offline-first). */
@Entity(tableName = "series", indices = [Index(value = ["sourceId", "remoteId"], unique = true)])
data class SeriesEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val remoteId: String,
    val title: String,
    val kind: MediaKind,
    val coverUrl: String?,
    val summary: String? = null,
    /** Autores separados por ", ". */
    val authors: String = "",
    val genres: String = "",
    val status: PublicationStatus = PublicationStatus.UNKNOWN,
    /** Enlaces externos separados por saltos de línea. */
    val externalLinks: String = "",
    val inLibrary: Boolean = true,
    /** Modo de lectura elegido para esta serie; null = el de por defecto según el tipo. */
    val readingMode: ReadingMode? = null,
    val lastReadAtEpochMs: Long? = null,
    val detailsSyncedAtEpochMs: Long? = null,
    /** No leídos según el servidor (Suwayomi lo da sin pedir capítulos). */
    val remoteUnread: Int? = null,
    /** Portada elegida desde el lector (archivo local); tiene prioridad sobre [coverUrl]. */
    val customCover: String? = null,
    val readingStatus: ReadingStatus? = null,
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    /** Cuándo entró en la biblioteca, para ordenar por "añadidas recientemente". */
    val addedAtEpochMs: Long? = null,
    /** Notas personales del usuario sobre la serie. */
    val notes: String? = null,
    /** Perfil del lector de manga específico para esta serie (JSON). */
    val readerProfile: String? = null,
    /** Preferencias de filtro/orden de capítulos específicas para esta serie (JSON). */
    val chapterPrefs: String? = null,
    /** Portada del tomo por el que se va; null = la de la serie. */
    val volumeCover: String? = null,
    /** Si es solo para adultos, dicho por el usuario; null = lo que indiquen sus géneros. */
    val adult: Boolean? = null,
    /** Cómo estaba la serie en el servidor cuando se trajeron sus capítulos (`Series.revision`): si sigue igual, no hay nada nuevo. */
    val revision: String? = null,
    /** Nota propia, de 1 a 10; 0 = sin nota. Con [readingStatus] y las dos fechas, el seguimiento que lleva la app, sin ningún servicio. */
    @ColumnInfo(defaultValue = "0") val score: Int = 0,
    /** Cuándo se empezó y se terminó (2026-12-27), si se sabe. */
    val startedOn: String? = null,
    val finishedOn: String? = null,
    /** La distingue de otra con el mismo número en el servidor (`Series.identity`). */
    val identity: String? = null,
)

/**
 * Empieza así lo que se ha quedado sin número en el servidor, porque es otro o se ha instalado de cero. Detrás va algo que no se repite. Una serie lo
 * recupera al volver a aparecer allí, y un capítulo, al actualizar su serie.
 */
const val DETACHED = "~"

val SeriesEntity.isDetached: Boolean get() = remoteId.startsWith(DETACHED)
val ChapterEntity.isDetached: Boolean get() = remoteId.startsWith(DETACHED)

/** Portada a mostrar: la elegida por el usuario, la del volumen que se está leyendo o la de la serie. */
val SeriesEntity.cover: String? get() = customCover ?: volumeCover ?: coverUrl

/** La misma portada, con la versión que ya se sabía (lo que va detrás de «#»), que el servidor no dice. */
fun String?.keepingVersion(known: String?): String? = if (this != null && '#' !in this && known?.substringBefore('#') == this) known else this

@Entity(
    tableName = "chapter",
    indices = [Index(value = ["sourceId", "remoteId"], unique = true), Index("seriesId")],
)
data class ChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesId: Long,
    val sourceId: String,
    val remoteId: String,
    val title: String,
    val number: Float,
    val volume: Float?,
    val pageCount: Int?,
    val isRead: Boolean,
    /** Última página leída, base 1 (0 = sin empezar). */
    val lastPageRead: Int,
    val format: ChapterFormat = ChapterFormat.IMAGES,
    val uploadedAtEpochMs: Long? = null,
    val readAtEpochMs: Long? = null,
    val locator: String? = null,
    val downloadedPath: String? = null,
    /** Cuándo apareció el capítulo en una comprobación de novedades (null = ya estaba). */
    val fetchedAtEpochMs: Long? = null,
    /** Marcador de capítulo (estilo Mihon): permite filtrar o proteger del borrado automático. */
    @ColumnInfo(defaultValue = "0") val bookmarked: Boolean = false,
    /**
     * Falso si el servidor ya no lo tiene y solo sigue porque está descargado o tiene citas. Se enseña aparte y no cuenta para nada más: ni para lo
     * que queda por leer, ni para los servicios de seguimiento.
     */
    @ColumnInfo(defaultValue = "1") val onServer: Boolean = true,
    /** Cuándo llegó al servidor el archivo que tenía la última vez que se miró, si lo dice. */
    val fileSinceEpochMs: Long? = null,
)

/** Categoría de la biblioteca, creada por el usuario. */
@Entity(tableName = "category")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
)

/** Pertenencia de una serie a una categoría (una serie puede estar en varias). */
@Entity(tableName = "series_category", primaryKeys = ["seriesId", "categoryId"], indices = [Index("categoryId")])
data class SeriesCategoryEntity(val seriesId: Long, val categoryId: Long)

/** Marcador o cita (texto subrayado, con nota opcional) dentro de un libro. */
@Entity(tableName = "annotation", indices = [Index("chapterId")])
data class AnnotationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chapterId: Long,
    /** "bookmark" o "highlight". */
    val kind: String,
    /** Locator de Readium en JSON. */
    val locator: String,
    val text: String,
    val note: String? = null,
    val color: Int? = null,
    val createdAtEpochMs: Long,
)

/** Tiempo y páginas leídos por día y serie, para las estadísticas. */
@Entity(tableName = "reading_log", primaryKeys = ["day", "seriesId"])
data class ReadingLogEntity(
    /** Días desde 1970 en la zona horaria del móvil. */
    val day: Long,
    val seriesId: Long,
    val durationMs: Long,
    val pages: Int,
)

data class AnnotationWithContext(
    @Embedded val annotation: AnnotationEntity,
    val seriesId: Long,
    val seriesTitle: String,
    val chapterTitle: String,
)

/** Capítulo con su serie, para Novedades e Historial. */
data class ChapterWithSeries(
    @Embedded val chapter: ChapterEntity,
    val seriesTitle: String,
    val seriesCover: String?,
    val seriesKind: MediaKind,
)

/** Cola persistente de cambios de progreso pendientes de enviar (servidor o tracker). */
@Entity(tableName = "sync_queue", indices = [Index(value = ["chapterId", "target"], unique = true)])
data class SyncQueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chapterId: Long,
    /** "server" o id de tracker ("mal", "anilist", "mangaupdates"). */
    val target: String,
    val page: Int,
    val completed: Boolean,
    val createdAtEpochMs: Long,
    val attempts: Int = 0,
)

/** Enlace entre una serie local y su entrada en un tracker. */
@Entity(tableName = "track_link", primaryKeys = ["seriesId", "tracker"])
data class TrackLinkEntity(
    val seriesId: Long,
    val tracker: String,
    val remoteId: Long,
    val status: String,
    val chaptersRead: Int,
    val volumesRead: Int,
    val score: Int,
    val lastSyncedEpochMs: Long,
    @ColumnInfo(defaultValue = "") val title: String = "",
    val totalChapters: Int? = null,
    val totalVolumes: Int? = null,
    /** Si el seguimiento propio ya ha cogido lo que dice: a partir de ahí solo coge lo que cambie. */
    @ColumnInfo(defaultValue = "0") val adopted: Boolean = false,
)

/** Los tomos de una serie que va por capítulos sueltos: sus portadas y qué capítulos llevan, en JSON. Vacío si no se han encontrado. */
@Entity(tableName = "series_volumes")
data class SeriesVolumesEntity(@PrimaryKey val seriesId: Long, val volumes: String, val checkedAtEpochMs: Long)

@Dao
interface SeriesVolumesDao {
    @Query("SELECT * FROM series_volumes WHERE seriesId = :seriesId")
    suspend fun get(seriesId: Long): SeriesVolumesEntity?

    @Query("SELECT * FROM series_volumes WHERE seriesId = :seriesId")
    fun observe(seriesId: Long): Flow<SeriesVolumesEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(volumes: SeriesVolumesEntity)
}

data class SeriesWithUnread(
    @Embedded val series: SeriesEntity,
    val unreadCount: Int,
    val chapterCount: Int,
    val downloadedCount: Int = 0,
    val latestFetchedAtEpochMs: Long? = null,
    /** Ids de categoría separados por comas (GROUP_CONCAT), o null si no tiene. */
    val categoryIds: String? = null,
    /** La nota más alta, propia o de un tracker; null si no tiene. */
    val trackScore: Int? = null,
    /** Si tiene al menos un tracker vinculado. */
    val tracked: Boolean = false,
    /** Algún tracker la da por completada. */
    val trackCompleted: Boolean = false,
) {
    val categories: Set<Long> get() = categoryIds?.split(',')?.mapNotNullTo(HashSet()) { it.trim().toLongOrNull() }.orEmpty()
}

/** Serie con [news] capítulos nuevos sin leer. */
data class SeriesNews(@Embedded val series: SeriesEntity, val news: Int)

@Dao
abstract class SeriesDao {
    @Query(
        """
        SELECT s.*,
          (SELECT COUNT(*) FROM chapter c WHERE c.seriesId = s.id AND c.isRead = 0 AND c.onServer = 1) AS unreadCount,
          (SELECT COUNT(*) FROM chapter c WHERE c.seriesId = s.id AND c.onServer = 1) AS chapterCount,
          (SELECT COUNT(*) FROM chapter c WHERE c.seriesId = s.id AND c.downloadedPath IS NOT NULL) AS downloadedCount,
          (SELECT MAX(c.fetchedAtEpochMs) FROM chapter c WHERE c.seriesId = s.id) AS latestFetchedAtEpochMs,
          (SELECT GROUP_CONCAT(sc.categoryId) FROM series_category sc WHERE sc.seriesId = s.id) AS categoryIds,
          NULLIF(MAX(s.score, COALESCE((SELECT MAX(t.score) FROM track_link t WHERE t.seriesId = s.id), 0)), 0) AS trackScore,
          (SELECT COUNT(*) > 0 FROM track_link t WHERE t.seriesId = s.id) AS tracked,
          (SELECT COUNT(*) > 0 FROM track_link t WHERE t.seriesId = s.id AND t.status = 'COMPLETED') AS trackCompleted
        FROM series s WHERE s.inLibrary = 1 ORDER BY s.title COLLATE NOCASE
        """,
    )
    abstract fun observeLibrary(): Flow<List<SeriesWithUnread>>

    /** Series con capítulos nuevos sin leer, primero las que los han recibido hace menos. */
    @Query(
        """
        SELECT s.*, COUNT(*) AS news FROM chapter c JOIN series s ON s.id = c.seriesId
        WHERE c.fetchedAtEpochMs IS NOT NULL AND c.isRead = 0 AND c.onServer = 1 AND s.inLibrary = 1
        GROUP BY s.id ORDER BY MAX(c.fetchedAtEpochMs) DESC
        """,
    )
    abstract fun observeNews(): Flow<List<SeriesNews>>

    /**
     * Lo último que se ha leído, si le queda algo por leer. Una serie terminada vuelve a salir cuando llega un capítulo nuevo, y una a la que se le
     * ha quitado todo lo leído, cuando se empieza otra vez.
     */
    @Query(
        """
        SELECT * FROM series s WHERE lastReadAtEpochMs IS NOT NULL AND inLibrary = 1
        AND (NOT EXISTS (SELECT 1 FROM chapter WHERE seriesId = s.id)
            OR EXISTS (SELECT 1 FROM chapter WHERE seriesId = s.id AND isRead = 0 AND onServer = 1)
            AND EXISTS (SELECT 1 FROM chapter WHERE seriesId = s.id AND (isRead = 1 OR lastPageRead > 0 OR readAtEpochMs IS NOT NULL)))
        ORDER BY lastReadAtEpochMs DESC
        """,
    )
    abstract fun observeContinueReading(): Flow<List<SeriesEntity>>

    @Query("SELECT * FROM series WHERE id = :id")
    abstract fun observe(id: Long): Flow<SeriesEntity?>

    @Query("SELECT * FROM series WHERE id = :id")
    abstract suspend fun get(id: Long): SeriesEntity?

    @Query("SELECT * FROM series WHERE sourceId = :sourceId AND remoteId = :remoteId")
    abstract suspend fun find(sourceId: String, remoteId: String): SeriesEntity?

    @Query("SELECT * FROM series WHERE sourceId = :sourceId")
    abstract suspend fun allForSource(sourceId: String): List<SeriesEntity>

    @Insert
    abstract suspend fun insert(series: SeriesEntity): Long

    @Update
    abstract suspend fun update(series: SeriesEntity)

    @Query("DELETE FROM series WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Query("UPDATE series SET readingMode = :mode WHERE id = :id")
    abstract suspend fun setReadingMode(id: Long, mode: ReadingMode?)

    /** Solo escribe si cambia, para no despertar a las pantallas que observan la serie. */
    @Query("UPDATE series SET revision = :revision WHERE id = :id AND revision IS NOT :revision")
    abstract suspend fun setRevision(id: Long, revision: String?)

    @Query("UPDATE series SET customCover = :path WHERE id = :id")
    abstract suspend fun setCustomCover(id: Long, path: String?)

    @Query("UPDATE series SET favorite = :favorite WHERE id = :id")
    abstract suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE series SET favorite = :favorite WHERE id IN (:ids)")
    abstract suspend fun setFavoriteAll(ids: List<Long>, favorite: Boolean)

    /** Cambia la serie sobre lo que haya guardado en ese momento, no sobre una copia leída antes de esperar a la red. */
    @Transaction
    open suspend fun edit(id: Long, change: (SeriesEntity) -> SeriesEntity) {
        get(id)?.let { update(change(it)) }
    }

    @Query("UPDATE series SET adult = :adult WHERE id IN (:ids)")
    abstract suspend fun setAdult(ids: List<Long>, adult: Boolean?)

    @Query("UPDATE series SET notes = :notes WHERE id = :id")
    abstract suspend fun setNotes(id: Long, notes: String?)

    @Query("UPDATE series SET readerProfile = :profile WHERE id = :id")
    abstract suspend fun setReaderProfile(id: Long, profile: String?)

    @Query("UPDATE series SET chapterPrefs = :prefs WHERE id = :id")
    abstract suspend fun setChapterPrefs(id: Long, prefs: String?)

    @Query("UPDATE series SET title = :title, authors = :authors, genres = :genres, summary = :summary WHERE id = :id")
    abstract suspend fun updateMetadata(id: Long, title: String, authors: String, genres: String, summary: String?)

    @Query("SELECT * FROM series WHERE inLibrary = 1")
    abstract suspend fun library(): List<SeriesEntity>

    @Query("SELECT * FROM series")
    abstract suspend fun all(): List<SeriesEntity>

    /** Las que tienen algo leído o algún dato del seguimiento propio. */
    @Query(
        """
        SELECT id FROM series s WHERE readingStatus IS NOT NULL OR score > 0 OR startedOn IS NOT NULL OR finishedOn IS NOT NULL
        OR EXISTS (SELECT 1 FROM chapter WHERE seriesId = s.id AND (isRead OR lastPageRead > 0))
        """,
    )
    abstract suspend fun withProgress(): List<Long>

    @Query("SELECT * FROM series")
    abstract fun observeAll(): Flow<List<SeriesEntity>>

    /** Mete o saca de la biblioteca sin tocar el resto de datos (progreso, categorías…). */
    @Query("UPDATE series SET inLibrary = :inLibrary WHERE id IN (:ids)")
    abstract suspend fun setInLibrary(ids: List<Long>, inLibrary: Boolean)

    @Query("UPDATE series SET lastReadAtEpochMs = :at WHERE id = :id")
    abstract suspend fun touchRead(id: Long, at: Long)

    /** Quita la API key de las portadas guardadas por versiones anteriores (era siempre el último parámetro). */
    @Transaction
    open suspend fun removeCoverKeys() {
        removeSeriesCoverKeys()
        removeVolumeCoverKeys()
    }

    @Query("UPDATE series SET coverUrl = substr(coverUrl, 1, instr(coverUrl, '&apiKey=') - 1) WHERE instr(coverUrl, '&apiKey=') > 0")
    abstract suspend fun removeSeriesCoverKeys()

    @Query("UPDATE series SET volumeCover = substr(volumeCover, 1, instr(volumeCover, '&apiKey=') - 1) WHERE instr(volumeCover, '&apiKey=') > 0")
    abstract suspend fun removeVolumeCoverKeys()

    /** Solo escribe si cambia, para no despertar a las pantallas que observan la serie. */
    @Query("UPDATE series SET volumeCover = :url WHERE id = :id AND volumeCover IS NOT :url")
    abstract suspend fun setVolumeCover(id: Long, url: String?)

    /** Ha cambiado la imagen de una portada: su dirección pasa a llevar la versión nueva. */
    @Transaction
    open suspend fun replaceCover(old: String, new: String) {
        replaceSeriesCover(old, new)
        replaceVolumeCover(old, new)
    }

    @Query("UPDATE series SET coverUrl = :new WHERE coverUrl = :old")
    abstract suspend fun replaceSeriesCover(old: String, new: String)

    @Query("UPDATE series SET volumeCover = :new WHERE volumeCover = :old")
    abstract suspend fun replaceVolumeCover(old: String, new: String)

    /**
     * Sincroniza la biblioteca remota de una fuente: inserta nuevas, actualiza las existentes
     * (conservando datos locales como el modo de lectura) y saca de la biblioteca las que ya no están.
     *
     * Las que allí tienen ahora otro número se reconocen por el título, si no hay duda. Les pasa a todas cuando el servidor es otro o se ha instalado de
     * cero ([isOtherServer]): sus capítulos se quedan sin número hasta que se vuelvan a pedir, y las que no aparecen, también.
     */
    @Transaction
    open suspend fun syncSource(sourceId: String, remote: List<SeriesEntity>) {
        val now = System.currentTimeMillis()
        val numbers = remote.associateBy { it.remoteId }
        val all = allForSource(sourceId)
        val other = isOtherServer(all, numbers)
        val (known, lost) = all.partition { !other && it.remoteId in numbers }
        val existing = known.associateByTo(HashMap()) { it.remoteId }
        // Con dos que se llaman igual decide la biblioteca, que en Kavita va delante del número.
        val found = pair(lost, remote.filter { it.remoteId !in existing }, { it.identity }, { Triple(it.name, it.kind, it.remoteId.substringBefore('/')) }, { it.name to it.kind })
        // Antes de repartir los números se los quitan todas: no puede haber dos con el mismo ni un momento.
        (if (other) lost else found.map { it.first }).map { it.id }.chunked(MANY).forEach {
            detach(it)
            detachChapters(it)
        }
        found.forEach { (local, r) ->
            existing[r.remoteId] = local.copy(remoteId = r.remoteId, volumeCover = null, revision = null, detailsSyncedAtEpochMs = null)
        }
        for (r in remote) {
            val local = existing[r.remoteId]
            // La dirección de una portada puede ser la que tenía la de otra serie, que está guardada en el móvil: con la hora detrás ya no lo es.
            val cover = if (other) r.coverUrl?.let { if ('#' in it) it else "$it#${now / 1_000}" } else r.coverUrl.keepingVersion(local?.coverUrl)
            if (local == null) {
                insert(r.copy(id = 0, coverUrl = cover, inLibrary = true, addedAtEpochMs = now))
            } else {
                update(
                    local.copy(
                        title = r.title,
                        kind = r.kind,
                        coverUrl = cover,
                        summary = r.summary ?: local.summary,
                        remoteUnread = r.remoteUnread ?: local.remoteUnread,
                        identity = r.identity ?: local.identity,
                        inLibrary = true,
                    ),
                )
            }
        }
        val back = found.mapTo(HashSet()) { it.first.id }
        lost.filter { it.inLibrary && it.id !in back }.map { it.id }.chunked(MANY).forEach { setInLibrary(it, false) }
    }

    /**
     * ¿Es otro servidor, o el mismo instalado de cero? Entonces los números se han repartido otra vez, y alguno es ahora de una serie distinta. Si aún no
     * se sabe cómo distinguirlas (la primera vez, o con una copia antigua), se nota en que varias se han cambiado el sitio.
     */
    private fun isOtherServer(local: List<SeriesEntity>, numbers: Map<String, SeriesEntity>): Boolean {
        val titles = numbers.values.mapTo(HashSet()) { it.name }
        val (sure, unsure) = local.mapNotNull { l -> numbers[l.remoteId]?.let { l to it } }.partition { (l, r) -> l.identity != null && r.identity != null }
        return sure.any { (l, r) -> l.identity != r.identity } || unsure.count { (l, r) -> l.name != r.name && l.name in titles } > 1
    }

    @Query("UPDATE series SET remoteId = '$DETACHED' || id WHERE id IN (:ids)")
    protected abstract suspend fun detach(ids: List<Long>)

    @Query("UPDATE chapter SET remoteId = '$DETACHED' || id WHERE seriesId IN (:seriesIds)")
    protected abstract suspend fun detachChapters(seriesIds: List<Long>)

    private companion object {
        /** Cuántos ids caben en una consulta: SQLite admite 999 hasta Android 11. */
        const val MANY = 500
    }
}

private val SeriesEntity.name get() = title.trim().lowercase()

/** Empareja lo que se ha perdido con lo que ha aparecido, por cada una de [keys], de la más segura a la menos, y solo si no hay duda. */
private fun <T> pair(lost: List<T>, new: List<T>, vararg keys: (T) -> Any?): List<Pair<T, T>> {
    val pairs = ArrayList<Pair<T, T>>()
    var left = lost
    var right = new
    for (key in keys) {
        val before = left.groupBy(key)
        val found = right.groupBy(key).mapNotNull { (k, now) -> if (k == null) null else before[k]?.singleOrNull()?.let { old -> now.singleOrNull()?.let { old to it } } }
        pairs += found
        left = left - found.mapTo(HashSet()) { it.first }
        right = right - found.mapTo(HashSet()) { it.second }
    }
    return pairs
}

@Dao
abstract class ChapterDao {
    /** Capítulos de una serie en orden de lectura (ver [ReadingOrder]). Los que el servidor ya no tiene van aparte: [observeLeftovers]. */
    fun observeForSeries(seriesId: Long): Flow<List<ChapterEntity>> = observeUnsorted(seriesId).map(ReadingOrder::sort)

    suspend fun forSeries(seriesId: Long): List<ChapterEntity> = ReadingOrder.sort(unsorted(seriesId))

    @Query("SELECT * FROM chapter WHERE seriesId = :seriesId AND onServer = 1")
    abstract fun observeUnsorted(seriesId: Long): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapter WHERE seriesId = :seriesId AND onServer = 1")
    abstract suspend fun unsorted(seriesId: Long): List<ChapterEntity>

    /** Lo que el servidor ya no tiene y sigue descargado o tiene citas, en orden de lectura. */
    fun observeLeftovers(seriesId: Long): Flow<List<ChapterEntity>> = observeUnsortedLeftovers(seriesId).map(ReadingOrder::sort)

    @Query("SELECT * FROM chapter WHERE seriesId = :seriesId AND onServer = 0 AND (downloadedPath IS NOT NULL OR id IN (SELECT chapterId FROM annotation))")
    protected abstract fun observeUnsortedLeftovers(seriesId: Long): Flow<List<ChapterEntity>>

    /** Los capítulos entre los que se pasa al leer [chapterId]: los de la serie o, si es de los que el servidor ya no tiene, los demás así. */
    suspend fun alongside(seriesId: Long, chapterId: Long): List<ChapterEntity> =
        forSeries(seriesId).takeIf { all -> all.any { it.id == chapterId } } ?: observeLeftovers(seriesId).first()

    /** Los números que ya tiene algún capítulo de ese servidor. */
    @Query("SELECT remoteId FROM chapter WHERE sourceId = :sourceId")
    abstract suspend fun numbers(sourceId: String): List<String>

    /** Todo lo que hay guardado de una serie, también lo que el servidor ya no tiene. */
    @Query("SELECT * FROM chapter WHERE seriesId = :seriesId")
    abstract suspend fun everything(seriesId: Long): List<ChapterEntity>

    @Query("SELECT * FROM chapter WHERE id = :id")
    abstract suspend fun get(id: Long): ChapterEntity?

    @Insert
    abstract suspend fun insertAll(chapters: List<ChapterEntity>)

    @Update
    abstract suspend fun updateAll(chapters: List<ChapterEntity>)

    @Query("DELETE FROM chapter WHERE id IN (:ids)")
    abstract suspend fun deleteAll(ids: List<Long>)

    @Query(
        "UPDATE chapter SET lastPageRead = :page, isRead = :completed, readAtEpochMs = :at WHERE id = :id",
    )
    abstract suspend fun updateProgress(id: Long, page: Int, completed: Boolean, at: Long)

    /** Lo que se marca como no leído queda sin empezar del todo: ni página, ni posición, ni fecha. */
    @Query(
        """
        UPDATE chapter SET isRead = :read, lastPageRead = CASE WHEN :read THEN COALESCE(pageCount, lastPageRead) ELSE 0 END,
            locator = CASE WHEN :read THEN locator END, readAtEpochMs = CASE WHEN :read THEN readAtEpochMs END
        WHERE id IN (:ids)
        """,
    )
    abstract suspend fun setRead(ids: List<Long>, read: Boolean)

    @Query("UPDATE chapter SET bookmarked = :bookmarked WHERE id IN (:ids)")
    abstract suspend fun setBookmarked(ids: List<Long>, bookmarked: Boolean)

    /** Posición exacta dentro del capítulo (Locator de Readium en JSON para los EPUB). */
    @Query("UPDATE chapter SET locator = :locator WHERE id = :id")
    abstract suspend fun updateLocator(id: Long, locator: String?)

    /** Ruta del capítulo descargado (carpeta de páginas o EPUB); null si no está en el móvil. */
    @Query("UPDATE chapter SET downloadedPath = :path WHERE id = :id")
    abstract suspend fun setDownloadedPath(id: Long, path: String?)

    /** El capítulo que tiene sus páginas en [path], sin contar [except]. */
    @Query("SELECT id FROM chapter WHERE downloadedPath = :path AND id != :except LIMIT 1")
    abstract suspend fun ownerOf(path: String, except: Long): Long?

    /** Series de las que se ha leído algo, aquí o en la web del servidor. */
    @Query("SELECT DISTINCT seriesId FROM chapter WHERE isRead OR lastPageRead > 0")
    abstract suspend fun startedSeries(): List<Long>

    /** Cambia de sitio un capítulo descargado, salvo que lo hayan borrado o movido mientras tanto (devuelve 0). */
    @Query("UPDATE chapter SET downloadedPath = :to WHERE id = :id AND downloadedPath = :from")
    abstract suspend fun moveDownload(id: Long, from: String, to: String?): Int

    @Query("SELECT * FROM chapter WHERE downloadedPath IS NOT NULL")
    abstract suspend fun downloaded(): List<ChapterEntity>

    /** Lo descargado de series que ya no están en la biblioteca: no tienen ficha desde la que borrarlo. */
    @Query(
        """
        SELECT c.*, s.title AS seriesTitle, COALESCE(s.customCover, s.volumeCover, s.coverUrl) AS seriesCover, s.kind AS seriesKind
        FROM chapter c JOIN series s ON s.id = c.seriesId WHERE c.downloadedPath IS NOT NULL AND s.inLibrary = 0 ORDER BY s.title
        """,
    )
    abstract suspend fun downloadedOutsideLibrary(): List<ChapterWithSeries>

    @Query(
        """
        SELECT c.*, s.title AS seriesTitle, COALESCE(s.customCover, s.volumeCover, s.coverUrl) AS seriesCover, s.kind AS seriesKind
        FROM chapter c JOIN series s ON s.id = c.seriesId
        WHERE c.fetchedAtEpochMs IS NOT NULL AND c.onServer = 1 AND s.inLibrary = 1
        ORDER BY c.fetchedAtEpochMs DESC, c.number DESC LIMIT :limit
        """,
    )
    abstract fun observeUpdates(limit: Int = 300): Flow<List<ChapterWithSeries>>

    /** Último capítulo leído de cada serie, del más reciente al más antiguo. */
    @Query(
        """
        SELECT c.*, s.title AS seriesTitle, COALESCE(s.customCover, s.volumeCover, s.coverUrl) AS seriesCover, s.kind AS seriesKind
        FROM chapter c JOIN series s ON s.id = c.seriesId
        WHERE c.readAtEpochMs IS NOT NULL AND s.inLibrary = 1 AND c.readAtEpochMs = (
          SELECT MAX(c2.readAtEpochMs) FROM chapter c2 WHERE c2.seriesId = c.seriesId
        )
        ORDER BY c.readAtEpochMs DESC LIMIT :limit
        """,
    )
    abstract fun observeHistory(limit: Int = 300): Flow<List<ChapterWithSeries>>

    /** Quita una serie del historial, de «Seguir leyendo» y de las estadísticas. Lo leído sigue leído. */
    @Transaction
    open suspend fun forget(seriesId: Long) {
        clearHistory(seriesId)
        clearLastRead(seriesId)
        deleteReadingTime(seriesId)
    }

    /** También la posición guardada de lo que no está empezado: hasta la 0.9.1 no se quitaba al marcarlo como no leído. */
    @Query("UPDATE chapter SET readAtEpochMs = NULL, locator = CASE WHEN isRead OR lastPageRead > 0 THEN locator END WHERE seriesId = :seriesId")
    protected abstract suspend fun clearHistory(seriesId: Long)

    @Query("UPDATE series SET lastReadAtEpochMs = NULL WHERE id = :seriesId")
    protected abstract suspend fun clearLastRead(seriesId: Long)

    @Query("DELETE FROM reading_log WHERE seriesId = :seriesId")
    protected abstract suspend fun deleteReadingTime(seriesId: Long)

    @Query("UPDATE chapter SET readAtEpochMs = NULL")
    abstract suspend fun clearAllHistory()

    @Query("SELECT * FROM chapter")
    abstract suspend fun all(): List<ChapterEntity>

    @Query("SELECT COUNT(*) FROM chapter WHERE isRead = 1")
    abstract fun observeReadCount(): Flow<Int>

    @Query("UPDATE chapter SET pageCount = :count WHERE id = :id AND (pageCount IS NULL OR pageCount = 0)")
    abstract suspend fun setPageCountIfUnknown(id: Long, count: Int)

    /**
     * Sustituye la lista de capítulos de una serie por la remota, conservando ids locales.
     * [merge] decide cómo combinar el progreso local con el remoto.
     */
    @Transaction
    open suspend fun syncSeries(
        seriesId: Long,
        remote: List<ChapterEntity>,
        merge: (local: ChapterEntity, remote: ChapterEntity) -> ChapterEntity,
    ) {
        val existing = everything(seriesId).associateBy { it.remoteId }
        val remoteIds = remote.mapTo(HashSet()) { it.remoteId }
        val recreated = recreated(existing.values.filter { it.remoteId !in remoteIds }, remote.filter { it.remoteId !in existing })
        val toInsert = mutableListOf<ChapterEntity>()
        val toUpdate = mutableListOf<ChapterEntity>()
        // Solo son "novedades" los capítulos que aparecen en una serie que ya tenía capítulos.
        val fetchedAt = if (existing.isEmpty()) null else System.currentTimeMillis()
        for (r in remote) {
            val local = existing[r.remoteId] ?: recreated[r.remoteId]
            if (local == null) {
                toInsert += r.copy(id = 0, seriesId = seriesId, fetchedAtEpochMs = fetchedAt)
            } else {
                toUpdate += merge(local, r).copy(fetchedAtEpochMs = local.fetchedAtEpochMs)
            }
        }
        // Lo que el servidor ha quitado se quita. Lo que sigue en el móvil y lo que tiene citas o marcadores no se podría recuperar: se aparta.
        val same = recreated.values.mapTo(HashSet()) { it.id }
        val annotated = withAnnotations(seriesId).toHashSet()
        val (kept, gone) = existing.values.filter { it.remoteId !in remoteIds && it.id !in same }.partition { it.downloadedPath != null || it.id in annotated }
        if (gone.isNotEmpty()) deleteAll(gone.map { it.id })
        if (kept.any { it.onServer }) setGone(kept.map { it.id })
        if (toInsert.isNotEmpty()) insertAll(toInsert)
        if (toUpdate.isNotEmpty()) updateAll(toUpdate)
    }

    @Query("UPDATE chapter SET onServer = 0 WHERE id IN (:ids)")
    protected abstract suspend fun setGone(ids: List<Long>)

    @Query("SELECT DISTINCT a.chapterId FROM annotation a JOIN chapter c ON c.id = a.chapterId WHERE c.seriesId = :seriesId")
    protected abstract suspend fun withAnnotations(seriesId: Long): List<Long>

    /**
     * Los que en el servidor son otros, pero en realidad son los mismos: al sustituir un archivo, Kavita borra el capítulo y crea uno
     * nuevo, y si se instala de cero son otros todos. Se reconocen por el tomo y el número, y si varios tienen el mismo, por el título; si no hay
     * duda. Así conservan sus citas y lo leído.
     */
    private fun recreated(gone: List<ChapterEntity>, new: List<ChapterEntity>): Map<String, ChapterEntity> {
        fun place(c: ChapterEntity) = Triple(c.volume, c.number, c.format)
        return pair(gone, new, { place(it) to it.title }, ::place).associate { (old, now) -> now.remoteId to old }
    }
}

@Dao
interface SyncQueueDao {
    @Query("SELECT * FROM sync_queue ORDER BY createdAtEpochMs LIMIT :limit")
    suspend fun pending(limit: Int = 50): List<SyncQueueEntity>

    /** Un único cambio pendiente por capítulo y destino: el último sustituye al anterior. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(items: List<SyncQueueEntity>)

    @Query("DELETE FROM sync_queue WHERE id = :id")
    suspend fun remove(id: Long)

    @Query("UPDATE sync_queue SET attempts = attempts + 1 WHERE id = :id")
    suspend fun markAttempt(id: Long)
}

@Dao
interface TrackLinkDao {
    @Query("SELECT * FROM track_link WHERE seriesId = :seriesId")
    fun observe(seriesId: Long): Flow<List<TrackLinkEntity>>

    @Query("SELECT * FROM track_link WHERE seriesId = :seriesId AND tracker = :tracker")
    fun observe(seriesId: Long, tracker: String): Flow<TrackLinkEntity?>

    @Query("SELECT * FROM track_link WHERE seriesId = :seriesId AND tracker = :tracker")
    suspend fun get(seriesId: Long, tracker: String): TrackLinkEntity?

    @Query("SELECT * FROM track_link WHERE seriesId = :seriesId")
    suspend fun forSeries(seriesId: Long): List<TrackLinkEntity>

    @Query("DELETE FROM track_link WHERE seriesId = :seriesId AND tracker = :tracker")
    suspend fun delete(seriesId: Long, tracker: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(link: TrackLinkEntity)

    @Query("SELECT * FROM track_link")
    suspend fun all(): List<TrackLinkEntity>
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM category ORDER BY position, id")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM category ORDER BY position, id")
    suspend fun all(): List<CategoryEntity>

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(category: CategoryEntity)

    /** Borra la categoría. Las series que tuviera dentro no se tocan. */
    @Transaction
    suspend fun remove(id: Long) {
        clearCategory(id)
        delete(id)
    }

    @Query("DELETE FROM category WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM series_category WHERE categoryId = :id")
    suspend fun clearCategory(id: Long)

    @Query("SELECT categoryId FROM series_category WHERE seriesId = :seriesId")
    fun observeForSeries(seriesId: Long): Flow<List<Long>>

    @Query("SELECT * FROM series_category")
    suspend fun allLinks(): List<SeriesCategoryEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun link(link: SeriesCategoryEntity)

    @Query("DELETE FROM series_category WHERE seriesId = :seriesId AND categoryId = :categoryId")
    suspend fun unlink(seriesId: Long, categoryId: Long)
}

/**
 * Cola de descargas: los capítulos que faltan por bajar, en orden de llegada. Está en la base de datos para que
 * no se pierda si Android cierra la app o se apaga el móvil.
 */
@Entity(tableName = "download_queue", indices = [Index("chapterId", unique = true)])
data class DownloadQueueEntity(
    @PrimaryKey(autoGenerate = true) val position: Long = 0,
    val chapterId: Long,
    /** Por qué no se pudo bajar tras varios intentos; null = pendiente. */
    val error: String? = null,
)

/** Capítulo pendiente de bajar y el servidor del que sale. */
data class PendingDownload(val chapterId: Long, val sourceId: String)

/** Capítulo de la cola con su serie, para enseñarlo. */
data class QueuedChapter(
    @Embedded val chapter: ChapterEntity,
    val seriesTitle: String,
    val seriesCover: String?,
    val error: String?,
)

@Dao
interface DownloadQueueDao {
    @Query("SELECT * FROM download_queue ORDER BY position")
    fun observe(): Flow<List<DownloadQueueEntity>>

    @Query(
        """
        SELECT c.*, s.title AS seriesTitle, COALESCE(s.customCover, s.volumeCover, s.coverUrl) AS seriesCover, q.error AS error
        FROM download_queue q JOIN chapter c ON c.id = q.chapterId JOIN series s ON s.id = c.seriesId
        ORDER BY q.position
        """,
    )
    fun observeWithSeries(): Flow<List<QueuedChapter>>

    /** Lo que falta por bajar, en orden. No cuenta los capítulos que ya no existen. */
    @Query(
        """
        SELECT q.chapterId AS chapterId, c.sourceId AS sourceId FROM download_queue q JOIN chapter c ON c.id = q.chapterId
        WHERE q.error IS NULL ORDER BY q.position
        """,
    )
    suspend fun pending(): List<PendingDownload>

    /** Añade al final. Los que ya estaban conservan su sitio. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(items: List<DownloadQueueEntity>)

    @Query("UPDATE download_queue SET error = :error WHERE chapterId = :chapterId")
    suspend fun setError(chapterId: Long, error: String)

    /** Vuelve a dejar pendientes los fallidos de [chapterIds] (como mucho 999, por el límite de SQLite). */
    @Query("UPDATE download_queue SET error = NULL WHERE error IS NOT NULL AND chapterId IN (:chapterIds)")
    suspend fun retry(chapterIds: List<Long>)

    @Query("UPDATE download_queue SET error = NULL WHERE error IS NOT NULL")
    suspend fun retryFailed()

    @Query("SELECT COUNT(*) FROM download_queue WHERE error IS NOT NULL")
    suspend fun failed(): Int

    @Query("DELETE FROM download_queue WHERE chapterId = :chapterId")
    suspend fun remove(chapterId: Long)

    /** Como mucho 999 cada vez, por el límite de SQLite. */
    @Query("DELETE FROM download_queue WHERE chapterId IN (:chapterIds)")
    suspend fun removeAll(chapterIds: List<Long>)

    @Query("DELETE FROM download_queue")
    suspend fun clear()

    @Query("SELECT * FROM download_queue ORDER BY position")
    suspend fun all(): List<DownloadQueueEntity>

    @Insert
    suspend fun insertAll(items: List<DownloadQueueEntity>)

    /** Deja la cola en el orden que diga [order]. */
    @Transaction
    suspend fun reorder(order: (List<DownloadQueueEntity>) -> List<DownloadQueueEntity>) {
        val sorted = order(all())
        clear()
        insertAll(sorted.mapIndexed { i, item -> item.copy(position = i + 1L) })
    }
}

/** Series que han cambiado y aún no se han enviado al registro del homelab. */
@Entity(tableName = "registry_queue")
data class RegistryQueueEntity(@PrimaryKey val seriesId: Long, val changedAtEpochMs: Long)

@Dao
interface RegistryQueueDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun mark(items: List<RegistryQueueEntity>)

    @Query("SELECT * FROM registry_queue ORDER BY changedAtEpochMs, seriesId")
    suspend fun pending(): List<RegistryQueueEntity>

    /** Solo si no ha vuelto a cambiar mientras se enviaba. */
    @Query("DELETE FROM registry_queue WHERE seriesId = :seriesId AND changedAtEpochMs = :changedAt")
    suspend fun remove(seriesId: Long, changedAt: Long)
}

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotation WHERE chapterId = :chapterId ORDER BY createdAtEpochMs")
    fun observeForChapter(chapterId: Long): Flow<List<AnnotationEntity>>

    @Query(
        """
        SELECT a.*, s.id AS seriesId, s.title AS seriesTitle, c.title AS chapterTitle
        FROM annotation a JOIN chapter c ON c.id = a.chapterId JOIN series s ON s.id = c.seriesId
        ORDER BY a.createdAtEpochMs DESC
        """,
    )
    fun observeAll(): Flow<List<AnnotationWithContext>>

    @Query("SELECT * FROM annotation")
    suspend fun all(): List<AnnotationEntity>

    @Insert
    suspend fun insert(annotation: AnnotationEntity): Long

    @Query("SELECT * FROM annotation WHERE id = :id")
    suspend fun get(id: Long): AnnotationEntity?

    @Update
    suspend fun update(annotation: AnnotationEntity)

    @Query("DELETE FROM annotation WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
abstract class ReadingLogDao {
    /** Tiempo total de lectura de una serie, en milisegundos. */
    @Query("SELECT COALESCE(SUM(durationMs), 0) FROM reading_log WHERE seriesId = :seriesId")
    abstract suspend fun totalDuration(seriesId: Long): Long

    @Query("SELECT * FROM reading_log WHERE day = :day AND seriesId = :seriesId")
    abstract suspend fun get(day: Long, seriesId: Long): ReadingLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsert(log: ReadingLogEntity)

    /** Suma tiempo y páginas al día y serie indicados (sin UPSERT de SQL: Android 8 no lo tiene). */
    @Transaction
    open suspend fun add(day: Long, seriesId: Long, durationMs: Long, pages: Int) {
        val current = get(day, seriesId)
        upsert(ReadingLogEntity(day, seriesId, (current?.durationMs ?: 0) + durationMs, (current?.pages ?: 0) + pages))
    }

    @Query("SELECT * FROM reading_log")
    abstract fun observeAll(): Flow<List<ReadingLogEntity>>

    @Query("SELECT * FROM reading_log")
    abstract suspend fun all(): List<ReadingLogEntity>
}

@Database(
    entities = [
        SeriesEntity::class, ChapterEntity::class, SyncQueueEntity::class, TrackLinkEntity::class,
        CategoryEntity::class, SeriesCategoryEntity::class, AnnotationEntity::class, ReadingLogEntity::class,
        DownloadQueueEntity::class, RegistryQueueEntity::class, SeriesVolumesEntity::class,
    ],
    version = 11,
    exportSchema = true,
    autoMigrations = [
        // v2: título y totales de la entrada del tracker, para mostrarlos sin conexión.
        AutoMigration(from = 1, to = 2),
        // v3: portada propia, estado y favoritos, novedades, categorías, citas y estadísticas.
        AutoMigration(from = 2, to = 3),
        // v4: notas de serie, perfil de lector/capítulos por serie y marcadores de capítulo.
        AutoMigration(from = 3, to = 4),
        // v5: portada del volumen que se está leyendo.
        AutoMigration(from = 4, to = 5),
        // v6: cola de descargas.
        AutoMigration(from = 5, to = 6),
        // v7: marca de solo para adultos.
        AutoMigration(from = 6, to = 7),
        // v8: cómo estaba cada serie en el servidor, para no volver a pedir las que no cambian; nota y fechas propias, y cola del registro.
        AutoMigration(from = 7, to = 8),
        // v9: los tomos de las series que van por capítulos, y si ya se ha cogido lo que dice cada servicio.
        AutoMigration(from = 8, to = 9),
        // v10: lo que el servidor ya no tiene y sigue en el móvil, aparte de lo demás, y desde cuándo tiene cada archivo.
        AutoMigration(from = 9, to = 10),
        // v11: cómo distinguir cada serie de otra con su número, por si el servidor se instala de cero.
        AutoMigration(from = 10, to = 11),
    ],
)
abstract class HondanaDatabase : RoomDatabase() {
    abstract fun seriesDao(): SeriesDao
    abstract fun chapterDao(): ChapterDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun trackLinkDao(): TrackLinkDao
    abstract fun categoryDao(): CategoryDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun readingLogDao(): ReadingLogDao
    abstract fun downloadQueueDao(): DownloadQueueDao
    abstract fun registryQueueDao(): RegistryQueueDao
    abstract fun seriesVolumesDao(): SeriesVolumesDao
}
