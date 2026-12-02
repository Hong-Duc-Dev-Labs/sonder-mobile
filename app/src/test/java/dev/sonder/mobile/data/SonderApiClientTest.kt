package dev.sonder.mobile.data

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class SonderApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var api: SonderApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("Authorization", "Bearer test-secret-token")
                    .build()
                chain.proceed(req)
            }
            .build()
        api = SonderApiClient(server.url("/").toString(), client)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun parsesPaginatedTracksWithArtColorsAndSendsBearerHeader() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "items": [
                        {
                          "id": 42,
                          "title": "Blue in Green",
                          "artist": "Miles Davis",
                          "album": "Kind of Blue",
                          "albumId": 7,
                          "trackNo": 3,
                          "discNo": 1,
                          "durationMs": 337000,
                          "format": "flac",
                          "sampleRate": 192000,
                          "bitDepth": 24,
                          "channels": 2,
                          "isDsd": false,
                          "artHash": "0123456789abcdef0123456789abcdef",
                          "artColors": ["#1a2b3c", "#4d5e6f"],
                          "isFavorite": true
                        }
                      ],
                      "total": 250,
                      "limit": 50,
                      "offset": 100
                    }
                    """.trimIndent(),
                ),
        )

        val page = api.tracks(limit = 50, offset = 100)
        assertEquals(250, page.total)
        assertEquals(50, page.limit)
        assertEquals(100, page.offset)
        assertEquals(1, page.items.size)
        val track = page.items.first()
        assertEquals(42L, track.id)
        assertEquals(listOf("#1a2b3c", "#4d5e6f"), track.artColors)
        assertEquals(192000, track.sampleRate)
        assertEquals(24, track.bitDepth)

        val recorded = server.takeRequest()
        assertEquals("/api/v1/library/tracks?limit=50&offset=100", recorded.path)
        assertEquals("Bearer test-secret-token", recorded.getHeader("Authorization"))
    }

    @Test
    fun streamAndArtUrlsNeverContainTokens() {
        val stream = api.streamUrl(99L)
        val art = api.artUrl("0123456789abcdef", full = true)!!
        assertFalse(stream.contains("token"))
        assertFalse(art.contains("token"))
        assertEquals(true, stream.endsWith("/api/v1/stream/99"))
        assertEquals(true, art.endsWith("/api/v1/art/0123456789abcdef?size=full"))
        assertNull(api.artUrl(null))
    }

    @Test
    fun parsesAlbumsWithOptionalHiResFields() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "items": [
                        {
                          "id": 1,
                          "title": "Legacy Server Album",
                          "artist": "Miles Davis",
                          "trackCount": 5,
                          "durationMs": 2000000,
                          "addedAt": 1700000000
                        },
                        {
                          "id": 2,
                          "title": "Hi-Res Album",
                          "artist": "Bill Evans",
                          "trackCount": 8,
                          "durationMs": 2500000,
                          "addedAt": 1700000100,
                          "isHiRes": true,
                          "sampleRate": 96000,
                          "bitDepth": 24,
                          "format": "flac"
                        }
                      ],
                      "total": 2,
                      "limit": 50,
                      "offset": 0
                    }
                    """.trimIndent(),
                ),
        )

        val page = api.albums(limit = 50, offset = 0)
        assertEquals(2, page.items.size)
        assertFalse(page.items[0].isHiResAlbum())
        assertEquals(true, page.items[1].isHiResAlbum())
    }

    @Test
    fun parsesTracksWithOptionalServerIsHiResOverride() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "album": {
                        "id": 10,
                        "title": "Test Album",
                        "trackCount": 3,
                        "durationMs": 540000,
                        "addedAt": 1700000000
                      },
                      "tracks": [
                        {
                          "id": 1,
                          "title": "Legacy Hi-Res Track",
                          "album": "Test Album",
                          "albumId": 10,
                          "durationMs": 180000,
                          "format": "flac",
                          "sampleRate": 96000,
                          "bitDepth": 24,
                          "channels": 2,
                          "isDsd": false
                        },
                        {
                          "id": 2,
                          "title": "Fake Hi-Res Track",
                          "album": "Test Album",
                          "albumId": 10,
                          "durationMs": 180000,
                          "format": "flac",
                          "sampleRate": 96000,
                          "bitDepth": 24,
                          "channels": 2,
                          "isDsd": false,
                          "isHiRes": false
                        },
                        {
                          "id": 3,
                          "title": "Server Marked Hi-Res",
                          "album": "Test Album",
                          "albumId": 10,
                          "durationMs": 180000,
                          "format": "flac",
                          "sampleRate": 44100,
                          "bitDepth": 16,
                          "channels": 2,
                          "isDsd": false,
                          "isHiRes": true
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
        )

        val detail = api.album(10L)
        assertEquals(3, detail.tracks.size)
        assertNull(detail.tracks[0].isHiRes)
        assertEquals(true, detail.tracks[0].isHiRes())
        assertEquals(false, detail.tracks[1].isHiRes)
        assertFalse(detail.tracks[1].isHiRes())
        assertEquals(true, detail.tracks[2].isHiRes)
        assertEquals(true, detail.tracks[2].isHiRes())
    }
}
