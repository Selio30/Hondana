package dev.hondana.source.kavita

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** Subconjunto de la API REST de Kavita (v0.8+) que usa la app. */
internal interface KavitaApi {

    @POST("api/Plugin/authenticate")
    suspend fun authenticate(
        @Query("apiKey") apiKey: String,
        @Query("pluginName") pluginName: String,
    ): KavitaUserDto

    @GET("api/Library/libraries")
    suspend fun libraries(): List<KavitaLibraryDto>

    @POST("api/Series/v2")
    suspend fun series(
        @Query("PageNumber") pageNumber: Int,
        @Query("PageSize") pageSize: Int,
        @Body filter: KavitaFilterV2Dto,
    ): Response<List<KavitaSeriesDto>>

    @GET("api/Series/{id}")
    suspend fun seriesById(@Path("id") id: Int): KavitaSeriesDto

    @GET("api/Series/metadata")
    suspend fun metadata(@Query("seriesId") seriesId: Int): KavitaSeriesMetadataDto

    @GET("api/Series/volumes")
    suspend fun volumes(@Query("seriesId") seriesId: Int): List<KavitaVolumeDto>

    @GET("api/Reader/get-progress")
    suspend fun getProgress(@Query("chapterId") chapterId: Int): KavitaProgressDto

    @POST("api/Reader/progress")
    suspend fun saveProgress(@Body progress: KavitaProgressDto): Response<Unit>
}

@Serializable
internal data class KavitaUserDto(
    val username: String? = null,
    val token: String,
    val refreshToken: String? = null,
)

@Serializable
internal data class KavitaLibraryDto(
    val id: Int,
    val name: String,
    /** 0 Manga, 1 Comic, 2 Book, 3 Image, 4 LightNovel. */
    val type: Int = 0,
)

@Serializable
internal data class KavitaSeriesDto(
    val id: Int,
    val name: String,
    val libraryId: Int,
    val pages: Int = 0,
    val pagesRead: Int = 0,
    /** 0 Image, 1 Archive, 2 Unknown, 3 Epub, 4 Pdf. */
    val format: Int = 1,
    val lastChapterAddedUtc: String? = null,
    /** Cuándo la encontró este servidor, en su hora. */
    val created: String? = null,
)

@Serializable
internal data class KavitaSeriesMetadataDto(
    val summary: String? = null,
    val genres: List<KavitaTagDto> = emptyList(),
    val writers: List<KavitaPersonDto> = emptyList(),
    /** 0 Ongoing, 1 Hiatus, 2 Completed, 3 Cancelled, 4 Ended. */
    val publicationStatus: Int = -1,
    /** De 0 (sin clasificar) a 14; 13 es «Adults Only» y 14, «X18+». */
    val ageRating: Int = 0,
    /** Enlaces separados por comas. */
    val webLinks: String? = null,
)

@Serializable
internal data class KavitaTagDto(val title: String)

@Serializable
internal data class KavitaPersonDto(val name: String)

@Serializable
internal data class KavitaVolumeDto(
    val id: Int,
    val name: String? = null,
    val minNumber: Float = 0f,
    val chapters: List<KavitaChapterDto> = emptyList(),
)

@Serializable
internal data class KavitaChapterDto(
    val id: Int,
    val range: String? = null,
    val minNumber: Float = 0f,
    val title: String? = null,
    val titleName: String? = null,
    val pages: Int = 0,
    val pagesRead: Int = 0,
    val isSpecial: Boolean = false,
    val volumeId: Int = 0,
    val files: List<KavitaFileDto> = emptyList(),
    @SerialName("createdUtc") val createdUtc: String? = null,
    /** Lo mismo que [createdUtc], en la hora del servidor. */
    val created: String? = null,
)

@Serializable
internal data class KavitaFileDto(
    val format: Int = 1,
    /** Cuándo lo encontró, en la hora del servidor. */
    val created: String? = null,
)

@Serializable
internal data class KavitaProgressDto(
    val volumeId: Int,
    val chapterId: Int,
    val pageNum: Int,
    val seriesId: Int,
    val libraryId: Int,
    val bookScrollId: String? = null,
)

@Serializable
internal data class KavitaFilterV2Dto(
    val statements: List<KavitaFilterStatementDto> = emptyList(),
    /** 0 Or, 1 And. */
    val combination: Int = 1,
    val sortOptions: KavitaSortOptionsDto = KavitaSortOptionsDto(),
    val limitTo: Int = 0,
)

@Serializable
internal data class KavitaFilterStatementDto(
    /** FilterComparison: 0 Equal, 5 Contains, 7 Matches… */
    val comparison: Int,
    /** FilterField: 1 SeriesName, 19 Libraries… */
    val field: Int,
    val value: String,
)

@Serializable
internal data class KavitaSortOptionsDto(
    /** 1 SortName, 2 CreatedDate, 3 LastModifiedDate, 4 LastChapterAdded… */
    val sortField: Int = 1,
    val isAscending: Boolean = true,
)

internal object KavitaFilterField {
    const val SERIES_NAME = 1
    const val LIBRARIES = 19
}

internal object KavitaComparison {
    const val EQUAL = 0
    const val MATCHES = 7
}
