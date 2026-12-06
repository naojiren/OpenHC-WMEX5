package io.github.gcbond.openhc.update

import java.net.URI

internal data class ReleaseVersion(val major: Int, val minor: Int, val patch: Int, val test: Int?) :
    Comparable<ReleaseVersion> {
    override fun compareTo(other: ReleaseVersion): Int =
        compareValuesBy(this, other, ReleaseVersion::major, ReleaseVersion::minor, ReleaseVersion::patch, { it.test ?: Int.MAX_VALUE })

    companion object {
        private val versionPattern = Regex("""v?(\d+)\.(\d+)\.(\d+)(?:-wmex5)?(?:-test(\d+))?""", RegexOption.IGNORE_CASE)

        fun parse(text: String): ReleaseVersion? {
            val match = versionPattern.matchEntire(text) ?: return null
            val parts = match.groupValues
            val major = parts[1].toIntOrNull() ?: return null
            val minor = parts[2].toIntOrNull() ?: return null
            val patch = parts[3].toIntOrNull() ?: return null
            val test = if (parts[4].isEmpty()) null else parts[4].toIntOrNull() ?: return null
            return ReleaseVersion(major, minor, patch, test)
        }
    }
}

internal data class ReleaseApk(
    val tag: String,
    val version: ReleaseVersion,
    val name: String,
    val url: URI,
    val size: Long,
    val sha256: String?,
    val title: String = "",
    val publishedAt: String = "",
    val notes: String = "",
)

internal object ReleaseUrls {
    const val REPO = "naojiren/OpenHC-WMEX5"
    const val LIST = "https://api.github.com/repos/$REPO/releases"
    private const val ASSET_PATH = "/$REPO/releases/download/"
    private val cdnHosts = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

    private fun secure(url: URI) =
        url.scheme == "https" && url.userInfo == null && url.port in setOf(-1, 443) && url.fragment == null

    fun asset(url: URI, tag: String, name: String) =
        secure(url) && url.host == "github.com" && url.query == null && url.path == "$ASSET_PATH$tag/$name"

    fun redirect(url: URI, apk: ReleaseApk) =
        asset(url, apk.tag, apk.name) || secure(url) && url.host in cdnHosts
}
