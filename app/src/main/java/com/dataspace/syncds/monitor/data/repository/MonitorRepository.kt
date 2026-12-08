package com.dataspace.syncds.monitor.data.repository

import com.dataspace.syncds.monitor.core.security.SecureServerVault
import com.dataspace.syncds.monitor.data.local.ServerProfileDao
import com.dataspace.syncds.monitor.data.local.ServerProfileEntity
import com.dataspace.syncds.monitor.data.remote.ActivityItemDto
import com.dataspace.syncds.monitor.data.remote.AuditEntryDto
import com.dataspace.syncds.monitor.data.remote.BrowseEntryDto
import com.dataspace.syncds.monitor.data.remote.ConflictItemDto
import com.dataspace.syncds.monitor.data.remote.ConflictResolveRequestDto
import com.dataspace.syncds.monitor.data.remote.CreateFolderRequestDto
import com.dataspace.syncds.monitor.data.remote.DbStatusDto
import com.dataspace.syncds.monitor.data.remote.FleetDigestDto
import com.dataspace.syncds.monitor.data.remote.FleetSummaryDto
import com.dataspace.syncds.monitor.data.remote.HealthFixAllResultDto
import com.dataspace.syncds.monitor.data.remote.HealthScoreDto
import com.dataspace.syncds.monitor.data.remote.InviteParseRequestDto
import com.dataspace.syncds.monitor.data.remote.MonitorPairRequestDto
import com.dataspace.syncds.monitor.data.remote.PairJoinRequestDto
import com.dataspace.syncds.monitor.data.remote.PairPinResponseDto
import com.dataspace.syncds.monitor.data.remote.SendNoteRequestDto
import com.dataspace.syncds.monitor.data.remote.ShareLinkRequestDto
import com.dataspace.syncds.monitor.data.remote.SyncDsApiFactory
import com.dataspace.syncds.monitor.data.remote.SystemConfigDto
import com.dataspace.syncds.monitor.data.remote.SystemConnectionsDto
import com.dataspace.syncds.monitor.data.remote.SystemStatusDto
import com.dataspace.syncds.monitor.data.remote.TurboModeDto
import com.dataspace.syncds.monitor.data.remote.UpgradeLinkRequestDto
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class ConnectionPathType { LAN, WAN, OFFLINE }

data class DashboardSnapshot(
    val server: ServerProfileEntity,
    val activePathType: ConnectionPathType = ConnectionPathType.LAN,
    val activeUrl: String = server.baseUrl,
    val status: SystemStatusDto,
    val fleet: FleetSummaryDto,
    val health: HealthScoreDto,
    val connections: SystemConnectionsDto,
    val config: SystemConfigDto,
    val digest: FleetDigestDto,
    val turboMode: TurboModeDto,
)

