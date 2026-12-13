package io.github.srxnvseid.goodbyedpi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class NetworkHealthTest {

    @Test
    fun dnsQueryHasHeaderQuestionAndId() {
        val q = buildDnsQuery("www.google.com", 0x1234)
        assertEquals(0x12, q[0].toInt() and 0xFF)
        assertEquals(0x34, q[1].toInt() and 0xFF)
        assertEquals(0x01, q[2].toInt()) // recursion desired
        assertEquals(1, q[5].toInt()) // one question
        val name = byteArrayOf(3) + "www".toByteArray() + byteArrayOf(6) + "google".toByteArray() +
            byteArrayOf(3) + "com".toByteArray() + byteArrayOf(0)
        assertArrayEquals(name, q.copyOfRange(12, 12 + name.size))
        assertEquals(12 + name.size + 4, q.size)
    }

    @Test
    fun replyMustMatchIdAndBeAResponse() {
        val q = buildDnsQuery("example.com", 0xBEEF)
        assertFalse(isDnsReplyFor(q, q.size, 0xBEEF)) // a query is not a reply
        val r = q.copyOf()
        r[2] = (r[2].toInt() or 0x80).toByte()
        assertTrue(isDnsReplyFor(r, r.size, 0xBEEF))
        assertFalse(isDnsReplyFor(r, r.size, 0xBEEE))
        assertFalse(isDnsReplyFor(r, 11, 0xBEEF))
    }

    @Test
    fun systemDnsDropsLoopbackLinkLocalAndOwnResolver() {
        val list = listOf(
            "192.168.1.1", "127.0.0.1", "10.10.10.53", "fe80::1", "2001:db8::53", "192.168.1.1", "fd00::53"
        ).map { InetAddress.getByName(it) }
        val expected = listOf("192.168.1.1", "2001:db8::53").map { InetAddress.getByName(it).hostAddress }
        assertEquals(expected, usableSystemDns(list))
    }

    @Test
    fun fakeStateCodesMatchEngine() {
        assertEquals(FakeState.ACTIVE, FakeState.fromCode(0))
        assertEquals(FakeState.OFF_KERNEL, FakeState.fromCode(1))
        assertEquals(FakeState.OFF_AUTO, FakeState.fromCode(2))
        assertEquals(FakeState.OFF_USER, FakeState.fromCode(3))
        assertTrue(FakeState.OFF_KERNEL.isCompatibilityMode)
        assertTrue(FakeState.OFF_AUTO.isCompatibilityMode)
        assertFalse(FakeState.OFF_USER.isCompatibilityMode)
        assertFalse(FakeState.ACTIVE.isCompatibilityMode)
    }
}
