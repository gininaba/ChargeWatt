# Design System

**電荷Watt** uses a Material You / Material 3 Expressive instrument design system built around **Android 12+ Dynamic Color by default**, backed by a bespoke **Cobalt Volt (`#2456C6`) & Solar Amber (`#7A5900`)** static scheme for Android 9–11 or when Dynamic Color is toggled off in Settings.

---

## Color Tokens

Defined in `ui/theme/Color.kt` and wired into `ChargeWattTheme` (`ui/theme/Theme.kt`). On Android 12+, `dynamicColor = true` adapts every Material 3 role to the user's system wallpaper while `resolveExtendedColors(...)` dynamically harmonizes the gauge's `turboZone` arc to `colorScheme.tertiaryContainer` / `colorScheme.tertiary`.

| Material 3 Role | Light Hex (Brand Fallback) | Dark Hex (Brand Fallback) | Usage |
|---|---|---|---|
| `primary` | `#2456C6` | `#B3C5FF` | Active gauge arc, primary CTA, active curve line |
| `onPrimary` | `#FFFFFF` | `#002D6F` | Foreground on primary controls |
| `primaryContainer` | `#DCE2FF` | `#00419E` | Charger tag pills, milestone banner, brand icon container |
| `onPrimaryContainer` | `#001945` | `#DCE2FF` | Foreground on primary container |
| `secondaryContainer` | `#D8E2FF` | `#3B465F` | Navigation indicator, two-pane selected row, tonal `Reset Peak` |
| `tertiary` | `#7A5900` | `#F6BE3B` | Peak Hold marker, active `Stop Recording` button, thermal curve |
| `tertiaryContainer` | `#FFDEA0` | `#5C4200` | High-power Turbo Zone arc (dynamically derived), warning banners |
| `surface` / `background` | `#F8F9FF` | `#0F131C` | Root page ground (slate-tinted dark, never pure `#000000` void) |
| `surfaceContainerLow` | `#F1F3FC` | `#171C26` | Galvanometer stage, passive telemetry strip, detail pane |
| `surfaceContainer` | `#EBEEF7` | `#1B202B` | Bottom nav / rail, interactive drill-down ledger, lifetime stats |
| `surfaceContainerHigh` | `#E5E8F1` | `#252A36` | Scrub callout bars, inactive status pills |
| `surfaceContainerHighest` | `#DFE2EC` | `#303541` | Unfilled gauge track arc |
| `onSurface` | `#191C24` | `#E2E2EC` | Primary text and galvanometer needle |
| `onSurfaceVariant` | `#44474F` | `#C4C6D0` | Secondary labels and tick marks |
| `ExtendedColors.success` | `#146C2E` | `#6DD58C` | Charging status dot, optimal thermal range |
| `ExtendedColors.warning` | `#8A5000` | `#FFB77C` | Warm battery threshold (`38–42 °C`) |

---

## Typography

All font files ship offline in `app/src/main/res/font/` so the app renders identically without Play Services font downloads:

| Family | Weights Bundled | Role |
|---|---|---|
| **Red Hat Text** | `500`, `600`, `700` | `display*`, `headline*` (hero wattage digits with `tnum`) |
| **Radio Canada Big** | `400`, `500`, `600`, `700` | `title*`, `body*`, `label*` |
| **Fira Code** | `400`, `500`, `600` | `LocalMonoTypography` (`tnum` enabled on live telemetry readouts, chart axes, and gauge ticks) |

---

## Shapes, Motion & Analog Galvanometer (`AnalogWattageGauge.kt`)

- **Tonal elevation over borders**: Surfaces step cleanly through Material 3 container tiers (`surface` → `surfaceContainerLow` → `surfaceContainer` → `surfaceContainerHigh`) without redundant 1dp card outlines.
- **Concentric corner radii**: Outer chart/stage containers use `20.dp` (`large-increased`) around `12.dp` inner plots; standard ledger surfaces use `16.dp`; dialogs and bottom sheets use `28.dp` (`extraLarge`).
- **M3 Expressive spring physics**:
  - `AnalogWattageGauge` drives both needle and Peak Hold marker with `spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)`.
  - The Record Session CTA morphs its corner radius from `28.dp` (pill) at rest to `14.dp` (squircle with `ic_stop`) while actively recording.
  - Both animations honor system reduced motion via in-process `ValueAnimator.areAnimatorsEnabled()` (zero main-thread Binder IPC), snapping instantly when animators are disabled.

---

## Adaptive Layouts & Edge-to-Edge

- **Compact (`< 720.dp`)**: Bottom `NavigationBar` (auto-hidden on `SessionDetailRoute` and `SessionComparisonRoute` via `rememberNavigationSuiteScaffoldState()`), single-column scrolling Meter, and full-screen Session Detail / Comparison with Back navigation.
- **Wide (`>= 720.dp` — tablets, unfolded foldables, wide landscape)**: Side `NavigationRail`, two-column Meter dashboard (Dial Stage left, Telemetry Ledger & Actions right), and two-pane History + inline `SessionDetailPane` (preserving the viewed session on unfold via `SavedStateHandle`).
- **Home-Screen Widget (`ChargeWattGlanceWidget`)**: Jetpack Glance `SizeMode.Exact` responsive layouts (`2×1`/`3×1` compact and `4×1`/`4×2` expanded) using Material You Dynamic Color with Cobalt Volt static fallback and zero-bitmap vector icons.
- **System Bars & Accessibility**: `enableEdgeToEdge()` runs before `super.onCreate` with `isNavigationBarContrastEnforced = false`, translucent `StatusBarProtection` top scrim, `WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)` & `navigationBarsPadding()` clearances, `>= 48.dp` native `SingleChoiceSegmentedButtonRow` controls, and single-node `Modifier.toggleable(..., Role.Switch)` rows in Settings.
