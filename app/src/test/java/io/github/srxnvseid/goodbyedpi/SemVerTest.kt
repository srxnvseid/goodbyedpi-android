package io.github.srxnvseid.goodbyedpi

import io.github.srxnvseid.goodbyedpi.update.SemVer
import io.github.srxnvseid.goodbyedpi.update.compareVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemVerTest {

    @Test
    fun parses_common_tags() {
        assertEquals(SemVer(0, 1, 0), SemVer.parse("v0.1.0"))
        assertEquals(SemVer(0, 2, 1), SemVer.parse("0.2.1"))
        assertEquals(SemVer(1, 0, 0, "rc1"), SemVer.parse("v1.0.0-rc1"))
        assertEquals(SemVer(0, 2, 0, "beta.2"), SemVer.parse("v0.2.0-beta.2"))
        assertEquals(SemVer(1, 2, 0), SemVer.parse("V1.2"))
        assertEquals(SemVer(1, 2, 3), SemVer.parse("1.2.3+build.7"))
        assertTrue(SemVer.parse("v1.0.0-rc1")!!.isPreRelease)
    }

    @Test
    fun rejects_malformed_tags() {
        assertNull(SemVer.parse(null))
        assertNull(SemVer.parse(""))
        assertNull(SemVer.parse("latest"))
        assertNull(SemVer.parse("v1.x.0"))
        assertNull(SemVer.parse("1.2.3.4"))
        assertNull(SemVer.parse("v1.0.0-"))
        assertNull(SemVer.parse("?"))
    }

    @Test
    fun orders_versions() {
        val ordered = listOf(
            "v0.1.0", "v0.1.1", "v0.2.0-alpha.1", "v0.2.0-beta.1", "v0.2.0-beta.2",
            "v0.2.0-rc1", "v0.2.0-rc2", "v0.2.0-rc10", "v0.2.0", "v0.10.0", "v1.0.0"
        ).map { SemVer.parse(it)!! }
        for (i in 0 until ordered.size - 1) {
            assertTrue("${ordered[i]} < ${ordered[i + 1]}", ordered[i] < ordered[i + 1])
        }
        assertEquals(ordered, ordered.shuffled().sorted())
    }

    @Test
    fun stable_beats_prerelease_of_same_core() {
        assertTrue(SemVer.parse("1.0.0")!! > SemVer.parse("1.0.0-rc9")!!)
        assertTrue(SemVer.parse("1.0.0-1")!! < SemVer.parse("1.0.0-alpha")!!)
        assertTrue(SemVer.parse("1.0.0-alpha")!! < SemVer.parse("1.0.0-alpha.1")!!)
    }

    @Test
    fun compare_versions_helper() {
        assertTrue(compareVersions("v0.2.0", "0.1.0") > 0)
        assertEquals(0, compareVersions("v0.1.0", "0.1.0"))
        assertTrue(compareVersions("v0.1.0", "0.2.0") < 0)
        assertTrue(compareVersions("garbage", "0.1.0") < 0)
        assertTrue(compareVersions("v0.1.0", "?") > 0)
    }

    @Test
    fun version_codes_strictly_increase() {
        val tags = listOf(
            "0.1.0", "0.1.1", "0.2.0-alpha.1", "0.2.0-beta.1", "0.2.0-rc1", "0.2.0-rc2",
            "0.2.0", "0.2.1", "0.10.0", "1.0.0-rc1", "1.0.0", "2.3.4"
        )
        val codes = tags.map { SemVer.parse(it)!!.versionCode() }
        for (i in 0 until codes.size - 1) {
            assertTrue("${tags[i]} -> ${tags[i + 1]}", codes[i] < codes[i + 1])
        }
        assertEquals(20099, SemVer.parse("0.2.0")!!.versionCode())
        assertTrue(SemVer.parse("0.1.0")!!.versionCode() > 1)
        assertFalse(SemVer.parse("0.2.0")!!.isPreRelease)
    }
}
