# 電荷Watt (ChargeWatt) v1.2.1

Patch and F-Droid reproducible-build release for **電荷Watt (ChargeWatt)** — resolving **GitHub Issues #3, #4, and #5** (mega-battery rugged device support up to `50,000 mAh`, removal of the unused transitive `ACCESS_NETWORK_STATE` permission, and clean reproducible release packaging), alongside all major **`v1.2.x`** features below for F-Droid users upgrading directly from `v1.0.0`.

---

## What's Fixed in v1.2.1

- **Mega-Battery Rugged Device Support (Issue #5)**: Raised manual **Design Capacity** validation to **`500–50,000 mAh`** (with **`62,500 mAh`** estimation headroom matching the `125%` health ceiling) and widened the Health wear trend chart Y-axis margin so 5-digit batteries like the **Unihertz Tank 3 Pro (`23,800 mAh`)** work cleanly across Settings and Health tracking.
- **Zero Network-State Permissions (Issue #4)**: Stripped the unused transitive `android.permission.ACCESS_NETWORK_STATE` permission merged by `androidx.work:work-runtime` (via Jetpack Glance) using `tools:node="remove"` in `AndroidManifest.xml`.
- **Home-Screen Widget Release & Live-Update Fix**: Added AGP 9 R8 keep rules (`app/src/main/keepRules/glance-workmanager.keep`) so `WorkManager` (`OverwritingInputMerger`) and Jetpack Glance callbacks remain intact in minified Release builds, fixed `provideGlance` reactive state updates so **Refresh**, **Record**, and **Stop** respond immediately without stale 45-second snapshots, added synchronous `isRecordingNow` tracking for the widget and Quick Settings tile, and tightened live widget updates during recording to every **3 seconds**.
- **F-Droid Reproducible Build Hardening (Issue #3)**: Disabled `META-INF/version-control-info.textproto` (`vcsInfo { include = false }`) in release builds alongside `dependenciesInfo { includeInApk = false }` and built the release APK from a clean checkout of the tagged `v1.2.1` commit.

---

## Major Highlights Included from v1.2.0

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
   - **F-Droid Reproducible Builds:** F-Droid compiles ChargeWatt from source on its build servers, verifies bit-for-bit reproducibility against the official GitHub Release APK, and distributes the APK signed with the **same developer key** above—so you can switch seamlessly between F-Droid, GitHub Releases, and Obtainium without reinstalling.
   - **F-Droid Clean:** Built with `dependenciesInfo { includeInApk = false }` and `vcsInfo { include = false }` (zero Google `DependencyInfoBlock`, zero `version-control-info.textproto`, zero proprietary libraries, zero `INTERNET` / `ACCESS_NETWORK_STATE` permissions, no `QUERY_ALL_PACKAGES`).

---

## Support Development

ChargeWatt is free and open-source under **GNU GPL-3.0**. If it helps you test chargers, cables, and battery health, optional donations help support ongoing updates:

- [GitHub Sponsors](https://github.com/sponsors/gininaba/)
- [Buy Me a Coffee](https://buymeacoffee.com/gininaba2)
