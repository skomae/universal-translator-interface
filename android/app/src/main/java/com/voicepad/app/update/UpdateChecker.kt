package com.voicepad.app.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** One asset on a GitHub release. */
data class ReleaseAsset(
    val name: String,
    val sizeBytes: Long,
    /** The digest GitHub states for the asset, without its "sha256:" prefix. */
    val sha256: String?,
    val downloadUrl: String,
)

/** The latest release of the project on GitHub. */
data class GitHubRelease(
    val tagName: String,
    val version: String,
    val assets: List<ReleaseAsset>,
) {
    /**
     * The APK that updates this phone. The zh-en app takes the zh-en asset;
     * the full app id takes the full one — a lite install grows into it, and
     * the dialog shows the size before anything downloads.
     */
    fun assetFor(packageName: String): ReleaseAsset? = when {
        packageName.endsWith(".zhen") -> assets.firstOrNull { it.name.endsWith("-zh-en.apk") }
        else -> assets.firstOrNull { it.name == "UniversalTranslator-$version.apk" }
    }
}

/** Looks at GitHub for a release newer than the app on this phone. */
object UpdateChecker {
    const val REPO = "skomae/universal-translator-interface"

    /** The release page in a browser — the way in when an in-app install can't. */
    const val RELEASES_PAGE = "https://github.com/$REPO/releases/latest"

    private const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"

    /** The leading X.Y.Z of [text] — "v1.6.2" or "1.6.1-dev.abc" — or null. */
    fun versionComponents(text: String?): IntArray? {
        val found = Regex("(\\d+)\\.(\\d+)\\.(\\d+)").find(text.orEmpty()) ?: return null
        return IntArray(3) { found.groupValues[it + 1].toInt() }
    }

    /** True when [candidate] is strictly newer than [current]; either missing means no. */
    fun isNewer(candidate: IntArray?, current: IntArray?): Boolean {
        if (candidate == null || current == null) return false
        for (i in candidate.indices) {
            if (candidate[i] != current[i]) return candidate[i] > current[i]
        }
        return false
    }

    /** Fetches the latest release; throws [IOException] with what went wrong. */
    @Throws(IOException::class)
    suspend fun fetchLatest(client: OkHttpClient): GitHubRelease = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(API_LATEST)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "universal-translator-android")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub API returned HTTP ${response.code}")
            parseRelease(response.body?.string().orEmpty())
        }
    }

    /** Reads the release out of GitHub's JSON, defensively about its fields. */
    internal fun parseRelease(json: String): GitHubRelease {
        val obj = JSONObject(json)
        val tag = obj.optString("tag_name")
        val list = obj.optJSONArray("assets") ?: JSONArray()
        val assets = (0 until list.length()).mapNotNull { i ->
            val a = list.optJSONObject(i) ?: return@mapNotNull null
            val name = a.optString("name")
            val url = a.optString("browser_download_url")
            if (name.isEmpty() || url.isEmpty()) return@mapNotNull null
            ReleaseAsset(
                name = name,
                sizeBytes = a.optLong("size"),
                sha256 = a.optString("digest").removePrefix("sha256:").ifEmpty { null },
                downloadUrl = url,
            )
        }
        return GitHubRelease(tagName = tag, version = tag.removePrefix("v"), assets = assets)
    }

    /**
     * Streams [asset] into [dest], checking GitHub's hash on the way through.
     * Cancelling the job — or any failure — leaves nothing half-installed.
     */
    @Throws(IOException::class)
    suspend fun download(
        client: OkHttpClient,
        asset: ReleaseAsset,
        dest: File,
        onProgress: (Double) -> Unit,
    ): File {
        val part = File(dest.parentFile, dest.name + ".part")
        part.delete()
        dest.parentFile?.mkdirs()
        try {
            val request = Request.Builder().url(asset.downloadUrl).build()
            val digest = MessageDigest.getInstance("SHA-256")
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Download failed: HTTP ${response.code}")
                val body = response.body ?: throw IOException("The download came back empty.")
                val total = if (asset.sizeBytes > 0) asset.sizeBytes else body.contentLength()
                var read = 0L
                part.outputStream().buffered(1 shl 16).use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            read += n
                            if (total > 0) onProgress((read.toDouble() / total).coerceIn(0.0, 1.0))
                        }
                    }
                }
            }
            val expected = asset.sha256
            if (expected != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw IOException("The download's checksum didn't match GitHub's.")
                }
            }
            dest.delete()
            if (!part.renameTo(dest)) throw IOException("Couldn't store the download.")
            return dest
        } catch (t: Throwable) {
            part.delete()
            throw t
        }
    }
}
