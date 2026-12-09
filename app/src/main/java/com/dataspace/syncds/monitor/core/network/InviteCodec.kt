package com.dataspace.syncds.monitor.core.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLDecoder
import java.util.Base64

data class ParsedInvite(
    val lanUrl: String = "",
    val wanUrl: String = "",
    val wanUrls: List<String> = emptyList(),
    val apiKey: String = "",
    val certSha256: String? = null,
    val name: String = "",
    val macAddress: String = "",
    val clipboardKey: String = "",
)

object InviteCodec {

    private val defaultJson = Json { ignoreUnknownKeys = true }

    fun isUnroutableHost(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return true
        if (trimmed.any { it == '\r' || it == '\n' || it == '\u0000' } || trimmed.contains("..")) {
            return true
        }
        if (trimmed.contains("://")) {
            val scheme = trimmed.substringBefore("://").lowercase()
            if (scheme != "http" && scheme != "https") return true
        } else if (trimmed.contains(":") && trimmed.substringBefore(":").lowercase() in setOf("javascript", "file", "data", "content", "intent")) {
            return true
        }
        val host = runCatching {
            val withScheme = if (trimmed.contains("://")) trimmed else "http://$trimmed"
            URI(withScheme).host?.lowercase()?.trim('[', ']')
        }.getOrNull() ?: trimmed.substringBefore(":").lowercase().trim('[', ']')
        return host.isEmpty() ||
            host == "0.0.0.0" ||
            host == "::" ||
            host == "::1" ||
            host == "localhost" ||
            host.startsWith("127.") ||
            host.startsWith("169.254.")
    }

    fun sanitizeUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty() || isUnroutableHost(trimmed)) return ""
        return normalizeBaseUrl(trimmed)
    }

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "Server URL cannot be empty" }
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val isPrivateIp = trimmed.startsWith("192.168.") ||
            trimmed.startsWith("10.") ||
            trimmed.startsWith("172.")
        val withScheme = if (isPrivateIp) "http://$trimmed" else "https://$trimmed"
        return if (isPrivateIp && !trimmed.contains(":")) "$withScheme:8384" else withScheme
    }

    fun isLanUrl(url: String): Boolean {
        val host = runCatching { URI(url).host.orEmpty().lowercase().trim('[', ']') }.getOrDefault("")
        if (host.startsWith("192.168.") || host.startsWith("10.") || host.endsWith(".local")) return true
        if (host.startsWith("172.")) {
            val secondOctet = host.removePrefix("172.").substringBefore('.').toIntOrNull()
            return secondOctet != null && secondOctet in 16..31
        }
        return false
    }

    fun extractInviteToken(raw: String): String {
        val trimmed = raw.trim()
        val stinv2Idx = trimmed.indexOf("STINV2:", ignoreCase = true)
        if (stinv2Idx >= 0) {
            return trimmed.substring(stinv2Idx).substringBefore(' ').substringBefore('\n').trim()
        }
        val stinvIdx = trimmed.indexOf("STINV1:", ignoreCase = true)
        if (stinvIdx >= 0) {
            return trimmed.substring(stinvIdx).substringBefore(' ').substringBefore('\n').trim()
        }
        val uriIdx = trimmed.indexOf("syncds://pair", ignoreCase = true)
        if (uriIdx >= 0) {
            return trimmed.substring(uriIdx).substringBefore(' ').substringBefore('\n').trim()
        }
        return trimmed
    }

    fun parseStinv2(raw: String, clientPrivateKey: ByteArray, json: Json = defaultJson): ParsedInvite? {
        val token = extractInviteToken(raw)
        if (!token.startsWith("STINV2:", ignoreCase = true)) return null
        val decryptedJson = com.dataspace.syncds.monitor.core.security.SyncDsCrypto.openStinv2(token, clientPrivateKey)
            ?: return null
        return parse(decryptedJson, json)
    }

    fun parse(raw: String, json: Json = defaultJson): ParsedInvite? {
        if (raw.any { it == '\r' || it == '\n' || it == '\u0000' }) return null
        val trimmed = extractInviteToken(raw)
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("STINV1:", ignoreCase = true)) {
            return runCatching {
                val b64 = trimmed.substring(7).replace("\\s+".toRegex(), "")
                    .replace('-', '+')
                    .replace('_', '/')
                val padded = when (b64.length % 4) {
                    2 -> "$b64=="
                    3 -> "$b64="
                    else -> b64
                }
                val decoded = String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
                val obj = json.parseToJsonElement(decoded).jsonObject
                val primaryWan = sanitizeUrl(obj["wanUrl"]?.jsonPrimitive?.content.orEmpty())
                val multiWan = obj["wanUrls"]?.jsonPrimitive?.content.orEmpty()
                    .split(",")
                    .mapNotNull { sanitizeUrl(it).takeIf(String::isNotBlank) }
                    .let { list -> if (primaryWan.isNotBlank()) (listOf(primaryWan) + list).distinct() else list }
                ParsedInvite(
                    lanUrl = sanitizeUrl(obj["lanUrl"]?.jsonPrimitive?.content.orEmpty()),
                    wanUrl = primaryWan,
                    wanUrls = multiWan,
                    apiKey = obj["apiKey"]?.jsonPrimitive?.content.orEmpty(),
                    certSha256 = obj["tlsCertSha256"]?.jsonPrimitive?.content?.ifBlank { null },
                    name = obj["deviceName"]?.jsonPrimitive?.content.orEmpty(),
                    macAddress = obj["macAddress"]?.jsonPrimitive?.content.orEmpty(),
                    clipboardKey = obj["clipboardKey"]?.jsonPrimitive?.content.orEmpty(),
                )
            }.getOrNull()
        }

        if (trimmed.startsWith("syncds://", ignoreCase = true) ||
            (trimmed.startsWith("https://", ignoreCase = true) && trimmed.contains("/syncds/pair"))
        ) {
            return runCatching {
                val query = trimmed.substringAfter("?", "")
                val params = query.split("&").mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null
                    else URLDecoder.decode(part.substring(0, idx), "UTF-8") to
                        URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                }.toMap()
                ParsedInvite(
                    lanUrl = sanitizeUrl(params["url"].orEmpty()),
                    wanUrl = sanitizeUrl(params["fallback"].orEmpty()),
                    apiKey = params["key"].orEmpty(),
                    certSha256 = params["cert"]?.ifBlank { null },
                    name = params["name"].orEmpty(),
                    macAddress = params["mac"].orEmpty(),
                )
            }.getOrNull()
        }

        if (trimmed.startsWith("{")) {
            return runCatching {
                val obj = json.parseToJsonElement(trimmed).jsonObject
                ParsedInvite(
                    lanUrl = sanitizeUrl(
                        obj["url"]?.jsonPrimitive?.content
                            ?: obj["lanUrl"]?.jsonPrimitive?.content.orEmpty(),
                    ),
                    wanUrl = sanitizeUrl(
                        obj["fallbackUrl"]?.jsonPrimitive?.content
                            ?: obj["wanUrl"]?.jsonPrimitive?.content.orEmpty(),
                    ),
                    apiKey = obj["apiKey"]?.jsonPrimitive?.content.orEmpty(),
                    certSha256 = obj["tlsCertSha256"]?.jsonPrimitive?.content?.ifBlank { null },
                    name = obj["name"]?.jsonPrimitive?.content
                        ?: obj["deviceName"]?.jsonPrimitive?.content.orEmpty(),
                    macAddress = obj["macAddress"]?.jsonPrimitive?.content.orEmpty(),
                )
            }.getOrNull()
        }
        return null
    }
}
