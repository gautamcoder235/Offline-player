package com.coda.player.core.online

import android.content.Context
import android.os.Build
import com.coda.player.core.model.UpdateCheckResult
import com.coda.player.core.model.UpdateStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Checks GitHub Releases (`latest.json` primary endpoint with GitHub Releases API fallback)
 * for newer CODA builds and compares semantic versions.
 */
@Singleton
class AppUpdateRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    internal var latestJsonUrl: String = DEFAULT_LATEST_JSON_URL
    internal var githubReleasesApiUrl: String = DEFAULT_GITHUB_API_URL

    /**
     * Checks GitHub for a newer release compared against [currentVersion].
     */
    suspend fun checkForUpdates(
        currentVersion: String = resolveCurrentVersion(),
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanCurrent = normalizeVersion(currentVersion).ifBlank { DEFAULT_VERSION }

        val primaryResult = runCatching { fetchFromLatestJson() }
        val primaryCandidate = primaryResult.getOrNull()
        val candidate = when {
            primaryCandidate?.hasAndroidPackage == true -> primaryCandidate
            else -> runCatching { fetchFromGithubApi() }.getOrNull() ?: primaryCandidate
        }

        if (candidate == null) {
            val err = primaryResult.exceptionOrNull()?.message ?: "Unable to reach update server"
            return@withContext UpdateCheckResult(
                status = UpdateStatus.ERROR,
                currentVersion = cleanCurrent,
                errorMessage = err,
            )
        }

        // Ignore PC/desktop-only releases (e.g. Tauri latest.json or GitHub releases without an Android APK).
        if (!candidate.hasAndroidPackage) {
            return@withContext UpdateCheckResult(
                status = UpdateStatus.UP_TO_DATE,
                currentVersion = cleanCurrent,
                latestVersion = cleanCurrent,
            )
        }

        val cleanLatest = normalizeVersion(candidate.version)
        if (cleanLatest.isBlank()) {
            return@withContext UpdateCheckResult(
                status = UpdateStatus.ERROR,
                currentVersion = cleanCurrent,
                errorMessage = "Release manifest missing version field",
            )
        }

        val isNewer = compareSemanticVersions(cleanLatest, cleanCurrent) > 0
        val safeDownloadUrl = candidate.downloadUrl?.takeIf(SsrfGuard::isSafeRemoteUrl)

        UpdateCheckResult(
            status = if (isNewer) UpdateStatus.UPDATE_AVAILABLE else UpdateStatus.UP_TO_DATE,
            currentVersion = cleanCurrent,
            latestVersion = cleanLatest,
            releaseNotes = candidate.notes,
            downloadUrl = safeDownloadUrl,
            publishedAt = candidate.publishedAt,
        )
    }

    private fun fetchFromLatestJson(): ReleaseCandidate {
        SsrfGuard.requireSafeRemoteUrl(latestJsonUrl)
        val request = Request.Builder()
            .url(latestJsonUrl)
            .header("User-Agent", CODA_USER_AGENT)
            .get()
            .build()

        val body = okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("latest.json returned HTTP ${resp.code}")
            }
            resp.body?.string() ?: throw IOException("Empty latest.json body")
        }

        val manifest = json.decodeFromString<LatestJsonManifest>(body)
        val androidPlatformUrl = (
            manifest.platforms["android-arm64"]?.url
                ?: manifest.platforms["android"]?.url
                ?: manifest.platforms["android-universal"]?.url
                ?: manifest.platforms["android-armeabi-v7a"]?.url
                ?: manifest.platforms.entries
                    .firstOrNull { (key, asset) ->
                        key.startsWith("android", ignoreCase = true) && !asset.url.isNullOrBlank()
                    }
                    ?.value
                    ?.url
            )?.takeIf { !it.isNullOrBlank() }

        val directApkUrl = listOf(manifest.url, manifest.downloadUrl)
            .firstOrNull { isApkUrl(it) }

        val resolvedUrl = androidPlatformUrl ?: directApkUrl

        return ReleaseCandidate(
            version = manifest.version,
            notes = manifest.notes,
            publishedAt = manifest.pubDate,
            downloadUrl = resolvedUrl,
            hasAndroidPackage = !resolvedUrl.isNullOrBlank(),
        )
    }

    private fun fetchFromGithubApi(): ReleaseCandidate {
        SsrfGuard.requireSafeRemoteUrl(githubReleasesApiUrl)
        val request = Request.Builder()
            .url(githubReleasesApiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", CODA_USER_AGENT)
            .get()
            .build()

        val body = okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("GitHub API returned HTTP ${resp.code}")
            }
            resp.body?.string() ?: throw IOException("Empty GitHub API body")
        }

        val trimmedBody = body.trimStart()
        val releases: List<GithubReleaseResponse> = if (trimmedBody.startsWith("[")) {
            json.decodeFromString<List<GithubReleaseResponse>>(trimmedBody)
        } else {
            listOf(json.decodeFromString<GithubReleaseResponse>(trimmedBody))
        }
        val stableReleases = releases.filter { !it.draft && !it.prerelease }.ifEmpty { releases }
        val matched = stableReleases.firstNotNullOfOrNull { rel ->
            val apkUrl = rel.assets
                .firstOrNull {
                    it.name.endsWith(".apk", ignoreCase = true) || isApkUrl(it.browserDownloadUrl)
                }
                ?.browserDownloadUrl
                ?.takeIf { it.isNotBlank() }
            if (apkUrl != null) rel to apkUrl else null
        }
        val release = matched?.first ?: stableReleases.firstOrNull()
            ?: throw IOException("No GitHub releases found")
        val apkAssetUrl = matched?.second

        return ReleaseCandidate(
            version = release.tagName,
            notes = release.body,
            publishedAt = release.publishedAt,
            downloadUrl = apkAssetUrl,
            hasAndroidPackage = apkAssetUrl != null,
        )
    }

    private fun isApkUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val cleanPath = url.substringBefore('?').substringBefore('#')
        return cleanPath.endsWith(".apk", ignoreCase = true)
    }

    private fun resolveCurrentVersion(): String {
        return try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: DEFAULT_VERSION
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            DEFAULT_VERSION
        }
    }

    private data class ReleaseCandidate(
        val version: String,
        val notes: String?,
        val publishedAt: String?,
        val downloadUrl: String?,
        val hasAndroidPackage: Boolean,
    )

    @Serializable
    private data class LatestJsonManifest(
        val version: String = "",
        val notes: String? = null,
        @SerialName("pub_date")
        val pubDate: String? = null,
        val url: String? = null,
        @SerialName("download_url")
        val downloadUrl: String? = null,
        val platforms: Map<String, PlatformAsset> = emptyMap(),
    )

    @Serializable
    private data class PlatformAsset(
        val url: String? = null,
    )

    @Serializable
    private data class GithubReleaseResponse(
        @SerialName("tag_name")
        val tagName: String = "",
        val body: String? = null,
        @SerialName("published_at")
        val publishedAt: String? = null,
        @SerialName("html_url")
        val htmlUrl: String? = null,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<GithubAsset> = emptyList(),
    )

    @Serializable
    private data class GithubAsset(
        val name: String = "",
        @SerialName("browser_download_url")
        val browserDownloadUrl: String? = null,
    )

    companion object {
        const val DEFAULT_VERSION = "0.1.18"
        const val DEFAULT_LATEST_JSON_URL =
            "https://github.com/gautamcoder235/Offline-player/releases/latest/download/latest.json"
        const val DEFAULT_GITHUB_API_URL =
            "https://api.github.com/repos/gautamcoder235/Offline-player/releases?per_page=15"
        private const val CODA_USER_AGENT = "CODA-Android"

        fun normalizeVersion(version: String): String {
            var cleaned = version.trim()
            val prefixes = listOf("android-", "android_", "coda-", "coda_", "v")
            var stripped = true
            while (stripped) {
                stripped = false
                for (prefix in prefixes) {
                    if (cleaned.startsWith(prefix, ignoreCase = true)) {
                        cleaned = cleaned.substring(prefix.length)
                        stripped = true
                        break
                    }
                }
            }
            return cleaned.trim()
        }

        /**
         * Compares two semantic version strings (`> 0` when [versionA] is newer than [versionB]).
         */
        fun compareSemanticVersions(versionA: String, versionB: String): Int {
            val a = parseSemVer(versionA)
            val b = parseSemVer(versionB)

            val maxCore = maxOf(a.core.size, b.core.size)
            for (i in 0 until maxCore) {
                val partA = a.core.getOrElse(i) { 0 }
                val partB = b.core.getOrElse(i) { 0 }
                if (partA != partB) return partA.compareTo(partB)
            }

            if (a.preRelease == null && b.preRelease == null) return 0
            if (a.preRelease == null) return 1
            if (b.preRelease == null) return -1

            val partsA = a.preRelease.split('.')
            val partsB = b.preRelease.split('.')
            val maxPre = maxOf(partsA.size, partsB.size)
            for (i in 0 until maxPre) {
                val pa = partsA.getOrNull(i) ?: return -1
                val pb = partsB.getOrNull(i) ?: return 1
                val na = pa.toIntOrNull()
                val nb = pb.toIntOrNull()
                val cmp = when {
                    na != null && nb != null -> na.compareTo(nb)
                    na != null -> -1
                    nb != null -> 1
                    else -> pa.compareTo(pb)
                }
                if (cmp != 0) return cmp
            }
            return 0
        }

        private data class SemVer(
            val core: List<Int>,
            val preRelease: String?,
        )

        private fun parseSemVer(raw: String): SemVer {
            val cleaned = normalizeVersion(raw).substringBefore('+')
            val dashIdx = cleaned.indexOf('-')
            val corePart = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
            val prePart = if (dashIdx >= 0 && dashIdx + 1 < cleaned.length) {
                cleaned.substring(dashIdx + 1)
            } else {
                null
            }
            val coreNums = corePart.split('.').map { it.toIntOrNull() ?: 0 }
            return SemVer(core = coreNums, preRelease = prePart)
        }
    }
}
