package com.meridian.data.remote.seerr

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import com.meridian.domain.model.SeerrSettings
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** The Seerr REST API. Every call carries the `X-Api-Key` header; see [SeerrApiFactory]. */
interface SeerrApi {
    @GET("api/v1/status")
    suspend fun status(): SeerrStatusDto

    @GET("api/v1/discover/trending")
    suspend fun trending(@Query("page") page: Int): SeerrPageDto

    @GET("api/v1/discover/movies")
    suspend fun discoverMovies(
        @Query("page") page: Int,
        @Query("genre") genre: Int? = null,
        @Query("sortBy") sortBy: String? = null,
    ): SeerrPageDto

    @GET("api/v1/discover/tv")
    suspend fun discoverTv(
        @Query("page") page: Int,
        @Query("genre") genre: Int? = null,
        @Query("sortBy") sortBy: String? = null,
    ): SeerrPageDto

    @GET("api/v1/discover/movies/upcoming")
    suspend fun upcomingMovies(@Query("page") page: Int): SeerrPageDto

    @GET("api/v1/discover/tv/upcoming")
    suspend fun upcomingTv(@Query("page") page: Int): SeerrPageDto

    @GET("api/v1/discover/tv/network/{networkId}")
    suspend fun tvNetwork(@Path("networkId") networkId: Int, @Query("page") page: Int): SeerrPageDto

    @GET("api/v1/discover/movies/studio/{studioId}")
    suspend fun movieStudio(@Path("studioId") studioId: Int, @Query("page") page: Int): SeerrPageDto

    @GET("api/v1/discover/movies/language/{language}")
    suspend fun movieLanguage(@Path("language") language: String, @Query("page") page: Int): SeerrPageDto

    @GET("api/v1/discover/tv/language/{language}")
    suspend fun tvLanguage(@Path("language") language: String, @Query("page") page: Int): SeerrPageDto

    @GET("api/v1/request")
    suspend fun mediaRequests(
        @Query("take") take: Int,
        @Query("skip") skip: Int = 0,
        @Query("sort") sort: String = "added",
    ): SeerrRequestPageDto

    @GET("api/v1/genres/movie")
    suspend fun movieGenres(): List<SeerrGenreDto>

    @GET("api/v1/genres/tv")
    suspend fun tvGenres(): List<SeerrGenreDto>

    @GET("api/v1/search")
    suspend fun search(@Query("query") query: String, @Query("page") page: Int): SeerrPageDto

    @GET("api/v1/movie/{tmdbId}")
    suspend fun movie(@Path("tmdbId") tmdbId: Int): SeerrMediaDto

    @GET("api/v1/tv/{tmdbId}")
    suspend fun tv(@Path("tmdbId") tmdbId: Int): SeerrMediaDto

    @GET("api/v1/movie/{tmdbId}/recommendations")
    suspend fun movieRecommendations(@Path("tmdbId") tmdbId: Int, @Query("page") page: Int = 1): SeerrPageDto

    @GET("api/v1/tv/{tmdbId}/recommendations")
    suspend fun tvRecommendations(@Path("tmdbId") tmdbId: Int, @Query("page") page: Int = 1): SeerrPageDto

    @POST("api/v1/request")
    suspend fun createRequest(@Body body: SeerrRequestDto): Response<Unit>
}

/** Builds a client for the configured server. The key is attached to every request it sends. */
@Singleton
class SeerrApiFactory @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
) {
    fun create(settings: SeerrSettings): SeerrApi {
        val authorized = client.newBuilder()
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header(API_KEY_HEADER, settings.apiKey).build())
            }
            .build()
        return Retrofit.Builder()
            .baseUrl(settings.serverUrl.trimEnd('/') + "/")
            .client(authorized)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(SeerrApi::class.java)
    }

    private companion object {
        const val API_KEY_HEADER = "X-Api-Key"
    }
}
