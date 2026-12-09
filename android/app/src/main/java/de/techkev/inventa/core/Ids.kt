package de.techkev.inventa.core

import java.security.SecureRandom
import java.util.UUID

object Ids {
    private val random = SecureRandom()
    private const val BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

    /** Time-ordered UUIDv7 (RFC 9562). */
    fun uuid7(nowMs: Long = System.currentTimeMillis()): String {
        val rand = ByteArray(10).also(random::nextBytes)
        val msb = (nowMs and 0xFFFFFFFFFFFFL shl 16) or
            (0x7L shl 12) or
            ((rand[0].toLong() and 0x0F) shl 8) or (rand[1].toLong() and 0xFF)
        var lsb = 0L
        for (i in 2 until 10) lsb = (lsb shl 8) or (rand[i].toLong() and 0xFF)
        lsb = (lsb and 0x3FFFFFFFFFFFFFFFL) or (0x2L shl 62)
        return UUID(msb, lsb).toString()
    }

    /** 128 random bits as 22 base62 characters (same format as the server). */
    fun tagToken(): String {
        val bytes = ByteArray(16).also(random::nextBytes)
        var n = java.math.BigInteger(1, bytes)
        val sixtyTwo = java.math.BigInteger.valueOf(62)
        val out = StringBuilder()
        repeat(22) {
            val (q, r) = n.divideAndRemainder(sixtyTwo)
            out.append(BASE62[r.toInt()])
            n = q
        }
        return out.reverse().toString()
    }

    fun isBase62(s: String): Boolean = s.isNotEmpty() && s.all { it in BASE62 }
}

object TagUrl {
    private val pattern = Regex("""^https?://[^/\s]+(?:/[^\s]*?)?/t/([0-9A-Za-z]{16,32})/?(?:[?#].*)?$""")

    /** Extracts the tag token from "{base}/t/{token}", independent of host. */
    fun token(url: String?): String? = url?.trim()?.let { pattern.matchEntire(it)?.groupValues?.get(1) }

    fun build(baseUrl: String, token: String): String = "${baseUrl.trimEnd('/')}/t/$token"

    /** "https://inventa.example.org/t/abc…" → "https://inventa.example.org" (server address from a label). */
    fun baseUrl(url: String?): String? {
        if (token(url) == null) return null
        return url!!.trim().substringBeforeLast("/t/").trimEnd('/')
    }
}

fun formatNumber(number: Int?): String = if (number == null) "#neu" else "#" + number.toString().padStart(3, '0')
