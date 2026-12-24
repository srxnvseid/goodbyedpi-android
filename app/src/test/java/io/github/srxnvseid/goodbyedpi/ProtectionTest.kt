package io.github.srxnvseid.goodbyedpi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ProtectionTest {

    private val total = AutoMode.HOSTS.size
    private val now = 1_000_000_000_000L

    private fun search(known: AutoResult?, scores: Map<String, Int?>, tried: MutableList<String> = mutableListOf()) =
        AutoMode.search(known, total, now) { tried += it; scores[it] }

    @Test
    fun auto_keeps_the_mode_without_a_wait_when_everything_opens() {
        val tried = mutableListOf<String>()
        val r = search(null, mapOf("fast" to total), tried)
        assertEquals("fast", r?.mode)
        assertEquals(listOf("fast"), tried)
    }

    @Test
    fun auto_picks_the_best_and_prefers_the_earlier_on_a_tie() {
        assertEquals("standard", search(null, mapOf("standard" to 6, "alternative" to 5, "classic" to 6, "fast" to 2))?.mode)
        assertEquals("fast", search(null, mapOf("standard" to 5, "alternative" to 5, "classic" to 1, "fast" to 5))?.mode)
    }

    @Test
    fun auto_reuses_what_it_remembers_until_it_gets_worse_or_old() {
        val known = AutoResult("alternative", 6, now - 1000)
        val tried = mutableListOf<String>()
        assertEquals(known, search(known, mapOf("alternative" to 6), tried))
        assertEquals(listOf("alternative"), tried)
        assertEquals(
            "standard",
            search(known, mapOf("alternative" to 3, "standard" to 7, "classic" to 0, "fast" to 0))?.mode
        )
        val old = AutoResult("alternative", 6, 0L)
        assertEquals("fast", search(old, mapOf("alternative" to 6, "standard" to 6, "classic" to 0, "fast" to total))?.mode)
    }

    @Test
    fun auto_returns_to_a_faster_mode_after_a_day() {
        val scores = mapOf("fast" to total, "alternative" to total)
        val today = AutoResult("alternative", total, now - 1000)
        assertEquals(today, search(today, scores))
        assertEquals("fast", search(AutoResult("alternative", total, now - 25L * 3600 * 1000), scores)?.mode)
    }

    @Test
    fun auto_decides_nothing_offline_or_when_stopped() {
        assertNull(search(null, AutoMode.CANDIDATES.associateWith { 0 }))
        assertNull(search(null, mapOf("fast" to 3, "alternative" to null)))
    }

    @Test
    fun auto_result_survives_storage() {
        val r = AutoResult("fast", 7, now)
        assertEquals(r, AutoResult.decode(r.encode()))
        assertNull(AutoResult.decode("nope|1|2"))
        assertNull(AutoResult.decode("fast|x|2"))
        assertNull(AutoResult.decode(null))
    }

    @Test
    fun trial_bits_match_the_engine() {
        assertEquals(0x9F, trialMethod(BypassProfile.STANDARD_PROFILE))
        assertEquals(0x83, trialMethod(BypassProfile.CLASSIC_PROFILE))
        assertEquals(0x9C, trialMethod(BypassProfile.FAST_PROFILE))
        assertEquals(0x9E, trialMethod(BypassProfile.ALTERNATIVE_PROFILE))
    }

    private fun reply(answers: Int): ByteArray {
        val m = buildDnsQuery("example.com", 7).toMutableList()
        m[2] = 0x81.toByte()
        m[7] = answers.toByte()
        repeat(answers) { i ->
            m += byteArrayOf(0xC0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 93, 1, 2, i.toByte()).toList()
        }
        return m.toByteArray()
    }

    @Test
    fun dns_reply_is_read_and_cut_to_size() {
        val r = reply(40)
        assertEquals(40, dnsAddresses(r).size)
        assertEquals("93.1.2.3", dnsAddresses(r)[3].hostAddress)
        assertTrue(dnsAddresses(r.copyOf(60)).size < 40)
        assertTrue(dnsAddresses(ByteArray(5)).isEmpty())

        val q = buildDnsQuery("example.com", 7)
        assertEquals(512, dnsUdpLimit(q))
        assertEquals(1232, dnsUdpLimit(q + byteArrayOf(0, 0, 41, 0x04, 0xD0.toByte(), 0, 0, 0, 0, 0, 0)))
        assertArrayEquals(r, fitDnsReply(r, 1232))
        val cut = fitDnsReply(r, 512)
        assertEquals(q.size, cut.size)
        assertEquals(0x83, cut[2].toInt() and 0xFF)
        assertEquals(0, cut[7].toInt())
        assertTrue(isDnsReplyFor(cut, cut.size, 7))
    }

    @Test
    fun http_bodies() {
        fun body(s: String) = String(readHttpBody(s.byteInputStream(Charsets.ISO_8859_1)))
        assertEquals("hello", body("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhelloNEXT"))
        assertEquals("hello", body("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n2\r\nhe\r\n3;x\r\nllo\r\n0\r\n\r\n"))
        for (bad in listOf(
            "HTTP/1.1 403 No\r\nContent-Length: 2\r\n\r\nno",
            "HTTP/1.1 200 OK\r\n\r\nx",
            "HTTP/1.1 200 OK\r\nContent-Length: 9\r\n\r\nx"
        )) {
            try {
                body(bad)
                throw AssertionError("accepted: $bad")
            } catch (_: IOException) {
            }
        }
    }

    @Test
    fun base64_matches_the_jdk() {
        for (n in 0..40) {
            val b = ByteArray(n) { (it * 37 + n).toByte() }
            assertEquals(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b), DohClient.base64Url(b))
        }
    }

    @Test
    fun report_names_every_counter() {
        assertEquals(9, Diagnostics.statLines(IntArray(9)).size)
    }
}
