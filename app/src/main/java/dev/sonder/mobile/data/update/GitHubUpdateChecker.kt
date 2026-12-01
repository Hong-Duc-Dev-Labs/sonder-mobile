package dev.sonder.mobile.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

const val GITHUB_RELEASES_LATEST_URL =
    "https://api.github.com/repos/Hong-Duc-Dev-Labs/sonder-mobile/releases/latest"
const val GITHUB_RELEASES_PAGE_URL =
    "https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases"

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val name: String? = null,
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
internal data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long = 0L,
    @SerialName("content_type") val contentType: String? = null,
)

data class ApkAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

data class GitHubRelease(
    val tagName: String,
    val name: String,
    val body: String,
    val htmlUrl: String,
    val apkAsset: ApkAsset?,
)

sealed interface UpdateError {
    data class Network(val message: String?) : UpdateError
    data object RateLimited : UpdateError
    data class Http(val code: Int) : UpdateError
    data object ParseError : UpdateError
}

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: GitHubRelease) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data object NoPublishedReleases : UpdateCheckResult
    data class Error(val error: UpdateError) : UpdateCheckResult
}

sealed interface InstallLaunchResult {
    data object Launched : InstallLaunchResult
    data class UnknownSourcesPermissionRequired(val settingsIntent: Intent) : InstallLaunchResult
    data class Failed(val message: String?) : InstallLaunchResult
}

/**
 * Checks GitHub Releases for `Hong-Duc-Dev-Labs/sonder-mobile` and downloads APK assets.
 */
class GitHubUpdateChecker(
    private val client: OkHttpClient = defaultClient(),
    private val latestReleaseUrl: String = GITHUB_RELEASES_LATEST_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdates(currentVersion: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(latestReleaseUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "SonderMobile/$currentVersion")
                .get()
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    val code = response.code
                    when {
                        code == 404 -> return@withContext UpdateCheckResult.NoPublishedReleases
                        code == 403 || code == 429 -> {
                            val remaining = response.header("X-RateLimit-Remaining")
                            if (code == 429 || remaining == "0") {
                                return@withContext UpdateCheckResult.Error(UpdateError.RateLimited)
                            }
                            return@withContext UpdateCheckResult.Error(UpdateError.Http(code))
                        }
                        !response.isSuccessful -> {
                            return@withContext UpdateCheckResult.Error(UpdateError.Http(code))
                        }
                    }

                    val bodyStr = response.body?.string().orEmpty()
                    val release = parseReleaseJson(bodyStr)
                        ?: return@withContext UpdateCheckResult.Error(UpdateError.ParseError)

                    if (SemVer.isNewer(candidate = release.tagName, current = currentVersion)) {
                        UpdateCheckResult.UpdateAvailable(release)
                    } else {
                        UpdateCheckResult.UpToDate(currentVersion)
                    }
                }
            } catch (e: IOException) {
                UpdateCheckResult.Error(UpdateError.Network(e.message))
            }
        }

    suspend fun downloadApk(
        asset: ApkAsset,
        updatesDir: File,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!updatesDir.exists()) {
                updatesDir.mkdirs()
            }
            val safeName = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "sonder-update.apk" }
            val targetFile = File(updatesDir, safeName)
            val partFile = File(updatesDir, "$safeName.part")

            val request = Request.Builder()
                .url(asset.downloadUrl)
                .header("Accept", "application/octet-stream")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Download failed with HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("Empty response body")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: asset.sizeBytes

                onProgress(0f)
                body.byteStream().use { input ->
                    partFile.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var downloaded = 0L
                        var lastReported = -1f
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val fraction = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                if (fraction - lastReported >= 0.01f || fraction >= 1f) {
                                    lastReported = fraction
                                    onProgress(fraction)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            onProgress(1f)
            targetFile
        }
    }

    internal fun parseReleaseJson(rawJson: String): GitHubRelease? {
        val dto = runCatching { json.decodeFromString<GitHubReleaseDto>(rawJson) }.getOrNull()
            ?: return null
        if (dto.tagName.isBlank() || dto.htmlUrl.isBlank()) return null

        val apk = selectApkAsset(dto.assets)
        return GitHubRelease(
            tagName = dto.tagName.trim(),
            name = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName.trim(),
            body = dto.body?.trim().orEmpty(),
            htmlUrl = dto.htmlUrl.trim(),
            apkAsset = apk,
        )
    }

    internal fun selectApkAsset(assets: List<GitHubAssetDto>): ApkAsset? {
        val apkAssets = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.browserDownloadUrl.isNotBlank()
        }
        if (apkAssets.isEmpty()) return null
        val preferred = apkAssets.firstOrNull {
            it.name.contains("release", ignoreCase = true) &&
                !it.name.contains("unsigned", ignoreCase = true)
        } ?: apkAssets.first()
        return ApkAsset(
            name = preferred.name,
            downloadUrl = preferred.browserDownloadUrl,
            sizeBytes = preferred.size,
        )
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

/**
 * Android-specific APK installation & cache helper using [FileProvider].
 */
object AppUpdater {
    fun updatesCacheDir(context: Context): File = File(context.cacheDir, "updates")

    fun canRequestPackageInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun createUnknownSourcesSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun launchApkInstaller(context: Context, apkFile: File): InstallLaunchResult {
        if (!canRequestPackageInstalls(context)) {
            return InstallLaunchResult.UnknownSourcesPermissionRequired(
                createUnknownSourcesSettingsIntent(context),
            )
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            InstallLaunchResult.Launched
        }.getOrElse { error ->
            InstallLaunchResult.Failed(error.message)
        }
    }
}
