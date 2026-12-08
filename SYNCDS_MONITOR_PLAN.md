# Sync DS Monitor (`com.dataspace.syncds.monitor`) — Android Companion App Plan

> **Status:** Proposed for User Approval (No Android source code created yet)  
> **Target Backend:** Sync DS `v6.0.0-ds.1` / `v6.0.1-ds.1` REST API (`lib/api/`)  
> **Project Root:** `C:\Users\amr60\Videos\سينك\SyncDS-Monitor`

---

## 1. Verified Sync DS REST API Contract

All endpoints below were verified directly against `lib/api/syncds_routes.go` and `lib/api/api.go`:

| Feature Area | HTTP Method & Endpoint | Auth / Notes |
|---|---|---|
| **Server Status & Version** | `GET /rest/system/status`, `GET /rest/system/version` | Header `X-API-Key: <key>` |
| **Fleet Summary & Offline Peers** | `GET /rest/syncds/fleet/summary` | Returns `lanCount`, `wanCount`, `relayCount`, `disconnectedCount`, `conflictCount`, `overallCompletionPct`, and per-device `linkClass`, `connected`, `completionPct` |
| **Sync Health Score & Auto-Fix** | `GET /rest/syncds/health/score`, `POST /rest/syncds/health/fix-all` | Returns `score` (0–100), `breakdown`, `warnings`, `autoFixableCount` |
| **Live Connections & Transfers** | `GET /rest/system/connections`, `GET /rest/syncds/transfers/live` | Live `inbps`, `outbps`, `inBytesTotal`, `outBytesTotal`, per-peer transport |
| **Folders & Rescan** | `GET /rest/system/config`, `GET /rest/db/status?folder=...`, `POST /rest/db/scan?folder=...` | Folder list, `sensitiveVault`, progress, 1-tap rescan |
| **Device Pause / Resume / Route** | `POST /rest/system/pause?device=...`, `POST /rest/system/resume?device=...`, `POST /rest/syncds/devices/upgrade-link` | Quick remote control actions (Admin role) |
| **Turbo Transfer Mode** | `GET /rest/syncds/turbo-mode`, `POST /rest/syncds/turbo-mode` | Switch `turbo` / `balanced` / `low_power` remotely |
| **Conflicts & Resolution** | `GET /rest/system/conflicts`, `POST /rest/system/conflicts/resolve` | List `.sync-conflict` files & resolve remotely |
| **Activity, Audit & Digest** | `GET /rest/system/activity?limit=50`, `GET /rest/syncds/audit?limit=50`, `GET /rest/syncds/reports/digest?period=daily` | Timeline, security audit, daily/weekly fleet digest |
| **Quick Lock & Pairing** | `GET /rest/noauth/lock`, `POST /rest/syncds/pair/pin`, `POST /rest/syncds/pair/join`, `POST /rest/system/invite/parse` | Role check (`admin`/`viewer`), 6-digit PIN, `STINV1` invite |

---

## 2. UX & Visual Design System

### 2.1 Theme & Color Tokens (Light / Dark Slate / Black OLED)
- **Light Mode:** Canvas `#F4F6F9`, Surface `#FFFFFF`, Alt Surface `#F8FAFC`, Hairline `#E2E8F0`, Primary Ink `#0F172A`, Electric Cobalt `#0F52FF`, Cyan Telemetry `#06B6D4`.
- **Dark Slate Mode:** Canvas `#11141A`, Surface `#161B24`, Alt Surface `#1C222E`, Hairline `#262F3F`, Primary Ink `#F1F5F9`, Accent `#3B82F6`.
- **Black OLED Mode:** Canvas `#000000`, Surface `#0A0D12`, Alt Surface `#11161F`, Hairline `#1F2937`, Primary Ink `#F8FAFC`, Accent `#38BDF8`.

### 2.2 Typography, RTL/LTR & Mobile Ergonomics
- **Bilingual (`AR` RTL / `EN` LTR):** Full `strings.xml` (`values/` & `values-ar/`), automatic `LayoutDirection` mirroring for navigation and arrows, while forcing `LTR` + `fontFeatureSettings = "tnum"` on Device IDs, IP addresses, paths, transfer speeds, and percentages.
- **Touch Targets:** Minimum `48dp` interactive targets, single-hand bottom navigation bar (4 tabs: `Dashboard`, `Devices`, `Folders`, `Issues`), plus top-bar Server Switcher & Settings button.

### 2.3 Screen Architecture (5 Core Screens + Onboarding/QR)
1. **Onboarding & Server Vault (`ServerSetupScreen` + `QrScannerSheet`):**
   - Add/switch multiple Sync DS servers (`Name`, `Base URL`, `API Key`).
   - **QR Code Scanner:** Scan a Sync DS server config QR (`syncds://connect?...` or JSON `{url, apiKey}`) or `STINV1` invite.
   - **Self-Signed HTTPS (`TOFU`):** Prompts user once to trust and pin the server's SHA-256 TLS certificate fingerprint.
