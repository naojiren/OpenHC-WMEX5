package io.github.gcbond.openhc.update

import android.content.Context
import io.github.gcbond.openhc.R
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal class UpdateFailure(val reason: Int) : IOException()
internal class UpdateHttpFailure(val status: Int) : IOException()

internal class GitHubReleases(context: Context) {
    private val tls = ReleaseTls(context)

    suspend fun list(): List<ReleaseApk> {
        val releases = mutableListOf<ReleaseApk>()
        var page = 1
        do {
            val url = URI("${ReleaseUrls.LIST}?per_page=$PAGE_SIZE&page=$page")
            val json = request(url) { connection ->
                val bytes = ByteArrayOutputStream()
                connection.inputStream.use { transfer(it, bytes, MAX_METADATA) }
                JSONArray(bytes.toString("UTF-8"))
            }
            releases += parse(json)
            page++
        } while (json.length() == PAGE_SIZE)
        return releases.distinctBy { it.url }.sortedWith(
            compareByDescending<ReleaseApk> { it.version }.thenByDescending { it.tag },
        )
    }

    suspend fun download(apk: ReleaseApk, file: File, onProgress: (Int) -> Unit) {
        check(ReleaseUrls.asset(apk.url, apk.tag, apk.name))
        val digest = MessageDigest.getInstance("SHA-256")
        request(apk.url, apk) { connection ->
            val length = connection.getHeaderField("Content-Length")
            if (length != null && length.toLongOrNull() != apk.size) invalidFile()
            val count = connection.inputStream.use { input ->
                file.outputStream().buffered().use { output ->
                    var progress = -1
                    transfer(input, output, apk.size, digest) { downloaded ->
                        val percent = (downloaded * 100 / apk.size).toInt()
                        if (percent != progress) {
                            progress = percent
                            onProgress(percent)
                        }
                    }
                }
            }
            if (count != apk.size) invalidFile()
            val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (apk.sha256 != null && !hash.equals(apk.sha256, ignoreCase = true)) invalidFile()
        }
    }

    private suspend fun <T> request(
        start: URI,
        apk: ReleaseApk? = null,
        body: suspend (HttpsURLConnection) -> T,
    ): T {
        var url = start
        repeat(7) {
            currentCoroutineContext().ensureActive()
            val connection = url.toURL().openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "OpenHC-WMEX5-Update")
                connection.setRequestProperty("Accept", if (apk == null) "application/vnd.github+json" else "application/octet-stream")
                if (apk != null) connection.setRequestProperty("Accept-Encoding", "identity")
                tls.applyTo(connection)
                val status = connection.responseCode
                if (status == 200) return body(connection)
                if (apk == null || status !in REDIRECTS) throw UpdateHttpFailure(status)
                val location = connection.getHeaderField("Location") ?: throw IOException("Missing redirect")
                url = url.resolve(location)
                if (!ReleaseUrls.redirect(url, apk)) invalidFile()
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many GitHub redirects")
    }

    private suspend fun transfer(
        input: InputStream,
        output: OutputStream,
        limit: Long,
        digest: MessageDigest? = null,
        progress: (Long) -> Unit = {},
    ): Long {
        val coroutine = currentCoroutineContext()
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            coroutine.ensureActive()
            val count = input.read(buffer)
            if (count < 0) return total
            total += count
            if (total > limit) invalidFile()
            output.write(buffer, 0, count)
            digest?.update(buffer, 0, count)
            progress(total)
        }
    }

    companion object {
        private const val PAGE_SIZE = 50
        private const val MAX_METADATA = 8L * 1024 * 1024
        private const val MAX_APK = 200L * 1024 * 1024
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val digestPattern = Regex("sha256:([a-fA-F0-9]{64})")
        private val armv7 = Regex("[-_]armv7\\.apk$", RegexOption.IGNORE_CASE)
        private val otherAbi = Regex("arm64|aarch64|x86|riscv", RegexOption.IGNORE_CASE)
        private val apkName = Regex("OpenHC-WMEX5-[a-zA-Z0-9._-]+\\.apk", RegexOption.IGNORE_CASE)

        private fun invalidFile(): Nothing = throw UpdateFailure(R.string.update_invalid_file)

        private fun parse(json: JSONArray): List<ReleaseApk> = buildList {
            for (index in 0 until json.length()) {
                val release = json.optJSONObject(index) ?: continue
                if (release.optBoolean("draft")) continue
                val tag = release.optString("tag_name")
                val version = ReleaseVersion.parse(tag) ?: continue
                val assets = release.optJSONArray("assets") ?: continue
                val candidates = buildList {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name")
                        val size = asset.optLong("size")
                        if (!apkName.matches(name) || otherAbi.containsMatchIn(name) ||
                            size !in 1..MAX_APK || asset.optString("state") != "uploaded") continue
                        val url = runCatching { URI(asset.getString("browser_download_url")) }.getOrNull() ?: continue
                        if (!ReleaseUrls.asset(url, tag, name)) continue
                        val digest = if (asset.isNull("digest")) null else asset.optString("digest")
                        val hash = digest?.let { digestPattern.matchEntire(it)?.groupValues?.get(1) }
                        if (digest != null && hash == null) continue
                        add(
                            ReleaseApk(
                                tag, version, name, url, size, hash,
                                title = if (release.isNull("name")) tag else release.optString("name").ifBlank { tag },
                                publishedAt = if (release.isNull("published_at")) "" else release.optString("published_at"),
                                notes = if (release.isNull("body")) "" else release.optString("body"),
                            ),
                        )
                    }
                }
                candidates.sortedWith(
                    compareBy<ReleaseApk> { it.name.contains("no-identity", ignoreCase = true) }
                        .thenByDescending { armv7.containsMatchIn(it.name) }
                        .thenBy { it.name },
                ).firstOrNull()?.let { add(it) }
            }
        }
    }
}
