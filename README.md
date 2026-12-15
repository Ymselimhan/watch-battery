[🇬🇧 English](README.md) | [🇹🇷 Türkçe](README.tr.md)

# Watch Battery Analyzer (`v1.1.2`)

A standalone, minimalist monochrome **battery telemetry, discharge analytics, and app power-drain analyzer** built natively for **Wear OS 4 / 5 / 6** smartwatches using Jetpack Compose for Wear OS.

Designed to run completely independently on the watch without a companion phone app, it provides real-time electrical readings, historical discharge graphing, per-app battery usage breakdown, Wear OS Tiles, Watch Face Complications, and Ongoing Activity (Now Bar) integration.

---

## Features

### 1. Live Battery & Electrical Telemetry (Page 1)
- **Circular Battery Ring & Capacity**: Displays current percentage (`%`) alongside remaining/total capacity (`mAh`).
- **Charge & Drain Metrics**: Shows last charged timestamp, time on battery, hourly drain rate (`%/h`), and estimated remaining battery life.
- **Real-Time Sensor Readout**: Live battery current (`mA`), voltage (`V`), and temperature (`°C`).
- **Quick Refresh & Now Bar Toggle**: Tap the battery readout for haptic-confirmed refresh, or toggle the persistent **Now Bar** Ongoing Activity directly from the main screen.

### 2. Discharge Curve & Screen/Doze Breakdown (Page 2)
- **Discharge Graph (`BatteryDischargeChart`)**: Visualizes the actual battery drop from the start level down to the current level along with total discharged `mAh`.
- **State Durations**: Tracks **Screen On**, **Screen Off**, and **Deep Doze** durations with corresponding `mAh` estimates.

### 3. App-Level Battery Drain & Quick Stop (Page 3)
- **Usage & Power Breakdown**: Lists installed applications ranked by estimated drain (`%`), foreground screen time, CPU time, and wakelock (`WL`) duration.
- **Quick Stop / App Info Shortcut**:
  - **Tap** an actionable app to open its System App Info screen for quick **Force Stop** (on Wear OS 5+ / API 34+) or terminate background processes (on earlier versions).
  - **Long press** any app row to open its System App Info screen directly.
  - Core system components (`android`, `com.android.systemui`, `com.google.android.gms`, UID `1000`) are safely protected.

### 4. Wear OS Ecosystem Integrations
- **Wear OS Tile (`WatchBatteryTileService`)**: Quick-glance tile showing battery `%`, current (`mA`), drain rate, remaining time, and top consumer; tapping opens the app.
- **Watch Face Complication (`WatchBatteryComplicationService`)**: Supports `SHORT_TEXT`, `RANGED_VALUE`, and `LONG_TEXT` complications for live `%` and `mA` directly on your watch face.
- **Now Bar / Ongoing Activity (`BatteryOngoingService`)**: Persistent foreground service (`specialUse`) displaying live `%`, `mA`, and estimated remaining time in the watch's Ongoing Activity / Now Bar surface.

---

## Requirements

- **Watch**: Standalone smartwatch running **Wear OS 4 / 5 / 6** (`minSdk 30`, `targetSdk 36`)
- **Build Environment**:
  - JDK **17**
  - Android SDK Platform **36** & Build Tools
  - Gradle Wrapper (included: `./gradlew`)
  - ADB (Android Debug Bridge) for sideloading via Wi-Fi or USB debugging

---

## Build & Installation (From Scratch)

### 1. Clone & Build Release APK
```bash
git clone <repository-url>
cd watch-battery
./gradlew assembleRelease
```
> **Note:** By default in `app/build.gradle.kts`, the `release` build type uses the standard debug signing config so you can sideload it immediately. For distribution builds, configure your own release keystore.

The compiled APK will be generated at:
```text
app/build/outputs/apk/release/app-release.apk
```

### 2. Connect Watch via ADB & Install
Enable **Developer Options** and **ADB Debugging** (or Wireless Debugging) on your Wear OS watch, then connect and install:

```bash
# Connect over Wi-Fi (replace with your watch IP and port)
adb connect <WATCH_IP>:<PORT>

# Install or update the APK
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## Permissions

### 1. Usage Access (`PACKAGE_USAGE_STATS`) — *Required for App Drain Analysis*
Per-app battery consumption, screen time, CPU, and wakelock statistics require Usage Access permission.

- **Via Watch UI**: Swipe to Page 3 and tap the **Usage Access** prompt button to open Watch Settings, then allow **Pil Analizi** (`com.watchbattery.wear`).
- **Via ADB**:
  ```bash
  adb shell appops set com.watchbattery.wear GET_USAGE_STATS allow
  ```

### 2. Notifications (`POST_NOTIFICATIONS`) — *Required for Now Bar / Ongoing Activity*
On Wear OS 4+ (Android 13+), notification permission is needed to display the persistent **Now Bar** Ongoing Activity indicator.

- Accept the permission prompt on first launch, enable it under **Watch Settings → Apps → Notifications**, or grant it via ADB:
  ```bash
  adb shell pm grant com.watchbattery.wear android.permission.POST_NOTIFICATIONS
  ```

---

## Project Structure

```text
app/src/main/java/com/watchbattery/wear/
├── MainActivity.kt                    # 3-page Wear Compose UI & telemetry screens
├── WatchBatteryAnalyzer.kt            # BatteryManager, UsageStats, history & app-drain engine
├── WatchBatteryTileService.kt         # Wear OS Tile provider
├── WatchBatteryComplicationService.kt # Watch Face Complication data source
└── BatteryOngoingService.kt           # Foreground service for Now Bar / Ongoing Activity
```

---

## Version

- **Current Version**: `v1.1.2` (`versionCode = 4`)
- **Package Name**: `com.watchbattery.wear`
