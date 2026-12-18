# Telemetry & Calibration

Android devices expose battery electrical data through `BatteryManager` and `Intent.ACTION_BATTERY_CHANGED`, but OEM kernels vary in current units, sign polarity, and multi-cell topology. This document explains how **電荷Watt** reads, normalizes, and integrates hardware telemetry without fabricating unavailable values.

---

## Hardware Data Sources

`AndroidBatteryTelemetrySource` merges two inputs on `Dispatchers.IO`:

1. **System battery & power broadcast receiver**: listens to `ACTION_BATTERY_CHANGED`, `ACTION_POWER_CONNECTED`, and `ACTION_POWER_DISCONNECTED` for immediate updates on level, plug state, charging status, pack voltage (`EXTRA_VOLTAGE` in mV), temperature (`EXTRA_TEMPERATURE` in tenths of °C), health code, chemistry (`EXTRA_TECHNOLOGY`), and Android 14+ cycle count (`EXTRA_CYCLE_COUNT`).
2. **Configurable ticker (`250 ms`, `500 ms`, or `1000 ms`)**: queries the live sticky `ACTION_BATTERY_CHANGED` intent (avoiding stale state when screen-off broadcasts are throttled) alongside instantaneous `BatteryManager` properties:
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
| **Auto** (default) | If `|raw| >= 10,000` (or `isFull` with `|raw| >= 500`), divide by `1000.0` (`µA -> mA`) and latch `autoDetectedMicroamps = true` so subsequent trickle-charge readings `< 10,000 µA` never spike as `mA`. Otherwise use `|raw|` directly (`mA`). |
| **µA** | Always divide `|raw|` by `1000.0`. |
| **mA** | Always treat `|raw|` as milliamperes. |

### 2. Polarity Alignment & Weak-Port Net Drain

Some kernels emit positive current during charging and negative during discharge; others invert that convention.

- When unplugged (`!isCharging && !isFull`), net current is physically guaranteed to be discharging (`-mA`), and `DefaultMeterRepository` persists whether the kernel's raw unplugged reading was positive (`detectedInvertedPolarity` in DataStore) so cold launches while already plugged in retain accurate polarity. A cold-start AC fallback also latches inverted polarity if sustained AC charging exceeds `2,000 mA` negative or SoC rises under negative raw current.
- While plugged in (`isCharging` or `isFull`), raw sensor sign is preserved (flipped when **Invert Current Polarity** is enabled or inverted kernel polarity was detected), so heavy load on a weak USB port reports genuine net battery drain (`-mA`) and does not inflate charging **Energy Added (`Wh`)**.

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

### Estimated Full Capacity, Multi-Session Wear Trend & Time to Full

- **Instant Estimated Full Capacity (`mAh`)**: When `BATTERY_PROPERTY_CHARGE_COUNTER` (`µAh`) is valid (`>= 1,000 µAh`) and `levelPercent >= 5`:

  $$C_{\text{est}} = \text{round}\left(\frac{\text{chargeCounter}_{\mu\text{Ah}} / 1000}{\text{levelPercent} / 100}\right)$$

- **Multi-Session Capacity & Wear Trend (`Health` Tab)**: Across completed `CHARGING` sessions with **`>= 20%` SoC gain**, ChargeWatt integrates delivered charge (`accumulatedMah`, backfilled from `telemetry_samples` for legacy sessions), computes per-session full capacity $C_i = \text{round}(\Delta\text{mAh}_i / \Delta\text{SoC}_i \times 100)$, and weights the rolling estimate by each session's charge span ($\Delta\text{SoC}_i$):

  $$C_{\text{weighted}} = \text{round}\left(\frac{\sum C_i \cdot \Delta\text{SoC}_i}{\sum \Delta\text{SoC}_i}\right)$$

- **Deep Sleep vs. CPU Awake (`Drain` Tab)**: Uses monotonic kernel clocks (`SystemClock.elapsedRealtime()` including sleep vs. `SystemClock.uptimeMillis()` excluding sleep) either `Since Boot` or since the persisted `DrainMarker` (auto-captured on charger unplug or manually reset). Automatically falls back to `Since Boot` if the device rebooted after the marker was saved.

- **Time to Full**: Uses Android's `computeChargeTimeRemaining()` when positive. If unavailable, falls back to remaining capacity (`C_est` or user-configured `designCapacityMah`) divided by `|I_mA|` multiplied by `1.15` to approximate constant-voltage (CV) taper above 80%.

---

## Thermal and Phase Classification

| Charging Phase | Rule |
|---|---|
| **Fully Charged** | `BATTERY_STATUS_FULL` |
| **Plugged • Idle** | Plugged in (`plugSource != UNPLUGGED`) while `!isCharging` (bypass charging, OEM charge limit, PD handshake) or `currentMa < 0.0` (weak-port net drain) |
| **Discharging** | Unplugged (`plugSource == UNPLUGGED`) and `!isCharging` |
| **Wireless Charging** | `PlugSource.WIRELESS` |
| **Turbo Charging** | Wired charging at `>= 25.0 W` |
| **Fast Charging** | Wired charging at `10.0 W – 24.9 W` |
| **Standard Charging** | Wired charging under `10.0 W` |

> **Silicon-Carbon (`Si-C`) Battery Note:** Linux kernels currently report Silicon-Carbon anode cells as `Li-ion` via `EXTRA_TECHNOLOGY`. Users can override **Battery Chemistry** (`Auto`, `Si-C`, `Li-ion`, `Li-Po`, `LiFePO4`) in **Settings → Calibration & Hardware** to display accurate chemistry and `Si-C` longevity guidance on the **Health** screen.

| Thermal Zone | Battery Temperature Range |
|---|---|
| **Cold Battery** | `< 15.0 °C` |
| **Optimal Range** | `15.0 °C – 37.9 °C` |
| **Warm • Monitor** | `38.0 °C – 42.0 °C` |
| **Hot • Throttling Risk** | `> 42.0 °C` |

---

## Export Formats (CSV & JSON Backup)

All exports write to `cacheDir/exports/` and open Android's ShareSheet via `FileProvider` with `ClipData.newRawUri` and `FLAG_GRANT_READ_URI_PERMISSION`:

1. **Per-Session CSV** (`History > Session Detail > Share`, `chargewatt_session_<id>.csv`):

```csv
timestamp_epoch_ms,elapsed_sec,watts,voltage_v,current_ma,temp_c,battery_pct,charger_tag,notes
1765359000000,0,41.82,4.310,4851.0,33.4,54,Anker 65W GaN,Case off
1765359003000,3,42.45,4.320,4913.0,33.6,54,Anker 65W GaN,Case off
```

2. **All-Sessions Summary CSV** (`History > Export > Export Summary CSV (All)`, `chargewatt_all_sessions_summary.csv`):
   One benchmark row per recorded session (`session_id,session_type,start_time_iso,end_time_iso,duration_sec,plug_source,charger_tag,start_pct,end_pct,peak_watts,avg_watts,energy_wh,charge_mah,deep_sleep_pct,max_temp_c,sample_count,notes`).

3. **Full JSON Archive & Restore** (`History > Export / Import`, `chargewatt_backup.json`):
   Pretty-printed `kotlinx.serialization` JSON archive (`schemaVersion: 2`, fully backwards-compatible with `schemaVersion: 1` backups) containing all charging & discharge sessions, `accumulatedMah`, `deepSleepRatio`, metadata, and raw telemetry samples. Archives can be imported back into **History** via Android's document picker (`OpenDocument`) with automatic duplicate-session deduplication, legacy `mAh` backfill, and finite-number sanitization.

