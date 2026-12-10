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
  <img src="https://img.shields.io/badge/Android-API%2028--37-216A5E?style=flat-square" alt="Android API 28-37" />
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-4B645E?style=flat-square" alt="Kotlin 2.2.10" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-0B5C51?style=flat-square" alt="Jetpack Compose Material 3" />
  <img src="https://img.shields.io/badge/AGP-9.5.3-2A3532?style=flat-square" alt="AGP 9.5.3" />
  <img src="https://img.shields.io/badge/Unit%20Tests-18%20Passing-1B7A43?style=flat-square" alt="Unit Tests 18 Passing" />
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#quick-start">Quick Start</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#documentation">Documentation</a> ·
  <a href="CONTRIBUTING.md">Contributing</a>
</p>

---

## Overview

**電荷Watt** reads live hardware telemetry from Android's `BatteryManager` and `ACTION_BATTERY_CHANGED` broadcasts, normalizes OEM current sensor quirks (`µA`/`mA`, inverted polarity, single vs. series dual-cell packs), and plots real-time charging power on a custom Compose `Canvas` galvanometer gauge.

You can lock your screen while recording a charging session, export time-series logs as CSV, inspect battery health diagnostics, and trigger charging speed alerts when a faulty cable or thermal throttle slows charging down.

---

## Features

| Area | What 電荷Watt Does |
|---|---|
| **Live Analog Meter** | Custom Compose `Canvas` `240°` galvanometer gauge with `30W / 60W / 120W` scales, top-20% copper Turbo Zone, Peak Hold marker, damped needle physics, and reduced-motion fallback. |
| **Electrical Telemetry** | Tabular `Fira Code` readouts for Power (`W`), Voltage (`Vbat` or `Vbus` where kernel SELinux exposes it), Current (`mA` / `A` + interactive 60-second sparkline sheet), Battery Temperature (`°C` / `°F` + thermal range sheet), Session Energy (`Wh`), and Time to Full. |
| **Lock-Screen Recording** | `ChargingSessionService` (`FOREGROUND_SERVICE_SPECIAL_USE`) keeps sampling and persists 3-second telemetry points to Room while the screen stays off, with a silent live notification and one-tap Stop action. |
| **Session History & CSV** | Lifetime aggregate stats, recorded session list, dual-axis Wattage & Temperature curve chart, and UTF-8 CSV export via Android `FileProvider` ShareSheet. |
| **Battery Health** | Live hardware condition, chemistry, Android 14+ kernel cycle count, remaining charge counter (`mAh`), estimated full capacity vs. user-configured design capacity, and thermal/voltage guidance. |
| **Charging Speed Alerts** | Configurable Slow Charge warnings (with 15s plug-in warm-up and CV-taper suppression above 85% SoC), Fast-Charge wattage milestones, and mid-charge power-drop alerts delivered via both an in-app banner and a dedicated notification channel. |
| **Hardware Calibration** | Dual-Cell Series (`2×`) multiplier for 65W–120W phones, manual `µA` / `mA` unit override, current polarity inversion, configurable `250 ms / 500 ms / 1000 ms` polling, and Light/Dark + optional Material You Dynamic Color themes. |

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

# Run all 18 JVM unit tests, Android Lint, and build the debug APK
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
    ├── history/        # Session list, detail dual-curve chart & ViewModels
    ├── meter/          # AnalogWattageGauge Canvas, detail sheets, MeterScreen
    ├── navigation/     # @Serializable type-safe routes & adaptive shell
    ├── settings/       # Calibration, alerts, appearance preferences screen
    └── theme/          # Exact Light/Dark ColorScheme, offline typography, shapes
```

---

## Documentation

| Guide | Covers |
|---|---|
| [Architecture](docs/ARCHITECTURE.md) | MVI state flow, Hilt DI bindings, Room schema, Foreground Service lifecycle, and adaptive navigation. |
| [Telemetry & Calibration](docs/TELEMETRY_AND_CALIBRATION.md) | `BatteryManager` internals, `Vbat` vs. `Vbus`, `µA`/`mA` normalization, Dual-Cell `2×` scaling, energy integration math, and CSV format. |
| [Charging Speed Alerts](docs/CHARGING_SPEED_ALERTS.md) | Alert state machine, warm-up and hysteresis timings, CV-taper protection, notification channels, and runtime permissions. |
| [Design System](docs/DESIGN_SYSTEM.md) | Light & Dark Material 3 token tables, offline font stack (`Red Hat Text`, `Radio Canada Big`, `Fira Code`), Canvas gauge geometry, and adaptive launcher icons. |
| [Development & Testing](docs/DEVELOPMENT_AND_TESTING.md) | Toolchain setup, Gradle commands, Turbine ViewModel tests, Room schema rules, and Compose code standards. |
| [Contributing](CONTRIBUTING.md) | Branch workflow, commit format, and pre-PR verification checklist. |

---

## License

Copyright © 2026 gininaba. See repository settings for licensing details.

