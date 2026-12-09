package com.dataspace.syncds.monitor

import com.dataspace.syncds.monitor.core.network.InviteCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class InviteCodecTest {

    @Test
    fun `parses STINV1 token cleanly`() {
        val rawJson = """
            {"lanUrl":"http://192.168.8.101:8384","wanUrl":"https://sync.example.com","apiKey":"secret-123","tlsCertSha256":"AABBCC","deviceName":"PC-Home"}
        """.trimIndent()
        val token = "STINV1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(rawJson.toByteArray())
        val parsed = InviteCodec.parse(token)
        assertNotNull(parsed)
        assertEquals("http://192.168.8.101:8384", parsed!!.lanUrl)
        assertEquals("https://sync.example.com", parsed.wanUrl)
        assertEquals("secret-123", parsed.apiKey)
        assertEquals("AABBCC", parsed.certSha256)
        assertEquals("PC-Home", parsed.name)
    }

    @Test
    fun `parses syncds deep link and strips unroutable 0_0_0_0`() {
        val link = "syncds://pair?url=http%3A%2F%2F0.0.0.0%3A8384&fallback=https%3A%2F%2Ftunnel.trycloudflare.com&key=k1&name=Desk"
        val parsed = InviteCodec.parse(link)
        assertNotNull(parsed)
        assertEquals("", parsed!!.lanUrl)
        assertEquals("https://tunnel.trycloudflare.com", parsed.wanUrl)
        assertEquals("k1", parsed.apiKey)
    }

    @Test
    fun `parses QR JSON and rejects localhost and wildcard hosts`() {
        assertTrue(InviteCodec.isUnroutableHost("http://0.0.0.0:8384"))
        assertTrue(InviteCodec.isUnroutableHost("http://127.0.0.1:8384"))
        assertTrue(InviteCodec.isUnroutableHost("localhost:8384"))
        assertTrue(InviteCodec.isUnroutableHost("http://[::]:8384"))
        assertTrue(InviteCodec.isUnroutableHost("http://169.254.12.3:8384"))
        assertFalse(InviteCodec.isUnroutableHost("http://192.168.8.101:8384"))
        assertFalse(InviteCodec.isUnroutableHost("https://node.trycloudflare.com"))

        val json = """{"url":"http://127.0.0.1:8384","fallbackUrl":"https://node.trycloudflare.com","apiKey":"abc"}"""
        val parsed = InviteCodec.parse(json)!!
        assertEquals("", parsed.lanUrl)
        assertEquals("https://node.trycloudflare.com", parsed.wanUrl)
        assertEquals("abc", parsed.apiKey)
    }

    @Test
    fun `rejects malicious schemes CRLF and traversal payloads`() {
        assertTrue(InviteCodec.isUnroutableHost("javascript:alert(1)"))
        assertTrue(InviteCodec.isUnroutableHost("file:///etc/passwd"))
        assertTrue(InviteCodec.isUnroutableHost("https://sync.example.com/../admin"))
        assertTrue(InviteCodec.isUnroutableHost("https://sync.example.com\r\nX-Evil: 1"))
        assertEquals("", InviteCodec.sanitizeUrl("javascript:alert(1)"))
        assertEquals("", InviteCodec.sanitizeUrl("file:///data/local/tmp"))
    }
}
