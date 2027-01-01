package dev.hondana.source.suwayomi

import kotlinx.serialization.Serializable

internal object Queries {
    private const val MANGA_FIELDS = """
        id title sourceId url thumbnailUrl thumbnailUrlLastFetched description author artist genre status unreadCount realUrl
    """

    val CATEGORIES = """
        query { categories { nodes { id name } } }
    """.trimIndent()

    val LIBRARY = """
        query(${'$'}offset: Int!, ${'$'}first: Int!, ${'$'}query: String!) {
          mangas(
            condition: { inLibrary: true }
            filter: { title: { includesInsensitive: ${'$'}query } }
            orderBy: TITLE
            offset: ${'$'}offset
            first: ${'$'}first
          ) {
            nodes { $MANGA_FIELDS }
            pageInfo { hasNextPage }
          }
        }
    """.trimIndent()

    val LIBRARY_BY_CATEGORY = """
        query(${'$'}offset: Int!, ${'$'}first: Int!, ${'$'}query: String!, ${'$'}categoryId: Int!) {
          mangas(
            condition: { inLibrary: true }
            filter: {
              title: { includesInsensitive: ${'$'}query }
              categoryId: { equalTo: ${'$'}categoryId }
            }
            orderBy: TITLE
            offset: ${'$'}offset
            first: ${'$'}first
          ) {
            nodes { $MANGA_FIELDS }
            pageInfo { hasNextPage }
          }
        }
    """.trimIndent()

    val MANGA = """
        query(${'$'}id: Int!) {
          manga(id: ${'$'}id) {
            $MANGA_FIELDS
            trackRecords { nodes { trackerId remoteId } }
          }
        }
    """.trimIndent()

    val CHAPTERS = """
        query(${'$'}mangaId: Int!) {
          chapters(condition: { mangaId: ${'$'}mangaId }, orderBy: SOURCE_ORDER, orderByType: DESC) {
            nodes { id name chapterNumber isRead lastPageRead pageCount uploadDate }
          }
        }
    """.trimIndent()

    val FETCH_PAGES = """
        mutation(${'$'}chapterId: Int!) {
          fetchChapterPages(input: { chapterId: ${'$'}chapterId }) { pages }
        }
    """.trimIndent()

    val UPDATE_CHAPTER = """
        mutation(${'$'}id: Int!, ${'$'}isRead: Boolean!, ${'$'}lastPageRead: Int!) {
          updateChapter(input: { id: ${'$'}id, patch: { isRead: ${'$'}isRead, lastPageRead: ${'$'}lastPageRead } }) {
            chapter { id }
          }
        }
    """.trimIndent()

    val LOGIN = """
        mutation(${'$'}username: String!, ${'$'}password: String!) {
          login(input: { username: ${'$'}username, password: ${'$'}password }) { accessToken refreshToken }
        }
    """.trimIndent()

    val REFRESH = """
        mutation(${'$'}refreshToken: String!) {
          refreshToken(input: { refreshToken: ${'$'}refreshToken }) { accessToken }
        }
    """.trimIndent()

    val DOWNLOAD_STATUS = """
        query {
          downloadStatus {
            state
            queue {
              state progress
              chapter { name }
              manga { id title thumbnailUrl downloadCount chapters { totalCount } }
            }
          }
        }
    """.trimIndent()

    val START_DOWNLOADER = """
        mutation { startDownloader(input: {}) { clientMutationId } }
    """.trimIndent()

    val ENQUEUE_DOWNLOADS = """
        mutation(${'$'}ids: [Int!]!) {
          enqueueChapterDownloads(input: { ids: ${'$'}ids }) { downloadStatus { state } }
        }
    """.trimIndent()
}

@Serializable internal data class Nodes<T>(val nodes: List<T> = emptyList())
@Serializable internal data class PageInfo(val hasNextPage: Boolean = false)
@Serializable internal data class PagedNodes<T>(val nodes: List<T> = emptyList(), val pageInfo: PageInfo = PageInfo())

@Serializable internal data class CategoryDto(val id: Int, val name: String)
@Serializable internal data class CategoriesData(val categories: Nodes<CategoryDto>)

@Serializable
internal data class SuwayomiMangaDto(
    val id: Int,
    val title: String,
    val sourceId: String? = null,
    /** Cuál es en su fuente. Con [sourceId], la misma obra lleva lo mismo en cualquier Suwayomi. */
    val url: String? = null,
    val thumbnailUrl: String? = null,
    /** Cuándo trajo la imagen de la fuente, en segundos. */
    val thumbnailUrlLastFetched: String? = null,
    val description: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val genre: List<String> = emptyList(),
    val status: String = "UNKNOWN",
    val unreadCount: Int? = null,
    val realUrl: String? = null,
    val trackRecords: Nodes<TrackRecordDto>? = null,
)

@Serializable internal data class TrackRecordDto(val trackerId: Int, val remoteId: String)
@Serializable internal data class MangasData(val mangas: PagedNodes<SuwayomiMangaDto>)
@Serializable internal data class MangaData(val manga: SuwayomiMangaDto)

@Serializable
internal data class SuwayomiChapterDto(
    val id: Int,
    val name: String,
    val chapterNumber: Float = 0f,
    val isRead: Boolean = false,
    val lastPageRead: Int = 0,
    val pageCount: Int = 0,
    /** Epoch en ms serializado como cadena (LongString). */
    val uploadDate: String = "0",
)

@Serializable internal data class DownloadStatusData(val downloadStatus: DownloadStatusDto)
@Serializable internal data class DownloadStatusDto(val state: String, val queue: List<QueuedDownloadDto> = emptyList())
@Serializable internal data class QueuedDownloadDto(val state: String, val progress: Float = 0f, val chapter: QueuedChapterDto, val manga: QueuedMangaDto)
@Serializable internal data class QueuedChapterDto(val name: String)

@Serializable
internal data class QueuedMangaDto(
    val id: Int,
    val title: String,
    val thumbnailUrl: String? = null,
    val downloadCount: Int = 0,
    val chapters: TotalCount = TotalCount(),
)

@Serializable internal data class TotalCount(val totalCount: Int = 0)
@Serializable internal data class ChaptersData(val chapters: Nodes<SuwayomiChapterDto>)
@Serializable internal data class FetchPagesPayload(val pages: List<String> = emptyList())
@Serializable internal data class FetchPagesData(val fetchChapterPages: FetchPagesPayload)

@Serializable internal data class LoginPayload(val accessToken: String, val refreshToken: String)
@Serializable internal data class LoginData(val login: LoginPayload)
@Serializable internal data class RefreshPayload(val accessToken: String)
@Serializable internal data class RefreshData(val refreshToken: RefreshPayload)
