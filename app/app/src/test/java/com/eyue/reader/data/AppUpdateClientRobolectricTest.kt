package com.eyue.reader.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AppUpdateClientRobolectricTest {
    private fun manifest(code: Int = 30, url: String = "https://github.com/7Mrlan/ebook/releases/download/v1.9.1/ERead.apk") =
        """{"versionCode":$code,"versionName":"1.9.1","downloadUrl":"$url","changelog":["更新一","更新二"]}"""

    @Test fun comparesAndroidVersionCodesAndPreservesReleaseNotes() {
        val update = parseAppUpdate(manifest(), 29)
        assertTrue(update.available)
        assertEquals("https://github.com/7Mrlan/ebook/releases", update.releaseUrl)
        assertEquals("1.9.1", update.versionName)
        assertEquals("• 更新一\n• 更新二", update.changelog)
        assertFalse(parseAppUpdate(manifest(29), 29).available)
        assertFalse(parseAppUpdate(manifest(28), 29).available)
    }

    @Test fun rejectsExternalCredentialedAndNonHttpsDownloads() {
        listOf("http://github.com/7Mrlan/ebook/releases/download/v1/a.apk",
            "https://example.com/a.apk", "https://github.com.evil.invalid/7Mrlan/ebook/releases/download/v1/a.apk",
            "https://user@github.com/7Mrlan/ebook/releases/download/v1/a.apk",
            "https://github.com/7Mrlan/ebook/releases/download/../a.apk",
            "https://github.com/byonesheart/ERead/releases/download/v1/a.apk",
            "https://github.com/7Mrlan/ebook/releases/download/v1/%2e%2e/a.apk",
            "https://github.com/7Mrlan/ebook/releases/download/v1/a.apk?token=x").forEach { url ->
            assertThrows(IllegalArgumentException::class.java) { parseAppUpdate(manifest(url = url), 29) }
        }
    }

    @Test fun manualCheckUsesOnlyPublicManifestAndNoCredentials() = runBlocking {
        var requests = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            assertEquals("https://raw.githubusercontent.com/7Mrlan/ebook/main/update.json", chain.request().url.toString())
            assertNull(chain.request().header("Authorization"))
            assertNull(chain.request().header("Cookie"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(manifest().toResponseBody()).build()
        }.build()
        assertEquals(0, requests)
        assertTrue(AppUpdateClient(client).check(29).available)
        assertEquals(1, requests)
    }

    @Test fun missingManifestIsReportedWithoutInventingAnUpdate() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("missing")
                .body("".toResponseBody()).build()
        }.build()
        val result = AppUpdateClient(client).check(29)
        assertFalse(result.available)
        assertFalse(result.published)
        assertTrue(result.changelog.contains("尚未发布"))
        assertNull(result.downloadUrl)
    }

    @Test fun httpFailuresAreVisible() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(403).message("limited")
                .body("".toResponseBody()).build()
        }.build()
        try { AppUpdateClient(client).check(29); fail("Expected a visible error") }
        catch (failure: java.io.IOException) { assertTrue(failure.message!!.contains("稍后重试")) }
    }
    @Test fun acceptsCurrentRepositoryReleaseWithoutLosingLegacyLinks() {
        val json = org.json.JSONObject().put("versionCode", 41).put("versionName", "2.0.0-rc.1")
            .put("releaseUrl", "https://github.com/7Mrlan/ebook/releases/tag/v2.0.0-rc.1")
            .put("downloadUrl", "https://github.com/7Mrlan/ebook/releases/download/v2.0.0-rc.1/ERead.apk")
        assertTrue(parseAppUpdate(json.toString(), 40).available)
    }

}
