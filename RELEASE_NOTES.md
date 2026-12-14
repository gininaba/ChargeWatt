# 電荷Watt (ChargeWatt) v1.1.0

Feature and reliability update for **電荷Watt (ChargeWatt)** — fixing background auto-stop and plugged-in status quirks, adding configurable thermal & safety alerts (inspired by Issue #1), Silicon-Carbon (`Si-C`) battery profiles, JSON backup restore, a charger leaderboard, and refreshed splash & navigation motion.

---

## Bug Fixes

- **Reliable Background Auto-Stop on Unplug**: `AndroidBatteryTelemetrySource` now listens to `ACTION_POWER_CONNECTED` / `ACTION_POWER_DISCONNECTED` and always queries live sticky battery telemetry on every polling tick, while `DefaultMeterRepository` tracks plug-source transitions (`PlugSource`) directly. Auto-stop now finalizes recordings reliably while the screen is off, after reaching 100% Full, during OEM 80% charge holds, or on two-step PMIC detach.
- **Accurate `Plugged • Idle` Status**: Added `ChargingPhase.PLUGGED_IDLE` (across Meter, Quick Settings Tile, and Glance Widget) plus persisted auto-polarity detection with a cold-start AC charging fallback so plugged-in bypass charging, PD handshakes, and charge holds no longer display as **Discharging** / **On Battery**.
- **Foreground Service Widget Sync**: Fixed a coroutine self-cancellation race in `ChargingSessionService` so the home-screen widget updates reliably on auto-stop.
- **UI & Chart Polish**: Fixed stale scrub-state closures in the 60-second Current sparkline, aligned horizontal touch coordinates on `SessionComparisonChart`, rounded Fahrenheit alert thresholds accurately, and prevented accidental swipe-to-dismiss while scrolling modal sheets.

---

## New Features

- **Configurable High-Temperature Alert (`36 / 38 / 40 / 42 °C`)**: Lowered the default thermal warning to **`40 °C`** with selectable `36 °C / 38 °C / 40 °C / 42 °C` presets (formatted in `°C` or `°F`) in **Settings → Charging Speed Alerts**.
- **Audible Safety Alerts (`IMPORTANCE_HIGH`)**: Optional high-priority notification channel with sound and vibration for **Charge Limit** and **High Temperature** warnings.
- **Automation Broadcasts (Tasker / MacroDroid / Smart Plugs)**: Optional `com.aipos.chargewatt.ACTION_ALERT_TRIGGERED` broadcast with `alert_type`, `temp_c`, `soc_pct`, `watts`, and `timestamp_ms` extras—enabling rootless smart-plug cutoffs at your charge or temperature limit with zero internet permission.
- **Silicon-Carbon (`Si-C`) Battery Chemistry Profile**: Select `Auto`, `Si-C`, `Li-ion`, `Li-Po`, or `LiFePO4` in **Settings → Calibration & Hardware** for accurate **Health** labeling and tailored `Si-C` anode longevity guidance (with an explanatory kernel note when `Auto` reports `Li-ion`).
- **JSON Backup Import & Restore**: Restore previously exported `chargewatt_backup.json` archives from **History** (including from the empty state) via Android’s document picker with automatic duplicate-session deduplication.
- **Charger & Cable Leaderboard**: Rank tagged chargers and cables in **History** by average wattage, peak wattage, session count, and average peak temperature; tap any entry to filter sessions.
- **Thermal-Throttle Shading & Session Analytics**: **Session Detail** now shades intervals on the Power & Thermal curve where temperature reached your thermal threshold, and adds **Time ≥ threshold** and **Charge Rate (`+% / 10m`)** rows.
- **Theme-Aware Splash Screen, Directional Tab Motion & What's New Sheet**: Crisp black/white splash logos adapting automatically to Light and Dark themes, faster 240 ms Material 3 Shared-Axis X tab transitions, and a one-time **What's New** bottom sheet (re-openable from **Settings → About**).

---

## Installation & APK Verification

1. Download `app-release.apk` (Android 9.0 / API 28 or newer).
2. *(Optional)* Verify the APK signing certificate before installing:
   - **Signing Scheme**: APK Signature Scheme v3 (2048-bit RSA)
   - **Certificate SHA-256**: `bffd34c54d795e46c9f138b7fce3485e1ed23dc21dd83cf60c2556da1f8189fa`
   - **F-Droid Clean**: Built with `dependenciesInfo { includeInApk = false }` (zero Google `DependencyInfoBlock`, zero proprietary libraries, zero `INTERNET` permission).

---

## Support Development

ChargeWatt is free and open-source under **GNU GPL-3.0**. If it helps you test chargers and cables, optional donations help support ongoing updates:

- [GitHub Sponsors](https://github.com/sponsors/gininaba/)
- [Buy Me a Coffee](https://buymeacoffee.com/gininaba2)