2. **Dashboard (`DashboardScreen`):**
   - **Asymmetric Hero Node Card:** Active server name, live pulse indicator, `Sync Health %` ring, active `Turbo/Balanced/Low-Power` chip, and `Fix All` button when `autoFixableCount > 0`.
   - **Live Throughput Card:** Download (`↓`) and Upload (`↑`) rates + session totals.
   - **3-Metric Bento Row:** `Online/Offline Peers`, `Conflicts Count`, `Folders Synced`.
   - **Fleet Digest Strip:** Quick daily summary & pull-to-refresh.
3. **Devices & Topology (`DevicesScreen`):**
   - Filter chips: `All`, `Online`, `Offline`, `Relay`.
   - Clean device cards showing transport badge (`LAN` / `QUIC` / `WAN` / `Relay`), completion %, 1-tap `Pause/Resume`, `Upgrade to Direct`, and `6-Digit PIN` pairing sheet.
4. **Folders & Quick Control (`FoldersScreen`):**
   - Search bar + status chips (`All`, `Syncing`, `Out of Sync`, `Paused`, `Vault`).
   - Folder cards with progress bar, `Vault` lock badge, file/byte stats, and 1-tap `Rescan` / `Pause/Resume`.
5. **Issues, Conflicts & Activity (`IssuesScreen`):**
   - Segmented tabs: `Health Warnings`, `Conflicts`, `Activity & Audit`.
   - 1-tap conflict resolution (`Keep Original` / `Keep Conflict`) and 1-tap `Fix All Health Issues`.
6. **Settings & Background Monitor (`SettingsScreen`):**
   - Manage saved servers, Theme (`Light` / `Dark Slate` / `Black OLED`), Language (`System` / `AR` / `EN`), `WorkManager` check interval (`15m` / `30m` / `1h`), and per-category notification toggles (`Offline Device`, `New Conflict`, `Health Score < 75%`).

---

## 3. Technical Architecture (Clean Architecture + MVVM)

- **Language & UI:** Kotlin, Jetpack Compose, Material 3, Navigation Compose.
- **DI & Async:** Hilt, Kotlin Coroutines + `StateFlow`.
- **Networking & Security:** Retrofit + OkHttp + Kotlinx Serialization, `ApiKeyInterceptor`, `TofuTrustManager` (SHA-256 cert pinning), `EncryptedSharedPreferences` (AndroidX Security Crypto) for API keys.
- **Offline Cache & Background Monitoring:** Room database (last-known `FleetSnapshot` & `AlertHistoryEntity` for diffing state changes) + `WorkManager` (`FleetMonitorWorker` with `NotificationChannel`s for `Offline Devices`, `Conflicts`, and `Health Alerts`).
- **QR Scanning:** CameraX + ML Kit Barcode Scanning.

### Package Layout (`com.dataspace.syncds.monitor`)
- `core/network/` (`OkHttpClientFactory`, `TofuTrustManager`, `ApiKeyInterceptor`)
- `core/security/` (`SecureServerVault` using `EncryptedSharedPreferences`)
- `data/remote/` (`SyncDsApiService`, DTOs matching Go JSON tags)
- `data/local/` (`MonitorDatabase`, `ServerProfileEntity`, `AlertHistoryDao`)
- `data/repository/` (`ServerRepository`, `FleetRepository`, `MonitorAlertRepository`)
- `domain/usecase/` (`EvaluateFleetAlertsUseCase`, `ResolveConflictUseCase`, `ToggleTurboModeUseCase`)
- `worker/` (`FleetMonitorWorker`, `NotificationHelper`)
- `ui/theme/` (`Color.kt`, `Theme.kt`, `Type.kt` with Light / Dark Slate / Black OLED)
- `ui/screens/` (`onboarding/`, `dashboard/`, `devices/`, `folders/`, `issues/`, `settings/`)

---

## 4. Implementation Phases, Testing & Build

1. **Phase 1 — Project Scaffold, Security & Network Core:**
   - Initialize Gradle Kotlin DSL project in `C:\Users\amr60\Videos\سينك\SyncDS-Monitor`, Hilt, Compose M3, Room, Retrofit/OkHttp, `TofuTrustManager`, `SecureServerVault`, DTOs, and `MockWebServer` unit tests.
2. **Phase 2 — Onboarding, QR Scanner, Dashboard & Devices:**
   - Implement multi-server setup, CameraX/ML Kit QR scanner, `DashboardScreen`, and `DevicesScreen` with ViewModels + unit tests for `EvaluateFleetAlertsUseCase`.
3. **Phase 3 — Folders, Issues/Conflicts, Settings & Bilingual RTL Polish:**
   - Implement `FoldersScreen`, `IssuesScreen` (with conflict resolution), `SettingsScreen`, full `AR`/`EN` `strings.xml`, and `Light` / `Dark Slate` / `Black OLED` themes.
4. **Phase 4 — `WorkManager` Background Alerts, Testing & APK Build:**
   - Implement `FleetMonitorWorker` + Notification channels, run `./gradlew testDebugUnitTest` and `./gradlew assembleDebug`, and verify on emulator/device.
