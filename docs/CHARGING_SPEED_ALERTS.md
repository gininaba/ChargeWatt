# Charging & Safety Alerts

Charging and safety alerts catch loose USB-C cables, underpowered bricks, failed PD handshakes, mid-charge thermal throttling, and elevated battery temperatures without spamming notifications during normal lithium-ion top-off taper.

**Independent Safety vs. Speed Alerts (`v1.2.0+`):** **High Battery Temperature Alert** and **Charge Limit Reminder** (along with **Audible Safety Alerts** and **Automation Broadcasts**) are completely decoupled from **Speed Alerts** (`speedAlertsEnabled`), so you can enable thermal or charge-limit protection on its own while keeping speed alerts turned off.

---

## Alert Types

| Alert | Trigger Condition | Suppression / Guardrails |
|---|---|---|
| **Slow Charging** | `smoothedWatts < slowChargeThresholdWatts` (`5W`, `10W`, `15W`, or `20W`) sustained for `10 s`. | Waits `15 s` after plug-in for PD/PPS negotiation. Suppressed at `>= 85%` battery so normal CV trickle taper does not trigger false alarms. Fires once per plug-in session. |
| **Target Speed Reached** | `smoothedWatts >= targetSpeedThresholdWatts` (`20W`, `30W`, `45W`, `60W`, or `Off`) sustained for `3 s`. | Evaluated immediately without the 15s warm-up delay. Fires once per plug-in session. |
| **Power Drop Detected** | `smoothedWatts <= peakWatts * 0.50` sustained for `10 s` when `peakWatts >= max(15 W, 1.5 × slowThreshold)`. | Requires warm-up elapsed and battery `< 80%` SoC. Fires once per plug-in session. |
| **Charge Limit Reached** | `levelPercent >= chargeLimitTargetPct` (`80%`, `85%`, `90%`, or `Off`). | Evaluated immediately while charging. Fires once per session; changing the target resets the latch. |
| **High Battery Temperature** | `tempCelsius >= highTempThresholdCelsius` (`36 °C`, `38 °C`, `40 °C` default, or `42 °C`) sustained for `10 s` while charging. | Evaluated immediately before warm-up for battery safety. Formats in °C or °F per user preference. Fires once per plug-in session; changing the threshold resets the latch. |

---

## State Machine (`ChargingAlertEvaluator`)

```mermaid
stateDiagram-v2
    [*] --> Idle: Unplugged / Alerts Disabled
    Idle --> Warmup: Charger Plugged In
    Warmup --> Monitoring: Elapsed >= 15s
    Warmup --> Warmup: Target >= threshold for 3s -> Emit TargetSpeedReached
    Monitoring --> Monitoring: Watts < slowThreshold for 10s (SoC < 85%) -> Emit SlowCharging
    Monitoring --> Monitoring: Watts <= 50% peak for 10s (SoC < 80%) -> Emit PowerDropDetected
    Monitoring --> Idle: Unplugged / Full (Resets all flags)
```

Changing `slowChargeThresholdWatts`, `targetSpeedThresholdWatts`, `chargeLimitTargetPct`, or `highTempThresholdCelsius` in **Settings** resets the corresponding flag immediately so you can test new thresholds without unplugging.

---

## Delivery Channels

When `ChargingAlertEvaluator.evaluate(...)` returns an alert:

1. **In-App Banner (`MeterScreen`)**: `DefaultMeterRepository.activeSpeedAlert` updates, sliding in a dismissible Material 3 banner above the galvanometer card (`LiveRegionMode.Polite` for TalkBack). Unplugging or tapping the close button dismisses it.
2. **Android Notification (`AndroidSpeedAlertNotifier`)**: Posts to `charging_speed_alerts` (`IMPORTANCE_DEFAULT`), or to `charging_safety_alerts` (`IMPORTANCE_HIGH` with sound and vibration) for Charge Limit & High Temperature warnings when **Audible Safety Alerts** is enabled—both separate from the silent `charging_session_recording` channel (`IMPORTANCE_LOW`).
3. **Optional Automation Broadcast (`ACTION_ALERT_TRIGGERED`)**: When **Automation Broadcasts** is enabled in Settings, ChargeWatt sends `com.aipos.chargewatt.ACTION_ALERT_TRIGGERED` with extras `alert_type` (`HIGH_TEMP`, `CHARGE_LIMIT`, `SLOW_CHARGE`, `TARGET_SPEED`, `POWER_DROP`), `temp_c` (`Double`), `soc_pct` (`Int`), `watts` (`Double`), and `timestamp_ms` (`Long`) for Tasker, MacroDroid, or Home Assistant smart-plug cutoffs without root.

### Notification IDs

| ID | Alert |
|---|---|
| `4201` | Ongoing Foreground Recording Notification (`charging_session_recording`) |
| `4202` | Floating Mini-Wattage Pill Overlay Notification (`floating_meter_overlay`) |
| `4301` | Slow Charging Warning (`charging_speed_alerts`) |
| `4302` | Target Speed Milestone (`charging_speed_alerts`) |
| `4303` | Mid-Charge Power Drop Warning (`charging_speed_alerts`) |
| `4304` | Charge Limit Reminder (`charging_speed_alerts` / `charging_safety_alerts`) |
| `4305` | High Battery Temperature Warning (`charging_speed_alerts` / `charging_safety_alerts`) |

### Android 13+ Runtime Permission

Enabling **Speed Alerts**, **High Temperature Alert**, or selecting a **Charge Limit Reminder** in **Settings** (or tapping **Record Session** / **Record Drain Session**) on Android 13+ (API 33+) prompts for `Manifest.permission.POST_NOTIFICATIONS` if not yet granted. If denied, Settings displays an **App Settings** recovery snackbar, while in-app banners and Room session recording continue functioning without crashing.

