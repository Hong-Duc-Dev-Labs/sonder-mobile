package dev.sonder.mobile.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class ApiException(val statusCode: Int, message: String) : IOException("HTTP $statusCode: $message")

/**
 * Typed HTTP client for Sonder Desktop's `/api/v1/` lossless streaming & library API.
 * Uses the caller's pinned-TLS + Bearer-auth [OkHttpClient].
 */
class SonderApiClient(
    baseUrl: String,
    val httpClient: OkHttpClient,
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun pair(code: String, deviceName: String): PairResponse = withContext(Dispatchers.IO) {
        val body = json.encodeToString(PairRequest(code = code, deviceName = deviceName))
            .toRequestBody(jsonMediaType)
        val req = Request.Builder()
            .url("$normalizedBaseUrl/api/v1/pair")
            .post(body)
            .build()
        executeJson(req)
    }

    suspend fun health(): HealthDto = getJson("/api/v1/health")

    suspend fun home(): HomeDto = getJson("/api/v1/library/home")

    suspend fun albums(
        limit: Int = 50,
        offset: Int = 0,
        sort: String = "artist",
    ): PageDto<AlbumDto> {
        val url = "$normalizedBaseUrl/api/v1/library/albums".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("sort", sort)
            .build()
        return getJsonUrl(url.toString())
    }

    suspend fun album(id: Long): AlbumDetailDto = getJson("/api/v1/library/albums/$id")

    suspend fun artists(): List<ArtistDto> = getJson("/api/v1/library/artists")

    suspend fun artist(id: Long): ArtistDetailDto = getJson("/api/v1/library/artists/$id")

    suspend fun tracks(limit: Int = 100, offset: Int = 0): PageDto<TrackDto> {
        val url = "$normalizedBaseUrl/api/v1/library/tracks".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("offset", offset.toString())
            .build()
        return getJsonUrl(url.toString())
    }

    suspend fun playlists(): List<PlaylistDto> = getJson("/api/v1/library/playlists")

    suspend fun playlist(id: Long): PlaylistDetailDto = getJson("/api/v1/library/playlists/$id")

    suspend fun favorites(): List<TrackDto> = getJson("/api/v1/library/favorites")

    suspend fun search(query: String, limit: Int = 50): SearchResultDto {
        val url = "$normalizedBaseUrl/api/v1/library/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", limit.toString())
            .build()
        return getJsonUrl(url.toString())
    }

    suspend fun lyrics(trackId: Long): LyricsDto? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$normalizedBaseUrl/api/v1/lyrics/$trackId")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@withContext null
            if (!resp.isSuccessful) {
                throw ApiException(resp.code, resp.body?.string().orEmpty())
            }
            val text = resp.body?.string().orEmpty()
            json.decodeFromString<LyricsDto>(text)
        }
    }

    /** Token-free artwork URL; authentication is attached via the shared [httpClient] header. */
    fun artUrl(hash: String?, full: Boolean = false): String? {
        if (hash.isNullOrBlank()) return null
        val size = if (full) "full" else "thumb"
        return "$normalizedBaseUrl/api/v1/art/$hash?size=$size"
    }

    /** Token-free lossless audio stream URL; Bearer token is sent via header by Media3 OkHttp. */
    fun streamUrl(trackId: Long): String = "$normalizedBaseUrl/api/v1/stream/$trackId"

    private suspend inline fun <reified T> getJson(path: String): T =
        getJsonUrl("$normalizedBaseUrl$path")

    private suspend inline fun <reified T> getJsonUrl(url: String): T = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).get().build()
        executeJson(req)
    }

    private inline fun <reified T> executeJson(req: Request): T {
        httpClient.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw ApiException(resp.code, bodyStr)
            }
            return json.decodeFromString(bodyStr)
        }
    }
}
