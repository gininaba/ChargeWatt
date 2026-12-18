# 電荷Watt (ChargeWatt) v1.2.0

Major diagnostic and usability update for **電荷Watt (ChargeWatt)** — adding a dedicated **Drain & Apps** tab (CPU Deep Sleep monitor + offline App Activity Inspector), a **Floating Mini-Wattage Pill Overlay** with gaming touch-passthrough lock, **Discharge Session Recording**, **Multi-Session Battery Capacity & Wear Trend** on Health, and community-requested fixes for **Issues #1 and #2**.

---

## New Features

- **New 5th `Drain` Tab — Deep-Sleep & Discharge Monitor**: Track exact **CPU Deep Sleep `%` vs. Awake (wakelock) duration** (`Since Marker` auto-captured on unplug + 1-tap **Reset Marker** for overnight tests, or `Since Boot`), live `-W` / `-mA` discharge load, and average `%/h` & `mAh/h` drain rates with zero background overhead.
- **Offline App Activity & Drain Inspector**: Opt-in **Usage Access** (`6h` / `24h` interval-merged foreground screen time, `Unrestricted` background badges) with a manual **Stop** button that trims cached background processes and opens system App Info for true **Force Stop** / **Battery → Restricted**, automatically switching to a **`Stopped`** badge once force-stopped.
- **Floating Mini-Wattage Pill Overlay**: Launch a compact draggable pill (`W • °C • %`) from the **Meter** top bar over games or other apps—with magnetic screen-edge snap, tap-to-expand Mini-HUD (`mA`, `V`, charging phase, **Open App**), portrait/landscape rotation clamping, and **Lock Touch** gaming passthrough mode (unlockable from the notification shade or Meter overlay icon).
- **Full Discharge Session Recording (`Room v3`)**: Record unplugged discharge curves with **Energy Used (`Wh`)**, **Drain Rate (`-% / hr`)**, **Deep Sleep `%`**, and clean auto-stop on charger plug-in; filter **History** with a unified **`All | Charging | Discharge`** segmented bar and toggleable charger tag chips, with backwards-compatible **JSON Backup v2**.
- **Multi-Session Battery Capacity & Wear Trend (`Health` Tab)**: Automatically weights completed charging sessions with **`>= 20%` SoC gain** by charge span to compute rolling effective capacity (`mAh` & `%` of Design Capacity) plotted on a scrubbable Canvas trend chart.
- **Skip Startup Splash Animation & Faster Cold Launch (Issue #2)**: Added **Skip startup splash animation** under **Settings → Appearance & Units** backed by synchronous `StartupPrefs` (eliminating app-side pre-draw hold and exit animation with zero theme flash), paired with lazy Room DB initialization off cold start.

---

## Bug Fixes & Polish

- **Independent Safety & Thermal Alerts (Issue #1 Follow-up)**: Decoupled **High Temperature Alert**, **Charge Limit Reminder**, **Audible Safety Alerts**, and **Automation Broadcasts** from **Speed Alerts** (with seamless migration for upgrading v1.1.0 users), so thermal protection works even when Speed Alerts are turned off.
- **Compact-Screen UI & Telemetry Fixes**: Fixed squashed vertical temperature text in `ThermalDetailSheet` on 360dp-wide screens, prevented orphan `mA` wrapping on the Drain card, eliminated duplicate `All` filter rows in History, hid bogus `0 mAh` kernel charge-counter values, and hardened coroutine `CancellationException` propagation and Health DB queries during active recording.

---

## Installation & APK Verification

1. Download `app-release.apk` (Android 9.0 / API 28 or newer).
2. *(Optional)* Verify the APK signing certificate using **[AppVerifier](https://github.com/soupslurpr/AppVerifier)** (copy-paste format):
   ```text
   com.aipos.chargewatt
   BF:FD:34:C5:4D:79:5E:46:C9:F1:38:B7:FC:E3:48:5E:1E:D2:3D:C2:1D:D8:3C:F6:0C:25:56:DA:1F:81:89:FA
   ```
   Or locally with `apksigner verify --print-certs app-release.apk`:
   - **Signer:** `CN=Gin Inaba, OU=AIPOS, O=AIPOS` (APK Signature Scheme v2/v3)
   - **SHA-256:** `bffd34c54d795e46c9f138b7fce3485e1ed23dc21dd83cf60c2556da1f8189fa`
   - **Note on F-Droid builds:** F-Droid builds APKs from source and signs them with F-Droid's own per-app signing key, so F-Droid installs will show a different fingerprint (listed on the F-Droid package page).
   - **F-Droid Clean:** Built with `dependenciesInfo { includeInApk = false }` (zero Google `DependencyInfoBlock`, zero proprietary libraries, zero `INTERNET` permission, no `QUERY_ALL_PACKAGES`).

---

## Support Development

ChargeWatt is free and open-source under **GNU GPL-3.0**. If it helps you test chargers, cables, and battery health, optional donations help support ongoing updates:

- [GitHub Sponsors](https://github.com/sponsors/gininaba/)
- [Buy Me a Coffee](https://buymeacoffee.com/gininaba2)
