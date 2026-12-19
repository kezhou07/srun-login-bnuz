package com.kezhou07.srunlogin.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class SrunProtocolTest {

    @Test
    fun xEncodeMatchesPythonVector() {
        val payload = "{\"username\":\"202500000000@cmcc\"," +
            "\"password\":\"secret\"," +
            "\"ip\":\"172.31.8.99\"," +
            "\"acid\":\"8\"," +
            "\"enc_ver\":\"srun_bx1\"}"
        val token = "a3b6595233c3e2934fb48868eb053fdf9ed91369"
        val expected = "e3cde2e9d09c5f8f1fb236e8a7777f8539cbf323a54e0e9527e2" +
            "8feda3b36d2708d6a2f8f398e5b6a7a9a45e3323efea8c846a5fd3058a5f3" +
            "91b88ad8e4a070ae39bf6fb966741c84c0650ea20d3b1744549a758dabf82311" +
            "9f626cebd32edadda5b3d4449eaa75d8e95e705"
        assertEquals(expected, SrunProtocol.hex(SrunProtocol.xEncode(payload, token)))
    }

    @Test
    fun qb64UsesSrunAlphabet() {
        val data = byteArrayOf(0x00, 0x01, 0x02, 0xFE.toByte(), 0xFF.toByte()) +
            "hello".toByteArray(Charsets.UTF_8)
        assertEquals("LLPoAw5/1a6bWv==", SrunProtocol.qb64(data))
    }

    @Test
    fun hmacMd5MatchesRfc2202() {
        val key = ByteArray(16) { 0x0B }
        assertEquals(
            "9294727a3638bb1c13f48ef8158bfc9d",
            SrunProtocol.hmacMd5Hex(key, "Hi There".toByteArray(Charsets.UTF_8))
        )
    }

    @Test
    fun checksumMatchesPythonVector() {
        assertEquals(
            "6f2045061ac8dd35e87c026038d72c4f872125fb",
            SrunProtocol.makeChksum(
                "abc", "user@cmcc", "deadbeef", "8",
                "1.2.3.4", "200", "1", "{SRBX1}xyz"
            )
        )
    }

    @Test
    fun sha1HexMatchesKnownVector() {
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", SrunProtocol.sha1Hex("abc"))
    }

    @Test
    fun macLogoutSignMatchesPortalFormula() {
        assertEquals(
            "db23e3e5da098918792cae9727f47684a9502bed",
            SrunProtocol.macLogoutSign("1700000000", "20231234", "10.1.2.3", "1")
        )
    }

    @Test
    fun jsonEscapingMatchesPythonEnsureAscii() {
        assertEquals("\"中文\"".replace("中文", "\\u4e2d\\u6587"), SrunProtocol.jsonQuote("中文"))
        assertEquals("\"\\ud83d\\ude00\"", SrunProtocol.jsonQuote("\uD83D\uDE00"))
        assertEquals("\"a\\\"b\\\\c\\n\"", SrunProtocol.jsonQuote("a\"b\\c\n"))
        assertEquals("\"/\"", SrunProtocol.jsonQuote("/"))
    }

    @Test
    fun rawJsonKeepsPythonFieldOrderAndEscaping() {
        val raw = SrunProtocol.buildRawJson("2025中", "a\"b\\c\n", "1.2.3.4", "8")
        val expected = "{\"username\":\"2025\\u4e2d\"," +
            "\"password\":\"a\\\"b\\\\c\\n\"," +
            "\"ip\":\"1.2.3.4\"," +
            "\"acid\":\"8\"," +
            "\"enc_ver\":\"srun_bx1\"}"
        assertEquals(expected, raw)
    }
}
