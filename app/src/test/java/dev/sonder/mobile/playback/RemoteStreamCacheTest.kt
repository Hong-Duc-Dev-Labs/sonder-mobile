package dev.sonder.mobile.playback

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class RemoteStreamCacheTest {
    private lateinit var server: MockWebServer
    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cacheDir = Files.createTempDirectory("sonder_stream_cache_test").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        cacheDir.deleteRecursively()
    }

    @Test
    fun streamsLargePayloadAndSignalsReadyAfterInitialThreshold() = runBlocking {
        val totalBytes = 512 * 1024
        val payload = ByteArray(totalBytes) { (it % 251).toByte() }
        val buffer = Buffer().write(payload)
        server.enqueue(MockResponse().setResponseCode(200).setBody(buffer))

        val cache = RemoteStreamCache(
            cacheDir = cacheDir,
            callFactory = OkHttpClient(),
            initialBufferBytes = 128L * 1024L,
        )
        try {
            val handle = cache.startStream(42L, server.url("/api/v1/stream/42").toString())
            val readyFile = handle.awaitReady()
            assertTrue(readyFile.exists())
            assertEquals("42.tmp", readyFile.name)

            var waited = 0
            while (!handle.isComplete && waited < 50) {
                delay(20L)
                waited++
            }
            assertTrue("Expected download to complete", handle.isComplete)
            assertEquals(totalBytes.toLong(), handle.bytesWritten)
            assertArrayEquals(payload, readyFile.readBytes())
        } finally {
            cache.release()
        }
    }

    @Test
    fun streamsSmallPayloadShorterThanThresholdAndSignalsReadyAtEof() = runBlocking {
        val payload = ByteArray(16 * 1024) { 0x5A.toByte() }
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))

        val cache = RemoteStreamCache(
            cacheDir = cacheDir,
            callFactory = OkHttpClient(),
            initialBufferBytes = 128L * 1024L,
        )
        try {
            val handle = cache.startStream(7L, server.url("/api/v1/stream/7").toString())
            val readyFile = handle.awaitReady()
            assertTrue(handle.isComplete)
            assertEquals(payload.size.toLong(), readyFile.length())
            assertArrayEquals(payload, readyFile.readBytes())
        } finally {
            cache.release()
        }
    }

    @Test
    fun sendsAuthorizationHeaderFromOkHttpClient() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("audio-bytes"))
        val authedClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("Authorization", "Bearer test-secret-token")
                    .build()
                chain.proceed(req)
            }
            .build()

        val cache = RemoteStreamCache(
            cacheDir = cacheDir,
            callFactory = authedClient,
            initialBufferBytes = 1024L,
        )
        try {
            val handle = cache.startStream(99L, server.url("/api/v1/stream/99").toString())
            handle.awaitReady()
            val recorded = server.takeRequest()
            assertEquals("Bearer test-secret-token", recorded.getHeader("Authorization"))
        } finally {
            cache.release()
        }
    }

    @Test
    fun cancelAndReleaseDeleteTempFiles() = runBlocking {
        val payload = ByteArray(32 * 1024) { 1 }
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))

        val cache = RemoteStreamCache(
            cacheDir = cacheDir,
            callFactory = OkHttpClient(),
            initialBufferBytes = 8 * 1024L,
        )
        val handle = cache.startStream(101L, server.url("/api/v1/stream/101").toString())
        val file = handle.awaitReady()
        assertTrue(file.exists())

        cache.cancelStream(101L)
        assertTrue(handle.isCancelled)
        assertFalse(file.exists())

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        val handle2 = cache.startStream(102L, server.url("/api/v1/stream/102").toString())
        val file2 = handle2.awaitReady()
        assertTrue(file2.exists())

        cache.release()
        assertFalse(file2.exists())
    }

    @Test
    fun httpErrorFailsAwaitReadyAndCleansTempFile() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("Not Found"))

        val cache = RemoteStreamCache(
            cacheDir = cacheDir,
            callFactory = OkHttpClient(),
        )
        try {
            val handle = cache.startStream(505L, server.url("/api/v1/stream/505").toString())
            var threw = false
            try {
                handle.awaitReady()
            } catch (_: IOException) {
                threw = true
            }
            assertTrue("Expected IOException on HTTP 404", threw)
            assertFalse(handle.file.exists())
        } finally {
            cache.release()
        }
    }

    @Test
    fun awaitMoreBytesOrCompleteRespectsMinDeltaBytes() = runBlocking {
        val payload = ByteArray(256 * 1024) { it.toByte() }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
                .throttleBody(64 * 1024L, 50, java.util.concurrent.TimeUnit.MILLISECONDS),
        )

        val cache = RemoteStreamCache(
            cacheDir = cacheDir,
            callFactory = OkHttpClient(),
            initialBufferBytes = 32 * 1024L,
        )
        try {
            val handle = cache.startStream(606L, server.url("/api/v1/stream/606").toString())
            handle.awaitReady()
            val after = handle.bytesWritten
            val ok = handle.awaitMoreBytesOrComplete(after, minDeltaBytes = 128 * 1024L)
            assertTrue(ok)
            assertTrue(handle.bytesWritten >= after + 128 * 1024L || handle.isComplete)
        } finally {
            cache.release()
        }
    }

    @Test
    fun progressSinkReceivesIncrementalAndCompletionCallbacks() = runBlocking {
        val totalBytes = 96 * 1024
        val payload = ByteArray(totalBytes) { (it % 199).toByte() }
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))

        val cache = RemoteStreamCache(
            cacheDir = cacheDir,
            callFactory = OkHttpClient(),
            initialBufferBytes = 32L * 1024L,
        )
        try {
            val handle = cache.startStream(777L, server.url("/api/v1/stream/777").toString())
            val progressEvents = java.util.Collections.synchronizedList(mutableListOf<Long>())
            val completedTotal = java.util.concurrent.atomic.AtomicLong(-1L)
            handle.attachProgressSink(
                object : RemoteStreamCache.StreamHandle.StreamProgressSink {
                    override fun onProgress(bytesWritten: Long) {
                        progressEvents.add(bytesWritten)
                    }

                    override fun onComplete(totalBytes: Long) {
                        completedTotal.set(totalBytes)
                    }

                    override fun onFailed() {}

                    override fun onCancelled() {}
                },
            )
            handle.awaitReady()
            var waited = 0
            while (completedTotal.get() < 0L && waited < 50) {
                delay(20L)
                waited++
            }
            assertEquals(totalBytes.toLong(), completedTotal.get())
            assertTrue(progressEvents.isNotEmpty())
            assertEquals(totalBytes.toLong(), progressEvents.last())
        } finally {
            cache.release()
        }
    }
}
