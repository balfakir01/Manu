package com.manu.dataguard.vpn

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class PacketsTest {

    // ---- helpers to build real packets -------------------------------------------------

    private fun name(host: String): ByteArray {
        val out = ByteArrayOutputStream()
        for (label in host.split('.')) {
            out.write(label.length)
            out.write(label.toByteArray(Charsets.US_ASCII))
        }
        out.write(0)
        return out.toByteArray()
    }

    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())

    /** DNS query for [host]; optionally with an EDNS OPT record like real phones send. */
    private fun dnsQuery(host: String, qtype: Int = 1, withOpt: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u16(0x1234))                       // id
        out.write(u16(0x0100))                       // standard query, recursion desired
        out.write(u16(1))                            // 1 question
        out.write(u16(0)); out.write(u16(0))
        out.write(u16(if (withOpt) 1 else 0))        // additional records
        out.write(name(host))
        out.write(u16(qtype)); out.write(u16(1))
        if (withOpt) {
            out.write(0); out.write(u16(41)); out.write(u16(4096))
            out.write(byteArrayOf(0, 0, 0, 0)); out.write(u16(0))
        }
        return out.toByteArray()
    }

    private fun ipv4Udp(
        payload: ByteArray,
        dstPort: Int = 53,
        protocol: Int = 17,
        version: Int = 4,
        src: ByteArray = byteArrayOf(10, 111, 222.toByte(), 1),
        dst: ByteArray = byteArrayOf(10, 111, 222.toByte(), 2),
        srcPort: Int = 40000,
    ): ByteArray {
        val total = 28 + payload.size
        val p = ByteArray(total)
        p[0] = ((version shl 4) or 5).toByte()
        p[2] = (total shr 8).toByte(); p[3] = total.toByte()
        p[8] = 64; p[9] = protocol.toByte()
        System.arraycopy(src, 0, p, 12, 4)
        System.arraycopy(dst, 0, p, 16, 4)
        p[20] = (srcPort shr 8).toByte(); p[21] = srcPort.toByte()
        p[22] = (dstPort shr 8).toByte(); p[23] = dstPort.toByte()
        p[24] = ((8 + payload.size) shr 8).toByte(); p[25] = (8 + payload.size).toByte()
        System.arraycopy(payload, 0, p, 28, payload.size)
        return p
    }

    private fun parse(p: ByteArray) = Packets.parseDnsQuery(p, p.size)

    private fun int16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    // ---- reading queries ---------------------------------------------------------------

    @Test fun parsesHostnameTypeAndPorts() {
        val q = parse(ipv4Udp(dnsQuery("Ads.Example.COM", qtype = 28)))!!
        assertEquals("ads.example.com", q.name)
        assertEquals(28, q.qtype)
        assertEquals(40000, q.srcPort)
        assertEquals(53, q.dstPort)
        assertEquals(12 + name("ads.example.com").size + 4, q.questionEnd)
    }

    @Test fun ignoresAnythingThatIsNotAUdpDnsQuery() {
        assertNull("HTTPS", parse(ipv4Udp(dnsQuery("a.com"), dstPort = 443)))
        assertNull("TCP", parse(ipv4Udp(dnsQuery("a.com"), protocol = 6)))
        assertNull("IPv6", parse(ipv4Udp(dnsQuery("a.com"), version = 6)))
        assertNull("too short", Packets.parseDnsQuery(ByteArray(20), 20))
    }

    @Test fun rejectsTruncatedOrMalformedQueriesWithoutCrashing() {
        val full = ipv4Udp(dnsQuery("tracker.example.com", withOpt = false))
        for (len in 0 until full.size - 4) {
            Packets.parseDnsQuery(full, len)                 // must never throw
        }
        assertNull(Packets.parseDnsQuery(full, full.size - 5))

        val dns = dnsQuery("a.com", withOpt = false)
        dns[12] = 0xC0.toByte()                              // compression pointer: invalid in a query
        assertNull(parse(ipv4Udp(dns)))

        val noQuestion = dnsQuery("a.com", withOpt = false).also { it[5] = 0 }
        assertNull(parse(ipv4Udp(noQuestion)))
    }

    // ---- answers we send back ----------------------------------------------------------

    @Test fun blockedAnswerIsNxdomainForTheSameQuestion() {
        val q = parse(ipv4Udp(dnsQuery("doubleclick.net")))!!
        val a = Packets.blockedAnswer(q)
        assertEquals("keeps the query id", 0x1234, int16(a, 0))
        assertEquals("response, recursion desired", 0x81, a[2].toInt() and 0xFF)
        assertEquals("NXDOMAIN", 3, a[3].toInt() and 0x0F)
        assertEquals(1, int16(a, 4))
        assertEquals("no answers", 0, int16(a, 6))
        assertEquals("EDNS record dropped", 0, int16(a, 10))
        assertEquals(q.questionEnd, a.size)
        assertArrayEquals(q.dns.copyOfRange(12, q.questionEnd), a.copyOfRange(12, a.size))
    }

    @Test fun failureAnswerIsServfail() {
        val q = parse(ipv4Udp(dnsQuery("a.com")))!!
        assertEquals(2, Packets.failureAnswer(q)[3].toInt() and 0x0F)
    }

    @Test fun wrappedAnswerGoesBackToTheAskingAppWithAValidChecksum() {
        val q = parse(ipv4Udp(dnsQuery("a.com")))!!
        val payload = Packets.blockedAnswer(q)
        val p = Packets.wrapAnswer(q, payload)

        assertEquals(0x45, p[0].toInt() and 0xFF)
        assertEquals(p.size, int16(p, 2))
        assertEquals(17, p[9].toInt())
        assertArrayEquals("from our DNS address", q.dstAddr, p.copyOfRange(12, 16))
        assertArrayEquals("to the app", q.srcAddr, p.copyOfRange(16, 20))
        assertEquals(53, int16(p, 20))
        assertEquals(40000, int16(p, 22))
        assertEquals(8 + payload.size, int16(p, 24))
        assertArrayEquals(payload, p.copyOfRange(28, p.size))

        var sum = 0
        for (i in 0 until 20 step 2) sum += int16(p, i)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        assertEquals("IPv4 header checksum", 0xFFFF, sum)
    }

    // ---- reading server addresses from upstream replies --------------------------------

    /** Reply: www.shop.com -> CNAME cdn.shop.net -> A 93.184.216.34, using name compression. */
    private fun cnameThenAReply(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u16(0x1234)); out.write(u16(0x8180))
        out.write(u16(1)); out.write(u16(2)); out.write(u16(0)); out.write(u16(0))
        out.write(name("www.shop.com")); out.write(u16(1)); out.write(u16(1))
        // CNAME, name = pointer to offset 12
        out.write(byteArrayOf(0xC0.toByte(), 12)); out.write(u16(5)); out.write(u16(1))
        out.write(byteArrayOf(0, 0, 1, 0))
        val target = name("cdn.shop.net")
        out.write(u16(target.size)); out.write(target)
        // A record
        out.write(byteArrayOf(0xC0.toByte(), 12)); out.write(u16(1)); out.write(u16(1))
        out.write(byteArrayOf(0, 0, 1, 0)); out.write(u16(4))
        out.write(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
        return out.toByteArray()
    }

    @Test fun findsTheAddressBehindACname() {
        assertArrayEquals(
            byteArrayOf(93, 184.toByte(), 216.toByte(), 34),
            Packets.firstIpv4(cnameThenAReply())
        )
    }

    @Test fun noAddressWhenThereIsNoARecord() {
        val q = parse(ipv4Udp(dnsQuery("a.com")))!!
        assertNull("blocked answers have none", Packets.firstIpv4(Packets.blockedAnswer(q)))

        val aaaaOnly = ByteArrayOutputStream().apply {
            write(u16(1)); write(u16(0x8180)); write(u16(1)); write(u16(1)); write(u16(0)); write(u16(0))
            write(name("v6.example")); write(u16(28)); write(u16(1))
            write(byteArrayOf(0xC0.toByte(), 12)); write(u16(28)); write(u16(1))
            write(byteArrayOf(0, 0, 0, 60)); write(u16(16)); write(ByteArray(16))
        }.toByteArray()
        assertNull(Packets.firstIpv4(aaaaOnly))
        assertNull(Packets.firstIpv4(ByteArray(5)))
    }

    @Test fun truncatedRepliesNeverCrash() {
        val reply = cnameThenAReply()
        for (len in 0..reply.size) {
            val r = Packets.firstIpv4(reply.copyOf(len))
            if (len < reply.size) assertNull("cut at $len", r) else assertNotNull(r)
        }
        // Absurd record counts with no data behind them.
        assertNull(Packets.firstIpv4(byteArrayOf(0, 1, 0x81.toByte(), 0x80.toByte(), -1, -1, -1, -1, 0, 0, 0, 0)))
    }
}
