package com.coda.player.core.online

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.coda.player.core.model.UpdateStatus
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppUpdateRepositoryTest {

    @Test
    fun compareSemanticVersions_handlesPrefixesPatchAndPrerelease() {
        assertThat(AppUpdateRepository.compareSemanticVersions("0.2.0", "0.1.14")).isGreaterThan(0)
        assertThat(AppUpdateRepository.compareSemanticVersions("v0.1.15", "0.1.14")).isGreaterThan(0)
        assertThat(AppUpdateRepository.compareSemanticVersions("0.1.14", "v0.1.14")).isEqualTo(0)
        assertThat(AppUpdateRepository.compareSemanticVersions("0.1.13", "0.1.14")).isLessThan(0)
        assertThat(AppUpdateRepository.compareSemanticVersions("1.0.0", "1.0.0-beta.2")).isGreaterThan(0)
        assertThat(AppUpdateRepository.compareSemanticVersions("1.0.0-beta.2", "1.0.0-beta.1")).isGreaterThan(0)
    }

    @Test
    fun checkForUpdates_returnsUpdateAvailableFromLatestJson() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = fakeOkHttpClient { req ->
            textResponse(
                req,
                body = """
                {
                  "version": "0.2.0",
                  "notes": "Android parity release",
                  "pub_date": "2026-12-01T12:00:00Z",
                  "platforms": {
                    "android-arm64": {
                      "url": "https://github.com/gautamcoder235/Offline-player/releases/download/v0.2.0/coda.apk"
                    }
                  }
                }
                """.trimIndent(),
            )
        }
        val repo = AppUpdateRepository(context, client)
        val res = repo.checkForUpdates(currentVersion = "0.1.14")

        assertThat(res.status).isEqualTo(UpdateStatus.UPDATE_AVAILABLE)
        assertThat(res.currentVersion).isEqualTo("0.1.14")
        assertThat(res.latestVersion).isEqualTo("0.2.0")
        assertThat(res.releaseNotes).isEqualTo("Android parity release")
        assertThat(res.downloadUrl)
            .isEqualTo("https://github.com/gautamcoder235/Offline-player/releases/download/v0.2.0/coda.apk")
    }

    @Test
    fun checkForUpdates_fallsBackToGithubApiAndReportsUpToDateOrError() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fallbackClient = fakeOkHttpClient { req ->
            when {
                req.url.toString().endsWith("latest.json") -> textResponse(req, code = 404, body = "Not Found")
                else -> textResponse(
                    req,
                    body = """
                    {
                      "tag_name": "v0.1.14",
                      "body": "Current release",
                      "published_at": "2026-11-30T00:00:00Z",
                      "html_url": "https://github.com/gautamcoder235/Offline-player/releases/tag/v0.1.14",
                      "assets": [
                        {
                          "name": "coda-universal.apk",
                          "browser_download_url": "https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.14/coda-universal.apk"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            }
        }
        val repo = AppUpdateRepository(context, fallbackClient)
        val upToDate = repo.checkForUpdates(currentVersion = "0.1.14")
        assertThat(upToDate.status).isEqualTo(UpdateStatus.UP_TO_DATE)
        assertThat(upToDate.latestVersion).isEqualTo("0.1.14")
        assertThat(upToDate.downloadUrl)
            .isEqualTo("https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.14/coda-universal.apk")

        val failingRepo = AppUpdateRepository(
            context,
            fakeOkHttpClient { req -> textResponse(req, code = 500, body = "Server Error") },
        )
        val err = failingRepo.checkForUpdates(currentVersion = "0.1.14")
        assertThat(err.status).isEqualTo(UpdateStatus.ERROR)
        assertThat(err.errorMessage).isNotNull()
    }

    @Test
    fun checkForUpdates_ignoresDesktopOnlyReleasesWithoutAndroidApk() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val desktopOnlyClient = fakeOkHttpClient { req ->
            when {
                req.url.toString().endsWith("latest.json") -> textResponse(
                    req,
                    body = """
                    {
                      "version": "0.1.15",
                      "notes": "Desktop bugfix release",
                      "pub_date": "2026-12-03T12:00:00Z",
                      "platforms": {
                        "windows-x86_64": {
                          "url": "https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.15/CODA_0.1.15_x64-setup.exe"
                        }
                      }
                    }
                    """.trimIndent(),
                )
                else -> textResponse(
                    req,
                    body = """
                    {
                      "tag_name": "v0.1.15",
                      "body": "Desktop release",
                      "html_url": "https://github.com/gautamcoder235/Offline-player/releases/tag/v0.1.15",
                      "assets": [
                        {
                          "name": "CODA_0.1.15_x64-setup.exe",
                          "browser_download_url": "https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.15/CODA_0.1.15_x64-setup.exe"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            }
        }
        val desktopOnlyRepo = AppUpdateRepository(context, desktopOnlyClient)
        val res = desktopOnlyRepo.checkForUpdates(currentVersion = "0.1.14")

        assertThat(res.status).isEqualTo(UpdateStatus.UP_TO_DATE)
        assertThat(res.currentVersion).isEqualTo("0.1.14")
        assertThat(res.latestVersion).isEqualTo("0.1.14")
        assertThat(res.downloadUrl).isNull()

        val desktopLatestWithApkAssetClient = fakeOkHttpClient { req ->
            when {
                req.url.toString().endsWith("latest.json") -> textResponse(
                    req,
                    body = """
                    {
                      "version": "0.1.15",
                      "platforms": {
                        "windows-x86_64": {
                          "url": "https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.15/CODA_0.1.15_x64-setup.exe"
                        }
                      }
                    }
                    """.trimIndent(),
                )
                else -> textResponse(
                    req,
                    body = """
                    {
                      "tag_name": "v0.1.15",
                      "body": "Desktop + Android release",
                      "assets": [
                        {
                          "name": "CODA_0.1.15_x64-setup.exe",
                          "browser_download_url": "https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.15/CODA_0.1.15_x64-setup.exe"
                        },
                        {
                          "name": "coda-v0.1.15.apk",
                          "browser_download_url": "https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.15/coda-v0.1.15.apk"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            }
        }
        val androidFallbackRepo = AppUpdateRepository(context, desktopLatestWithApkAssetClient)
        val androidRes = androidFallbackRepo.checkForUpdates(currentVersion = "0.1.14")

        assertThat(androidRes.status).isEqualTo(UpdateStatus.UPDATE_AVAILABLE)
        assertThat(androidRes.latestVersion).isEqualTo("0.1.15")
        assertThat(androidRes.downloadUrl)
            .isEqualTo("https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.15/coda-v0.1.15.apk")
    }

    @Test
    fun checkForUpdates_picksLatestAndroidTagFromReleasesListEvenWhenNewerDesktopReleaseExists() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = fakeOkHttpClient { req ->
            when {
                req.url.toString().endsWith("latest.json") -> textResponse(
                    req,
                    body = """{"version":"0.1.16","platforms":{"windows-x86_64":{"url":"https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.16/setup.exe"}}}""",
                )
                else -> textResponse(
                    req,
                    body = """
                    [
                      {
                        "tag_name": "v0.1.16",
                        "body": "Windows desktop release",
                        "assets": [
                          {"name": "MusicVault.exe", "browser_download_url": "https://github.com/gautamcoder235/Offline-player/releases/download/v0.1.16/MusicVault.exe"}
                        ]
                      },
                      {
                        "tag_name": "android-v0.1.15",
                        "body": "For You Radio + Discovery",
                        "assets": [
                          {"name": "CODA-v0.1.15.apk", "browser_download_url": "https://github.com/gautamcoder235/Offline-player/releases/download/android-v0.1.15/CODA-v0.1.15.apk"}
                        ]
                      }
                    ]
                    """.trimIndent(),
                )
            }
        }
        val repo = AppUpdateRepository(context, client)
        val res = repo.checkForUpdates(currentVersion = "0.1.14")

        assertThat(res.status).isEqualTo(UpdateStatus.UPDATE_AVAILABLE)
        assertThat(res.latestVersion).isEqualTo("0.1.15")
        assertThat(res.downloadUrl)
            .isEqualTo("https://github.com/gautamcoder235/Offline-player/releases/download/android-v0.1.15/CODA-v0.1.15.apk")
    }
}
