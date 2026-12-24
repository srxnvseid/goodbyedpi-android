package io.github.srxnvseid.goodbyedpi.update

import java.io.IOException
import java.net.HttpURLConnection

/**
 * Reads the release list from GitHub with ETag caching so that repeated checks
 * do not use up the 60 requests/hour unauthenticated limit.
 */
class GitHubReleasesClient(
    private val prefs: UpdatePrefs,
    private val userAgent: String
) {

    enum class Failure { OFFLINE, RATE_LIMITED, SERVER, PARSE }

    sealed class Result {
        data class Success(val releases: List<ReleaseInfo>, val fromCache: Boolean) : Result()
        data class Error(val reason: Failure, val cached: List<ReleaseInfo>) : Result()
    }

    fun cachedReleases(): List<ReleaseInfo> {
        val json = prefs.cachedReleasesJson ?: return emptyList()
        return try {
            ReleaseParser.parseReleases(json)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** The API's list or, when it refuses or is unreachable, one built from the feed. */
    fun fetch(): Result {
        val result = fetchFromApi()
        if (result !is Result.Error) return result
        val tags = ReleaseFeed.fetchTags(prefs, userAgent) ?: return result
        return Result.Success(ReleaseFeed.withFeedTags(result.cached, tags), fromCache = true)
    }

    private fun fetchFromApi(): Result {
        return try {
            Http.withFallback { throughEngine -> fetchOnce(throughEngine) }
        } catch (_: IOException) {
            Result.Error(Failure.OFFLINE, cachedReleases())
        } catch (_: Exception) {
            Result.Error(Failure.PARSE, cachedReleases())
        }
    }

    private fun fetchOnce(throughEngine: Boolean): Result {
        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/vnd.github+json"
        headers["X-GitHub-Api-Version"] = "2022-11-28"
        val cachedJson = prefs.cachedReleasesJson
        val etag = prefs.cachedEtag
        if (cachedJson != null && !etag.isNullOrEmpty()) {
            headers["If-None-Match"] = etag
        }
        val conn = Http.open(API_URL, userAgent, headers, throughEngine)
        try {
            return when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> {
                    Result.Success(cachedReleases(), fromCache = true)
                }
                HttpURLConnection.HTTP_OK -> {
                    val body = conn.inputStream.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size > MAX_BODY_BYTES) throw IOException("Response too large")
                        String(bytes, Charsets.UTF_8)
                    }
                    val releases = try {
                        ReleaseParser.parseReleases(body)
                    } catch (_: Exception) {
                        return Result.Error(Failure.PARSE, cachedReleases())
                    }
                    prefs.saveCache(body, conn.getHeaderField("ETag"))
                    Result.Success(releases, fromCache = false)
                }
                403, 429 -> Result.Error(Failure.RATE_LIMITED, cachedReleases())
                else -> {
                    if (code >= 500) Result.Error(Failure.SERVER, cachedReleases())
                    else Result.Error(Failure.SERVER, cachedReleases())
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val OWNER = "srxnvseid"
        const val REPO = "goodbyedpi-android"
        const val API_URL = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=20"
        const val RELEASES_PAGE = "https://github.com/$OWNER/$REPO/releases"
        private const val MAX_BODY_BYTES = 4 * 1024 * 1024
    }
}
