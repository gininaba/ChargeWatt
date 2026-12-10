# Telemetry & Calibration

Android devices expose battery electrical data through `BatteryManager` and `Intent.ACTION_BATTERY_CHANGED`, but OEM kernels vary in current units, sign polarity, and multi-cell topology. This document explains how **電荷Watt** reads, normalizes, and integrates hardware telemetry without fabricating unavailable values.

---

## Hardware Data Sources

`AndroidBatteryTelemetrySource` merges two inputs on `Dispatchers.IO`:

1. **`Intent.ACTION_BATTERY_CHANGED` broadcast receiver**: delivers immediate updates on level, plug state, charging status, pack voltage (`EXTRA_VOLTAGE` in mV), temperature (`EXTRA_TEMPERATURE` in tenths of °C), health code, chemistry (`EXTRA_TECHNOLOGY`), and Android 14+ cycle count (`EXTRA_CYCLE_COUNT`).
2. **Configurable ticker (`250 ms`, `500 ms`, or `1000 ms`)**: queries instantaneous `BatteryManager` properties between broadcasts:
   - `BATTERY_PROPERTY_CURRENT_NOW` (instantaneous current)
   - `BATTERY_PROPERTY_CHARGE_COUNTER` (remaining charge in `µAh`)
   - `BatteryManager.computeChargeTimeRemaining()` (OS estimate in ms on API 28+)

### Battery Voltage (`Vbat`) vs. USB Bus Voltage (`Vbus`)

- **Standard unrooted Android** always reports battery pack terminal voltage (`EXTRA_VOLTAGE`, typically `3.60 V – 4.50 V` per lithium-ion cell).
- **USB-PD bus voltage (`Vbus`, e.g., `9.0 V` or `20.0 V`)** lives in `/sys/class/power_supply/usb/voltage_now` or `usb_pd/voltage_now`. SELinux blocks app access to these nodes on most Android 10+ devices.
- `AndroidBatteryTelemetrySource` probes those paths once inside a read-only `runCatching` block. If the kernel permits reading `Vbus`, the Voltage card displays `Vbus` with the plug source; otherwise it displays `Vbat` honestly labeled `Vbat • AC`, `Vbat • USB`, `Vbat • Wireless`, or `Vbat (2×) • AC`.

---

## Current Normalization (`PowerCalculator`)

### 1. Unit Detection (`µA` vs. `mA`)

The Android specification defines `BATTERY_PROPERTY_CURRENT_NOW` in microamperes (`µA`), yet some OEM kernels return milliamperes (`mA`).

| Mode in Settings | Conversion Rule |
|---|---|
| **Auto** (default) | If `|raw| >= 10,000`, divide by `1000.0` (`µA -> mA`). Otherwise use `|raw|` directly (`mA`). |
| **µA** | Always divide `|raw|` by `1000.0`. |
| **mA** | Always treat `|raw|` as milliamperes. |

### 2. Polarity Alignment

Some kernels emit positive current during charging and negative during discharge; others invert that convention.

- When `isCharging` or `isFull` is true, **電荷Watt** aligns net current positive (`+mA`).
- When unplugged/discharging, it aligns net current negative (`-mA`).
- Enabling **Invert Current Polarity** in **Settings** flips the sign if you want raw inverted diagnostics.

### 3. Power Formula and Dual-Cell Series Scaling

Instantaneous battery charging power uses pack terminal voltage and normalized current:

$$P_{\text{raw}} = \left| V_{\text{bat}} \times \frac{I_{\text{mA}}}{1000} \right| \times N_{\text{cells}}$$

- **Single-cell devices (`1×`, default)**: `N_cells = 1`.
- **Dual-cell series fast-charge phones (`2×`)**: Phones rated for `65W – 120W` (such as many OnePlus, Xiaomi, Oppo, and Realme models) wire two lithium cells in series (`~8.6 V` pack), while Android `EXTRA_VOLTAGE` reports single-cell voltage (`~4.3 V`). Toggling **Dual-Cell Series Battery (2×)** in **Settings** sets `N_cells = 2` so displayed wattage matches pack input power.

### 4. Display Smoothing vs. Peak Hold

- **Needle & main Watt readout**: smoothed with an exponential moving average (`alpha = 0.35`):

  $$P_{\text{smooth}}(t) = 0.35 \cdot P_{\text{raw}}(t) + 0.65 \cdot P_{\text{smooth}}(t-1)$$

- **Peak Hold**: tracks unsmoothed `P_raw` so brief charging peaks are captured accurately. Tapping **Reset Peak** snaps `peakWatts` to current `P_raw` immediately via `peakResetSignal`.

---

## Energy Integration and Time-to-Full

### Trapezoidal Watt-Hour (`Wh`) Integration

Between consecutive readings separated by $\Delta t_{\text{ms}}$ (clamped to `60,000 ms` to ignore deep-doze gaps):

$$\Delta E_{\text{Wh}} = \frac{P_{\text{raw}}(t-1) + P_{\text{raw}}(t)}{2} \times \frac{\Delta t_{\text{ms}}}{3{,}600{,}000}$$

### Estimated Full Capacity & Time to Full

- **Estimated Full Capacity (`mAh`)**: When `BATTERY_PROPERTY_CHARGE_COUNTER` (`µAh`) is available and `levelPercent >= 5`:

  $$C_{\text{est}} = \text{round}\left(\frac{\text{chargeCounter}_{\mu\text{Ah}} / 1000}{\text{levelPercent} / 100}\right)$$

- **Time to Full**: Uses Android's `computeChargeTimeRemaining()` when positive. If unavailable, falls back to remaining capacity (`C_est` or user-configured `designCapacityMah`) divided by `|I_mA|` multiplied by `1.15` to approximate constant-voltage (CV) taper above 80%.

---

## Thermal and Phase Classification

| Charging Phase | Rule |
|---|---|
| **Fully Charged** | `BATTERY_STATUS_FULL` |
| **Discharging** | `!isCharging` |
| **Wireless Charging** | `PlugSource.WIRELESS` |
| **Turbo Charging** | Wired charging at `>= 25.0 W` |
| **Fast Charging** | Wired charging at `10.0 W – 24.9 W` |
| **Standard Charging** | Wired charging under `10.0 W` |

| Thermal Zone | Battery Temperature Range |
|---|---|
| **Cold Battery** | `< 15.0 °C` |
| **Optimal Range** | `15.0 °C – 37.9 °C` |
| **Warm • Monitor** | `38.0 °C – 42.0 °C` |
| **Hot • Throttling Risk** | `> 42.0 °C` |

---

## CSV Export Format

Exporting any recorded session from **History > Session Detail** writes a UTF-8 CSV into `cacheDir/exports/chargewatt_session_<id>.csv` and opens Android's ShareSheet via `FileProvider`:

```csv
timestamp_epoch_ms,elapsed_sec,watts,voltage_v,current_ma,temp_c,battery_pct
1765359000000,0,41.82,4.310,4851.0,33.4,54
1765359003000,3,42.45,4.320,4913.0,33.6,54
```

