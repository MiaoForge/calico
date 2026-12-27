package com.calicoledger.app

import com.calicoledger.app.update.GitHubReleaseAsset
import com.calicoledger.app.update.GitHubReleaseDto
import com.calicoledger.app.update.SemanticVersion
import com.calicoledger.app.update.formatUpdateDownloadProgress
import com.calicoledger.app.update.parseSha256FromChecksums
import com.calicoledger.app.update.selectLatestUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionComparatorTest {

    @Test
    fun parsesAndOrdersSemanticVersionsCorrectly() {
        val rc1 = requireNotNull(SemanticVersion.parse("v0.1.0-rc1"))
        val rc2 = requireNotNull(SemanticVersion.parse("0.1.0-RC2"))
        val stable = requireNotNull(SemanticVersion.parse("v0.1.0"))
        val nextRc1 = requireNotNull(SemanticVersion.parse("v0.1.1-rc1"))
        val nextStable = requireNotNull(SemanticVersion.parse("0.1.1"))

        assertTrue(rc1 < rc2)
        assertTrue(rc2 < stable)
        assertTrue(stable < nextRc1)
        assertTrue(nextRc1 < nextStable)
        assertNull(SemanticVersion.parse("invalid-tag"))
        assertNull(SemanticVersion.parse("v1.2"))
    }

    @Test
    fun filtersDraftsAndPrereleasesAndSelectsPersonalFullAsset() {
        val releases = listOf(
            GitHubReleaseDto(
                tagName = "v9.9.9",
                draft = true,
                assets = listOf(GitHubReleaseAsset("calico-ledger-v9.9.9-personalFull.apk", "https://example.com/draft.apk")),
            ),
            GitHubReleaseDto(
                tagName = "v0.2.0-rc1",
                prerelease = true,
                name = "Calico Ledger v0.2.0-rc1",
                body = "RC release notes",
                assets = listOf(
                    GitHubReleaseAsset("calico-ledger-v0.2.0-rc1-storeCompliant.apk", "https://example.com/sc.apk", 10L),
                    GitHubReleaseAsset("calico-ledger-v0.2.0-rc1-personalFull.apk", "https://example.com/pf-rc.apk", 20L),
                    GitHubReleaseAsset("SHA256SUMS.txt", "https://example.com/SHA256SUMS-rc.txt", 1L),
                ),
            ),
            GitHubReleaseDto(
                tagName = "v0.1.0",
                prerelease = false,
                name = "Calico Ledger v0.1.0",
                body = "Stable release notes",
                assets = listOf(
                    GitHubReleaseAsset("calico-ledger-v0.1.0-storeCompliant.apk", "https://example.com/sc-010.apk", 10L),
                    GitHubReleaseAsset("calico-ledger-v0.1.0-personalFull.apk", "https://example.com/pf-010.apk", 25L),
                    GitHubReleaseAsset("SHA256SUMS.txt", "https://example.com/SHA256SUMS.txt", 1L),
                ),
            ),
        )

        val stableOnly = selectLatestUpdate("0.1.0-rc1", releases, includePrerelease = false)
        assertNotNull(stableOnly)
        assertEquals("v0.1.0", stableOnly?.tagName)
        assertEquals("calico-ledger-v0.1.0-personalFull.apk", stableOnly?.apkAssetName)
        assertEquals("https://example.com/SHA256SUMS.txt", stableOnly?.checksumsDownloadUrl)

        val withRc = selectLatestUpdate("0.1.0-rc1", releases, includePrerelease = true)
        assertNotNull(withRc)
        assertEquals("v0.2.0-rc1", withRc?.tagName)
        assertTrue(withRc?.isPrerelease == true)
        assertEquals("calico-ledger-v0.2.0-rc1-personalFull.apk", withRc?.apkAssetName)

        assertNull(selectLatestUpdate("0.2.0", releases, includePrerelease = true))
    }

    @Test
    fun parsesSha256SumsWithSpaceOrBinaryMarker() {
        val sampleHash = "a".repeat(64)
        val otherHash = "b".repeat(64)
        val text = """
            $otherHash  calico-ledger-v0.1.0-storeCompliant.apk
            $sampleHash *dist/calico-ledger-v0.1.0-personalFull.apk
        """.trimIndent()

        assertEquals(sampleHash, parseSha256FromChecksums(text, "calico-ledger-v0.1.0-personalFull.apk"))
        assertEquals(otherHash, parseSha256FromChecksums(text, "calico-ledger-v0.1.0-storeCompliant.apk"))
        assertNull(parseSha256FromChecksums(text, "missing.apk"))
    }

    @Test
    fun formatsDownloadProgressWithoutFormatSpecifierCrash() {
        assertEquals(
            "下载中 0%（0.0 / 44.9 MB）",
            formatUpdateDownloadProgress(
                progressPercent = 0,
                downloadedBytes = 0L,
                totalBytes = 47_094_509L,
            ),
        )
        assertEquals(
            "下载中 50%（22.5 / 44.9 MB）",
            formatUpdateDownloadProgress(
                progressPercent = 50,
                downloadedBytes = 23_547_254L,
                totalBytes = 47_094_509L,
            ),
        )
        assertEquals(
            "下载中 100%（0.0 / 0.1 MB）",
            formatUpdateDownloadProgress(
                progressPercent = 120,
                downloadedBytes = -5L,
                totalBytes = 0L,
            ),
        )
    }
}
