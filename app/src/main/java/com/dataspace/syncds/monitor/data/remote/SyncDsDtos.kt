package com.dataspace.syncds.monitor.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SystemStatusDto(
    val myID: String = "",
    val uptime: Long = 0,
)

@Serializable
data class SystemVersionDto(
    val version: String = "",
    val os: String = "",
    val arch: String = "",
)

@Serializable
data class FleetSummaryDto(
    val lanCount: Int = 0,
    val wanCount: Int = 0,
    val relayCount: Int = 0,
    val disconnectedCount: Int = 0,
    val conflictCount: Int = 0,
    val overallCompletionPct: Double = 100.0,
    val natType: String = "",
    val devices: List<FleetDeviceDto> = emptyList(),
)

@Serializable
data class FleetDeviceDto(
    val deviceID: String = "",
    val name: String = "",
    val connected: Boolean = false,
    val paused: Boolean = false,
    val linkClass: String = "disconnected",
    val address: String = "",
    val completionPct: Double = 0.0,
    val needBytes: Long = 0,
    val needItems: Long = 0,
    val rttMs: Double = 0.0,
)

@Serializable
data class HealthScoreDto(
    val score: Int = 100,
    val autoFixableCount: Int = 0,
    val warnings: List<HealthWarningDto> = emptyList(),
)

@Serializable
data class HealthWarningDto(
    val id: String = "",
    val category: String = "",
    val severity: String = "warning",
    val title: String = "",
    val detail: String = "",
    val autoFixable: Boolean = false,
)

@Serializable
data class HealthFixAllResultDto(
    val actionsTaken: List<String> = emptyList(),
    val report: HealthScoreDto? = null,
)

@Serializable
data class SystemConnectionsDto(
    val total: ConnectionStatsDto = ConnectionStatsDto(),
    val connections: Map<String, ConnectionStatsDto> = emptyMap(),
)

@Serializable
data class ConnectionStatsDto(
    val connected: Boolean = false,
    val paused: Boolean = false,
    val inBytesTotal: Long = 0,
    val outBytesTotal: Long = 0,
    val inbps: Long = 0,
    val outbps: Long = 0,
    val type: String = "",
    val address: String = "",
    val isLocal: Boolean = false,
)

@Serializable
data class LiveTransfersDto(
    val totalInBps: Long = 0,
    val totalOutBps: Long = 0,
)

@Serializable
data class SystemConfigDto(
    val folders: List<FolderConfigDto> = emptyList(),
    val devices: List<DeviceConfigDto> = emptyList(),
    val options: OptionsConfigDto = OptionsConfigDto(),
)

@Serializable
data class FolderConfigDto(
    val id: String = "",
    val label: String = "",
    val path: String = "",
    val type: String = "sendreceive",
    val paused: Boolean = false,
    val sensitiveVault: Boolean = false,
    val maxFileSizeMB: Int = 0,
    val archiveOlderThanDays: Int = 0,
)

@Serializable
data class DeviceConfigDto(
    val deviceID: String = "",
    val name: String = "",
    val paused: Boolean = false,
)

@Serializable
data class OptionsConfigDto(
    val turboTransferMode: String = "balanced",
)

@Serializable
data class DbStatusDto(
    val state: String = "idle",
    val localBytes: Long = 0,
    val localFiles: Long = 0,
    val globalBytes: Long = 0,
    val needBytes: Long = 0,
    val needFiles: Long = 0,
)

@Serializable
data class TurboModeDto(
    val mode: String = "balanced",
    val maxSendKbps: Int = 0,
    val maxRecvKbps: Int = 0,
    val maxFolderConcurrency: Int = 0,
    val setLowPriority: Boolean = true,
)

@Serializable
data class ConflictsResponseDto(
    val conflicts: List<ConflictItemDto> = emptyList(),
)

@Serializable
data class ConflictItemDto(
    val folderID: String = "",
    val folderLabel: String = "",
    val conflictPath: String = "",
    val originalPath: String = "",
    val sizeBytes: Long = 0,
    val modifiedAt: String = "",
)

@Serializable
data class ConflictResolveRequestDto(
    val folderID: String,
    val conflictPath: String,
    val strategy: String, // "keep_original" or "keep_conflict"
)

@Serializable
data class ActivityResponseDto(
    val items: List<ActivityItemDto> = emptyList(),
)

@Serializable
data class ActivityItemDto(
    val id: String = "",
    val type: String = "",
    val message: String = "",
    val time: String = "",
    val folder: String = "",
    val device: String = "",
)

@Serializable
data class AuditListDto(
    val chainValid: Boolean = true,
    val entries: List<AuditEntryDto> = emptyList(),
)

@Serializable
data class AuditEntryDto(
    val timestamp: String = "",
    val actor: String = "",
    val role: String = "",
    val action: String = "",
    val target: String = "",
    val outcome: String = "",
    val detail: String = "",
)

@Serializable
data class FleetDigestDto(
    val period: String = "daily",
    val deviceName: String = "",
    val version: String = "",
    val folderCount: Int = 0,
    val outOfSyncFolders: Int = 0,
    val deviceCount: Int = 0,
    val onlineDevices: Int = 0,
    val offlineDevices: Int = 0,
    val totalBytesSynced: Long = 0,
    val recentAlertCount: Int = 0,
    val summary: String = "",
)

@Serializable
data class LockStatusDto(
    val locked: Boolean = false,
    val role: String = "admin",
    val hasPin: Boolean = false,
)

@Serializable
data class PairPinResponseDto(
    val active: Boolean = false,
    val pin: String = "",
    val ttlSeconds: Int = 0,
)

@Serializable
data class PairJoinRequestDto(
    val pin: String,
    val hostHint: String = "",
    val deviceID: String = "",
)

@Serializable
data class UpgradeLinkRequestDto(
    @SerialName("deviceID") val deviceID: String,
)

@Serializable
data class SendNoteRequestDto(
    val deviceID: String = "",
    val message: String,
    val urgent: Boolean = true,
)

@Serializable
data class InviteParseRequestDto(
    val token: String,
)

@Serializable
data class InviteParseResponseDto(
    val deviceID: String = "",
    val name: String = "",
    val addresses: List<String> = emptyList(),
)

@Serializable
data class MonitorPairRequestDto(
    val pin: String,
)

@Serializable
data class MonitorPairResponseDto(
    val lanUrl: String = "",
    val wanUrl: String = "",
    val apiKey: String = "",
    val tlsCertSha256: String = "",
    val deviceName: String = "",
    val deviceID: String = "",
)

@Serializable
data class BrowseEntryDto(
    val name: String = "",
    val type: String = "file",
    val size: Long = 0L,
    val modTime: String = "",
)

@Serializable
data class ShareLinkRequestDto(
    val folder: String,
    val path: String,
    val ttlMinutes: Int = 60,
    val password: String = "",
)

@Serializable
data class ShareLinkResponseDto(
    val token: String = "",
    val urlPath: String = "",
    val expiresAt: String = "",
    val passwordProtected: Boolean = false,
)

@Serializable
data class CreateFolderRequestDto(
    val id: String,
    val label: String,
    val path: String,
    val type: String = "sendreceive",
)
