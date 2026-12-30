package com.freefcc.app

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Checks for app updates by querying the GitHub Releases API.
 * Supports both Stable ("latest") and Experimental ("all releases / prerelease") channels.
 */
@Immutable
data class UpdateInfo(
    val version: String,       // e.g. "1.5.66"
    val title: String,         // e.g. "v1.5.66 - FreeFCC Custom Release"
    val changelog: String,    // release body (markdown)
    val downloadUrl: String,  // direct APK URL
    val apkSize: Long,        // bytes
    val publishedAt: String,  // ISO date
    val sha256: String?,      // expected hex digest from GitHub, or null if absent
    val isPreRelease: Boolean = false
) {
    fun isNewerThan(currentVersion: String, targetChannel: String = "stable"): Boolean {
        if (targetChannel == "stable" && isPreRelease) {
            return false
        }
        val cur = parseVersion(currentVersion)
        val new = parseVersion(version)
        val maxLen = maxOf(cur.size, new.size)
        for (i in 0 until maxLen) {
            val c = cur.getOrElse(i) { 0 }
            val n = new.getOrElse(i) { 0 }
            if (n != c) return n > c
        }
        val currentIsPre = currentVersion.contains("-")
        val newIsPre = isPreRelease || version.contains("-")
        if (currentIsPre && !newIsPre) {
            return true
        }
        return false
    }

    companion object {
        /**
         * "v1.6.1" / "V1.6.1" / "1.6.1" -> [1, 6, 1]. Each segment counts by
         * its leading digits, so "1.7.0-rc1" -> [1, 7, 0] instead of silently
         * dropping the last segment and comparing as 1.7.
         */
        internal fun parseVersion(v: String): List<Int> =
            v.trim().removePrefix("v").removePrefix("V").split(".").map { seg ->
                seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
    }
}

/**
 * True if [header] starts with the ZIP local-file-header signature
 * `PK\x03\x04` — the first bytes of every APK (an APK is a ZIP archive).
 * Anything else (an HTML error page, a truncated file, an empty file)
 * is not a valid APK and must be refused.
 */
internal fun hasApkZipSignature(header: ByteArray): Boolean {
    if (header.size < 4) return false
    return header[0] == 0x50.toByte() &&
        header[1] == 0x4B.toByte() &&
        header[2] == 0x03.toByte() &&
        header[3] == 0x04.toByte()
}

/**
 * Size gate for a downloaded update.
 *
 * Rules:
 *  - Every known expected size must equal the number of bytes actually
 *    written. The known sizes are `contentLength` (HTTP response header)
 *    and `apkSize` (release metadata), each counted only when > 0
 *    (`contentLength` is -1 when the server sent no length). Any
 *    disagreement means the download was truncated or the file changed
 *    underneath us — refuse it.
 *  - When the server provided no SHA-256 digest there is no digest to
 *    verify against, so the download is accepted only if the byte count
 *    exactly matches the release-metadata size (`apkSize > 0`). A
 *    matching Content-Length alone is not enough: it is the same
 *    server's claim about the same response, not an independent
 *    cross-check.
 */
internal fun sizesAcceptable(
    downloadedBytes: Long,
    contentLength: Long,
    apkSize: Long,
    hasSha256: Boolean,
): Boolean {
    val knownSizes = listOf(contentLength, apkSize).filter { it > 0 }
    if (knownSizes.any { it != downloadedBytes }) return false
    if (!hasSha256) {
        return apkSize > 0 && downloadedBytes == apkSize
    }
    return true
}

object UpdateChecker {

    /** Why the last [fetchLatest] / [downloadApk] call failed, for the activity log. */
    @Volatile
    var lastError: String = ""
        private set

    /** The asset name the release workflow publishes and the site links to. */
    private const val PREFERRED_ASSET = "app-release.apk"

    private val BODY_SHA_REGEX =
        Regex("""(?:APK\s+)?SHA-?256:\s*([0-9a-fA-F]{64})""", RegexOption.IGNORE_CASE)

    internal fun extractSha256FromBody(raw: String): String? {
        val normalized = raw.replace("\\r\\n", "\n").replace("\\n", "\n")
        return BODY_SHA_REGEX.find(normalized)?.groupValues?.get(1)?.lowercase()
    }

    internal fun normalizeReleaseBody(raw: String): String = raw
        .replace("\\r\\n", "\n")
        .replace("\\n", "\n")
        .lineSequence()
        .filterNot { line ->
            line.startsWith("APK SHA-256:", ignoreCase = true) ||
                line.startsWith("Signing certificate SHA-256:", ignoreCase = true)
        }
        .joinToString("\n")
        .trim()

    /**
     * Fetches the latest release info from GitHub.
     * If includePreRelease is true, queries all releases and returns the newest release or pre-release.
     * Returns null on any error (network, parse, etc) and records the reason in [lastError].
     */
    fun fetchLatest(includePreRelease: Boolean = false): UpdateInfo? {
        var conn: HttpURLConnection? = null
        return try {
            val apiUrl = if (includePreRelease) ProjectLinks.ALL_RELEASES_API else ProjectLinks.LATEST_RELEASE_API
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "FreeFCC-App")
            }

            val code = conn.responseCode
            if (code != 200) {
                lastError = when (code) {
                    403, 429 -> "GitHub rate limit reached (HTTP $code) — try again later"
                    404 -> "no published release found (HTTP 404)"
                    else -> "GitHub answered HTTP $code"
                }
                return null
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = if (includePreRelease) {
                val array = org.json.JSONArray(body)
                if (array.length() == 0) {
                    lastError = "the latest release has no files attached yet"
                    return null
                }
                var bestRelease = array.getJSONObject(0)
                for (i in 1 until array.length()) {
                    val cand = array.getJSONObject(i)
                    val candV = UpdateInfo.parseVersion(cand.optString("tag_name", ""))
                    val bestV = UpdateInfo.parseVersion(bestRelease.optString("tag_name", ""))
                    val maxLen = maxOf(candV.size, bestV.size)
                    var candIsGreater = false
                    var checked = false
                    for (j in 0 until maxLen) {
                        val cA = candV.getOrElse(j) { 0 }
                        val cB = bestV.getOrElse(j) { 0 }
                        if (cA != cB) {
                            candIsGreater = cA > cB
                            checked = true
                            break
                        }
                    }
                    if (!checked) {
                        val candPre = cand.optBoolean("prerelease", false)
                        val bestPre = bestRelease.optBoolean("prerelease", false)
                        if (!candPre && bestPre) candIsGreater = true
                    }
                    if (candIsGreater) {
                        bestRelease = cand
                    }
                }
                bestRelease
            } else {
                JSONObject(body)
            }

            val rawTag = json.optString("tag_name", "")
            val tagName = rawTag.removePrefix("v").removePrefix("V")
            val name = json.optString("name", "v$tagName")
            val rawBody = json.optString("body", "")
            val changelog = normalizeReleaseBody(rawBody)
            val publishedAt = json.optString("published_at", "")
            val isPreRelease = json.optBoolean("prerelease", false)

            // Prefer app-release.apk (the signed build CI publishes); fall
            // back to the first .apk asset for older releases.
            val assets = json.optJSONArray("assets")
            if (assets == null) {
                lastError = "the latest release has no files attached yet"
                return null
            }
            val apkAssets = (0 until assets.length()).map { assets.getJSONObject(it) }
                .filter { it.optString("name", "").endsWith(".apk", ignoreCase = true) }
            val asset = apkAssets.firstOrNull { it.optString("name", "") == PREFERRED_ASSET }
                ?: apkAssets.firstOrNull()
            if (asset == null) {
                lastError = "the latest release has no APK attached yet"
                return null
            }
            val apkUrl = asset.optString("browser_download_url", "").ifEmpty {
                lastError = "the release APK has no download URL"
                return null
            }
            val apkSize = asset.optLong("size", 0)
            var sha256 = asset.optString("digest", "")
                .removePrefix("sha256:")
                .takeIf { it.matches(Regex("[0-9a-fA-F]{64}")) }
            if (sha256 == null) {
                sha256 = extractSha256FromBody(rawBody)
            }
            lastError = ""

            UpdateInfo(
                version = tagName,
                title = name,
                changelog = changelog,
                downloadUrl = apkUrl,
                apkSize = apkSize,
                publishedAt = publishedAt,
                sha256 = sha256,
                isPreRelease = isPreRelease
            )
        } catch (e: Exception) {
            Log.w("FreeFCC-Update", "fetchLatest failed: ${e.javaClass.simpleName}: ${e.message}")
            lastError = networkReason(e)
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Downloads the APK file to the app cache directory.
     * Calls onProgress with bytes downloaded / total bytes.
     * Verifies the SHA-256 digest if the GitHub release provided one, checks
     * the byte count against every known expected size, and requires the
     * ZIP signature (PK\x03\x04) at the start of the file.
     * Returns the downloaded file, or null on any failure (hash or size
     * mismatch, missing signature, ...) — refused files are deleted.
     */
    fun downloadApk(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(info.downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 30000
                setRequestProperty("User-Agent", "FreeFCC-App")
            }

            if (conn.responseCode != 200) {
                lastError = "download failed: HTTP ${conn.responseCode}"
                return null
            }

            val contentLength = conn.contentLengthLong // -1 when the server sent no length
            // Without a Content-Length, use the release-metadata size so the
            // progress bar does not jump straight to 100 %.
            val totalBytes = listOf(contentLength, info.apkSize).firstOrNull { it > 0 } ?: 1L
            val outputDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outputFile = File(outputDir, "freefcc_update.apk")
            val md = info.sha256?.let { MessageDigest.getInstance("SHA-256") }
            var downloaded = 0L

            FileOutputStream(outputFile).use { fos ->
                conn.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        fos.write(buffer, 0, read)
                        md?.update(buffer, 0, read)
                        downloaded += read
                        onProgress((downloaded.toFloat() / totalBytes).coerceIn(0f, 1f))
                    }
                }
            }

            // Verify the digest if GitHub provided one. A mismatch means the
            // file was tampered with, the connection was MITM'd, or the
            // release changed underneath us — refuse to install in all cases.
            if (md != null) {
                val actual = md.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(info.sha256, ignoreCase = true)) {
                    lastError = "the downloaded file does not match the release checksum — download again"
                    outputFile.delete()
                    return null
                }
            }
            // Size and format gates: refuse truncated downloads and anything
            // that is not a ZIP/APK (e.g. an HTML error page saved as .apk).
            // See sizesAcceptable() for the exact rules, including the
            // no-SHA-256 rule.
            if (!sizesAcceptable(downloaded, contentLength, info.apkSize, info.sha256 != null)) {
                Log.w("FreeFCC-Update", "downloadApk refused: size mismatch (downloaded=$downloaded, contentLength=$contentLength, apkSize=${info.apkSize}, hasSha256=${info.sha256 != null})")
                lastError = "the download was incomplete ($downloaded of ${maxOf(contentLength, info.apkSize)} bytes) — download again"
                outputFile.delete()
                return null
            }
            val header = ByteArray(4)
            var headerLen = 0
            outputFile.inputStream().use { ins ->
                while (headerLen < header.size) {
                    val n = ins.read(header, headerLen, header.size - headerLen)
                    if (n <= 0) break
                    headerLen += n
                }
            }
            if (!hasApkZipSignature(header.copyOf(headerLen))) {
                Log.w("FreeFCC-Update", "downloadApk refused: not a ZIP/APK signature")
                lastError = "the server did not return an APK (a captive portal or proxy page?)"
                outputFile.delete()
                return null
            }

            lastError = ""
            outputFile
        } catch (e: Exception) {
            Log.w("FreeFCC-Update", "downloadApk failed: ${e.javaClass.simpleName}: ${e.message}")
            lastError = networkReason(e)
            try { File(context.cacheDir, "updates/freefcc_update.apk").delete() } catch (_: Exception) {}
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun networkReason(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> "no internet connection (could not resolve GitHub)"
        is java.net.SocketTimeoutException -> "the connection timed out"
        is javax.net.ssl.SSLException -> "secure connection failed (check the controller's date and time)"
        is java.io.IOException -> "network error: ${e.message ?: e.javaClass.simpleName}"
        else -> "${e.javaClass.simpleName}: ${e.message}"
    }
}
