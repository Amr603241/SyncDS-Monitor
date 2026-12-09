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
        syncVaultServersBackup()
    }

    suspend fun deleteServer(serverId: String) {
        val wasActive = serverDao.getActive()?.id == serverId
        serverDao.deleteById(serverId)
        vault.deleteServerSecrets(serverId)
        syncVaultServersBackup()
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
        clipboardKey: String = "",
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
        if (clipboardKey.isNotBlank()) {
            vault.saveClipboardKey(id, clipboardKey.trim())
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
        syncVaultServersBackup()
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
        val x25519 = com.dataspace.syncds.monitor.core.security.SyncDsCrypto.generateX25519KeyPair()
        for (base in sanitized) {
            var capturedFp = pinnedFingerprint
            try {
                val (resolvedUrl, pairResp) = callPairWithTofuFallback(base, pin, x25519.publicKeyBase64, pinnedFingerprint) { leafFp ->
                    capturedFp = leafFp
                }
                val decryptedStinv2 = pairResp.stinv2.takeIf { it.isNotBlank() }?.let {
                    InviteCodec.parseStinv2(it, x25519.privateKey)
                }
                val respLan = InviteCodec.sanitizeUrl(decryptedStinv2?.lanUrl ?: pairResp.lanUrl)
                val respWan = InviteCodec.sanitizeUrl(decryptedStinv2?.wanUrl ?: pairResp.wanUrl)
                    .ifBlank { InviteCodec.sanitizeUrl(extraWanUrl) }
                    .ifBlank { if (!InviteCodec.isLanUrl(resolvedUrl) && resolvedUrl != respLan) resolvedUrl else "" }
                val finalApiKey = decryptedStinv2?.apiKey?.ifBlank { pairResp.apiKey } ?: pairResp.apiKey
                val finalCert = (decryptedStinv2?.certSha256 ?: pairResp.tlsCertSha256)
                    .ifBlank { capturedFp.orEmpty() }
                    .ifBlank { null }

                return connectAndSave(
                    name = name.ifBlank { decryptedStinv2?.name ?: pairResp.deviceName },
                    lanUrl = respLan.ifBlank { if (InviteCodec.isLanUrl(resolvedUrl)) resolvedUrl else "" },
                    wanUrl = respWan,
                    apiKey = finalApiKey,
                    macAddress = decryptedStinv2?.macAddress?.ifBlank { pairResp.macAddress } ?: pairResp.macAddress,
                    pinnedFingerprint = finalCert,
                    clipboardKey = decryptedStinv2?.clipboardKey.orEmpty(),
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
        clientPubKey: String,
        pinnedFp: String?,
        onLeafCaptured: (String) -> Unit,
    ): Pair<String, com.dataspace.syncds.monitor.data.remote.MonitorPairResponseDto> {
        suspend fun attempt(targetUrl: String): com.dataspace.syncds.monitor.data.remote.MonitorPairResponseDto {
            return try {
                resolver.buildService(targetUrl, apiKey = null, pinnedFingerprint = pinnedFp, connectTimeoutMs = 3000L)
                    .postMonitorPair(MonitorPairRequestDto(pin = pin, clientPubKey = clientPubKey))
            } catch (certEx: UntrustedServerCertException) {
                if (pinnedFp != null) throw certEx
                val leaf = certEx.sha256Fingerprint
                val resp = resolver.buildService(targetUrl, apiKey = null, pinnedFingerprint = leaf, connectTimeoutMs = 3000L)
                    .postMonitorPair(MonitorPairRequestDto(pin = pin, clientPubKey = clientPubKey))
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
            val cleanFolder = folderId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "default" }
            val cleanRel = relativePath.trimStart('/').replace('\\', '/').ifBlank { "file.bin" }
            val dir = File(context.cacheDir, "downloads/$cleanFolder").apply { mkdirs() }
            val outFile = File(dir, cleanRel).canonicalFile
            val dirPrefix = dir.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
            if (!outFile.path.startsWith(dirPrefix)) {
                throw IOException("مسار الملف غير مصرح به")
            }
            outFile.parentFile?.mkdirs()
            val body = execute(srv) { it.downloadFile(folderId, relativePath) }
            body.byteStream().use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
            outFile
        }
    }

    suspend fun createShareLink(
        folderId: String,
        relativePath: String,
        password: String = "",
        ttlMinutes: Int = 60,
        maxDownloads: Int = 0,
        encryptAtRest: Boolean = false,
    ): String = withActiveServer { srv ->
        val res = execute(srv) {
            it.createShareLink(
                ShareLinkRequestDto(
                    folder = folderId,
                    path = relativePath,
                    ttlMinutes = ttlMinutes,
                    password = password,
                    maxDownloads = maxDownloads,
                    encryptAtRest = encryptAtRest && password.isNotBlank(),
                ),
            )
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

    suspend fun uploadLocalFile(
        folderId: String,
        relativePath: String,
        file: File,
        encryptPassword: String? = null,
    ) = withActiveServer { srv ->
        val body = file.asRequestBody("application/octet-stream".toMediaTypeOrNull())
        val e2eeFlag = if (!encryptPassword.isNullOrBlank()) 1 else 0
        execute(srv) { it.postUploadFile(folderId, relativePath, body, e2ee = e2eeFlag, encryptPassword = encryptPassword) }
    }

    suspend fun uploadFromUri(
        folderId: String,
        prefix: String,
        uri: android.net.Uri,
        encryptPassword: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cr = context.contentResolver
            var fileName = "upload_${System.currentTimeMillis()}"
            cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) fileName = c.getString(idx).orEmpty().ifBlank { fileName }
                }
            }
            val safeName = fileName.replace("/", "_").replace("..", "_")
            val tmpDir = File(context.cacheDir, "uploads").apply { mkdirs() }
            val tmpFile = File.createTempFile("up_", "_$safeName", tmpDir)
            try {
                cr.openInputStream(uri)?.use { input ->
                    tmpFile.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IOException("تعذر قراءة الملف المختار")
                val relPath = if (prefix.isBlank()) safeName else "${prefix.trimEnd('/')}/$safeName"
                uploadLocalFile(folderId, relPath, tmpFile, encryptPassword = encryptPassword)
                safeName
            } finally {
                tmpFile.delete()
            }
        }
    }

    suspend fun fetchFoldersEncryption(): List<com.dataspace.syncds.monitor.data.remote.FolderEncryptionStatusDto> =
        withActiveServer { srv -> execute(srv) { it.getFoldersEncryption().folders } }

    suspend fun setFolderEncryption(
        folderId: String,
        deviceId: String = "",
        password: String = "",
        untrusted: Boolean? = null,
        sensitiveVault: Boolean? = null,
    ) = withActiveServer { srv ->
        execute(srv) {
            it.postFoldersEncryption(
                com.dataspace.syncds.monitor.data.remote.SetFolderEncryptionRequestDto(
                    folderID = folderId,
                    deviceID = deviceId,
                    password = password,
                    untrusted = untrusted,
                    sensitiveVault = sensitiveVault,
                ),
            )
        }
    }

    suspend fun lockRemoteVault() = withActiveServer { srv ->
        execute(srv) { it.postVaultLock() }
    }

    suspend fun sendEncryptedClipboard(plainText: String) = withActiveServer { srv ->
        val key = getOrCreateClipboardKey(srv.id)
        val sealed = com.dataspace.syncds.monitor.core.security.SyncDsCrypto.sealAesGcmRawKey(key, plainText.toByteArray(Charsets.UTF_8))
        val b64 = java.util.Base64.getEncoder().encodeToString(sealed)
        execute(srv) {
            it.postClipboard(
                com.dataspace.syncds.monitor.data.remote.ClipboardPayloadDto(
                    ciphertext = b64,
                    alg = "aes-256-gcm",
                    senderDevice = android.os.Build.MODEL ?: "Android",
                ),
            )
        }
    }

    suspend fun fetchEncryptedClipboard(): String? = withActiveServer { srv ->
        val res = execute(srv) { it.getClipboard() }
        if (!res.available || res.ciphertext.isBlank()) return@withActiveServer null
        val key = getOrCreateClipboardKey(srv.id)
        val sealed = java.util.Base64.getDecoder().decode(res.ciphertext)
        val plain = if (res.alg == "aes-256-gcm") {
            com.dataspace.syncds.monitor.core.security.SyncDsCrypto.openAesGcmRawKey(key, sealed)
        } else {
            com.dataspace.syncds.monitor.core.security.SyncDsCrypto.openWithKey(key, sealed)
        }
        String(plain, Charsets.UTF_8)
    }

    suspend fun syncVaultServersBackup() {
        val all = serverDao.getAll()
        val jsonArr = kotlinx.serialization.json.buildJsonArray {
            all.forEach { srv ->
                add(
                    kotlinx.serialization.json.buildJsonObject {
                        put("id", kotlinx.serialization.json.JsonPrimitive(srv.id))
                        put("name", kotlinx.serialization.json.JsonPrimitive(srv.name))
                        put("lanUrl", kotlinx.serialization.json.JsonPrimitive(srv.lanUrl))
                        put("wanUrl", kotlinx.serialization.json.JsonPrimitive(srv.wanUrl))
                        put("wanUrls", kotlinx.serialization.json.JsonPrimitive(srv.wanUrls))
                        put("macAddress", kotlinx.serialization.json.JsonPrimitive(srv.macAddress))
                        put("apiKey", kotlinx.serialization.json.JsonPrimitive(vault.getApiKey(srv.id).orEmpty()))
                        put("certSha256", kotlinx.serialization.json.JsonPrimitive(vault.getCertFingerprint(srv.id).orEmpty()))
                        put("clipboardKey", kotlinx.serialization.json.JsonPrimitive(vault.getClipboardKey(srv.id).orEmpty()))
                    },
                )
            }
        }
        vault.saveServersBackup(jsonArr.toString())
    }

    suspend fun restoreServersFromBackupJson(jsonStr: String): Int {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(jsonStr) as? kotlinx.serialization.json.JsonArray
            ?: return 0
        var restored = 0
        var firstId: String? = null
        val hasActive = serverDao.getActive() != null
        for (el in arr) {
            val obj = el as? kotlinx.serialization.json.JsonObject ?: continue
            val id = obj["id"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty().ifBlank { UUID.randomUUID().toString() }
            val name = obj["name"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty().ifBlank { "Sync DS" }
            val lanUrl = obj["lanUrl"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            val wanUrl = obj["wanUrl"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            val wanUrls = obj["wanUrls"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            val macAddress = obj["macAddress"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            val apiKey = obj["apiKey"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            val cert = obj["certSha256"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            val clipKey = obj["clipboardKey"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            if (apiKey.isNotBlank()) vault.saveApiKey(id, apiKey)
            if (cert.isNotBlank()) vault.saveCertFingerprint(id, cert)
            if (clipKey.isNotBlank()) vault.saveClipboardKey(id, clipKey)
            serverDao.upsert(
                ServerProfileEntity(
                    id = id,
                    name = name,
                    lanUrl = lanUrl,
                    wanUrl = wanUrl,
                    wanUrls = wanUrls,
                    macAddress = macAddress,
                    updatedAt = System.currentTimeMillis(),
                    isActive = !hasActive && restored == 0,
                ),
            )
            if (firstId == null) firstId = id
            restored++
        }
        if (!hasActive && firstId != null) {
            serverDao.setActive(firstId)
        }
        syncVaultServersBackup()
        return restored
    }

    private fun getOrCreateClipboardKey(serverId: String): ByteArray {
        val existing = vault.getClipboardKey(serverId)
        if (!existing.isNullOrBlank()) {
            return java.util.Base64.getDecoder().decode(existing)
        }
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        vault.saveClipboardKey(serverId, java.util.Base64.getEncoder().encodeToString(key))
        return key
    }

    suspend fun fetchScheduler() = withActiveServer { srv -> execute(srv) { it.getScheduler() } }

    suspend fun saveScheduler(cfg: com.dataspace.syncds.monitor.data.remote.SyncScheduleConfigDto) =
        withActiveServer { srv -> execute(srv) { it.postScheduler(cfg) } }

    suspend fun fetchWidgetSummary() = withActiveServer { srv -> execute(srv) { it.getWidgetSummary() } }

    suspend fun fetchVersionsList(folderId: String, query: String = "") =
        withActiveServer { srv -> execute(srv) { it.getVersionsList(folderId, query).versions } }

    suspend fun restoreVersion(folderId: String, versionFile: String, targetPath: String = "") =
        withActiveServer { srv ->
            execute(srv) {
                it.postRestoreVersion(
                    com.dataspace.syncds.monitor.data.remote.RestoreVersionRequestDto(
                        folderID = folderId,
                        versionFile = versionFile,
                        targetPath = targetPath,
                    ),
                )
            }
        }

    suspend fun fetchAlertsFeed() = withActiveServer { srv -> execute(srv) { it.getAlertsFeed().alerts } }

    suspend fun fetchPreviewFile(folderId: String, relativePath: String): File = withActiveServer { srv ->
        withContext(Dispatchers.IO) {
            if (relativePath.contains("..") || relativePath.any { it == '\r' || it == '\n' || it == '\u0000' }) {
                throw IOException("مسار الملف غير صالح")
            }
            val cleanFolder = folderId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "default" }
            val cleanRel = relativePath.trimStart('/').replace('\\', '/').ifBlank { "preview.bin" }
            val dir = File(context.cacheDir, "previews/$cleanFolder").apply { mkdirs() }
            val outFile = File(dir, cleanRel).canonicalFile
            val dirPrefix = dir.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
            if (!outFile.path.startsWith(dirPrefix)) {
                throw IOException("مسار المعاينة غير مصرح به")
            }
            outFile.parentFile?.mkdirs()
            val body = execute(srv) { it.streamFile(folderId, relativePath) }
            body.byteStream().use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
            outFile
        }
    }

    suspend fun remoteFileExists(folderId: String, relativePath: String): Boolean = withActiveServer { srv ->
        val prefix = relativePath.substringBeforeLast('/', "")
        val name = relativePath.substringAfterLast('/')
        val entries = execute(srv) { it.browseFolder(folderId, levels = 1, prefix = if (prefix.isBlank()) "" else "$prefix/") }
        entries.any { it.name == name }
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
