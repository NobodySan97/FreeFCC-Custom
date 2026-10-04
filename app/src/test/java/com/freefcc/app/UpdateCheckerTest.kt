package com.freefcc.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun displayedVersionComesFromApkMetadata() {
        assertEquals(BuildConfig.VERSION_NAME, FccViewModel.APP_VERSION)
    }

    @Test
    fun releaseBodyRestoresLineBreaksAndHidesDigestMetadata() {
        val raw = "- First change\\n- Second change\\n\\nAPK SHA-256: deadbeef\\nSigning certificate SHA-256: cafe"

        val normalized = UpdateChecker.normalizeReleaseBody(raw)

        assertEquals("- First change\n- Second change", normalized)
        assertFalse(normalized.contains("SHA-256"))
    }

    @Test
    fun extractSha256FromBodyFindsValidHash() {
        val hash = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val body = "Release notes...\nAPK SHA-256: $hash\nOther notes"
        assertEquals(hash, UpdateChecker.extractSha256FromBody(body))

        val bodyWithoutApkPrefix = "Build artifact SHA256: $hash"
        assertEquals(hash, UpdateChecker.extractSha256FromBody(bodyWithoutApkPrefix))

        val emptyBody = "No hashes here"
        org.junit.Assert.assertNull(UpdateChecker.extractSha256FromBody(emptyBody))
    }

    private fun updateInfo(version: String, isPreRelease: Boolean = false): UpdateInfo =
        UpdateInfo(
            version = version,
            title = "v$version",
            changelog = "notes",
            downloadUrl = "https://example.com/app.apk",
            apkSize = 1000L,
            publishedAt = "2026-01-01T00:00:00Z",
            sha256 = null,
            isPreRelease = isPreRelease
        )

    @Test
    fun isNewerThanCorrectlyComparesVersions() {
        // Newer versions
        org.junit.Assert.assertTrue(updateInfo("1.4.1").isNewerThan("1.4.0"))
        org.junit.Assert.assertTrue(updateInfo("v2.0.0").isNewerThan("1.9.9"))
        org.junit.Assert.assertTrue(updateInfo("1.4.0.1").isNewerThan("1.4.0"))
        org.junit.Assert.assertTrue(updateInfo("1.10.0").isNewerThan("1.9.0"))

        // Equal or older versions
        assertFalse(updateInfo("1.4.0").isNewerThan("1.4.0"))
        assertFalse(updateInfo("1.3.9").isNewerThan("1.4.0"))
        assertFalse(updateInfo("1.4.0").isNewerThan("1.4.1"))
        assertFalse(updateInfo("v1.4.0").isNewerThan("1.4.0"))

        // Prerelease on stable channel should not be considered newer
        assertFalse(updateInfo("1.5.0", isPreRelease = true).isNewerThan("1.4.0", "stable"))
        // Prerelease on experimental channel should be considered newer
        org.junit.Assert.assertTrue(updateInfo("1.5.0", isPreRelease = true).isNewerThan("1.4.0", "experimental"))
    }
}
