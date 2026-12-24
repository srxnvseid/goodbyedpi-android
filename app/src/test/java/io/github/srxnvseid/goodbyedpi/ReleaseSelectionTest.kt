package io.github.srxnvseid.goodbyedpi

import io.github.srxnvseid.goodbyedpi.update.ReleaseAsset
import io.github.srxnvseid.goodbyedpi.update.ReleaseFeed
import io.github.srxnvseid.goodbyedpi.update.ReleaseParser
import io.github.srxnvseid.goodbyedpi.update.ReleaseSelector
import io.github.srxnvseid.goodbyedpi.update.UpdatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseSelectionTest {

    private fun asset(name: String, size: Long = 1000) =
        """{"name":"$name","size":$size,"browser_download_url":"https://github.com/x/y/releases/download/t/$name"}"""

    private fun release(tag: String, pre: Boolean = false, draft: Boolean = false, assets: List<String>, body: String = "") =
        """{"tag_name":"$tag","name":"GoodbyeDPI $tag","prerelease":$pre,"draft":$draft,
           "html_url":"https://github.com/x/y/releases/tag/$tag","published_at":"2026-12-13T03:00:00Z",
           "body":${org.json.JSONObject.quote(body)},"assets":[${assets.joinToString(",")}]}"""

    private val json = "[" + listOf(
        release("v0.3.0-rc1", pre = true, assets = listOf(asset("GoodbyeDPI-v0.3.0-rc1-universal.apk"))),
        release("v0.2.1", draft = true, assets = listOf(asset("GoodbyeDPI-v0.2.1-universal.apk"))),
        release(
            "v0.2.0",
            assets = listOf(
                asset("GoodbyeDPI-v0.2.0-universal.apk", 9000),
                asset("GoodbyeDPI-v0.2.0-arm64-v8a.apk", 5000),
                asset("GoodbyeDPI-v0.2.0-armeabi-v7a.apk", 4000),
                asset("GoodbyeDPI-v0.2.0-x86_64.apk", 5100),
                asset("SHA256SUMS.txt", 300)
            ),
            body = "## What's new\n\n- **Faster** pages on lossy networks\n- Update from inside the app"
        ),
        release("v0.1.0", assets = listOf(asset("GoodbyeDPI-v0.1.0-universal.apk"))),
        release("nightly", assets = listOf(asset("whatever.apk")))
    ).joinToString(",") + "]"

    @Test
    fun parses_github_json() {
        val all = ReleaseParser.parseReleases(json)
        assertEquals(5, all.size)
        val v2 = all.first { it.tag == "v0.2.0" }
        assertEquals(5, v2.assets.size)
        assertEquals(5000L, v2.assets.first { it.name.contains("arm64") }.size)
        assertFalse(v2.prerelease)
        assertTrue(all.first { it.tag == "v0.2.1" }.draft)
        assertNull(all.first { it.tag == "nightly" }.version)
    }

    @Test
    fun filters_drafts_and_prereleases() {
        val all = ReleaseParser.parseReleases(json)
        assertEquals(listOf("v0.2.0", "v0.1.0"), ReleaseSelector.visibleReleases(all, false).map { it.tag })
        assertEquals(
            listOf("v0.3.0-rc1", "v0.2.0", "v0.1.0"),
            ReleaseSelector.visibleReleases(all, true).map { it.tag }
        )
    }

    @Test
    fun latest_update_respects_channel() {
        val all = ReleaseParser.parseReleases(json)
        val abis = listOf("arm64-v8a")
        assertEquals("v0.2.0", ReleaseSelector.latestUpdate(all, "0.1.0", false, abis)?.tag)
        assertEquals("v0.3.0-rc1", ReleaseSelector.latestUpdate(all, "0.1.0", true, abis)?.tag)
        assertNull(ReleaseSelector.latestUpdate(all, "0.2.0", false, abis))
        assertNull(ReleaseSelector.latestUpdate(all, "0.3.0", true, abis))
    }

    @Test
    fun abi_priority_selection() {
        val assets = ReleaseParser.parseReleases(json).first { it.tag == "v0.2.0" }.assets
        assertEquals(
            "GoodbyeDPI-v0.2.0-arm64-v8a.apk",
            ReleaseSelector.selectApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a", "armeabi"))?.name
        )
        assertEquals(
            "GoodbyeDPI-v0.2.0-armeabi-v7a.apk",
            ReleaseSelector.selectApkAsset(assets, listOf("armeabi-v7a", "armeabi"))?.name
        )
        assertEquals(
            "GoodbyeDPI-v0.2.0-universal.apk",
            ReleaseSelector.selectApkAsset(assets, listOf("riscv64"))?.name
        )
        val single = listOf(ReleaseAsset("app.apk", "u", 1), ReleaseAsset("notes.txt", "u", 1))
        assertEquals("app.apk", ReleaseSelector.selectApkAsset(single, listOf("arm64-v8a"))?.name)
        val ambiguous = listOf(ReleaseAsset("a.apk", "u", 1), ReleaseAsset("b.apk", "u", 1))
        assertNull(ReleaseSelector.selectApkAsset(ambiguous, listOf("arm64-v8a")))
        assertNull(ReleaseSelector.selectApkAsset(emptyList(), listOf("arm64-v8a")))
        assertEquals("SHA256SUMS.txt", ReleaseSelector.findChecksumAsset(assets)?.name)
    }

    @Test
    fun parses_sha256sums() {
        val a = "a".repeat(64)
        val b = "B".repeat(64)
        val text = "$a  GoodbyeDPI-v0.2.0-universal.apk\n$b *release-assets/GoodbyeDPI-v0.2.0-arm64-v8a.apk\nnot a line\n"
        val map = ReleaseSelector.parseSha256Sums(text)
        assertEquals(2, map.size)
        assertEquals(a, map["GoodbyeDPI-v0.2.0-universal.apk"])
        assertEquals("b".repeat(64), map["GoodbyeDPI-v0.2.0-arm64-v8a.apk"])
    }

    @Test
    fun first_note_line_strips_markdown() {
        val body = "## What's new\n\n- **Faster** pages on [lossy](https://x) networks\n- more"
        assertEquals("Faster pages on lossy networks", ReleaseSelector.firstNoteLine(body))
        assertNull(ReleaseSelector.firstNoteLine("# Title only\n\n"))
    }

    @Test
    fun notification_dedup_and_cooldown() {
        assertTrue(UpdatePolicy.shouldNotify("v0.2.0", null, "0.1.0"))
        assertFalse(UpdatePolicy.shouldNotify("v0.2.0", "v0.2.0", "0.1.0"))
        assertTrue(UpdatePolicy.shouldNotify("v0.3.0", "v0.2.0", "0.1.0"))
        assertFalse(UpdatePolicy.shouldNotify("v0.2.0", null, "0.2.0"))
        assertFalse(UpdatePolicy.shouldNotify(null, null, "0.1.0"))

        assertTrue(UpdatePolicy.shouldShowBanner("v0.2.0", null, "0.1.0"))
        assertFalse(UpdatePolicy.shouldShowBanner("v0.2.0", "v0.2.0", "0.1.0"))
        assertTrue(UpdatePolicy.shouldShowBanner("v0.3.0", "v0.2.0", "0.1.0"))

        val h6 = 6L * 60 * 60 * 1000
        assertTrue(UpdatePolicy.isCheckDue(1_000L, 0L, h6))
        assertFalse(UpdatePolicy.isCheckDue(10_000L + h6 - 1, 10_000L, h6))
        assertTrue(UpdatePolicy.isCheckDue(10_000L + h6, 10_000L, h6))
        assertTrue(UpdatePolicy.isCheckDue(5_000L, 10_000L, h6))
    }

    @Test
    fun parses_release_feed_tags() {
        val atom = """<?xml version="1.0"?><feed>
            <link rel="alternate" href="https://github.com/srxnvseid/goodbyedpi-android/releases"/>
            <entry><link rel="alternate" href="https://github.com/srxnvseid/goodbyedpi-android/releases/tag/v0.3.0-rc1"/></entry>
            <entry><link rel="alternate" href="https://github.com/srxnvseid/goodbyedpi-android/releases/tag/v0.2.1"/></entry>
            <entry><link rel="alternate" href="https://github.com/srxnvseid/goodbyedpi-android/releases/tag/v0.2.0"/></entry>
            <entry><link rel="alternate" href="https://github.com/srxnvseid/goodbyedpi-android/releases/tag/nightly"/></entry>
            </feed>"""
        val tags = ReleaseFeed.parseTags(atom)
        assertEquals(listOf("v0.3.0-rc1", "v0.2.1", "v0.2.0", "nightly"), tags)
        assertEquals("v0.2.1", ReleaseFeed.newestTag(tags, includePrereleases = false))
        assertEquals("v0.3.0-rc1", ReleaseFeed.newestTag(tags, includePrereleases = true))
        assertNull(ReleaseFeed.newestTag(listOf("nightly"), true))
    }

    @Test
    fun full_check_only_when_feed_shows_something_new() {
        val now = 100L * 60 * 60 * 1000
        val recent = now - 60_000L
        // New tag not seen yet -> full check
        assertTrue(UpdatePolicy.needsFullCheck("v0.2.2", "0.2.1", "v0.2.1", "v0.2.1", true, now, recent))
        // Already known but not notified yet (background) -> full check to notify
        assertTrue(UpdatePolicy.needsFullCheck("v0.2.2", "0.2.1", "v0.2.2", null, true, now, recent))
        // Known and notified -> nothing to do
        assertFalse(UpdatePolicy.needsFullCheck("v0.2.2", "0.2.1", "v0.2.2", "v0.2.2", true, now, recent))
        // App open (no notify) and already known -> nothing to do
        assertFalse(UpdatePolicy.needsFullCheck("v0.2.2", "0.2.1", "v0.2.2", null, false, now, recent))
        // Up to date -> nothing, unless the 12h refresh is due
        assertFalse(UpdatePolicy.needsFullCheck("v0.2.1", "0.2.1", null, null, true, now, recent))
        assertTrue(UpdatePolicy.needsFullCheck("v0.2.1", "0.2.1", null, null, true, now, now - UpdatePolicy.FULL_CHECK_INTERVAL_MS))
    }

    @Test
    fun in_app_notice_only_when_system_notification_cannot_show() {
        val day = UpdatePolicy.IN_APP_REPEAT_MS
        val now = 10 * day
        assertFalse(UpdatePolicy.shouldShowInApp("v0.4.0", "0.3.1", true, null, 0L, now))
        assertTrue(UpdatePolicy.shouldShowInApp("v0.4.0", "0.3.1", false, null, 0L, now))
        assertFalse(UpdatePolicy.shouldShowInApp("v0.4.0", "0.3.1", false, "v0.4.0", now - day + 1, now))
        assertTrue(UpdatePolicy.shouldShowInApp("v0.4.0", "0.3.1", false, "v0.4.0", now - day, now))
        assertTrue(UpdatePolicy.shouldShowInApp("v0.4.0", "0.3.1", false, "v0.3.9", now - 1, now))
        assertFalse(UpdatePolicy.shouldShowInApp("v0.3.1", "0.3.1", false, null, 0L, now))
        assertFalse(UpdatePolicy.shouldShowInApp(null, "0.3.1", false, null, 0L, now))
    }

    @Test
    fun update_is_found_without_the_rest_api() {
        val list = ReleaseFeed.withFeedTags(emptyList(), listOf("v0.4.0", "v0.3.0", "v0.1.0", "nightly"))
        assertEquals(listOf("v0.4.0", "v0.3.0"), list.map { it.tag })
        val latest = ReleaseSelector.latestUpdate(list, "0.3.0", false, listOf("arm64-v8a"))!!
        assertEquals(
            "https://github.com/srxnvseid/goodbyedpi-android/releases/download/v0.4.0/GoodbyeDPI-v0.4.0-arm64-v8a.apk",
            ReleaseSelector.selectApkAsset(latest.assets, listOf("arm64-v8a"))!!.downloadUrl
        )
        assertEquals("SHA256SUMS.txt", ReleaseSelector.findChecksumAsset(latest.assets)!!.name)
        // Cached details win over a built entry.
        assertEquals(1, ReleaseFeed.withFeedTags(listOf(latest), listOf("v0.4.0")).size)
    }
}
