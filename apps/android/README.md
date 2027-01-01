# `apps/android` — Native Kotlin + Jetpack Compose Companion

Primary mobile client for `everything`. Native Kotlin avoids Tauri Android's slow build times and WebView limitations while giving direct access to Health Connect, Room, and WorkManager.

## v1 Today Dashboard

- **Header:** `everything` title, Asia/Bangkok date, offline / last-synced pill (`Synced HH:MM` or `Offline · HH:MM`), manual Sync button, and Settings gear icon.
- **Sleep card:** Last night's duration vs 8h (`480m`) target progress bar + 7-night mini bar strip.
- **Weight card:** Latest `kg` reading, delta vs prior reading, and quick manual weight entry (`POST /v1/health/weight`).
- **Quick-capture box:** 2-tap task capture straight to the Room outbox (`POST /v1/tasks`, `status: "inbox"`).
- **Top 3 Tasks:** Title, priority badge (`P1`–`P4`), optional GitHub issue badge (`#42`), and optimistic completion checkbox (`POST /v1/tasks/{id}/complete` with `expectedRev`).
- **No fake demo data:** When unconfigured, the app displays a setup card prompting you to enter your Tailscale server URL and scoped bearer token.

## Module Layout

`app/src/main/java/com/fromsukong/everything/`

- `data/Models.kt` — `kotlinx.serialization` DTOs, URL validation, duration/weight formatting helpers
- `data/ServerConfigStore.kt` — stores Tailscale URL, device ID, Health Connect changes token, and bearer token in `MODE_PRIVATE` prefs (`allowBackup="false"`)
- `data/EverythingApi.kt` — OkHttp + `kotlinx.serialization` client (10s timeouts, `https://` enforcement with `http://` limited to loopback and Tailscale `100.64.0.0/10`)
- `data/OutboxEntity.kt`, `data/OutboxDao.kt`, `data/EverythingDatabase.kt` — Room offline write outbox (`idempotency_key` unique index) + read-only `/v1/today` snapshot cache (server stays authoritative)
- `health/HealthConnectReader.kt` — incremental Health Connect reader for `SleepSessionRecord` (duration, deep, REM) and `WeightRecord` via changes tokens (14-day initial lookback)
- `sync/SyncWorker.kt` — WorkManager `CoroutineWorker` (30-min periodic + immediate one-time sync, exponential backoff) that reads Health Connect → enqueues to Room outbox → flushes to `everything-server` → refreshes `/v1/today`
- `ui/Theme.kt`, `ui/MainViewModel.kt`, `ui/TodayScreen.kt`, `ui/SettingsDialog.kt`, `MainActivity.kt` — single-screen Material 3 Compose dashboard + Health Connect rationale dialog

## API Contract (`everything-server`)

All `/v1/*` requests send `Authorization: Bearer <token>` and `camelCase` JSON; outbox writes also attach `Idempotency-Key`.

- `GET /health` → `{ ok: bool }`
- `GET /v1/today` → `{ todayDateBkk, topTasks: Task[], inboxCount: int, openTaskCount: int, health?: HealthSummary }`
- `GET /v1/tasks?limit=20` → `{ tasks: Task[] }`
- `POST /v1/tasks` body `{ title, priority: 3, status: "inbox" }` → `201 { task }`
- `POST /v1/tasks/{id}/complete` body `{ expectedRev }` → `200 { id, status, rev }`
- `GET /v1/health/summary` → `{ targetSleepMinutes: 480, latestSleep?, sleepNights: [], latestWeight?, weightHistory: [] }`
- `POST /v1/health/sleep` body `{ deviceId, startIso, endIso, deepMinutes?, remMinutes?, source: "health_connect" }` → `200|201`
- `POST /v1/health/weight` body `{ deviceId, valueNum, unit: "kg", measuredAt, source: "health_connect" }` → `200|201`

## Build & Run

### Requirements

- Android SDK (`ANDROID_HOME`): `platforms/android-36`, `build-tools/36.0.0+`
- JDK 17+ (or Android Studio bundled JBR)
- Gradle 8.11.1+ (or Android Studio to generate and commit `gradlew` / `gradle/wrapper/`)

### Android Studio (recommended)

1. Open `apps/android` as a project in Android Studio.
2. Let Gradle sync using `gradle/libs.versions.toml` (AGP `8.10.0`, Kotlin `2.1.20`, `compileSdk = 36`, `targetSdk = 35`, `minSdk = 26`).
3. Run unit tests: `app` → `src/test` → `ModelsTest` (or via Gradle below).
4. Deploy to an Android 14+ device or emulator with Health Connect available.

### Command Line (with Gradle installed)

```bash
cd apps/android
gradle testDebugUnitTest
gradle assembleDebug
```

Once Gradle wrapper is initialized (`gradle wrapper --gradle-version 8.11.1`), commit `gradlew`, `gradlew.bat`, and `gradle/wrapper/*` and use `./gradlew` instead.

## Health Connect Setup

- Android 14+ ships Health Connect as a system module; Android 8–13 devices install Health Connect from Google Play.
- The manifest declares `android.permission.health.READ_SLEEP` and `android.permission.health.READ_WEIGHT`, plus:
  - `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` (Android 13 and below)
  - `ViewPermissionUsageActivity` alias with `android.intent.action.VIEW_PERMISSION_USAGE` + `HEALTH_PERMISSIONS` (Android 14+)
- On first launch, tap **Allow** on the Health Connect card and grant read access for Sleep and Weight.

## Tailscale Connection & Security

1. Ensure Tailscale is active on both the phone and `<oracle-vps>`.
2. Expose `everything-server` (`127.0.0.1:8788`) via `tailscale serve` so it is reachable at `https://<node>.<tailnet>.ts.net` (valid HTTPS certificate, zero public ports).
3. Mint a least-privilege device token scoped only for Android (`read:tasks`, `write:tasks`, `read:health`, `ingest:device`).
4. Open the gear icon in the app, enter `https://<node>.<tailnet>.ts.net` and the token, tap **Test /health**, then **Save**.
5. Cleartext HTTP is disabled at the Android manifest level (`android:usesCleartextTraffic="false"`). Local HTTP testing (`localhost` / `127.0.0.1` / `100.64.0.0/10`) requires a debug-only `network_security_config.xml`.
6. Token storage currently uses `MODE_PRIVATE` `SharedPreferences` with `android:allowBackup="false"` and backup exclusions in `data_extraction_rules.xml`; harden with Android Keystore AES-GCM wrapping before distributing outside personal devices.

## Wind-Down & Deferred Features

- **Wind-down nudges:** Use Android's built-in **Digital Wellbeing** schedules rather than reimplementing custom app lockouts.
- **Deferred post-v1:** Glance home widget, bank `NotificationListenerService`, share-intent slip OCR, and finance ledger integration (reuse `traj` CLI or defer until after v1 stabilizes).
