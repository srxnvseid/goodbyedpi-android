package io.github.srxnvseid.goodbyedpi.update

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URLDecoder

/**
 * Cheap "is there a new version?" probe. GitHub's public releases Atom feed is
 * a small file outside the REST API, so polling it every few minutes does not
 * use up the 60 requests/hour API limit. The full API check only runs when
 * the feed shows a tag we have not handled yet.
 */
object ReleaseFeed {

    const val URL = "https://github.com/${GitHubReleasesClient.OWNER}/${GitHubReleasesClient.REPO}/releases.atom"

    private val TAG_LINK = Regex("/releases/tag/([^\"<>\\s?#]+)")

    /** Release tags in feed order (newest first), de-duplicated. */
    fun parseTags(xml: String): List<String> =
        TAG_LINK.findAll(xml)
            .map { URLDecoder.decode(it.groupValues[1], "UTF-8") }
            .distinct()
            .toList()

    /**
     * Highest semantic-version tag. Tags with a pre-release part (`-rc1`) count
     * only when [includePrereleases]; CI publishes exactly those as pre-releases.
     */
    fun newestTag(tags: List<String>, includePrereleases: Boolean): String? =
        tags.mapNotNull { tag -> SemVer.parse(tag)?.let { tag to it } }
            .filter { includePrereleases || !it.second.isPreRelease }
            .maxByOrNull { it.second }
            ?.first

    /**
     * [cached] plus the feed's newer tags, built without the REST API. GitHub
     * limits the API per IP address, which a whole mobile operator can share, so
     * an update must stay installable without it. File names are the ones
     * .github/workflows/release.yml publishes (since v0.2.0).
     */
    fun withFeedTags(cached: List<ReleaseInfo>, tags: List<String>): List<ReleaseInfo> {
        val known = cached.map { it.tag }.toSet()
        val built = tags
            .filter { it !in known && SemVer.parse(it) != null && compareVersions(it, "0.2.0") >= 0 }
            .map { tag ->
                val files = listOf("universal", "arm64-v8a", "armeabi-v7a", "x86_64")
                    .map { "GoodbyeDPI-$tag-$it.apk" } + ReleaseSelector.CHECKSUM_FILE
                ReleaseInfo(
                    tag = tag,
                    name = tag,
                    body = "",
                    publishedAt = "",
                    prerelease = SemVer.parse(tag)?.isPreRelease == true,
                    draft = false,
                    htmlUrl = "${GitHubReleasesClient.RELEASES_PAGE}/tag/$tag",
                    assets = files.map {
                        ReleaseAsset(it, "${GitHubReleasesClient.RELEASES_PAGE}/download/$tag/$it", 0L)
                    }
                )
            }
        return built + cached
    }

    /** Returns the feed's tags, or null when the feed could not be read. */
    fun fetchTags(prefs: UpdatePrefs, userAgent: String): List<String>? {
        return try {
            Http.withFallback { throughEngine ->
                val headers = HashMap<String, String>()
                headers["Accept"] = "application/atom+xml"
                val cached = prefs.feedTags
                val etag = prefs.feedEtag
                if (cached != null && !etag.isNullOrEmpty()) {
                    headers["If-None-Match"] = etag
                }
                val conn = Http.open(URL, userAgent, headers, throughEngine)
                try {
                    when (conn.responseCode) {
                        HttpURLConnection.HTTP_NOT_MODIFIED -> cached.orEmpty()
                        HttpURLConnection.HTTP_OK -> {
                            val body = conn.inputStream.use { input ->
                                val bytes = input.readBytes()
                                if (bytes.size > 2 * 1024 * 1024) throw IOException("Feed too large")
                                String(bytes, Charsets.UTF_8)
                            }
                            val tags = parseTags(body)
                            prefs.saveFeed(tags, conn.getHeaderField("ETag"))
                            tags
                        }
                        else -> throw IOException("HTTP ${conn.responseCode}")
                    }
                } finally {
                    conn.disconnect()
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
