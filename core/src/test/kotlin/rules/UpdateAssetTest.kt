package io.github.gloriouslegacy.ytdownloader.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// T12.4 asset 고르기.
class UpdateAssetTest {
    private fun asset(
        version: String,
        abi: String,
        url: String = "${UpdateAsset.DOWNLOAD_PREFIX}v$version/ytDownloader_${version}_$abi.apk",
    ) = ReleaseAsset("ytDownloader_${version}_$abi.apk", url)

    private val arm64 = asset("1.2.0", "arm64-v8a")
    private val x86 = asset("1.2.0", "x86_64")

    @Test
    fun specExamplePicksArm64Url() {
        assertEquals(
            "https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/download/v1.2.0/ytDownloader_1.2.0_arm64-v8a.apk",
            UpdateAsset.pick("1.2.0", listOf(arm64), listOf("arm64-v8a", "armeabi-v7a")),
        )
    }

    @Test
    fun earlierAbiWins() {
        assertEquals(x86.url, UpdateAsset.pick("1.2.0", listOf(arm64, x86), listOf("x86_64", "arm64-v8a")))
        assertEquals(arm64.url, UpdateAsset.pick("1.2.0", listOf(x86, arm64), listOf("arm64-v8a", "x86_64")))
    }

    @Test
    fun noMatchingAbiIsNull() {
        assertNull(UpdateAsset.pick("1.2.0", listOf(arm64, x86), listOf("armeabi-v7a")))
        assertNull(UpdateAsset.pick("1.2.0", emptyList(), listOf("arm64-v8a")))
    }

    @Test
    fun otherVersionNameIsNull() {
        assertNull(UpdateAsset.pick("1.2.0", listOf(asset("1.1.0", "arm64-v8a")), listOf("arm64-v8a")))
        val suffixed = ReleaseAsset("ytDownloader_1.2.0_arm64-v8a.apk.sha256", arm64.url)
        assertNull(UpdateAsset.pick("1.2.0", listOf(suffixed), listOf("arm64-v8a")))
    }

    @Test
    fun foreignUrlIsNull() {
        val foreign =
            listOf(
                "https://evil.example/gloriouslegacy/ytDownloaderAndriod/releases/download/v1.2.0/x.apk",
                "https://github.com/other/repo/releases/download/v1.2.0/ytDownloader_1.2.0_arm64-v8a.apk",
                "https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/tag/v1.2.0",
                "http://github.com/gloriouslegacy/ytDownloaderAndriod/releases/download/v1.2.0/x.apk",
                "javascript:alert(1)",
            )
        for (url in foreign) {
            assertNull(url, UpdateAsset.pick("1.2.0", listOf(asset("1.2.0", "arm64-v8a", url)), listOf("arm64-v8a")))
        }
    }

    @Test
    fun parseSkipsMalformedAssets() {
        val json =
            """
            {"tag_name":"v1.2.0","assets":[
              {"name":"a.apk","browser_download_url":"https://x/a.apk"},
              {"name":"b.apk"},
              {"name":1,"browser_download_url":"https://x/c.apk"},
              {"name":null,"browser_download_url":"https://x/d.apk"},
              "e.apk",
              {"name":"f.apk","browser_download_url":"https://x/f.apk","size":3}
            ]}
            """.trimIndent()
        assertEquals(
            listOf(ReleaseAsset("a.apk", "https://x/a.apk"), ReleaseAsset("f.apk", "https://x/f.apk")),
            UpdateAsset.parse(json),
        )
    }

    @Test
    fun parseWithoutAssetsIsEmpty() {
        for (json in listOf("""{"tag_name":"v1.2.0"}""", """{"assets":{}}""", "not json", "[]")) {
            assertEquals(json, emptyList<ReleaseAsset>(), UpdateAsset.parse(json))
        }
    }
}
