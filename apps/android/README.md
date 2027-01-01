# `apps/android` — Native Kotlin + Jetpack Compose Companion

Primary mobile client. Native Kotlin avoids Tauri Android's slow build times and WebView limitations (prior Tauri Android measurements showed ~25 min cold builds / ~5 min rebuilds) while giving first-class access to Android OS APIs and sensors.

## v1 Focus & Planned Modules

### v1 (Tasks + PARA + Sleep/Weight)
- `data/local/` — **Room** offline-first **write outbox** (`idempotency_key` per event) + optional **read-only last snapshot** for instant open when offline (server remains authoritative for all writes)
- `data/sync/` — **WorkManager** periodic batched uploader over Tailscale (15–60 min, battery-friendly, exponential backoff)
- `sensors/health/` — **Health Connect** incremental reader for wearable sleep stages, HR, HRV, steps, and weight, bucketed by **`Asia/Bangkok` (`+07:00`)** and **`sleep_night`**
- `ui/` — Jetpack Compose dashboard (Macro/Micro Calendar, PARA links, Tasks, Sleep & Weight) + Glance home widget

### Wind-Down & Deferred Features
- **Wind-down nudges:** Use Android's built-in **Digital Wellbeing** schedules rather than duplicating custom app lockouts.
- **Deferred post-v1:** Bank `NotificationListenerService`, share-intent slip OCR, and finance ledger integration (reuse `traj` CLI or defer until after v1 stabilizes).

## Local Toolchain Requirements

- Android SDK (`ANDROID_HOME`, e.g., `<android-sdk>`): `platforms/android-34+`, `build-tools/34.0.0+`
- JDK: OpenJDK 17+ (or Android Studio bundled JBR)
- Gradle wrapper committed once the Android project skeleton is initialized and verified against an emulator.
