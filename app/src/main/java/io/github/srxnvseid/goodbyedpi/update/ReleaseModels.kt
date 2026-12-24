package io.github.srxnvseid.goodbyedpi.update

import org.json.JSONArray
import org.json.JSONObject

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long
)

data class ReleaseInfo(
    val tag: String,
    val name: String,
    val body: String,
    val publishedAt: String,
    val prerelease: Boolean,
    val draft: Boolean,
    val htmlUrl: String,
    val assets: List<ReleaseAsset>
) {
    val version: SemVer? = SemVer.parse(tag)
}

object ReleaseParser {

    /** Parses the GitHub `GET /repos/{owner}/{repo}/releases` response. */
    fun parseReleases(json: String): List<ReleaseInfo> {
        val array = JSONArray(json)
        val out = ArrayList<ReleaseInfo>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            parseRelease(obj)?.let { out.add(it) }
        }
        return out
    }

    private fun parseRelease(obj: JSONObject): ReleaseInfo? {
        val tag = obj.optString("tag_name", "")
        if (tag.isEmpty()) return null
        val assetsJson = obj.optJSONArray("assets")
        val assets = ArrayList<ReleaseAsset>()
        if (assetsJson != null) {
            for (j in 0 until assetsJson.length()) {
                val a = assetsJson.optJSONObject(j) ?: continue
                val name = a.optString("name", "")
                val url = a.optString("browser_download_url", "")
                if (name.isEmpty() || url.isEmpty()) continue
                assets.add(ReleaseAsset(name, url, a.optLong("size", 0L)))
            }
        }
        return ReleaseInfo(
            tag = tag,
            name = obj.optString("name", "").ifEmpty { tag },
            body = if (obj.isNull("body")) "" else obj.optString("body", ""),
            publishedAt = if (obj.isNull("published_at")) "" else obj.optString("published_at", ""),
            prerelease = obj.optBoolean("prerelease", false),
            draft = obj.optBoolean("draft", false),
            htmlUrl = obj.optString("html_url", ""),
            assets = assets
        )
    }
}

object ReleaseSelector {

    const val CHECKSUM_FILE = "SHA256SUMS.txt"

    /** Releases shown in the version list (newest first). */
    fun visibleReleases(all: List<ReleaseInfo>, includePrereleases: Boolean): List<ReleaseInfo> =
        all.filter { !it.draft && (includePrereleases || !it.prerelease) && it.version != null }
            .sortedWith(compareByDescending<ReleaseInfo> { it.version })

    /** The newest release strictly newer than [currentVersionName] that has an installable APK. */
    fun latestUpdate(
        all: List<ReleaseInfo>,
        currentVersionName: String,
        includePrereleases: Boolean,
        supportedAbis: List<String>
    ): ReleaseInfo? =
        visibleReleases(all, includePrereleases).firstOrNull { release ->
            compareVersions(release.tag, currentVersionName) > 0 &&
                selectApkAsset(release.assets, supportedAbis) != null
        }

    /**
     * Picks the APK for this device: the first ABI in [supportedAbis] (device
     * priority order) with a matching `-<abi>.apk`, then `-universal.apk`, then
     * the only `.apk` if there is exactly one.
     */
    fun selectApkAsset(assets: List<ReleaseAsset>, supportedAbis: List<String>): ReleaseAsset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        for (abi in supportedAbis) {
            val suffix = "-$abi.apk"
            apks.firstOrNull { it.name.endsWith(suffix, ignoreCase = true) }?.let { return it }
        }
        apks.firstOrNull { it.name.endsWith("-universal.apk", ignoreCase = true) }?.let { return it }
        return apks.singleOrNull()
    }

    fun findChecksumAsset(assets: List<ReleaseAsset>): ReleaseAsset? =
        assets.firstOrNull {
            it.name.equals(CHECKSUM_FILE, ignoreCase = true) ||
                it.name.equals("SHA256SUMS", ignoreCase = true)
        }

    /** Parses `sha256sum` output: `<64 hex>  <file>` or `<64 hex> *<file>`. */
    fun parseSha256Sums(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val line = Regex("^([0-9a-fA-F]{64})\\s+\\*?(.+)$")
        for (raw in text.lineSequence()) {
            val m = line.matchEntire(raw.trim()) ?: continue
            val file = m.groupValues[2].trim().substringAfterLast('/')
            out[file] = m.groupValues[1].lowercase()
        }
        return out
    }

    /** First human sentence of the release notes, without Markdown decoration. */
    fun firstNoteLine(body: String): String? {
        for (raw in body.lineSequence()) {
            var line = raw.trim()
            if (line.isEmpty() || line.startsWith("<!--") || line.startsWith("```")) continue
            if (line.startsWith("#")) continue
            line = line.trimStart('-', '*', '+', ' ', '>')
            line = line.replace(Regex("\\*\\*|__|`"), "")
            line = line.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
            line = line.trim()
            if (line.isNotEmpty()) return line
        }
        return null
    }

    /** Release notes as plain text for the in-app list. */
    fun plainNotes(body: String): String =
        body.lineSequence()
            .map { it.trimEnd() }
            .filterNot { it.trim().startsWith("<!--") }
            .map { line ->
                var l = line
                l = l.replace(Regex("^#{1,6}\\s*"), "")
                l = l.replace(Regex("^\\s*[-*+]\\s+"), "• ")
                l = l.replace(Regex("\\*\\*|__|`"), "")
                l.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
            }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
}

