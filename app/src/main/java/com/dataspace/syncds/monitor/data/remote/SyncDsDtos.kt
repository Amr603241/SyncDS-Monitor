package com.dataspace.syncds.monitor.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MonitorPairRequestDto(
    val pin: String,
    val clientPubKey: String = "",
)

@Serializable
data class MonitorPairResponseDto(
    val stinv2: String = "",
    val lanUrl: String = "",
    val wanUrl: String = "",
    val wanUrls: List<String> = emptyList(),
    val apiKey: String = "",
    val tlsCertSha256: String = "",
    val deviceName: String = "",
    val deviceID: String = "",
    val macAddress: String = "",
    val inviteToken: String = "",
)

@Serializable
data class SystemStatusDto(
    val myID: String = "",
    val uptime: Long = 0,
    val tilde: String = "",
)

@Serializable
data class ConnectionsResponseDto(
    val total: ConnectionStatsDto = ConnectionStatsDto(),
    val connections: Map<String, ConnectionStatsDto> = emptyMap(),
)

@Serializable
data class ConnectionStatsDto(
    val address: String = "",
    val type: String = "",
    val connected: Boolean = false,
    val paused: Boolean = false,
    val inBytesTotal: Long = 0,
    val outBytesTotal: Long = 0,
)

@Serializable
data class HealthDiagnosticsDto(
    val overallScore: Int = 100,
    val status: String = "healthy",
    val summary: String = "",
    val issuesCount: Int = 0,
)

@Serializable
data class DoctorReportDto(
    val summary: String = "",
    val repairedCount: Int = 0,
)

@Serializable
data class ConfigDto(
    val devices: List<DeviceConfigDto> = emptyList(),
    val folders: List<FolderConfigDto> = emptyList(),
)

@Serializable
data class DeviceConfigDto(
    val deviceID: String = "",
    val name: String = "",
    val paused: Boolean = false,
)

@Serializable
data class FolderConfigDto(
    val id: String = "",
    val label: String = "",
    val path: String = "",
    val paused: Boolean = false,
    val type: String = "sendreceive",
)

@Serializable
data class FolderStatusDto(
    val state: String = "idle",
    val globalFiles: Long = 0,
    val globalBytes: Long = 0,
    val inSyncFiles: Long = 0,
    val inSyncBytes: Long = 0,
    val needFiles: Long = 0,
    val needBytes: Long = 0,
    val errors: Long = 0,
    @SerialName("receiveOnlyTotalItems") val receiveOnlyTotalItems: Long = 0,
)

@Serializable
data class BrowseEntryDto(
    val name: String = "",
    val type: String = "FILE_INFO_TYPE_FILE",
    val size: Long = 0,
    val modTime: String = "",
)

@Serializable
data class ShareLinkRequestDto(
    val folder: String,
    val path: String,
    val ttlMinutes: Int = 60,
    val password: String = "",
    val maxDownloads: Int = 0,
    val encryptAtRest: Boolean = false,
)

@Serializable
data class ShareLinkResponseDto(
    val token: String = "",
    val url: String = "",
    val expiresAt: String = "",
)

@Serializable
data class TunnelStatusDto(
    val enabled: Boolean = false,
    val active: Boolean = false,
    val installing: Boolean = false,
    val autoStartTunnel: Boolean = false,
    val hasToken: Boolean = false,
    val wanUrl: String = "",
    val wanUrls: List<String> = emptyList(),
    val provider: String = "",
    val lastError: String = "",
)

@Serializable
data class TunnelStartRequestDto(
    val tunnelToken: String = "",
    val namedWanUrl: String = "",
    val autoStart: Boolean = true,
)

@Serializable
data class SyncDsCommandRequestDto(
    val command: String,
    val target: String = "",
)

@Serializable
data class ShieldIncidentDto(
    val id: String = "",
    val folderID: String = "",
    val reason: String = "",
    val triggerPath: String = "",
    val triggeredAt: String = "",
    val resolved: Boolean = false,
)

@Serializable
data class ShieldStatusDto(
    val enabled: Boolean = true,
    val quarantinedFolders: List<String> = emptyList(),
    val incidents: List<ShieldIncidentDto> = emptyList(),
)

