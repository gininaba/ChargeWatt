<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/logo-dark.png" />
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/logo-light.png" />
    <img src="docs/assets/logo-light.png" alt="電荷Watt Logo" width="220" />
  </picture>
</p>

<h1 align="center">電荷Watt (ChargeWatt)</h1>

<p align="center">
  Real-time Android charging wattage meter, session recorder, battery health inspector, and charging speed alert system built with Jetpack Compose and Material 3.
</p>

<p align="center">
  <a href="https://f-droid.org/packages/com.aipos.chargewatt/"><img src="https://img.shields.io/badge/F--Droid-com.aipos.chargewatt-1976D2?style=flat-square&logo=f-droid&logoColor=white" alt="Get it on F-Droid" /></a>
  <img src="https://img.shields.io/badge/Android-API%2028--37-34A853?style=flat-square&logo=android&logoColor=white" alt="Android API 28-37" />
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.2.10" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
  <img src="https://img.shields.io/badge/AGP-9.5.3-00ACC1?style=flat-square&logo=gradle&logoColor=white" alt="AGP 9.5.3" />
  <img src="https://img.shields.io/badge/Unit%20Tests-60%20Passing-16A34A?style=flat-square&logo=checkmarx&logoColor=white" alt="Unit Tests 60 Passing" />
  <img src="https://img.shields.io/badge/License-GPLv3-D97706?style=flat-square&logo=gnu&logoColor=white" alt="License GPL-3.0" />
</p>

<p align="center">
  <a href="#download">Download</a> ·
  <a href="#features">Features</a> ·
  <a href="#quick-start">Quick Start</a> ·
  <a href="#apk-signature-verification">Verify APK</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#documentation">Documentation</a> ·
  <a href="CONTRIBUTING.md">Contributing</a>
</p>

---

## Overview

**電荷Watt** reads live hardware telemetry from Android's `BatteryManager` and `ACTION_BATTERY_CHANGED` broadcasts, normalizes OEM current sensor quirks (`µA`/`mA`, inverted polarity, single vs. series dual-cell packs), and plots real-time charging power on a custom Compose `Canvas` galvanometer gauge.

You can lock your screen while recording a charging session, export time-series logs as CSV, inspect battery health diagnostics, and trigger charging speed alerts when a faulty cable or thermal throttle slows charging down.

---

## Download

<p>
  <a href="https://f-droid.org/packages/com.aipos.chargewatt/">
    <img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="75" />
  </a>
</p>

