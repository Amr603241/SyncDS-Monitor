package com.dataspace.syncds.monitor.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton

data class DiscoveredLanServer(
    val host: String,
    val url: String,
    val port: Int = 8384,
)

@Singleton
class LanDiscoveryScanner @Inject constructor() {

    suspend fun scanPort8384(timeoutMs: Int = 220): List<DiscoveredLanServer> = withContext(Dispatchers.IO) {
        val prefixes = localSubnetPrefixes()
        val candidates = linkedSetOf("127.0.0.1", "10.0.2.2")
        for (prefix in prefixes) {
            for (host in 1..254) {
                candidates += "$prefix.$host"
            }
        }

        coroutineScope {
            candidates.chunked(32).flatMap { batch ->
                batch.map { ip ->
                    async {
                        if (isPortOpen(ip, 8384, timeoutMs)) {
                            val scheme = if (isHttpSyncDs(ip, 8384, timeoutMs + 200)) "http" else "https"
                            DiscoveredLanServer(host = ip, url = "$scheme://$ip:8384")
                        } else {
                            null
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        }
    }

    private fun localSubnetPrefixes(): List<String> {
        val out = linkedSetOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val parts = addr.hostAddress?.split(".") ?: continue
                        if (parts.size == 4) {
                            out += "${parts[0]}.${parts[1]}.${parts[2]}"
                        }
                    }
                }
            }
        }
        return out.toList()
    }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean = runCatching {
        Socket().use { sock ->
            sock.connect(InetSocketAddress(ip, port), timeoutMs)
            true
        }
    }.getOrDefault(false)

    private fun isHttpSyncDs(ip: String, port: Int, timeoutMs: Int): Boolean = runCatching {
        val conn = java.net.URL("http://$ip:$port/rest/noauth/lock").openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.requestMethod = "GET"
        val code = conn.responseCode
        conn.disconnect()
        code in 200..499
    }.getOrDefault(false)
}