@Serializable
data class PairJoinRequestDto(
    val pin: String,
    val hostHint: String = "",
)

@Serializable
data class AddFolderRequestDto(
    val id: String,
    val label: String,
    val path: String,
    val type: String = "sendreceive",
)

@Serializable
data class VirtualFileOpRequestDto(
    val folderID: String,
    val path: String,
)

@Serializable
data class DiskTelemetryDto(
    val mount: String = "",
    val totalGb: Double = 0.0,
    val freeGb: Double = 0.0,
    val usedPct: Int = 0,
)

@Serializable
data class RemoteTelemetryDto(
    val hostname: String = "",
    val os: String = "",
    val cpuCores: Int = 0,
    val memoryTotalMb: Long = 0L,
    val memoryUsedMb: Long = 0L,
    val memoryPct: Int = 0,
    val uptimeSec: Long = 0L,
    val disks: List<DiskTelemetryDto> = emptyList(),
    val macAddress: String = "",
    val lanUrl: String = "",
    val wanUrl: String = "",
)

@Serializable
data class RemoteAuditEntryDto(
    val id: Long = 0L,
    val command: String = "",
    val remoteAddr: String = "",
    val status: String = "",
    val timestamp: String = "",
)

@Serializable
data class RemoteAuditResponseDto(
    val entries: List<RemoteAuditEntryDto> = emptyList(),
)

@Serializable
data class FolderEncryptionDeviceDto(
    val deviceID: String = "",
    val deviceName: String = "",
    val untrusted: Boolean = false,
    val hasEncryptionPassword: Boolean = false,
    val passwordToken: String = "",
)

@Serializable
data class FolderEncryptionStatusDto(
    val folderID: String = "",
    val label: String = "",
    val type: String = "",
    val sensitiveVault: Boolean = false,
    val isEncrypted: Boolean = false,
    val devices: List<FolderEncryptionDeviceDto> = emptyList(),
)

@Serializable
data class FoldersEncryptionResponseDto(
    val folders: List<FolderEncryptionStatusDto> = emptyList(),
)

@Serializable
data class SetFolderEncryptionRequestDto(
    val folderID: String,
    val deviceID: String = "",
    val password: String = "",
    val untrusted: Boolean? = null,
    val sensitiveVault: Boolean? = null,
)

@Serializable
data class ClipboardPayloadDto(
    val available: Boolean = false,
    val ciphertext: String = "",
    val nonce: String = "",
    val alg: String = "xchacha20-poly1305",
    val senderDevice: String = "",
    val expiresAt: String = "",
)

@Serializable
data class SyncScheduleConfigDto(
    val enabled: Boolean = false,
    val quietStart: String = "23:00",
    val quietEnd: String = "07:00",
    val maxSendKbps: Int = 0,
    val maxRecvKbps: Int = 0,
    val pauseFolders: List<String> = emptyList(),
)

@Serializable
data class SchedulerResponseDto(
    val schedule: SyncScheduleConfigDto = SyncScheduleConfigDto(),
    val inQuietWindow: Boolean = false,
)

@Serializable
data class WidgetSummaryDto(
    val healthScore: Int = 100,
    val onlineDevices: Int = 0,
    val totalDevices: Int = 0,
    val inBytesTotal: Long = 0,
    val outBytesTotal: Long = 0,
    val tunnelActive: Boolean = false,
    val tunnelUrl: String = "",
    val pausedFolders: Int = 0,
)

@Serializable
data class StVersionEntryDto(
    val versionFile: String = "",
    val relativePath: String = "",
    val size: Long = 0L,
    val modTime: String = "",
)

@Serializable
data class VersionsListResponseDto(
    val folderID: String = "",
    val versions: List<StVersionEntryDto> = emptyList(),
)

@Serializable
data class RestoreVersionRequestDto(
    val folderID: String,
    val versionFile: String,
    val targetPath: String = "",
)

@Serializable
data class AlertFeedItemDto(
    val id: String = "",
    val severity: String = "info",
    val category: String = "",
    val title: String = "",
    val detail: String = "",
    val folderID: String = "",
)

@Serializable
data class AlertsFeedResponseDto(
    val alerts: List<AlertFeedItemDto> = emptyList(),
    val count: Int = 0,
)

