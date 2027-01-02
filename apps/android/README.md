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
- JDK 17+ (tested locally with OpenJDK 25 via Android Studio JBR; CI pins Temurin JDK 21)
- Gradle wrapper is committed (`./gradlew`, Gradle `9.9.2` with `distributionSha256Sum`)

### Toolchain Versions

Defined in `gradle/libs.versions.toml`: AGP `9.5.3` (built-in Kotlin, no `org.jetbrains.kotlin.android` plugin), Kotlin plugins `2.2.21`, KSP `2.3.16`, Compose BOM `2026.06.01`, Room `2.8.5`, WorkManager `2.12.0`, Health Connect `1.1.0`, OkHttp `5.4.0`, `kotlinx-serialization-json` `1.9.0`, `kotlinx-coroutines` `1.11.0`, `compileSdk = 36`, `targetSdk = 35`, `minSdk = 26`.

### Android Studio

1. Open `apps/android` as a project in Android Studio.
2. Let Gradle sync using the bundled wrapper (`9.9.2`) and `gradle/libs.versions.toml`.
3. Run unit tests: `app` → `src/test` → `ModelsTest` (or via `./gradlew` below).
4. Deploy to an Android 14+ device or emulator with Health Connect available.

### Command Line

```bash
cd apps/android
# Set JAVA_HOME (JDK 17–25) and ANDROID_HOME if not already in your environment:
# export JAVA_HOME=/home/<user>/.local/share/android-studio/jbr
# export ANDROID_HOME="$HOME/Android/Sdk"

./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Debug APK output: `apps/android/app/build/outputs/apk/debug/app-debug.apk`.

### Install & Connect Locally (Debug Build)

1. Start `everything-server` using the root README quickstart (or a throwaway DB under `/tmp`):

   ```bash
   export EVERYTHING_DB_PATH=/tmp/everything-dev.db
   cargo run -p everything-server -- seed
   cargo run -p everything-server -- issue-token android-dev read:tasks,write:tasks,read:health,ingest:device
   cargo run -p everything-server
   ```

2. Install the debug APK and forward port `8788` over `adb`:

   ```bash
   adb install -r apps/android/app/build/outputs/apk/debug/app-debug.apk
   adb reverse tcp:8788 tcp:8788
   ```

3. Launch **everything** on the device/emulator, open the gear icon (**Server Settings**), enter:
   - **Tailscale Server URL:** `http://127.0.0.1:8788`
   - **Scoped Bearer Token:** the `ev_...` token printed by `issue-token`
   Tap **Test /health**, then **Save**.

Cleartext HTTP is disabled in `src/main/res/xml/network_security_config.xml` (`release` builds deny all cleartext). Only debug builds overlay `src/debug/res/xml/network_security_config.xml` to permit cleartext strictly for `127.0.0.1` and `localhost`.

## Health Connect Setup

- Android 14+ ships Health Connect as a system module; Android 8–13 devices install Health Connect from Google Play.
- The manifest declares `android.permission.health.READ_SLEEP` and `android.permission.health.READ_WEIGHT`, plus:
  - `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` (Android 13 and below)
  - `ViewPermissionUsageActivity` alias with `android.intent.action.VIEW_PERMISSION_USAGE` + `HEALTH_PERMISSIONS` (Android 14+)
- On first launch, tap **Allow** on the Health Connect card and grant read access for both Sleep and Weight (sync currently requires both permissions).
- Sleep sessions are sent as UTC RFC3339 `startIso` / `endIso`; `everything-server` assigns `sleepDate` to the `Asia/Bangkok` (`+07:00`) wake-up date (`endIso`).

## Activity Tracking

Settings → Tracking. Nothing is collected unless **Track my activity** is on and that row is allowed. Permissions are asked only when a row is tapped. Events go to your own server (`POST /v1/activity/batch`, token scope `write:activity`) and are not exposed over MCP.

| Row | Event kinds | What is sent |
| --- | --- | --- |
| Location, usage access, notification access | `location`, `app`, `screen`, `notification` | Coordinates, app and screen changes, notification text |
| Steps, heart rate and workouts | `steps`, `heart_rate`, `exercise` | 15-minute Health Connect totals (sent 2 hours after the bucket ends) and workout sessions |
| Calls | `call` | Direction, number, the call log's cached name, duration |
| Text messages | `sms` | Direction, address, body (one-time codes masked, cut to 8 KiB) |
| Photos and videos | `media` | Type, size, dimensions, duration, folder name, photo location. Never file names or files |

- The first collection looks back 7 days. Nothing timed while tracking was off is ever read.
- "Selected photos only" counts as not allowed.
- Text messages are SMS only: RCS chats and MMS are not in the SMS store.
- The one-time-code mask needs a word such as "OTP", "code" or "รหัส" and covers 4–8 digits.
- A sideloaded build may need **App info → ⋮ → Allow restricted settings** before calls or text messages can be allowed.

## Tailscale Connection & Security

1. Ensure Tailscale is active on both the phone and `<oracle-vps>`.
2. Expose `everything-server` (`127.0.0.1:8788`) via `tailscale serve` with `--https=8443` so it is reachable at `https://<node>.<tailnet>.ts.net:8443` (valid HTTPS certificate, zero public ports).
3. Mint a least-privilege device token scoped only for Android (`read:tasks`, `write:tasks`, `read:health`, `ingest:device`).
4. Open the gear icon in the app, enter `https://<node>.<tailnet>.ts.net:8443` and the token, tap **Test /health**, then **Save**.
5. Cleartext HTTP is disabled in release builds (`android:usesCleartextTraffic="false"` and `src/main/res/xml/network_security_config.xml`); only debug builds allow cleartext to `127.0.0.1` and `localhost` for `adb reverse`.
6. Token storage currently uses `MODE_PRIVATE` `SharedPreferences` with `android:allowBackup="false"` and backup exclusions in `data_extraction_rules.xml`; harden with Android Keystore AES-GCM wrapping before distributing outside personal devices.
7. Known server-side caveat: `POST /v1/tasks` currently ignores the `Idempotency-Key` header (so if an HTTP request commits on the server and times out before the client receives `201`, a retry can create a duplicate task). Offline queueing while the server is unreachable still delivers once after the server returns.

## Wind-Down & Deferred Features

- **Wind-down nudges:** Use Android's built-in **Digital Wellbeing** schedules rather than reimplementing custom app lockouts.
- **Deferred post-v1:** Glance home widget, bank `NotificationListenerService`, share-intent slip OCR, and finance ledger integration (reuse `traj` CLI or defer until after v1 stabilizes).
