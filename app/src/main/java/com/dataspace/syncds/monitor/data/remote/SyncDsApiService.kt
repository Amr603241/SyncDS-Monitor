package com.dataspace.syncds.monitor.data.remote

import com.dataspace.syncds.monitor.data.remote.AddFolderRequestDto
import com.dataspace.syncds.monitor.data.remote.BrowseEntryDto
import com.dataspace.syncds.monitor.data.remote.ConfigDto
import com.dataspace.syncds.monitor.data.remote.ConnectionsResponseDto
import com.dataspace.syncds.monitor.data.remote.DoctorReportDto
import com.dataspace.syncds.monitor.data.remote.FolderStatusDto
import com.dataspace.syncds.monitor.data.remote.HealthDiagnosticsDto
import com.dataspace.syncds.monitor.data.remote.MonitorPairRequestDto
import com.dataspace.syncds.monitor.data.remote.MonitorPairResponseDto
import com.dataspace.syncds.monitor.data.remote.PairJoinRequestDto
import com.dataspace.syncds.monitor.data.remote.ShareLinkRequestDto
import com.dataspace.syncds.monitor.data.remote.ShareLinkResponseDto
import com.dataspace.syncds.monitor.data.remote.ShieldStatusDto
import com.dataspace.syncds.monitor.data.remote.SystemStatusDto
import com.dataspace.syncds.monitor.data.remote.TunnelStatusDto
import com.dataspace.syncds.monitor.data.remote.VirtualFileOpRequestDto
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface SyncDsApiService {

    @POST("rest/noauth/monitor/pair")
    suspend fun postMonitorPair(@Body body: MonitorPairRequestDto): MonitorPairResponseDto

    @GET("rest/system/status")
    suspend fun getSystemStatus(): SystemStatusDto

    @GET("rest/system/connections")
    suspend fun getConnections(): ConnectionsResponseDto

    @GET("rest/syncds/health/diagnostics")
    suspend fun getHealthDiagnostics(): HealthDiagnosticsDto

    @POST("rest/syncds/health/fix-all")
    suspend fun postDoctorFixAll(): DoctorReportDto

    @GET("rest/config")
    suspend fun getConfig(): ConfigDto

    @GET("rest/db/status")
    suspend fun getFolderStatus(@Query("folder") folderId: String): FolderStatusDto

    @POST("rest/db/scan")
    suspend fun rescanFolder(@Query("folder") folderId: String)

    @PATCH("rest/config/folders/{id}")
    suspend fun patchFolder(
        @Path("id") folderId: String,
        @Body body: Map<String, Boolean>,
    )

    @PATCH("rest/config/devices/{id}")
    suspend fun patchDevice(
        @Path("id") deviceId: String,
        @Body body: Map<String, Boolean>,
    )

    @GET("rest/db/browse")
    suspend fun browseFolder(
        @Query("folder") folderId: String,
        @Query("levels") levels: Int = 1,
        @Query("prefix") prefix: String = "",
    ): List<BrowseEntryDto>

    @Streaming
    @GET("rest/syncds/fs/download")
    suspend fun downloadFile(
        @Query("folder") folderId: String,
        @Query("path") relativePath: String,
    ): ResponseBody

    @Streaming
    @GET("rest/syncds/fs/stream")
    suspend fun streamFile(
        @Query("folder") folderId: String,
        @Query("path") relativePath: String,
        @Header("Range") range: String? = null,
    ): ResponseBody

    @POST("rest/syncds/share/link")
    suspend fun createShareLink(@Body body: ShareLinkRequestDto): ShareLinkResponseDto

    @GET("rest/syncds/tunnel/status")
    suspend fun getTunnelStatus(): TunnelStatusDto

    @POST("rest/syncds/tunnel/start")
    suspend fun postTunnelStart(@Body body: TunnelStartRequestDto = TunnelStartRequestDto()): TunnelStatusDto

    @POST("rest/syncds/tunnel/stop")
    suspend fun postTunnelStop(): TunnelStatusDto

    @POST("rest/syncds/command")
    suspend fun postSyncDSCommand(@Body body: SyncDsCommandRequestDto)

    @GET("rest/syncds/remote/telemetry")
    suspend fun getRemoteTelemetry(): RemoteTelemetryDto

    @POST("rest/syncds/remote/power")
    suspend fun postRemotePower(@Body body: Map<String, String>)

    @GET("rest/syncds/remote/audit")
    suspend fun getRemoteAudit(): RemoteAuditResponseDto

    @POST("rest/syncds/files/hydrate")
    suspend fun postFileHydrate(@Body body: VirtualFileOpRequestDto)

    @POST("rest/syncds/files/dehydrate")
    suspend fun postFileDehydrate(@Body body: VirtualFileOpRequestDto)

    @POST("rest/syncds/fs/upload")
    suspend fun postUploadFile(
        @Query("folder") folderId: String,
        @Query("path") relativePath: String,
        @Body body: RequestBody,
        @Query("e2ee") e2ee: Int = 0,
        @Header("X-SyncDS-Encrypt-Password") encryptPassword: String? = null,
    )

    @GET("rest/syncds/monitor/qr")
    suspend fun getMonitorQr(): MonitorPairResponseDto

    @GET("rest/syncds/security/shield")
    suspend fun getSecurityShield(): ShieldStatusDto

    @POST("rest/syncds/security/shield/restore")
    suspend fun postSecurityShieldRestore(@Body body: Map<String, String>)

    @POST("rest/syncds/pair/join")
    suspend fun postPairJoin(@Body body: PairJoinRequestDto)

    @POST("rest/config/folders")
    suspend fun postAddFolder(@Body body: AddFolderRequestDto)

    @POST("rest/syncds/devices/upgrade-link")
    suspend fun postUrgentDeviceSync(@Body body: Map<String, String>)

    @GET("rest/syncds/folders/encryption")
    suspend fun getFoldersEncryption(): FoldersEncryptionResponseDto

    @POST("rest/syncds/folders/encryption")
    suspend fun postFoldersEncryption(@Body body: SetFolderEncryptionRequestDto)

    @POST("rest/syncds/vault/lock")
    suspend fun postVaultLock()

    @GET("rest/syncds/clipboard")
    suspend fun getClipboard(): ClipboardPayloadDto

    @POST("rest/syncds/clipboard")
    suspend fun postClipboard(@Body body: ClipboardPayloadDto)

    @GET("rest/syncds/scheduler")
    suspend fun getScheduler(): SchedulerResponseDto

    @POST("rest/syncds/scheduler")
    suspend fun postScheduler(@Body body: SyncScheduleConfigDto): SchedulerResponseDto

    @GET("rest/syncds/widget/summary")
    suspend fun getWidgetSummary(): WidgetSummaryDto

    @GET("rest/syncds/versions/list")
    suspend fun getVersionsList(@Query("folder") folderId: String, @Query("q") query: String = ""): VersionsListResponseDto

    @POST("rest/syncds/versions/restore")
    suspend fun postRestoreVersion(@Body body: RestoreVersionRequestDto)

    @GET("rest/syncds/alerts/feed")
    suspend fun getAlertsFeed(): AlertsFeedResponseDto
}
