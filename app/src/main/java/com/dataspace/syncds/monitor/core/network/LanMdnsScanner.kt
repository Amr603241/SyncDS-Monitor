package com.dataspace.syncds.monitor.core.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

data class DiscoveredServer(
    val host: String,
    val url: String,
    val port: Int = 8384,
)

@Singleton
class LanMdnsScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun scanPort8384(timeoutMs: Int = 550): List<DiscoveredServer> = withContext(Dispatchers.IO) {
        val found = Collections.synchronizedSet(linkedSetOf<DiscoveredServer>())
        val prefixes = localSubnetPrefixes()
        val candidates = linkedSetOf("10.0.2.2")
        for (prefix in prefixes) {
            for (host in 1..254) {
                candidates += "$prefix.$host"
            }
        }

        val gate = Semaphore(64)
        coroutineScope {
            val mdnsJob = async { discoverViaNsd(found) }
            candidates.map { ip ->
                async {
                    gate.withPermit {
                        if (isPortOpen(ip, 8384, timeoutMs)) {
                            val scheme = if (isPlainHttp(ip, 8384, timeoutMs + 150)) "http" else "https"
                            found += DiscoveredServer(host = ip, url = "$scheme://$ip:8384")
                        }
                    }
                }
            }.awaitAll()
            runCatching { mdnsJob.await() }
        }
        found.filter { !InviteCodec.isUnroutableHost(it.url) }
    }

    fun localSubnetPrefixes(): List<String> {
        val prefixes = linkedSetOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val parts = addr.hostAddress?.split(".") ?: continue
                        if (parts.size == 4) {
                            prefixes += "${parts[0]}.${parts[1]}.${parts[2]}"
                        }
                    }
                }
            }
        }
        return prefixes.toList()
    }

    private suspend fun discoverViaNsd(out: MutableSet<DiscoveredServer>) {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        val serviceTypes = listOf("_syncds._tcp.", "_syncthing._tcp.", "_http._tcp.")

        for (type in serviceTypes) {
            runCatching {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(serviceType: String) {}
                    override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                        if (type != "_http._tcp." || serviceInfo.serviceName.contains("sync", ignoreCase = true)) {
                            runCatching {
                                @Suppress("DEPRECATION")
                                nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                                    override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {}
                                    override fun onServiceResolved(si: NsdServiceInfo) {
                                        @Suppress("DEPRECATION")
                                        val host = si.host?.hostAddress ?: return
                                        if (InviteCodec.isUnroutableHost(host)) return
                                        val port = si.port.takeIf { it > 0 } ?: 8384
                                        val scheme = if (isPlainHttp(host, port, 350)) "http" else "https"
                                        out += DiscoveredServer(host = host, url = "$scheme://$host:$port", port = port)
                                    }
                                })
                            }
                        }
                    }
                    override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                    override fun onDiscoveryStopped(serviceType: String) {}
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                }
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
                listeners += listener
            }
        }
        if (listeners.isNotEmpty()) {
            delay(850)
            listeners.forEach { listener -> runCatching { nsd.stopServiceDiscovery(listener) } }
        }
    }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean =
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        }.getOrDefault(false)

    private fun isPlainHttp(ip: String, port: Int, timeoutMs: Int): Boolean =
        runCatching {
            Socket().use { socket ->
                socket.soTimeout = timeoutMs
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                val out = socket.getOutputStream()
                out.write("GET /rest/noauth/health HTTP/1.0\r\nHost: $ip\r\n\r\n".toByteArray())
                out.flush()
                val buf = ByteArray(16)
                val n = socket.getInputStream().read(buf)
                n > 0 && String(buf, 0, n).startsWith("HTTP/")
            }
        }.getOrDefault(false)
}