- **F-Droid (Reproducible Builds):** [f-droid.org/packages/com.aipos.chargewatt](https://f-droid.org/packages/com.aipos.chargewatt/)
- **GitHub Releases / Obtainium:** [Latest Release APK](https://github.com/gininaba/ChargeWatt/releases/latest)

---

## Features

| Area | What 電荷Watt Does |
|---|---|
| **Live Analog Meter & Floating Pill** | Custom Compose `Canvas` `240°` galvanometer gauge with Material 3 `30W / 60W / 120W` segmented scales, Dynamic-Color-harmonized Turbo Zone, Peak Hold marker, spring needle physics, and an optional draggable **Floating Mini-Wattage Pill Overlay** (`W • °C • %`, tap-to-expand `mA`/`V` HUD, magnetic edge snap, and **Lock Touch** gaming passthrough). |
| **Drain & App Activity Inspector** | Dedicated **Drain** tab tracking **CPU Deep Sleep `%` vs. Awake (wakelock)** duration (`Since Marker | Since Boot`), live `-W`/`-mA` discharge load, average `%/h` & `mAh/h` drain rates, and an opt-in offline **App Activity Inspector** (`6h | 24h`) with background cache trim, System App Info **Force Stop / Restrict** shortcuts, and live `Stopped` status detection. |
| **Electrical Telemetry** | Tabular `Fira Code` readouts for Power (`W`), Voltage (`Vbat` or `Vbus` where kernel SELinux exposes it), Current (`mA` / `A` + interactive scrubbable 60-second sparkline sheet with Y/X axes), Battery Temperature (`°C` / `°F` + thermal range sheet), Session Energy (`Wh`), and Time to Full. |
| **Lock-Screen Charging & Discharge Recording** | `ChargingSessionService` (`FOREGROUND_SERVICE_SPECIAL_USE`, `START_NOT_STICKY`) records lock-screen **Charging** sessions (auto-stop on unplug) or **Discharge** sessions (auto-stop on plug-in, capturing Energy Used, Drain Rate `%/h`, and Deep Sleep `%`), paired with a **Quick Settings Tile** and a **Material You Jetpack Glance home-screen widget**. |
| **Session History, Leaderboard & Backup** | `All | Charging | Discharge` segmented filters, charger/cable tagging, **Charger & Cable Leaderboard**, **Side-by-Side Comparison Mode**, **thermal-throttle shading & charge/drain-rate breakdown**, RFC-4180 CSV exports, and full **JSON backup v2 export & backwards-compatible import/restore**. |
| **Battery Health & Wear Trend** | Live hardware condition, **Multi-Session Battery Capacity & Wear Trend** chart (weighted across `>= 20%` charging sessions vs. Design Capacity), **Silicon-Carbon (`Si-C`)** profile override, Android 14+ kernel cycle count, remaining charge counter, and longevity guidance. |
| **Independent Charging & Safety Alerts** | **High Battery Temperature Alerts (`36 / 38 / 40 / 42 °C`)**, **Charge Limit Reminders (`80% / 85% / 90%`)**, **Audible Safety Alerts** (`IMPORTANCE_HIGH`), and opt-in **Automation Broadcasts** (`ACTION_ALERT_TRIGGERED`) work independently of **Speed Alerts** (slow charge, fast-charge milestones, mid-charge power drop). |
| **Hardware Calibration & Fast Launch** | Dual-Cell Series (`2×`) multiplier, `µA` / `mA` override, persisted auto-polarity detection, `250 / 500 / 1000 ms` polling, theme-aware Light/Dark splash screen with optional **Skip startup splash animation** toggle, Material You Dynamic Color + **Cobalt Volt & Solar Amber** fallback, and adaptive two-pane layouts (`>= 720dp`). |

---

## Quick Start

### Prerequisites

- **JDK**: OpenJDK 17 or newer (project wrapper targets Gradle `9.6.0` with AGP `9.5.3` and Java 17 bytecode compatibility).
- **Android SDK**: Platform `37` and Build-Tools `37.0.0` (`minSdk 28`, `targetSdk 37`).
- **Device**: Android 9.0+ physical phone (emulators report static mock battery values; real wattage telemetry requires hardware).

### Clone and Build

```bash
git clone https://github.com/gininaba/ChargeWatt.git
cd ChargeWatt

# Run all 60 JVM unit tests, Android Lint, and build the debug APK
./gradlew testDebugUnitTest lintDebug assembleDebug
```

The debug APK outputs to `app/build/outputs/apk/debug/app-debug.apk`.

### Install on a Connected Phone

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.aipos.chargewatt/.MainActivity
```

> **Tip for 65W–120W phones (OnePlus, Xiaomi, Oppo, Realme):** If your phone uses a series dual-cell battery pack and reports half the expected wattage, open **Settings > Calibration & Hardware** and enable **Dual-Cell Series Battery (2×)**.

---

## APK Signature Verification

Official **F-Droid (Reproducible Builds)**, **GitHub Releases**, and **Obtainium** APKs are all signed with the same release key (`CN=Gin Inaba, OU=AIPOS, O=AIPOS`) using **APK Signature Scheme v2/v3**.

### AppVerifier / Obtainium Format

Copy and paste directly into **[AppVerifier](https://github.com/soupslurpr/AppVerifier)** (or Obtainium's signature check):

```text
com.aipos.chargewatt
BF:FD:34:C5:4D:79:5E:46:C9:F1:38:B7:FC:E3:48:5E:1E:D2:3D:C2:1D:D8:3C:F6:0C:25:56:DA:1F:81:89:FA
```

### Verify Locally with `apksigner`

```bash
apksigner verify --print-certs app-release.apk
```

- **SHA-256:** `bffd34c54d795e46c9f138b7fce3485e1ed23dc21dd83cf60c2556da1f8189fa`

> **Note on F-Droid Reproducible Builds:** F-Droid compiles ChargeWatt from source on its build servers, verifies bit-for-bit reproducibility against the official GitHub Release APK, and distributes the APK signed with the same developer key above—so you can switch seamlessly between F-Droid, GitHub Releases, and Obtainium without reinstalling.

---

## Architecture

電荷Watt uses unidirectional **MVI** with constructor-injected **Hilt** dependencies, **Room** for local session curves, and **Preferences DataStore** for user calibration. Polling stops automatically 5 seconds after UI and service collectors unsubscribe (`SharingStarted.WhileSubscribed(5_000)`), keeping idle battery overhead at zero.

```mermaid
flowchart LR
    BM["BatteryManager & Broadcasts"] --> SRC["AndroidBatteryTelemetrySource"]
    DS["DataStore Preferences"] --> REPO["DefaultMeterRepository"]
    SRC --> REPO
    REPO --> CALC["PowerCalculator & ChargingAlertEvaluator"]
    REPO --> NOTIF["AndroidSpeedAlertNotifier"]
    REPO --> SVC["ChargingSessionService (FGS)"]
    REPO --> DB["Room Database (Sessions & Samples)"]
    REPO --> VM["MVI ViewModels (StateFlow + Channel)"]
    DB --> VM
    VM --> UI["Jetpack Compose Material 3 Adaptive UI"]
```

---

## Project Layout

```text
app/src/main/java/com/aipos/chargewatt/
├── data/
│   ├── local/          # Room entities, DAO, database (schema exported to app/schemas/)
│   ├── meter/          # BatteryManager + ACTION_BATTERY_CHANGED reactive source
│   ├── preferences/    # Jetpack Preferences DataStore repository
│   └── repository/     # Shared telemetry state, session recording, CSV export
├── di/                 # Hilt @Provides and @Binds modules
├── domain/
│   ├── meter/          # Pure Kotlin PowerCalculator & ChargingAlertEvaluator
│   └── model/          # @Immutable domain and UI models
├── service/            # Foreground recording service & speed alert notifier
└── ui/
    ├── health/         # Battery health diagnostics screen & ViewModel
    ├── history/        # Session list, detail & side-by-side comparison charts & ViewModels
    ├── meter/          # AnalogWattageGauge Canvas, detail sheets, MeterScreen
    ├── navigation/     # @Serializable type-safe routes & adaptive shell
    ├── settings/       # Calibration, alerts, appearance preferences screen
    ├── theme/          # Exact Light/Dark ColorScheme, offline typography, shapes
    └── widget/         # Jetpack Glance Material You home-screen widget & actions
```

---

## Documentation

| Guide | Covers |
|---|---|
| [Architecture](docs/ARCHITECTURE.md) | MVI state flow, Hilt DI bindings, Room schema, Foreground Service lifecycle, and adaptive navigation. |
| [Telemetry & Calibration](docs/TELEMETRY_AND_CALIBRATION.md) | `BatteryManager` internals, `Vbat` vs. `Vbus`, `µA`/`mA` normalization, Dual-Cell `2×` scaling, energy integration math, and CSV format. |
| [Charging Speed Alerts](docs/CHARGING_SPEED_ALERTS.md) | Alert state machine, warm-up and hysteresis timings, CV-taper protection, notification channels, and runtime permissions. |
| [Design System](docs/DESIGN_SYSTEM.md) | Light & Dark Material 3 token tables, offline font stack (`Red Hat Text`, `Radio Canada Big`, `Fira Code`), Canvas gauge geometry, and adaptive launcher icons. |
| [Development & Testing](docs/DEVELOPMENT_AND_TESTING.md) | Toolchain setup, Gradle commands, release signing, Turbine ViewModel tests, Room schema rules, and Compose code standards. |
| [Wireless Debugging & Install](docs/WIRELESS_DEBUGGING_AND_INSTALL.md) | Step-by-step Wi-Fi ADB pairing, installation, and live logcat troubleshooting. |
| [Contributing](CONTRIBUTING.md) | Branch workflow, commit format, and pre-PR verification checklist. |

---

## Support Development

電荷Watt is 100% free, open-source, offline, and ad-free. If it helps you test chargers and cables, you can support ongoing development:

- [GitHub Sponsors](https://github.com/sponsors/gininaba/)
- [Buy Me a Coffee](https://buymeacoffee.com/gininaba2)

---

## License

Copyright © 2026 gininaba.

This program is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License v3.0** (or later) as published by the Free Software Foundation. See [LICENSE](LICENSE) for full details.

