# Design System

**電荷Watt** uses a Material 3 instrument palette built around deep precision teal (`#216A5E`) and warm copper (`#914D00`), paired with offline typography and a custom Compose `Canvas` galvanometer gauge.

---

## Color Tokens

Defined in `ui/theme/Color.kt` and wired into `ChargeWattTheme` (`ui/theme/Theme.kt`). By default `dynamicColor = false` preserves brand colors; Android 12+ users can opt into Material You Dynamic Color in **Settings**.

| Material 3 Role | Light Hex | Dark Hex | Usage |
|---|---|---|---|
| `primary` | `#216A5E` | `#9DD1C5` | Active gauge arc, primary CTA, active scale pill |
| `onPrimary` | `#E3FFF7` | `#114840` | Foreground on primary pills and buttons |
| `primaryContainer` | `#AAF0E1` | `#285B52` | Active bottom navigation indicator, milestone banner |
| `onPrimaryContainer` | `#0B5C51` | `#B9EEE2` | Active navigation icon and milestone text |
| `secondaryContainer` | `#CDE8E1` | `#27403B` | Secondary tonal actions (`Reset Peak`) |
| `tertiary` | `#914D00` | `#FFA85D` | Peak Hold marker, active `Stop Recording` button, alert icons |
| `tertiaryContainer` | `#FE932C` | `#FE932C` | High-power Turbo Zone arc (`35–38%` alpha) |
| `surface` / `background` | `#F6FAF8` | `#0A0F0E` | Root page ground |
| `surfaceContainerLowest` | `#FFFFFF` | `#000000` | Hero meter card, elevated telemetry cards |
| `surfaceContainerLow` | `#EEF5F2` | `#0E1513` | Interactive telemetry cards (`Current`, `Battery Temp`), history items |
| `surfaceContainer` | `#E7F0EC` | `#131B19` | Bottom navigation bar / navigation rail |
| `surfaceContainerHigh` | `#E1EAE6` | `#19211F` | Segmented pill tracks (`30W / 60W / 120W`) |
| `surfaceContainerHighest` | `#DAE5E1` | `#1E2825` | Unfilled gauge track arc |
| `onSurface` | `#2A3532` | `#DDE8E4` | Primary text and galvanometer needle |
| `onSurfaceVariant` | `#57615E` | `#A2ADAA` | Secondary labels and tick marks |
| `ExtendedColors.success` | `#1B7A43` | `#6DD58C` | Charging status indicator, optimal thermal range |
| `ExtendedColors.warning` | `#914D00` | `#FFA85D` | Warm battery threshold (`38–42 °C`) |

---

## Typography

All font files ship offline in `app/src/main/res/font/` so the app renders identically without Play Services font downloads:

| Family | Weights Bundled | Role |
|---|---|---|
| **Red Hat Text** | `500`, `600`, `700` | `display*`, `headline*` (hero wattage digits with `tnum`) |
| **Radio Canada Big** | `400`, `500`, `600`, `700` | `title*`, `body*`, `label*` |
| **Fira Code** | `400`, `500`, `600` | `LocalMonoTypography` (`tnum` enabled on all live telemetry readouts and gauge tick labels) |

Enabling `fontFeatureSettings = "tnum"` locks digit width so live `W`, `V`, `mA`, `°C`, and `Wh` values stay aligned during updates.

---

## Analog Galvanometer Gauge (`AnalogWattageGauge.kt`)

The gauge maps a normalized `280 × 205` instrument coordinate space cleanly to any viewport width:

- **Arc sweep**: `240°` total (`150°` start to `390°` end in Android Canvas coordinates, centered at `-120°` to `+120°` from top).
- **Turbo Zone**: top `20%` of the active dial (`48°` sweep) rendered in `ExtendedColors.turboZone`.
- **Ticks**: `21` radial marks (`4` major divisions × `5` minor subdivisions) with pre-measured `TextMeasurer` labels (`0..30`, `0..60`, or `0..120`).
- **Peak Hold marker**: rotating `tertiary` triangle outside the track arc.
- **Needle motion**: `400 ms` `CubicBezierEasing(0.22f, 1f, 0.36f, 1f)` via `animateFloatAsState`, switching to `snap()` when Android `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` (reduced motion).

---

## Icons and Containment Rules

- **Material Symbols**: 20 single-purpose 24dp `VectorDrawable` XMLs in `res/drawable/` (no `material-icons-extended` dependency bloat).
- **Launcher Icon**: Built directly from [Logo.jpg](../logo%20and%20samples/Logo.jpg) inside the 66dp adaptive safe circle (`res/drawable-nodpi/ic_launcher_foreground.webp`, `ic_launcher_monochrome.webp`, pure white `ic_launcher_background.xml`) plus fallback `mipmap-*` density WebPs.
- **Containment**: Settings and Health diagnostic tables align rows on a single surface separated by hairline dividers rather than wrapping each row in an outlined card. All interactive controls enforce `>= 48dp` touch targets and accessible labels.

