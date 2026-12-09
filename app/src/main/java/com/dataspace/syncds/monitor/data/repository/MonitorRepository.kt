package com.dataspace.syncds.monitor.data.repository

import android.content.Context
import com.dataspace.syncds.monitor.core.network.ConnectionResolver
import com.dataspace.syncds.monitor.core.network.InviteCodec
import com.dataspace.syncds.monitor.core.network.PathKind
import com.dataspace.syncds.monitor.core.network.UntrustedServerCertException
import com.dataspace.syncds.monitor.core.security.VaultStorage
import com.dataspace.syncds.monitor.data.local.ServerProfileDao
import com.dataspace.syncds.monitor.data.local.ServerProfileEntity
import com.dataspace.syncds.monitor.data.remote.AddFolderRequestDto
import com.dataspace.syncds.monitor.data.remote.BrowseEntryDto
import com.dataspace.syncds.monitor.data.remote.MonitorPairRequestDto
import com.dataspace.syncds.monitor.data.remote.PairJoinRequestDto
import com.dataspace.syncds.monitor.data.remote.RemoteAuditEntryDto
import com.dataspace.syncds.monitor.data.remote.RemoteTelemetryDto
import com.dataspace.syncds.monitor.data.remote.ShareLinkRequestDto
import com.dataspace.syncds.monitor.data.remote.ShieldStatusDto
import com.dataspace.syncds.monitor.data.remote.SyncDsCommandRequestDto
import com.dataspace.syncds.monitor.data.remote.TunnelStartRequestDto
import com.dataspace.syncds.monitor.data.remote.TunnelStatusDto
import com.dataspace.syncds.monitor.data.remote.VirtualFileOpRequestDto
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.asRequestBody
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class DeviceItem(
    val id: String,
    val name: String,
    val connected: Boolean,
    val paused: Boolean,
    val transport: String,
    val address: String,
)

data class FolderItem(
    val id: String,
    val label: String,
    val path: String,
    val state: String,
    val paused: Boolean,
    val inSyncPct: Int,
    val globalFiles: Long,
    val needFiles: Long,
    val errors: Long,
)

data class DashboardSnapshot(
    val serverName: String,
    val healthScore: Int,
    val healthStatus: String,
    val summary: String,
    val pathKind: PathKind?,
    val latencyMs: Long?,
    val hasWanFallback: Boolean,
    val connectedDevices: Int,
    val totalDevices: Int,
    val syncingFolders: Int,
    val totalFolders: Int,
    val inBytesTotal: Long,
    val outBytesTotal: Long,
    val macAddress: String = "",
    val tunnel: TunnelStatusDto = TunnelStatusDto(),
    val shield: ShieldStatusDto = ShieldStatusDto(),
    val devices: List<DeviceItem>,
    val folders: List<FolderItem>,
)

