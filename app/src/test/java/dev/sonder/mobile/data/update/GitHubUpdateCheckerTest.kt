package dev.sonder.mobile.data.update

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GitHubUpdateCheckerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var checker: GitHubUpdateChecker

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        checker = GitHubUpdateChecker(
            latestReleaseUrl = server.url("/repos/Hong-Duc-Dev-Labs/sonder-mobile/releases/latest").toString(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `parses release json and selects preferred release apk asset`() {
        val json = """
            {
              "tag_name": "v0.2.0",
              "name": "Sonder Mobile 0.2.0",
              "body": "- Added USB Direct Mode\n- Fixed gapless playback",
              "html_url": "https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases/tag/v0.2.0",
              "assets": [
                {
                  "name": "sonder-mobile-0.2.0-release-unsigned.apk",
                  "browser_download_url": "https://example.com/unsigned.apk",
                  "size": 1000
                },
                {
                  "name": "sonder-mobile-0.2.0-release.apk",
                  "browser_download_url": "https://example.com/release.apk",
                  "size": 24500000
                },
                {
                  "name": "checksums.sha256",
                  "browser_download_url": "https://example.com/checksums.sha256",
                  "size": 128
                }
              ]
            }
        """.trimIndent()

        val release = checker.parseReleaseJson(json)
        assertNotNull(release)
        assertEquals("v0.2.0", release!!.tagName)
        assertEquals("Sonder Mobile 0.2.0", release.name)
        assertTrue(release.body.contains("Added USB Direct Mode"))
        assertEquals("sonder-mobile-0.2.0-release.apk", release.apkAsset?.name)
        assertEquals("https://example.com/release.apk", release.apkAsset?.downloadUrl)
        assertEquals(24500000L, release.apkAsset?.sizeBytes)
    }

    @Test
    fun `returns null apkAsset when no apk is present`() {
        val json = """
            {
              "tag_name": "v0.1.1",
              "html_url": "https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases/tag/v0.1.1",
              "assets": [
                {
                  "name": "source.tar.gz",
                  "browser_download_url": "https://example.com/source.tar.gz",
                  "size": 500
                }
              ]
            }
        """.trimIndent()

        val release = checker.parseReleaseJson(json)
        assertNotNull(release)
        assertNull(release!!.apkAsset)
    }

    @Test
    fun `checkForUpdates returns UpdateAvailable when remote tag is newer`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v0.1.1",
                      "name": "v0.1.1",
                      "body": "Bug fixes",
                      "html_url": "https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases/tag/v0.1.1",
                      "assets": []
                    }
                    """.trimIndent(),
                ),
        )

        val result = checker.checkForUpdates("0.1.0")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("v0.1.1", (result as UpdateCheckResult.UpdateAvailable).release.tagName)
    }

    @Test
    fun `checkForUpdates returns UpToDate when versions match`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v0.1.0",
                      "html_url": "https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases/tag/v0.1.0",
                      "assets": []
                    }
                    """.trimIndent(),
                ),
        )

        val result = checker.checkForUpdates("0.1.0")
        assertEquals(UpdateCheckResult.UpToDate("0.1.0"), result)
    }

    @Test
    fun `checkForUpdates handles 404 and 429 gracefully`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(UpdateCheckResult.NoPublishedReleases, checker.checkForUpdates("0.1.0"))

        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(
            UpdateCheckResult.Error(UpdateError.RateLimited),
            checker.checkForUpdates("0.1.0"),
        )
    }

    @Test
    fun `downloadApk writes file and reports progress`() = runTest {
        val payload = "PK\u0003\u0004fake-apk-bytes".repeat(100)
        server.enqueue(MockResponse().setResponseCode(200).setBody(payload))

        val asset = ApkAsset(
            name = "sonder-0.2.0.apk",
            downloadUrl = server.url("/download/sonder-0.2.0.apk").toString(),
            sizeBytes = payload.length.toLong(),
        )
        val updatesDir = tempFolder.newFolder("updates")
        val progressValues = mutableListOf<Float>()

        val result = checker.downloadApk(asset, updatesDir) { progressValues += it }
        assertTrue(result.isSuccess)
        val file = result.getOrThrow()
        assertTrue(file.exists())
        assertEquals(payload, file.readText())
        assertTrue(progressValues.isNotEmpty())
        assertEquals(1f, progressValues.last(), 0.0001f)
    }
}
