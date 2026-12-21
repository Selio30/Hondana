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
import kotlinx.coroutines.flow.Flow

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
)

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
)

/** Cola persistente de cambios de progreso pendientes de enviar (servidor o tracker). */
@Entity(tableName = "sync_queue", indices = [Index(value = ["chapterId", "target"], unique = true)])
data class SyncQueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chapterId: Long,
    /** "server" o id de tracker ("mal"). */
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
)

data class SeriesWithUnread(
    @Embedded val series: SeriesEntity,
    val unreadCount: Int,
    val chapterCount: Int,
)

@Dao
abstract class SeriesDao {
    @Query(
        """
        SELECT s.*,
          (SELECT COUNT(*) FROM chapter c WHERE c.seriesId = s.id AND c.isRead = 0) AS unreadCount,
          (SELECT COUNT(*) FROM chapter c WHERE c.seriesId = s.id) AS chapterCount
        FROM series s WHERE s.inLibrary = 1 ORDER BY s.title COLLATE NOCASE
        """,
    )
    abstract fun observeLibrary(): Flow<List<SeriesWithUnread>>

    @Query("SELECT * FROM series WHERE lastReadAtEpochMs IS NOT NULL ORDER BY lastReadAtEpochMs DESC LIMIT :limit")
    abstract fun observeContinueReading(limit: Int = 15): Flow<List<SeriesEntity>>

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

    @Query("UPDATE series SET lastReadAtEpochMs = :at WHERE id = :id")
    abstract suspend fun touchRead(id: Long, at: Long)

    /**
     * Sincroniza la biblioteca remota de una fuente: inserta nuevas, actualiza las existentes
     * (conservando datos locales como el modo de lectura) y saca de la biblioteca las que ya no están.
     */
    @Transaction
    open suspend fun syncSource(sourceId: String, remote: List<SeriesEntity>) {
        val existing = allForSource(sourceId).associateBy { it.remoteId }
        val seen = HashSet<String>()
        for (r in remote) {
            seen += r.remoteId
            val local = existing[r.remoteId]
            if (local == null) {
                insert(r.copy(id = 0, inLibrary = true))
            } else {
                update(
                    local.copy(
                        title = r.title,
                        kind = r.kind,
                        coverUrl = r.coverUrl,
                        summary = r.summary ?: local.summary,
                        remoteUnread = r.remoteUnread ?: local.remoteUnread,
                        inLibrary = true,
                    ),
                )
            }
        }
        existing.values.filter { it.remoteId !in seen && it.inLibrary }.forEach { update(it.copy(inLibrary = false)) }
    }
}

@Dao
abstract class ChapterDao {
    /** Orden de lectura: volumen y número ascendentes. */
    @Query("SELECT * FROM chapter WHERE seriesId = :seriesId ORDER BY COALESCE(volume, 0), number, id")
    abstract fun observeForSeries(seriesId: Long): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapter WHERE seriesId = :seriesId ORDER BY COALESCE(volume, 0), number, id")
    abstract suspend fun forSeries(seriesId: Long): List<ChapterEntity>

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

    @Query("UPDATE chapter SET isRead = :read, lastPageRead = CASE WHEN :read THEN COALESCE(pageCount, lastPageRead) ELSE 0 END WHERE id IN (:ids)")
    abstract suspend fun setRead(ids: List<Long>, read: Boolean)

    /** Posición exacta dentro del capítulo (Locator de Readium en JSON para los EPUB). */
    @Query("UPDATE chapter SET locator = :locator WHERE id = :id")
    abstract suspend fun updateLocator(id: Long, locator: String?)

    /** Ruta del capítulo descargado (carpeta de páginas o EPUB); null si no está en el móvil. */
    @Query("UPDATE chapter SET downloadedPath = :path WHERE id = :id")
    abstract suspend fun setDownloadedPath(id: Long, path: String?)

    @Query("SELECT * FROM chapter WHERE downloadedPath IS NOT NULL")
    abstract suspend fun downloaded(): List<ChapterEntity>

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
        val existing = forSeries(seriesId).associateBy { it.remoteId }
        val toInsert = mutableListOf<ChapterEntity>()
        val toUpdate = mutableListOf<ChapterEntity>()
        for (r in remote) {
            val local = existing[r.remoteId]
            if (local == null) toInsert += r.copy(id = 0, seriesId = seriesId) else toUpdate += merge(local, r)
        }
        val remoteIds = remote.mapTo(HashSet()) { it.remoteId }
        val gone = existing.values.filter { it.remoteId !in remoteIds && it.downloadedPath == null }.map { it.id }
        if (gone.isNotEmpty()) deleteAll(gone)
        if (toInsert.isNotEmpty()) insertAll(toInsert)
        if (toUpdate.isNotEmpty()) updateAll(toUpdate)
    }
}

@Dao
interface SyncQueueDao {
    @Query("SELECT * FROM sync_queue ORDER BY createdAtEpochMs LIMIT :limit")
    suspend fun pending(limit: Int = 50): List<SyncQueueEntity>

    @Query("SELECT COUNT(*) FROM sync_queue")
    fun observeCount(): Flow<Int>

    /** Un único cambio pendiente por capítulo y destino: el último sustituye al anterior. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(item: SyncQueueEntity)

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

    @Query("DELETE FROM track_link WHERE seriesId = :seriesId AND tracker = :tracker")
    suspend fun delete(seriesId: Long, tracker: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(link: TrackLinkEntity)
}

@Database(
    entities = [SeriesEntity::class, ChapterEntity::class, SyncQueueEntity::class, TrackLinkEntity::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        // v2: título y totales de la entrada del tracker, para mostrarlos sin conexión.
        AutoMigration(from = 1, to = 2),
    ],
)
abstract class HondanaDatabase : RoomDatabase() {
    abstract fun seriesDao(): SeriesDao
    abstract fun chapterDao(): ChapterDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun trackLinkDao(): TrackLinkDao
}