@Singleton
class MonitorRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val serverDao: ServerProfileDao,
    private val vault: VaultStorage,
    private val resolver: ConnectionResolver,
) {
    val activePath: StateFlow<PathKind?> = resolver.activePath
    val lastLatencyMs: StateFlow<Long?> = resolver.lastLatencyMs

    suspend fun switchPath(kind: PathKind): Boolean {
        val srv = serverDao.getActive() ?: return false
        return resolver.preferPath(srv.id, kind, srv.lanUrl, srv.wanUrl)
    }

    fun observeServers(): Flow<List<ServerProfileEntity>> = serverDao.observeAll()
    fun observeActiveServer(): Flow<ServerProfileEntity?> = serverDao.observeActive()

    suspend fun setActiveServer(id: String) {
        serverDao.setActive(id)
    }

    suspend fun updateWanUrl(serverId: String, newWanUrlsRaw: String) {
        val existing = serverDao.getById(serverId) ?: return
        val list = newWanUrlsRaw.split(",")
            .mapNotNull { InviteCodec.sanitizeUrl(it).takeIf(String::isNotBlank) }
            .distinct()
        val primary = list.firstOrNull().orEmpty()
        serverDao.upsert(
            existing.copy(
                wanUrl = primary,
                wanUrls = list.joinToString(","),
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun deleteServer(serverId: String) {
        val wasActive = serverDao.getActive()?.id == serverId
        serverDao.deleteById(serverId)
        vault.deleteServerSecrets(serverId)
        if (wasActive) {
            val remaining = serverDao.getActive()
            if (remaining == null) {
                // Handled reactively by observeActiveServer -> switches to ConnectScreen.
            }
        }
    }

    suspend fun connectAndSave(
        name: String,
        lanUrl: String,
        wanUrl: String,
        apiKey: String,
        macAddress: String = "",
        extraWanUrls: List<String> = emptyList(),
        pinnedFingerprint: String? = null,
    ): ServerProfileEntity {
        val cleanLan = InviteCodec.sanitizeUrl(lanUrl)
        val cleanWan = InviteCodec.sanitizeUrl(wanUrl)
        val allWans = (listOf(cleanWan) + extraWanUrls)
            .mapNotNull { InviteCodec.sanitizeUrl(it).takeIf(String::isNotBlank) }
            .distinct()
        val result = resolver.raceConnect(
            lanUrl = cleanLan,
            wanUrl = allWans.firstOrNull().orEmpty(),
            apiKey = apiKey,
            pinnedFingerprint = pinnedFingerprint,
            extraWanUrls = allWans.drop(1),
            block = { svc, _ -> svc.getSystemStatus() },
        )

        val id = UUID.randomUUID().toString()
        vault.saveApiKey(id, apiKey.trim())
        if (!pinnedFingerprint.isNullOrBlank()) {
            vault.saveCertFingerprint(id, pinnedFingerprint)
        }
        val finalLan = cleanLan.ifBlank { if (InviteCodec.isLanUrl(result.url)) result.url else "" }
        val mergedWans = if (!InviteCodec.isLanUrl(result.url)) (listOf(result.url) + allWans).distinct() else allWans
        val finalWan = mergedWans.firstOrNull().orEmpty()
        val lanKey = if (result.pathKind == PathKind.LAN) resolver.currentLanNetworkKey() else ""
        val entity = ServerProfileEntity(
            id = id,
            name = name.ifBlank { result.value.myID.take(7) },
            lanUrl = finalLan,
            wanUrl = finalWan,
            wanUrls = mergedWans.joinToString(","),
            macAddress = macAddress.trim(),
            lanNetworkKey = lanKey,
            updatedAt = System.currentTimeMillis(),
            isActive = true,
        )
        serverDao.upsert(entity)
        serverDao.setActive(id)
        return entity
    }

    suspend fun pairWithPin(
        candidateUrls: List<String>,
        pin: String,
        name: String = "",
        extraWanUrl: String = "",
        pinnedFingerprint: String? = null,
    ): ServerProfileEntity {
        val sanitized = candidateUrls.mapNotNull { InviteCodec.sanitizeUrl(it).takeIf(String::isNotBlank) }.distinct()
        if (sanitized.isEmpty()) {
            throw IOException("لم يُعثر على خادم Sync DS. أدخل رابط النفق الخارجي أو تأكد من الشبكة المحلية.")
        }

        var lastErr: Throwable? = null
        for (base in sanitized) {
            var capturedFp = pinnedFingerprint
            try {
                val (resolvedUrl, pairResp) = callPairWithTofuFallback(base, pin, pinnedFingerprint) { leafFp ->
                    capturedFp = leafFp
                }
                val respLan = InviteCodec.sanitizeUrl(pairResp.lanUrl)
                val respWan = InviteCodec.sanitizeUrl(pairResp.wanUrl)
                    .ifBlank { InviteCodec.sanitizeUrl(extraWanUrl) }
                    .ifBlank { if (!InviteCodec.isLanUrl(resolvedUrl) && resolvedUrl != respLan) resolvedUrl else "" }
                val finalCert = pairResp.tlsCertSha256.ifBlank { capturedFp.orEmpty() }.ifBlank { null }

                return connectAndSave(
                    name = name.ifBlank { pairResp.deviceName },
                    lanUrl = respLan.ifBlank { if (InviteCodec.isLanUrl(resolvedUrl)) resolvedUrl else "" },
                    wanUrl = respWan,
                    apiKey = pairResp.apiKey,
                    macAddress = pairResp.macAddress,
                    pinnedFingerprint = finalCert,
                )
            } catch (certEx: UntrustedServerCertException) {
                throw certEx
            } catch (t: Throwable) {
                lastErr = t
            }
        }
        throw lastErr ?: IOException("فشل الاقتران برمز الـ 6 أرقام.")
    }

    private suspend fun callPairWithTofuFallback(
        url: String,
        pin: String,
        pinnedFp: String?,
        onLeafCaptured: (String) -> Unit,
    ): Pair<String, com.dataspace.syncds.monitor.data.remote.MonitorPairResponseDto> {
        suspend fun attempt(targetUrl: String): com.dataspace.syncds.monitor.data.remote.MonitorPairResponseDto {
            return try {
                resolver.buildService(targetUrl, apiKey = null, pinnedFingerprint = pinnedFp, connectTimeoutMs = 3000L)
                    .postMonitorPair(MonitorPairRequestDto(pin))
            } catch (certEx: UntrustedServerCertException) {
                if (pinnedFp != null) throw certEx
                val leaf = certEx.sha256Fingerprint
                val resp = resolver.buildService(targetUrl, apiKey = null, pinnedFingerprint = leaf, connectTimeoutMs = 3000L)
                    .postMonitorPair(MonitorPairRequestDto(pin))
                if (resp.tlsCertSha256.isNotBlank() &&
                    VaultStorage.normalizeFingerprint(resp.tlsCertSha256) != VaultStorage.normalizeFingerprint(leaf)
                ) {
                    throw certEx
                }
                onLeafCaptured(leaf)
                resp
            }
        }

        return try {
            url to attempt(url)
        } catch (ex: IOException) {
            if (url.startsWith("http://", ignoreCase = true)) {
                val httpsUrl = "https://" + url.substring(7)
                httpsUrl to attempt(httpsUrl)
            } else {
                throw ex
            }
        }
    }

    suspend fun fetchDashboard(): DashboardSnapshot = withActiveServer { srv ->
        coroutineScope {
            val statusDef = async { execute(srv) { it.getSystemStatus() } }
            val connDef = async { execute(srv) { it.getConnections() } }
            val cfgDef = async { execute(srv) { it.getConfig() } }
            val healthDef = async { runCatching { execute(srv) { it.getHealthDiagnostics() } }.getOrNull() }
            val shieldDef = async { runCatching { execute(srv) { it.getSecurityShield() } }.getOrNull() }
            val tunnelDef = async { runCatching { execute(srv) { it.getTunnelStatus() } }.getOrNull() }

            val status = statusDef.await()
            val conns = connDef.await()
            val cfg = cfgDef.await()
            val health = healthDef.await()
            val shield = shieldDef.await() ?: ShieldStatusDto()
            val tunnel = tunnelDef.await() ?: TunnelStatusDto()

            // Silently sync latest WAN tunnel chain, MAC address, and LAN key when connected over LAN.
            var currentWan = srv.wanUrl
            var currentMac = srv.macAddress
            if (activePath.value == PathKind.LAN) {
                val qrBundle = runCatching { execute(srv) { it.getMonitorQr() } }.getOrNull()
                val discoveredWans = (listOf(tunnel.wanUrl) + tunnel.wanUrls +
                    listOf(qrBundle?.wanUrl.orEmpty()) + (qrBundle?.wanUrls ?: emptyList()))
                    .mapNotNull { InviteCodec.sanitizeUrl(it).takeIf(String::isNotBlank) }
                val mergedWans = (discoveredWans + srv.allWanUrls()).distinct()
                val refreshedWan = mergedWans.firstOrNull().orEmpty()
                val refreshedMac = qrBundle?.macAddress?.takeIf { it.isNotBlank() } ?: srv.macAddress
                val lanKey = resolver.currentLanNetworkKey().ifBlank { srv.lanNetworkKey }
                val joinedWans = mergedWans.joinToString(",")
                if ((refreshedWan.isNotBlank() && refreshedWan != srv.wanUrl) ||
                    joinedWans != srv.wanUrls ||
                    refreshedMac != srv.macAddress || lanKey != srv.lanNetworkKey
                ) {
                    currentWan = refreshedWan.ifBlank { srv.wanUrl }
                    currentMac = refreshedMac
                    serverDao.upsert(
                        srv.copy(
                            wanUrl = currentWan,
                            wanUrls = joinedWans,
                            macAddress = currentMac,
                            lanNetworkKey = lanKey,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                }
            }

            val devices = cfg.devices
                .filter { it.deviceID != status.myID }
                .map { dev ->
                    val c = conns.connections[dev.deviceID]
                    val transport = when {
                        c == null || !c.connected -> "Offline"
                        c.type.contains("relay", ignoreCase = true) -> "Relay"
                        c.type.contains("quic", ignoreCase = true) -> "QUIC Direct"
                        else -> "Direct"
                    }
                    DeviceItem(
                        id = dev.deviceID,
                        name = dev.name.ifBlank { dev.deviceID.take(7) },
                        connected = c?.connected == true,
                        paused = dev.paused,
                        transport = transport,
                        address = c?.address.orEmpty(),
                    )
                }

            val folderStatuses = cfg.folders.map { folder ->
                async {
                    val st = runCatching { execute(srv) { it.getFolderStatus(folder.id) } }.getOrNull()
                    val pct = if (st != null && st.globalBytes > 0) {
                        ((st.inSyncBytes * 100) / st.globalBytes).toInt().coerceIn(0, 100)
                    } else if (st?.state == "idle" && st.needFiles == 0L) 100 else 0
                    FolderItem(
                        id = folder.id,
                        label = folder.label.ifBlank { folder.id },
                        path = folder.path,
                        state = st?.state ?: if (folder.paused) "paused" else "unknown",
                        paused = folder.paused,
                        inSyncPct = pct,
                        globalFiles = st?.globalFiles ?: 0L,
                        needFiles = st?.needFiles ?: 0L,
                        errors = st?.errors ?: 0L,
                    )
                }
            }.awaitAll()

            DashboardSnapshot(
                serverName = srv.name,
                healthScore = health?.overallScore ?: 100,
                healthStatus = health?.status ?: "healthy",
                summary = health?.summary ?: "",
                pathKind = activePath.value,
                latencyMs = lastLatencyMs.value,
                hasWanFallback = currentWan.isNotBlank(),
                connectedDevices = devices.count { it.connected },
                totalDevices = devices.size,
                syncingFolders = folderStatuses.count { it.state == "syncing" || it.needFiles > 0 },
                totalFolders = folderStatuses.size,
                inBytesTotal = conns.total.inBytesTotal,
                outBytesTotal = conns.total.outBytesTotal,
                macAddress = currentMac,
                tunnel = tunnel,
                shield = shield,
                devices = devices,
                folders = folderStatuses,
            )
        }
    }

    suspend fun runDoctorFixAll(): String = withActiveServer { srv ->
        val report = execute(srv) { it.postDoctorFixAll() }
        report.summary.ifBlank { "تم فحص وإصلاح ${report.repairedCount} عنصر" }
    }

    suspend fun setDevicePaused(deviceId: String, paused: Boolean) = withActiveServer { srv ->
        execute(srv) {
            it.postSyncDSCommand(SyncDsCommandRequestDto(if (paused) "pause_device" else "resume_device", deviceId))
        }
    }

    suspend fun setFolderPaused(folderId: String, paused: Boolean) = withActiveServer { srv ->
        execute(srv) {
            it.postSyncDSCommand(SyncDsCommandRequestDto(if (paused) "pause_folder" else "resume_folder", folderId))
        }
    }

    suspend fun sendCommand(command: String, target: String = "") = withActiveServer { srv ->
        execute(srv) { it.postSyncDSCommand(SyncDsCommandRequestDto(command = command, target = target)) }
    }

    suspend fun rescanFolder(folderId: String) = withActiveServer { srv ->
        execute(srv) { it.rescanFolder(folderId) }
    }

    suspend fun browseFolder(folderId: String, prefix: String = ""): List<BrowseEntryDto> = withActiveServer { srv ->
        execute(srv) { it.browseFolder(folderId = folderId, levels = 1, prefix = prefix) }
    }

    suspend fun downloadRemoteFile(folderId: String, relativePath: String): File = withActiveServer { srv ->
        withContext(Dispatchers.IO) {
            if (relativePath.contains("..") || relativePath.any { it == '\r' || it == '\n' || it == '\u0000' }) {
                throw IOException("مسار الملف غير صالح")
            }
            val safeName = relativePath.substringAfterLast('/').ifBlank { "file.bin" }
            val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
            val outFile = File(dir, safeName).canonicalFile
            if (!outFile.path.startsWith(dir.canonicalPath)) {
                throw IOException("مسار الملف غير مصرح به")
            }
            val body = execute(srv) { it.downloadFile(folderId, relativePath) }
            body.byteStream().use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
            outFile
        }
    }

    suspend fun createShareLink(folderId: String, relativePath: String, password: String = "", ttlMinutes: Int = 60): String = withActiveServer { srv ->
        val res = execute(srv) {
            it.createShareLink(ShareLinkRequestDto(folder = folderId, path = relativePath, ttlMinutes = ttlMinutes, password = password))
        }
        val base = (if (activePath.value == PathKind.WAN && srv.wanUrl.isNotBlank()) srv.wanUrl else srv.lanUrl)
            .ifBlank { srv.wanUrl }
            .trimEnd('/')
        if (res.url.startsWith("http")) res.url else "$base${res.url}"
    }

    suspend fun requestUrgentDeviceSync(deviceId: String) = withActiveServer { srv ->
        execute(srv) { it.postUrgentDeviceSync(mapOf("device" to deviceId)) }
    }

    suspend fun pairRemoteDevice(pin: String, hostHint: String = "") = withActiveServer { srv ->
        execute(srv) { it.postPairJoin(PairJoinRequestDto(pin = pin, hostHint = hostHint)) }
    }

    suspend fun addRemoteFolder(id: String, label: String, path: String) = withActiveServer { srv ->
        execute(srv) { it.postAddFolder(AddFolderRequestDto(id = id, label = label, path = path)) }
    }

    suspend fun restoreQuarantinedFolder(folderId: String) = withActiveServer { srv ->
        execute(srv) { it.postSecurityShieldRestore(mapOf("folderID" to folderId)) }
    }

    suspend fun toggleTunnel(enable: Boolean, tunnelToken: String = "", namedWanUrl: String = ""): TunnelStatusDto = withActiveServer { srv ->
        val st = execute(srv) {
            if (enable) it.postTunnelStart(TunnelStartRequestDto(tunnelToken = tunnelToken, namedWanUrl = namedWanUrl, autoStart = true))
            else it.postTunnelStop()
        }
        val cleanNamed = InviteCodec.sanitizeUrl(namedWanUrl)
        val mergedWans = (listOf(cleanNamed, st.wanUrl) + st.wanUrls + srv.allWanUrls())
            .mapNotNull { InviteCodec.sanitizeUrl(it).takeIf(String::isNotBlank) }
            .distinct()
        if (mergedWans.isNotEmpty()) {
            serverDao.upsert(
                srv.copy(
                    wanUrl = mergedWans.first(),
                    wanUrls = mergedWans.joinToString(","),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
        st
    }

    suspend fun refreshServerEndpoints(serverId: String): Boolean {
        val srv = serverDao.getById(serverId) ?: return false
        val qr = resolver.executeWithFailover(
            serverId = srv.id,
            lanUrl = srv.lanUrl,
            wanUrl = srv.wanUrl,
            extraWanUrls = srv.allWanUrls().drop(1),
            savedLanKey = srv.lanNetworkKey,
        ) { it.getMonitorQr() }
        val newLan = InviteCodec.sanitizeUrl(qr.lanUrl).ifBlank { srv.lanUrl }
        val newWan = InviteCodec.sanitizeUrl(qr.wanUrl).ifBlank { srv.wanUrl }
        val newMac = qr.macAddress.ifBlank { srv.macAddress }
        val newName = qr.deviceName.ifBlank { srv.name }
        serverDao.upsert(
            srv.copy(
                name = newName,
                lanUrl = newLan,
                wanUrl = newWan,
                macAddress = newMac,
                lanNetworkKey = resolver.currentLanNetworkKey().ifBlank { srv.lanNetworkKey },
            ),
        )
        return true
    }

    suspend fun probeServer(serverId: String): List<com.dataspace.syncds.monitor.core.network.EndpointProbeResult> {
        val srv = serverDao.getById(serverId) ?: return emptyList()
        val apiKey = vault.getApiKey(serverId)
        val fp = vault.getCertFingerprint(serverId)
        val targets = (listOf(srv.lanUrl) + srv.allWanUrls()).filter { it.isNotBlank() }.distinct()
        return coroutineScope {
            targets.map { url -> async { resolver.probeEndpoint(url, apiKey, fp) } }.awaitAll()
        }
    }

    suspend fun sendWakeOnLan(): Boolean {
        val srv = serverDao.getActive() ?: return false
        if (srv.macAddress.isBlank()) return false
        return resolver.sendWakeOnLan(srv.macAddress)
    }

    suspend fun hydrateFile(folderId: String, relativePath: String) = withActiveServer { srv ->
        execute(srv) { it.postFileHydrate(VirtualFileOpRequestDto(folderID = folderId, path = relativePath)) }
    }

    suspend fun dehydrateFile(folderId: String, relativePath: String) = withActiveServer { srv ->
        execute(srv) { it.postFileDehydrate(VirtualFileOpRequestDto(folderID = folderId, path = relativePath)) }
    }

    suspend fun uploadLocalFile(folderId: String, relativePath: String, file: File) = withActiveServer { srv ->
        val body = file.asRequestBody("application/octet-stream".toMediaTypeOrNull())
        execute(srv) { it.postUploadFile(folderId, relativePath, body) }
    }

    suspend fun uploadFromUri(folderId: String, prefix: String, uri: android.net.Uri): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var fileName = "upload_${System.currentTimeMillis()}"
        resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) fileName = c.getString(idx).orEmpty().ifBlank { fileName }
            }
        }
        val safeName = fileName.replace("/", "_").replace("..", "_")
        val tmpDir = File(context.cacheDir, "uploads").apply { mkdirs() }
        val tmpFile = File(tmpDir, safeName)
        try {
            resolver.openInputStream(uri)?.use { input ->
                tmpFile.outputStream().use { out -> input.copyTo(out) }
            } ?: throw IOException("تعذر قراءة الملف المختار")
            val relPath = if (prefix.isBlank()) safeName else "${prefix.trimEnd('/')}/$safeName"
            uploadLocalFile(folderId, relPath, tmpFile)
            safeName
        } finally {
            tmpFile.delete()
        }
    }

    suspend fun fetchRemoteTelemetry(): RemoteTelemetryDto = withActiveServer { srv ->
        execute(srv) { it.getRemoteTelemetry() }
    }

    suspend fun sendPowerCommand(command: String) = withActiveServer { srv ->
        execute(srv) { it.postRemotePower(mapOf("command" to command)) }
    }

    suspend fun fetchRemoteAudit(): List<RemoteAuditEntryDto> = withActiveServer { srv ->
        execute(srv) { it.getRemoteAudit().entries }
    }

    private suspend fun <T> withActiveServer(block: suspend (ServerProfileEntity) -> T): T {
        val srv = serverDao.getActive() ?: throw IOException("لا يوجد خادم نشط")
        return block(srv)
    }

    private suspend fun <T> execute(
        srv: ServerProfileEntity,
        block: suspend (com.dataspace.syncds.monitor.data.remote.SyncDsApiService) -> T,
    ): T = resolver.executeWithFailover(
        serverId = srv.id,
        lanUrl = srv.lanUrl,
        wanUrl = srv.wanUrl,
        extraWanUrls = srv.allWanUrls().drop(1),
        savedLanKey = srv.lanNetworkKey,
        block = block,
    )
}
