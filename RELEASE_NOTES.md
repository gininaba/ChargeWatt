# 電荷Watt (ChargeWatt) v1.0.0

First stable open-source release of **電荷Watt (ChargeWatt)** — a 100% offline, ad-free Android charging wattage meter, lock-screen session recorder, charger comparator, and battery health inspector built with Jetpack Compose and Material You.

---

## Highlights

- **Live Analog Wattage Meter**: Custom 240° Compose `Canvas` galvanometer with `30W / 60W / 120W` scales, Peak Hold marker, spring needle physics, reduced-motion support, and Material You Dynamic Color (with a Cobalt Volt & Solar Amber fallback).
- **Hardware Telemetry & Calibration**: Live power (`W`), battery/USB voltage (`Vbat` / `Vbus`), signed current (`mA` / `A` + interactive 60-second scrubbable sparkline), battery temperature (`°C` / `°F`), session energy (`Wh`), time-to-full estimation, sticky `µA`/`mA` auto-detection, polarity inversion, and **Dual-Cell Series Battery (`2×`)** mode for 65W–120W phones.
- **Lock-Screen Recording, Quick Settings Tile & Home-Screen Widget**: Record charging curves while the screen is off with optional foreground **auto-record on plug-in**, **accidental short-unplug (`< 15s`) discard**, a live Quick Settings tile, and a responsive Material You **Jetpack Glance home-screen widget**.
- **Side-by-Side Charger Comparison & Tagging**: Tag sessions by charger/cable, filter history by tag, overlay two sessions' Power or Temperature curves on an elapsed-time axis with touch-to-scrub `Δ` deltas, and inspect a side-by-side benchmark table.
- **Charging Alerts & Safety Limits**: Slow-charge warnings (with 15s PD/PPS warm-up and CV-taper suppression above 85% SoC), fast-charge milestones, mid-charge power-drop alerts, **Charge Limit Reminders (`80% / 85% / 90%`)**, and **High Battery Temperature Alerts (`>= 42 °C` sustained 10s)**.
- **Open Exports & Zero Tracking**: Export per-session CSVs (with `charger_tag` and `notes`), all-sessions benchmark summary CSVs, or full JSON backups. Requests **no `INTERNET` permission**, contains **no ads**, and sends **zero telemetry**.

---

## Calibration Tip

- **65W–120W dual-cell phones** (OnePlus, Xiaomi, Oppo, Realme, etc.): If reported wattage appears to be half your charger's output, enable **Settings → Calibration & Hardware → Dual-Cell Series Battery (2×)**.
- **Inverted current sign**: If your phone reports negative current while actively charging, enable **Invert Current Polarity** in **Settings**.

---

## Installation & APK Verification

1. Download `app-release.apk` (Android 9.0 / API 28 or newer).
2. *(Optional)* Verify the APK signing certificate before installing:
   - **Signing Scheme**: APK Signature Scheme v3 (2048-bit RSA)
   - **Certificate SHA-256**: `bffd34c54d795e46c9f138b7fce3485e1ed23dc21dd83cf60c2556da1f8189fa`
   - **F-Droid Clean**: Built with `dependenciesInfo { includeInApk = false }` (zero Google `DependencyInfoBlock`, zero proprietary libraries).

---

## Support Development

ChargeWatt is free and open-source under **GNU GPL-3.0**. If you find it useful for testing chargers and cables, optional donations help support ongoing updates:

- [GitHub Sponsors](https://github.com/sponsors/gininaba/)
- [Buy Me a Coffee](https://buymeacoffee.com/gininaba2)
