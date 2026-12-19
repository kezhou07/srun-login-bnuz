package com.kezhou07.srunlogin.protocol

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-JVM implementation of the Srun protocol's cryptography and checksum.
 * Kept free of Android imports so it can be unit tested on any JVM.
 */
object SrunProtocol {
    const val N = "200"
    const val TYPE = "1"

    private const val STD_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val SRUN_ALPHABET =
        "LVoJPiCN2R8G90yg+hmFHuacZ1OWMnrsSTXkYpUq/3dlbfKwv6xztjI7DeBE45QA"

    // 0x9E3779B9 as a signed 32-bit integer. Kotlin/JVM Int arithmetic wraps,
    // which matches the original Python `& 0xFFFFFFFF` masks bit-for-bit.
    private const val C = -1640531527

    data class AuthFields(
        val hmd5: String,
        val passwordField: String,
        val info: String,
        val chksum: String,
    )

    fun qb64(data: ByteArray): String {
        val standard = Base64.getEncoder().encodeToString(data)
        val out = StringBuilder(standard.length)
        for (ch in standard) {
            if (ch == '=') {
                out.append(ch)
                continue
            }
            val index = STD_ALPHABET.indexOf(ch)
            out.append(if (index >= 0) SRUN_ALPHABET[index] else ch)
        }
        return out.toString()
    }

    fun hmacMd5Hex(key: ByteArray, message: ByteArray): String {
        val mac = Mac.getInstance("HmacMD5")
        mac.init(SecretKeySpec(key, "HmacMD5"))
        return hex(mac.doFinal(message))
    }

    fun hmacMd5Hex(key: String, message: String): String =
        hmacMd5Hex(key.toByteArray(Charsets.UTF_8), message.toByteArray(Charsets.UTF_8))

    fun jsonQuote(value: String): String {
        val out = StringBuilder(value.length + 2)
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> {
                    if (ch.code < 0x20 || ch.code > 0x7e) {
                        out.append("\\u")
                        out.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        out.append('"')
        return out.toString()
    }

    fun buildRawJson(username: String, password: String, ip: String, acid: String): String =
        "{\"username\":${jsonQuote(username)}," +
            "\"password\":${jsonQuote(password)}," +
            "\"ip\":${jsonQuote(ip)}," +
            "\"acid\":${jsonQuote(acid)}," +
            "\"enc_ver\":\"srun_bx1\"}"

    fun xEncode(msg: String, key: String): ByteArray {
        if (msg.isEmpty()) return ByteArray(0)
        val pwd = sencode(msg, true)
        val keyWords = sencode(key, false)
        val pwdk = IntArray(4) { if (it < keyWords.size) keyWords[it] else 0 }

        val n = pwd.size - 1
        var z = pwd[n]
        var y = pwd[0]
        var d = 0
        val rounds = 6 + 52 / (n + 1)
        repeat(rounds) {
            d += C
            val e = (d ushr 2) and 3
            for (p in 0 until n) {
                y = pwd[p + 1]
                val m = ((z ushr 5) xor (y shl 2)) +
                    (((y ushr 3) xor (z shl 4)) xor (d xor y))
                pwd[p] = pwd[p] + m + (pwdk[(p and 3) xor e] xor z)
                z = pwd[p]
            }
            y = pwd[0]
            val m = ((z ushr 5) xor (y shl 2)) +
                (((y ushr 3) xor (z shl 4)) xor (d xor y))
            pwd[n] = pwd[n] + m + (pwdk[(n and 3) xor e] xor z)
            z = pwd[n]
        }

        val out = ByteArray(pwd.size * 4)
        for (i in pwd.indices) {
            val word = pwd[i]
            out[i * 4] = (word and 0xff).toByte()
            out[i * 4 + 1] = ((word ushr 8) and 0xff).toByte()
            out[i * 4 + 2] = ((word ushr 16) and 0xff).toByte()
            out[i * 4 + 3] = ((word ushr 24) and 0xff).toByte()
        }
        return out
    }

    private fun sencode(msg: String, appendLength: Boolean): IntArray {
        val words = ArrayList<Int>((msg.length + 3) / 4 + if (appendLength) 1 else 0)
        var i = 0
        while (i < msg.length) {
            var word = 0
            for (j in 0..3) {
                val code = if (i + j < msg.length) msg[i + j].code else 0
                word = word or (code shl (8 * j))
            }
            words.add(word)
            i += 4
        }
        if (appendLength) words.add(msg.length)
        return words.toIntArray()
    }

    fun makeChksum(
        token: String,
        username: String,
        hmd5: String,
        acid: String,
        ip: String,
        n: String,
        type: String,
        info: String,
    ): String {
        val joined = token + username + token + hmd5 + token + acid + token + ip +
            token + n + token + type + token + info
        val digest = MessageDigest.getInstance("SHA-1").digest(joined.toByteArray(Charsets.UTF_8))
        return hex(digest)
    }

    fun sha1Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest(text.toByteArray(Charsets.UTF_8))
        return hex(digest)
    }

    /**
     * Signature used by the portal's MacAuth logout endpoint:
     * SHA1(time + username + ip + unbind + time).
     */
    fun macLogoutSign(
        time: String,
        username: String,
        ip: String,
        unbind: String,
    ): String = sha1Hex(time + username + ip + unbind + time)

    fun buildAuth(
        username: String,
        password: String,
        ip: String,
        acid: String,
        token: String,
        n: String = N,
        type: String = TYPE,
    ): AuthFields {
        val hmd5 = hmacMd5Hex(token, password)
        val raw = buildRawJson(username, password, ip, acid)
        val info = "{SRBX1}" + qb64(xEncode(raw, token))
        val chksum = makeChksum(token, username, hmd5, acid, ip, n, type, info)
        return AuthFields(hmd5, "{MD5}$hmd5", info, chksum)
    }

    fun hex(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val value = b.toInt() and 0xff
            out.append(digits[value ushr 4])
            out.append(digits[value and 0x0f])
        }
        return out.toString()
    }
}
