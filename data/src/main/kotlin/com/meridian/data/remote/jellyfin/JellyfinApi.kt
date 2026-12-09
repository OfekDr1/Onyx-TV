package com.meridian.data.remote.jellyfin

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

/** Paths are relative so a server hosted under a sub-path (`https://host/jellyfin`) works. */
interface JellyfinApi {
    @GET("System/Info/Public")
    suspend fun publicInfo(): PublicSystemInfoDto

    @POST("Users/AuthenticateByName")
    suspend fun authenticate(@Body body: AuthenticateRequest): AuthenticationResultDto

    @POST("Sessions/Logout")
    suspend fun logout(): Response<Unit>

    @GET("Items")
    suspend fun items(@QueryMap params: Map<String, String>): ItemsResponseDto

    /** Jellyfin 10.9 and later. */
    @GET("UserItems/Resume")
    suspend fun resumeItems(@QueryMap params: Map<String, String>): ItemsResponseDto

    /** Jellyfin 10.8 and earlier. */
    @GET("Users/{userId}/Items/Resume")
    suspend fun resumeItemsLegacy(
        @Path("userId") userId: String,
        @QueryMap params: Map<String, String>,
    ): ItemsResponseDto

    @GET("Users/{userId}/Items")
    suspend fun userItems(
        @Path("userId") userId: String,
        @QueryMap params: Map<String, String>,
    ): ItemsResponseDto

    /** One item as the viewer sees it, with the fields named in [params]. */
    @GET("Users/{userId}/Items/{itemId}")
    suspend fun userItem(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String,
        @QueryMap params: Map<String, String>,
    ): BaseItemDto

    @GET("Shows/{seriesId}/Seasons")
    suspend fun seasons(
        @Path("seriesId") seriesId: String,
        @QueryMap params: Map<String, String>,
    ): ItemsResponseDto

    @GET("Shows/{seriesId}/Episodes")
    suspend fun episodes(
        @Path("seriesId") seriesId: String,
        @QueryMap params: Map<String, String>,
    ): ItemsResponseDto

    @GET("Shows/NextUp")
    suspend fun nextUp(@QueryMap params: Map<String, String>): ItemsResponseDto

    /** Responds with the updated user data, which is not needed here, so the body is left unparsed. */
    @POST("Users/{userId}/PlayedItems/{itemId}")
    suspend fun markPlayed(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String,
    ): Response<ResponseBody>

    @DELETE("Users/{userId}/PlayedItems/{itemId}")
    suspend fun markUnplayed(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String,
    ): Response<ResponseBody>

    /** Trailer files stored alongside the title on the server. An empty list when there are none. */
    @GET("Users/{userId}/Items/{itemId}/LocalTrailers")
    suspend fun localTrailers(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String,
    ): List<BaseItemDto>

    @GET("Users/{userId}/Items/{itemId}/Similar")
    suspend fun similar(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String,
        @QueryMap params: Map<String, String>,
    ): ItemsResponseDto

    @POST("Library/Refresh")
    suspend fun refreshLibrary(): Response<Unit>

    @POST("Items/{itemId}/PlaybackInfo")
    suspend fun playbackInfo(
        @Path("itemId") itemId: String,
        @Query("userId") userId: String,
        @Body body: PlaybackInfoRequest,
    ): PlaybackInfoResponseDto

    /** Built into Jellyfin 10.10 and later. */
    @GET("MediaSegments/{itemId}")
    suspend fun mediaSegments(
        @Path("itemId") itemId: String,
        @Query("includeSegmentTypes") types: String,
    ): MediaSegmentsDto

    /** Intro Skipper plugin. */
    @GET("Episode/{itemId}/IntroTimestamps")
    suspend fun introTimestamps(@Path("itemId") itemId: String): IntroTimestampsDto

    /** Newer Intro Skipper plugin releases, keyed by segment name. */
    @GET("Episode/{itemId}/IntroSkipperSegments")
    suspend fun introSkipperSegments(@Path("itemId") itemId: String): Map<String, IntroTimestampsDto>

    @POST("Sessions/Playing")
    suspend fun reportStart(@Body body: PlaybackReportDto): Response<Unit>

    @POST("Sessions/Playing/Progress")
    suspend fun reportProgress(@Body body: PlaybackReportDto): Response<Unit>

    @POST("Sessions/Playing/Stopped")
    suspend fun reportStopped(@Body body: PlaybackReportDto): Response<Unit>

    @DELETE("Videos/ActiveEncodings")
    suspend fun stopEncoding(
        @Query("deviceId") deviceId: String,
        @Query("playSessionId") playSessionId: String,
    ): Response<Unit>
}

object JellyfinAuth {
    const val CLIENT_NAME = "Onyx TV"

    /** The `Authorization` header value Jellyfin expects from every client request. */
    fun header(deviceId: String, deviceName: String, clientVersion: String, token: String?): String =
        buildString {
            append("MediaBrowser Client=\"").append(CLIENT_NAME).append('"')
            append(", Device=\"").append(headerSafe(deviceName)).append('"')
            append(", DeviceId=\"").append(headerSafe(deviceId)).append('"')
            append(", Version=\"").append(headerSafe(clientVersion)).append('"')
            if (!token.isNullOrEmpty()) append(", Token=\"").append(headerSafe(token)).append('"')
        }

    /** HTTP header values must be printable ASCII, and quotes would break the header's syntax. */
    private fun headerSafe(value: String): String {
        val cleaned = value.filter { it in ' '..'~' && it != '"' && it != '\\' }.trim()
        return cleaned.ifEmpty { "Android TV" }
    }
}

/** Identifies this installation to a Jellyfin server. */
data class ClientIdentity(val deviceId: String, val deviceName: String, val clientVersion: String)

@Singleton
class JellyfinApiFactory @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
) {
    private var cachedKey: String? = null
    private var cachedApi: JellyfinApi? = null

    @Synchronized
    fun create(baseUrl: String, token: String?, identity: ClientIdentity): JellyfinApi {
        val key = "$baseUrl\n${token.orEmpty()}\n${identity.deviceId}"
        cachedApi?.let { if (cachedKey == key) return it }

        val authorization = JellyfinAuth.header(identity.deviceId, identity.deviceName, identity.clientVersion, token)
        val authorized = client.newBuilder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("Authorization", authorization)
                        .header("Accept", "application/json")
                        .build(),
                )
            }
            .build()
        val api = Retrofit.Builder()
            .baseUrl(baseUrl.trimEnd('/') + "/")
            .client(authorized)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(JellyfinApi::class.java)
        cachedKey = key
        cachedApi = api
        return api
    }
}
