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

data class DiscoveredLanServer(
    val host: String,
    val url: String,
    val port: Int = 8384,
)

@Singleton
class LanDiscoveryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    suspend fun scanPort8384(timeoutMs: Int = 350): List<DiscoveredLanServer> = withContext(Dispatchers.IO) {
        val discovered = Collections.synchronizedSet(linkedSetOf<DiscoveredLanServer>())
        val prefixes = localSubnetPrefixes()
        val candidates = linkedSetOf("127.0.0.1", "10.0.2.2")
        for (prefix in prefixes) {
            for (host in 1..254) {
                candidates += "$prefix.$host"
            }
        }

        val gate = Semaphore(64)
        coroutineScope {
            val nsdJob = async { discoverViaMdns(discovered) }
            candidates.map { ip ->
                async {
                    gate.withPermit {
                        if (isPortOpen(ip, 8384, timeoutMs)) {
                            val scheme = if (isHttpSyncDs(ip, 8384, timeoutMs + 150)) "http" else "https"
                            discovered += DiscoveredLanServer(host = ip, url = "$scheme://$ip:8384")
                        }
                    }
                }
            }.awaitAll()
            runCatching { nsdJob.await() }
        }
        discovered.toList()
    }

    private suspend fun discoverViaMdns(out: MutableSet<DiscoveredLanServer>) {
        runCatching {
            val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (serviceInfo.serviceName.contains("sync", ignoreCase = true)) {
                        runCatching {
                            @Suppress("DEPRECATION")
                            nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                                override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {}
                                override fun onServiceResolved(si: NsdServiceInfo) {
                                    @Suppress("DEPRECATION")
                                    val host = si.host?.hostAddress ?: return
                                    val port = si.port.takeIf { it > 0 } ?: 8384
                                    val scheme = if (isHttpSyncDs(host, port, 400)) "http" else "https"
                                    out += DiscoveredLanServer(host = host, url = "$scheme://$host:$port", port = port)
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
            nsd.discoverServices("_http._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
            delay(850)
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }

    fun localSubnetPrefixes(): List<String> {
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