object UpdatePolicy {

    /** Background probe (JobScheduler minimum period). */
    const val BACKGROUND_INTERVAL_MS = 15L * 60 * 1000
    /** Probe while protection is on (the VPN service is already running). */
    const val VPN_PROBE_INTERVAL_MS = 5L * 60 * 1000
    /** Full API refresh even when the feed shows nothing new. */
    const val FULL_CHECK_INTERVAL_MS = 12L * 60 * 60 * 1000
    /** A background download that failed is tried again after this. */
    const val DOWNLOAD_RETRY_MS = 30L * 60 * 1000
    /** Opening the app re-probes at most this often. */
    const val FOREGROUND_INTERVAL_MS = 60L * 1000

    /** Notify once per new release tag, and only when it is newer than what is installed. */
    fun shouldNotify(latestTag: String?, lastNotifiedTag: String?, currentVersionName: String): Boolean {
        if (latestTag.isNullOrEmpty()) return false
        if (compareVersions(latestTag, currentVersionName) <= 0) return false
        return latestTag != lastNotifiedTag
    }

    fun shouldShowBanner(latestTag: String?, dismissedTag: String?, currentVersionName: String): Boolean {
        if (latestTag.isNullOrEmpty()) return false
        if (compareVersions(latestTag, currentVersionName) <= 0) return false
        return latestTag != dismissedTag
    }

    fun hasUpdate(latestTag: String?, currentVersionName: String): Boolean =
        !latestTag.isNullOrEmpty() && compareVersions(latestTag, currentVersionName) > 0

    /** How often the in-app notice repeats for the same version. */
    const val IN_APP_REPEAT_MS = 24L * 60 * 60 * 1000

    /** The in-app notice replaces a system notification the phone would not show. */
    fun shouldShowInApp(
        latestTag: String?,
        currentVersion: String,
        canNotify: Boolean,
        shownTag: String?,
        shownMs: Long,
        nowMs: Long
    ): Boolean = !canNotify && hasUpdate(latestTag, currentVersion) &&
        (latestTag != shownTag || isCheckDue(nowMs, shownMs, IN_APP_REPEAT_MS))

    /**
     * After a cheap feed probe: run the full API check when the feed shows a
     * version newer than installed that we have not recorded (or, for
     * background checks, not yet notified), or when the periodic refresh is due.
     */
    fun needsFullCheck(
        newestFeedTag: String?,
        currentVersionName: String,
        latestKnownTag: String?,
        lastNotifiedTag: String?,
        notify: Boolean,
        nowMs: Long,
        lastFullCheckMs: Long
    ): Boolean {
        if (newestFeedTag != null && compareVersions(newestFeedTag, currentVersionName) > 0) {
            if (newestFeedTag != latestKnownTag) return true
            if (notify && newestFeedTag != lastNotifiedTag) return true
        }
        return isCheckDue(nowMs, lastFullCheckMs, FULL_CHECK_INTERVAL_MS)
    }

    /** A check is due when never run, when [intervalMs] passed, or the clock went backwards. */
    fun isCheckDue(nowMs: Long, lastCheckMs: Long, intervalMs: Long): Boolean =
        lastCheckMs <= 0L || nowMs < lastCheckMs || nowMs - lastCheckMs >= intervalMs
}
