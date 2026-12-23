package dev.hondana.tracker.mal

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.DELETE
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.Path
import retrofit2.http.Query

/** API v2 de MyAnimeList (https://api.myanimelist.net/v2). */
internal interface MalApi {

    @GET("manga")
    suspend fun search(
        @Query("q") query: String,
        /** Sin esto, MyAnimeList calla las obras para adultos. */
        @Query("nsfw") nsfw: Boolean = true,
        @Query("limit") limit: Int = 20,
        @Query("fields") fields: String = SEARCH_FIELDS,
    ): MalPagedDto

    @GET("manga/{id}")
    suspend fun manga(
        @Path("id") id: Long,
        @Query("fields") fields: String = DETAIL_FIELDS,
    ): MalMangaDto

    @FormUrlEncoded
    @PATCH("manga/{id}/my_list_status")
    suspend fun updateStatus(
        @Path("id") id: Long,
        @Field("status") status: String,
        @Field("num_chapters_read") chaptersRead: Int,
        @Field("num_volumes_read") volumesRead: Int,
        @Field("score") score: Int,
        @Field("start_date") startDate: String?,
        @Field("finish_date") finishDate: String?,
    ): MalListStatusDto

    @DELETE("manga/{id}/my_list_status")
    suspend fun deleteStatus(@Path("id") id: Long)

    companion object {
        const val BASE_URL = "https://api.myanimelist.net/v2/"
        const val SEARCH_FIELDS = "id,title,main_picture,num_chapters,num_volumes,media_type,start_date"
        const val DETAIL_FIELDS = "$SEARCH_FIELDS,my_list_status"
    }
}

@Serializable internal data class MalPagedDto(val data: List<MalNodeDto> = emptyList())
@Serializable internal data class MalNodeDto(val node: MalMangaDto)
@Serializable internal data class MalPictureDto(val medium: String? = null, val large: String? = null)

@Serializable
internal data class MalMangaDto(
    val id: Long,
    val title: String,
    @SerialName("main_picture") val mainPicture: MalPictureDto? = null,
    @SerialName("num_chapters") val numChapters: Int? = null,
    @SerialName("num_volumes") val numVolumes: Int? = null,
    @SerialName("media_type") val mediaType: String? = null,
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("my_list_status") val myListStatus: MalListStatusDto? = null,
)

@Serializable
internal data class MalListStatusDto(
    /** reading, completed, on_hold, dropped, plan_to_read */
    val status: String? = null,
    @SerialName("num_chapters_read") val chaptersRead: Int = 0,
    @SerialName("num_volumes_read") val volumesRead: Int = 0,
    val score: Int = 0,
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("finish_date") val finishDate: String? = null,
    @SerialName("is_rereading") val rereading: Boolean = false,
)
