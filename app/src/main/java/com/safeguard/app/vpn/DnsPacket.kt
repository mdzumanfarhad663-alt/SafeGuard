package com.safeguard.app.vpn

import java.io.ByteArrayOutputStream
import kotlin.random.Random

/** A DNS query read from an IPv4/UDP packet on the tun interface. */
class DnsQuery(
    val srcIp: ByteArray,
    val dstIp: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val dns: ByteArray,
    val qname: String,
    val qtype: Int,
    val questionEnd: Int
)

object DnsPacket {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val RCODE_OK = 0
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3

    private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    fun parse(buf: ByteArray, len: Int): DnsQuery? {
        try {
            if (len < 28) return null
            if ((buf[0].toInt() shr 4) and 0xF != 4) return null
            val ihl = (buf[0].toInt() and 0xF) * 4
            if ((buf[9].toInt() and 0xFF) != 17) return null
            if (len < ihl + 8) return null
            val src = buf.copyOfRange(12, 16)
            val dst = buf.copyOfRange(16, 20)
            val srcPort = u16(buf, ihl)
            val dstPort = u16(buf, ihl + 2)
            if (dstPort != 53) return null
            val udpLen = u16(buf, ihl + 4)
            val start = ihl + 8
            val dnsLen = minOf(udpLen - 8, len - start)
            if (dnsLen < 12) return null
            val dns = buf.copyOfRange(start, start + dnsLen)
            if ((dns[2].toInt() and 0x80) != 0) return null // not a query
            if (u16(dns, 4) < 1) return null
            var pos = 12
            val sb = StringBuilder()
            while (true) {
                if (pos >= dns.size) return null
                val l = dns[pos].toInt() and 0xFF
                if (l == 0) { pos++; break }
                if (l and 0xC0 != 0) return null
                if (pos + 1 + l > dns.size) return null
                if (sb.isNotEmpty()) sb.append('.')
                sb.append(String(dns, pos + 1, l, Charsets.US_ASCII))
                pos += l + 1
            }
            if (pos + 4 > dns.size) return null
            val qtype = u16(dns, pos)
            return DnsQuery(src, dst, srcPort, dstPort, dns, sb.toString().lowercase(), qtype, pos + 4)
        } catch (e: Exception) {
            return null
        }
    }

    /** Builds a DNS response for [q] with the given answers (type, rdata). */
    fun response(q: DnsQuery, rcode: Int, answers: List<Pair<Int, ByteArray>>, ttl: Int = 300): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(q.dns[0].toInt()); out.write(q.dns[1].toInt())
        out.write(0x80 or (q.dns[2].toInt() and 0x01)) // QR + RD copied
        out.write(0x80 or rcode)                         // RA + rcode
        out.write(0); out.write(1)                       // QDCOUNT
        out.write(0); out.write(answers.size)            // ANCOUNT
        repeat(4) { out.write(0) }                       // NSCOUNT, ARCOUNT
        out.write(q.dns, 12, q.questionEnd - 12)
        for ((type, rdata) in answers) {
            out.write(0xC0); out.write(0x0C)
            out.write(type shr 8); out.write(type and 0xFF)
            out.write(0); out.write(1)
            out.write(ttl ushr 24); out.write((ttl shr 16) and 0xFF); out.write((ttl shr 8) and 0xFF); out.write(ttl and 0xFF)
            out.write(rdata.size shr 8); out.write(rdata.size and 0xFF)
            out.write(rdata)
        }
        return out.toByteArray()
    }

    /** Wraps a DNS payload into an IPv4/UDP packet going back to the querying app. */
    fun wrap(q: DnsQuery, payload: ByteArray): ByteArray {
        val total = 28 + payload.size
        val p = ByteArray(total)
        p[0] = 0x45
        p[2] = (total shr 8).toByte(); p[3] = total.toByte()
        p[6] = 0x40
        p[8] = 64
        p[9] = 17
        System.arraycopy(q.dstIp, 0, p, 12, 4)
        System.arraycopy(q.srcIp, 0, p, 16, 4)
        var sum = 0
        for (i in 0 until 20 step 2) sum += u16(p, i)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val cs = sum.inv() and 0xFFFF
        p[10] = (cs shr 8).toByte(); p[11] = cs.toByte()
        p[20] = (q.dstPort shr 8).toByte(); p[21] = q.dstPort.toByte()
        p[22] = (q.srcPort shr 8).toByte(); p[23] = q.srcPort.toByte()
        val ul = 8 + payload.size
        p[24] = (ul shr 8).toByte(); p[25] = ul.toByte()
        // UDP checksum 0 = not computed (allowed for IPv4)
        System.arraycopy(payload, 0, p, 28, payload.size)
        return p
    }

    fun buildQuery(name: String, type: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val id = Random.nextInt(0, 0xFFFF)
        out.write(id shr 8); out.write(id and 0xFF)
        out.write(0x01); out.write(0x00)
        out.write(0); out.write(1)
        repeat(6) { out.write(0) }
        for (label in name.split('.')) {
            if (label.isEmpty()) continue
            val b = label.toByteArray(Charsets.US_ASCII)
            out.write(b.size); out.write(b)
        }
        out.write(0)
        out.write(type shr 8); out.write(type and 0xFF)
        out.write(0); out.write(1)
        return out.toByteArray()
    }

    private fun skipName(b: ByteArray, start: Int): Int {
        var pos = start
        while (pos < b.size) {
            val l = b[pos].toInt() and 0xFF
            if (l == 0) return pos + 1
            if (l and 0xC0 == 0xC0) return pos + 2
            pos += l + 1
        }
        return b.size
    }

    /** Extracts rdata of all records of [type] in the answer section. */
    fun answersOfType(resp: ByteArray, type: Int): List<ByteArray> {
        val res = ArrayList<ByteArray>()
        try {
            val qd = u16(resp, 4)
            val an = u16(resp, 6)
            var pos = 12
            repeat(qd) { pos = skipName(resp, pos) + 4 }
            repeat(an) {
                pos = skipName(resp, pos)
                val t = u16(resp, pos)
                val rdlen = u16(resp, pos + 8)
                val rstart = pos + 10
                if (rstart + rdlen > resp.size) return res
                if (t == type) res.add(resp.copyOfRange(rstart, rstart + rdlen))
                pos = rstart + rdlen
            }
        } catch (_: Exception) { }
        return res
    }
}