@Singleton
class MonitorRepository @Inject constructor(
    private val serverDao: ServerProfileDao,
    private val vault: SecureServerVault,
    private val apiFactory: SyncDsApiFactory,
) {
    private val preferredUrlByServer = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun observeServers(): Flow<List<ServerProfileEntity>> = serverDao.observeAll()

    suspend fun getActiveServer(): ServerProfileEntity? = serverDao.getActive()

    suspend fun setActiveServer(serverId: String) = serverDao.setActive(serverId)

    suspend fun testAndSaveServer(
        name: String,
        baseUrl: String,
        apiKey: String,
        fallbackUrl: String = "",
        pinnedFingerprint: String? = null,
    ): ServerProfileEntity {
        val sanitizedFallback = SyncDsApiFactory.sanitizeUrl(fallbackUrl)
        val sanitizedPrimary = SyncDsApiFactory.sanitizeUrl(baseUrl).ifBlank { sanitizedFallback }
        if (sanitizedPrimary.isBlank()) {
            throw java.io.IOException("لا يوجد عنوان خادم صالح للاتصال (تم تجاهل العنوان غير القابل للتوجيه).")
        }
        val cleanUrl = sanitizedPrimary
        val cleanFallback = if (sanitizedFallback == cleanUrl) "" else sanitizedFallback
        val lanTimeoutMs = if (cleanFallback.isNotBlank() && classifyPath(cleanUrl) == ConnectionPathType.LAN) 1500L else 5000L

        var usedUrl = cleanUrl
        val status = try {
            try {
                val api = apiFactory.create(
                    baseUrl = cleanUrl,
                    apiKeyOverride = apiKey,
                    pinnedFingerprintOverride = pinnedFingerprint,
                    connectTimeoutMs = lanTimeoutMs,
                )
                api.getSystemStatus()
            } catch (ex: java.io.IOException) {
                if (cleanUrl.startsWith("http://")) {
                    val httpsUrl = "https://" + cleanUrl.removePrefix("http://")
                    val httpsApi = apiFactory.create(
                        baseUrl = httpsUrl,
                        apiKeyOverride = apiKey,
                        pinnedFingerprintOverride = pinnedFingerprint,
                        connectTimeoutMs = lanTimeoutMs,
                    )
                    usedUrl = httpsUrl
                    httpsApi.getSystemStatus()
                } else {
                    throw ex
                }
            }
        } catch (lanErr: java.io.IOException) {
            if (cleanFallback.isNotBlank()) {
                val wanApi = apiFactory.create(
                    baseUrl = cleanFallback,
                    apiKeyOverride = apiKey,
                    pinnedFingerprintOverride = pinnedFingerprint,
                    connectTimeoutMs = 5000L,
                )
                usedUrl = cleanFallback
                wanApi.getSystemStatus()
            } else {
                throw lanErr
            }
        }

        val id = UUID.randomUUID().toString()
        vault.saveApiKey(id, apiKey)
        if (!pinnedFingerprint.isNullOrBlank()) {
            vault.saveCertFingerprint(id, pinnedFingerprint)
        }
        val savedBaseUrl = if (usedUrl == cleanFallback) cleanUrl else usedUrl
        preferredUrlByServer[id] = usedUrl
        val entity = ServerProfileEntity(
            id = id,
            name = name.ifBlank { status.myID.take(7) },
            baseUrl = savedBaseUrl,
            fallbackUrl = cleanFallback,
            isActive = true,
        )
        serverDao.upsert(entity)
        serverDao.setActive(id)
        return entity
    }

    suspend fun pairWithPin(
        baseUrl: String,
        pin: String,
        name: String = "",
        fallbackUrl: String = "",
        pinnedFingerprint: String? = null,
    ): ServerProfileEntity {
        val cleanUrl = SyncDsApiFactory.sanitizeUrl(baseUrl)
        if (cleanUrl.isBlank()) {
            throw java.io.IOException("عنوان الخادم غير صالح أو غير قابل للتوجيه من الهاتف.")
        }
        var capturedCertFp = pinnedFingerprint

        suspend fun callPair(url: String, fp: String?): Pair<String, com.dataspace.syncds.monitor.data.remote.MonitorPairResponseDto> {
            return try {
                val api = apiFactory.create(baseUrl = url, apiKeyOverride = "", pinnedFingerprintOverride = fp)
                url to api.postMonitorPair(MonitorPairRequestDto(pin = pin))
            } catch (certEx: com.dataspace.syncds.monitor.core.network.UntrustedServerCertException) {
                if (fp != null) throw certEx
                // During 6-digit PIN pairing, temporarily accept the leaf TLS cert and verify it against the returned bundle.
                val leafFp = certEx.sha256Fingerprint
                val pinnedApi = apiFactory.create(baseUrl = url, apiKeyOverride = "", pinnedFingerprintOverride = leafFp)
                val resp = pinnedApi.postMonitorPair(MonitorPairRequestDto(pin = pin))
                if (resp.tlsCertSha256.isNotBlank() &&
                    SecureServerVault.normalizeFingerprint(resp.tlsCertSha256) != SecureServerVault.normalizeFingerprint(leafFp)
                ) {
                    throw certEx
                }
                capturedCertFp = leafFp
                url to resp
            }
        }

        val (resolvedUrl, pairResp) = try {
            callPair(cleanUrl, pinnedFingerprint)
        } catch (ex: java.io.IOException) {
            if (cleanUrl.startsWith("http://")) {
                val httpsUrl = "https://" + cleanUrl.removePrefix("http://")
                callPair(httpsUrl, pinnedFingerprint)
            } else {
                throw ex
            }
        }
        val cleanLan = SyncDsApiFactory.sanitizeUrl(pairResp.lanUrl)
        val cleanWan = SyncDsApiFactory.sanitizeUrl(pairResp.wanUrl)
        val cleanFallbackInput = SyncDsApiFactory.sanitizeUrl(fallbackUrl)
        val targetUrl = cleanLan.ifBlank { resolvedUrl }
        val targetFallback = cleanWan
            .ifBlank { cleanFallbackInput }
            .ifBlank { if (resolvedUrl != targetUrl) resolvedUrl else "" }
        val targetCert = pairResp.tlsCertSha256.ifBlank { capturedCertFp.orEmpty() }.ifBlank { null }
        return testAndSaveServer(
            name = name.ifBlank { pairResp.deviceName },
            baseUrl = targetUrl,
            apiKey = pairResp.apiKey,
            fallbackUrl = targetFallback,
            pinnedFingerprint = targetCert,
        )
    }

    suspend fun updateServerWanUrl(serverId: String, fallbackUrl: String) {
        val srv = serverDao.getAllOnce().firstOrNull { it.id == serverId } ?: return
        val cleanFallback = if (fallbackUrl.isBlank()) "" else SyncDsApiFactory.normalizeBaseUrl(fallbackUrl)
        serverDao.upsert(srv.copy(fallbackUrl = cleanFallback))
    }

    private suspend fun <T> withFailover(
        server: ServerProfileEntity,
        block: suspend (com.dataspace.syncds.monitor.data.remote.SyncDsApiService, String, ConnectionPathType) -> T,
    ): T {
        val sticky = preferredUrlByServer[server.id]
        val hasFallback = server.fallbackUrl.isNotBlank()
        val firstUrl = if (hasFallback && sticky == server.fallbackUrl) server.fallbackUrl else server.baseUrl
        val secondUrl = if (firstUrl == server.baseUrl) server.fallbackUrl else server.baseUrl
        val firstTimeoutMs = if (hasFallback && classifyPath(firstUrl) == ConnectionPathType.LAN) 1500L else 5000L

        val firstApi = apiFactory.create(
            baseUrl = firstUrl,
            serverId = server.id,
            connectTimeoutMs = firstTimeoutMs,
        )
        return try {
            val res = block(firstApi, firstUrl, classifyPath(firstUrl))
            preferredUrlByServer[server.id] = firstUrl
            res
        } catch (firstErr: Throwable) {
            if (secondUrl.isNotBlank() && secondUrl != firstUrl) {
                val secondTimeoutMs = if (classifyPath(secondUrl) == ConnectionPathType.LAN) 1500L else 5000L
                val secondApi = apiFactory.create(
                    baseUrl = secondUrl,
                    serverId = server.id,
                    connectTimeoutMs = secondTimeoutMs,
                )
                val res = block(secondApi, secondUrl, classifyPath(secondUrl))
                preferredUrlByServer[server.id] = secondUrl
                res
            } else {
                throw firstErr
            }
        }
    }

    private fun classifyPath(url: String): ConnectionPathType {
        val lower = url.lowercase()
        val isLan = lower.contains("192.168.") ||
            lower.contains("10.") ||
            lower.contains("172.") ||
            lower.contains("127.0.0.1") ||
            lower.contains("localhost") ||
            lower.contains(".local")
        return if (isLan) ConnectionPathType.LAN else ConnectionPathType.WAN
    }

    suspend fun fetchDashboardSnapshot(server: ServerProfileEntity): DashboardSnapshot = withFailover(server) { api, usedUrl, pathType ->
        coroutineScope {
            val statusD = async { api.getSystemStatus() }
            val fleetD = async { api.getFleetSummary() }
            val healthD = async { api.getHealthScore() }
            val connD = async { api.getConnections() }
            val cfgD = async { api.getConfig() }
            val digestD = async { runCatching { api.getFleetDigest("daily") }.getOrDefault(FleetDigestDto()) }
            val turboD = async { runCatching { api.getTurboMode() }.getOrDefault(TurboModeDto()) }

            val fleet = fleetD.await()
            val health = healthD.await()
            serverDao.upsert(
                server.copy(
                    lastHealthScore = health.score,
                    lastOfflineCount = fleet.disconnectedCount,
                    lastConflictCount = fleet.conflictCount,
                    lastSyncedAtMs = System.currentTimeMillis(),
                ),
            )
            DashboardSnapshot(
                server = server,
                activePathType = pathType,
                activeUrl = usedUrl,
                status = statusD.await(),
                fleet = fleet,
                health = health,
                connections = connD.await(),
                config = cfgD.await(),
                digest = digestD.await(),
                turboMode = turboD.await(),
            )
        }
    }

    private suspend fun ensureAdminUnlocked(api: com.dataspace.syncds.monitor.data.remote.SyncDsApiService) {
        val lock = runCatching { api.getLockStatus() }.getOrNull() ?: return
        if (lock.locked || lock.role.equals("viewer", ignoreCase = true)) {
            error("واجهة Sync DS مقفلة أو بوضع المشاهد فقط؛ افتح القفل بحساب Admin أولاً.")
        }
    }

    suspend fun fixAllHealth(server: ServerProfileEntity): HealthFixAllResultDto =
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.postHealthFixAll()
        }

    suspend fun setDevicePaused(server: ServerProfileEntity, deviceId: String, paused: Boolean) {
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            if (paused) api.postPauseDevice(deviceId) else api.postResumeDevice(deviceId)
        }
    }

    suspend fun upgradeDeviceLink(server: ServerProfileEntity, deviceId: String) {
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.postUpgradeDeviceLink(UpgradeLinkRequestDto(deviceID = deviceId))
        }
    }

    suspend fun generateQuickPairPin(server: ServerProfileEntity): PairPinResponseDto =
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.postGeneratePairPin()
        }

    suspend fun joinWithQuickPairPin(server: ServerProfileEntity, pin: String, hostHint: String = "") {
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.postPairJoin(PairJoinRequestDto(pin = pin.trim(), hostHint = hostHint.trim()))
        }
    }

    suspend fun deleteServer(serverId: String) {
        vault.removeServerSecrets(serverId)
        serverDao.deleteById(serverId)
        val remaining = serverDao.getAllOnce()
        if (remaining.isNotEmpty() && remaining.none { it.isActive }) {
            serverDao.setActive(remaining.first().id)
        }
    }

    suspend fun fetchFolderStatuses(
        server: ServerProfileEntity,
        folderIds: List<String>,
    ): Map<String, DbStatusDto> = coroutineScope {
        val api = apiFactory.create(server.baseUrl, serverId = server.id)
        folderIds.associateWith { fid ->
            async { runCatching { api.getDbStatus(fid) }.getOrDefault(DbStatusDto()) }
        }.mapValues { it.value.await() }
    }

    suspend fun rescanFolder(server: ServerProfileEntity, folderId: String) {
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.postDbScan(folderId)
        }
    }

    suspend fun fetchConflicts(server: ServerProfileEntity): List<ConflictItemDto> =
        withFailover(server) { api, _, _ -> api.getConflicts().conflicts }

    suspend fun resolveConflict(
        server: ServerProfileEntity,
        folderId: String,
        conflictPath: String,
        strategy: String,
    ) {
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.postResolveConflict(
                ConflictResolveRequestDto(
                    folderID = folderId,
                    conflictPath = conflictPath,
                    strategy = strategy,
                ),
            )
        }
    }

    suspend fun fetchActivity(server: ServerProfileEntity): List<ActivityItemDto> =
        withFailover(server) { api, _, _ -> api.getActivity(50).items }

    suspend fun fetchAudit(server: ServerProfileEntity): List<AuditEntryDto> =
        withFailover(server) { api, _, _ -> api.getAudit(50).entries }

    suspend fun setTurboMode(server: ServerProfileEntity, mode: String): TurboModeDto =
        withFailover(server) { api, _, _ -> api.postTurboMode(mapOf("mode" to mode)) }

    suspend fun runConnectionDoctor(server: ServerProfileEntity) {
        withFailover(server) { api, _, _ ->
            runCatching { api.postDiagnosticsAutoFix() }
            runCatching { api.postHealthFixAll() }
        }
    }

    suspend fun sendUrgentSyncPing(server: ServerProfileEntity, deviceId: String, message: String) {
        withFailover(server) { api, _, _ ->
            api.postSendNote(SendNoteRequestDto(deviceID = deviceId, message = message, urgent = true))
        }
    }

    suspend fun parseSmartInviteOnServer(server: ServerProfileEntity, token: String) =
        withFailover(server) { api, _, _ -> api.postParseInvite(InviteParseRequestDto(token)) }

    suspend fun browseFolder(server: ServerProfileEntity, folderId: String, prefix: String): List<BrowseEntryDto> =
        withFailover(server) { api, _, _ -> api.getDbBrowse(folderId = folderId, prefix = prefix, levels = 1) }

    suspend fun downloadFileToCache(
        server: ServerProfileEntity,
        folderId: String,
        relPath: String,
        fileName: String,
        cacheDir: java.io.File,
    ): java.io.File = withFailover(server) { api, _, _ ->
        ensureAdminUnlocked(api)
        val dir = java.io.File(cacheDir, "downloads").apply { mkdirs() }
        val outFile = java.io.File(dir, fileName.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        api.downloadFile(folderId, relPath).byteStream().use { input ->
            outFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        outFile
    }

    suspend fun createShareLink(
        server: ServerProfileEntity,
        folderId: String,
        relPath: String,
        ttlMinutes: Int = 60,
        password: String = "",
    ): String = withFailover(server) { api, usedUrl, _ ->
        ensureAdminUnlocked(api)
        val resp = api.postCreateShareLink(
            ShareLinkRequestDto(folder = folderId, path = relPath, ttlMinutes = ttlMinutes, password = password),
        )
        usedUrl.trimEnd('/') + resp.urlPath
    }

    suspend fun setFolderPaused(server: ServerProfileEntity, folderId: String, paused: Boolean) {
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.patchFolderPaused(folderId, mapOf("paused" to paused))
        }
    }

    suspend fun addRemoteFolder(server: ServerProfileEntity, id: String, label: String, path: String) {
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.postAddFolder(CreateFolderRequestDto(id = id.trim(), label = label.trim(), path = path.trim()))
        }
    }

    suspend fun setCustomBandwidth(server: ServerProfileEntity, mode: String, maxSendKbps: Int, maxRecvKbps: Int): TurboModeDto =
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.postTurboMode(
                mapOf(
                    "mode" to mode,
                    "maxSendKbps" to maxSendKbps.toString(),
                    "maxRecvKbps" to maxRecvKbps.toString(),
                ),
            )
        }

    suspend fun restartServer(server: ServerProfileEntity) {
        withFailover(server) { api, _, _ ->
            ensureAdminUnlocked(api)
            api.postSystemRestart()
        }
    }
}
