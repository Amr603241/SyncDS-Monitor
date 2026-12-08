package com.dataspace.syncds.monitor.data.remote

import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface SyncDsApiService {

    @GET("rest/system/status")
    suspend fun getSystemStatus(): SystemStatusDto

    @GET("rest/system/version")
    suspend fun getSystemVersion(): SystemVersionDto

    @GET("rest/syncds/fleet/summary")
    suspend fun getFleetSummary(): FleetSummaryDto

    @GET("rest/syncds/health/score")
    suspend fun getHealthScore(): HealthScoreDto

    @POST("rest/syncds/health/fix-all")
    suspend fun postHealthFixAll(): HealthFixAllResultDto

    @GET("rest/system/connections")
    suspend fun getConnections(): SystemConnectionsDto

    @GET("rest/syncds/transfers/live")
    suspend fun getLiveTransfers(): LiveTransfersDto

    @GET("rest/system/config")
    suspend fun getConfig(): SystemConfigDto

    @GET("rest/db/status")
    suspend fun getDbStatus(@Query("folder") folderId: String): DbStatusDto

    @POST("rest/db/scan")
    suspend fun postDbScan(@Query("folder") folderId: String)

    @POST("rest/system/pause")
    suspend fun postPauseDevice(@Query("device") deviceId: String)

    @POST("rest/system/resume")
    suspend fun postResumeDevice(@Query("device") deviceId: String)

    @POST("rest/syncds/devices/upgrade-link")
    suspend fun postUpgradeDeviceLink(@Body req: UpgradeLinkRequestDto)

    @GET("rest/syncds/turbo-mode")
    suspend fun getTurboMode(): TurboModeDto

    @POST("rest/syncds/turbo-mode")
    suspend fun postTurboMode(@Body body: Map<String, String>): TurboModeDto

    @GET("rest/system/conflicts")
    suspend fun getConflicts(@Query("folder") folderId: String? = null): ConflictsResponseDto

    @POST("rest/system/conflicts/resolve")
    suspend fun postResolveConflict(@Body req: ConflictResolveRequestDto)

    @GET("rest/system/activity")
    suspend fun getActivity(@Query("limit") limit: Int = 50): ActivityResponseDto

    @GET("rest/syncds/audit")
    suspend fun getAudit(@Query("limit") limit: Int = 50): AuditListDto

    @GET("rest/syncds/reports/digest")
    suspend fun getFleetDigest(@Query("period") period: String = "daily"): FleetDigestDto

    @GET("rest/noauth/lock")
    suspend fun getLockStatus(): LockStatusDto

    @POST("rest/syncds/pair/pin")
    suspend fun postGeneratePairPin(@Body body: Map<String, List<String>> = emptyMap()): PairPinResponseDto

    @POST("rest/syncds/pair/join")
    suspend fun postPairJoin(@Body req: PairJoinRequestDto)

    @POST("rest/syncds/diagnostics/auto-fix")
    suspend fun postDiagnosticsAutoFix()

    @POST("rest/syncds/notes/send")
    suspend fun postSendNote(@Body req: SendNoteRequestDto)

    @POST("rest/system/invite/parse")
    suspend fun postParseInvite(@Body req: InviteParseRequestDto): InviteParseResponseDto

    @POST("rest/noauth/monitor/pair")
    suspend fun postMonitorPair(@Body req: MonitorPairRequestDto): MonitorPairResponseDto

    @GET("rest/db/browse")
    suspend fun getDbBrowse(
        @Query("folder") folderId: String,
        @Query("prefix") prefix: String = "",
        @Query("levels") levels: Int = 1,
    ): List<BrowseEntryDto>

    @Streaming
    @GET("rest/syncds/fs/download")
    suspend fun downloadFile(
        @Query("folder") folderId: String,
        @Query("path") path: String,
    ): ResponseBody

    @POST("rest/syncds/share/link")
    suspend fun postCreateShareLink(@Body req: ShareLinkRequestDto): ShareLinkResponseDto

    @POST("rest/config/folders")
    suspend fun postAddFolder(@Body req: CreateFolderRequestDto)

    @PATCH("rest/config/folders/{id}")
    suspend fun patchFolderPaused(
        @Path("id") folderId: String,
        @Body body: Map<String, Boolean>,
    )

    @POST("rest/system/restart")
    suspend fun postSystemRestart()

    @POST("rest/system/shutdown")
    suspend fun postSystemShutdown()
}
