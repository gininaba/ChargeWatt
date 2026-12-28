# Development & Testing

This guide covers local toolchain requirements, Gradle commands, test suites, and coding standards for **電荷Watt**.

---

## Toolchain

| Component | Version | Notes |
|---|---|---|
| Gradle Wrapper | `9.6.0` | Compatible with OpenJDK 17–25 (no Foojay daemon pin for offline F-Droid builds) |
| Android Gradle Plugin | `9.5.3` | Uses AGP 9 built-in Kotlin (do not apply `org.jetbrains.kotlin.android`) |
| Kotlin | `2.2.10` | K2 compiler with `org.jetbrains.kotlin.plugin.compose` |
| KSP | `2.2.10-2.0.2` | Used for Room and Hilt code generation (`android.disallowKotlinSourceSets=false` in `gradle.properties`) |
| Compose BOM | `2026.02.01` | Manages `material3`, `ui`, and `material3-adaptive-navigation-suite` |
| SDK | `minSdk 28`, `compileSdk 37`, `targetSdk 37` | Edge-to-edge enforced |

---

## Common Commands

```bash
# Run all JVM unit tests
./gradlew testDebugUnitTest

# Run Android Lint checks
./gradlew lintDebug

# Build debug APK (app/build/outputs/apk/debug/app-debug.apk)
./gradlew assembleDebug

# Build R8-optimized release APK (copy keystore.properties.example -> keystore.properties to sign locally)
./gradlew assembleRelease

# Full local verification pass
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease --no-daemon

# Install and launch on a connected device via ADB
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.aipos.chargewatt/.MainActivity
```

---

## Test Suite

Unit tests run on the JVM with `kotlinx-coroutines-test` (`StandardTestDispatcher`) and `app.cash.turbine` for `StateFlow`/`Channel` verification, using lightweight fakes rather than heavy mocking frameworks:

| Test File | Tests | Scope |
|---|---|---|
| `PowerCalculatorTest.kt` | 19 | `µA`/`mA` auto-detection & sticky trickle latching, raw-sign polarity & weak-port net-drain math, single vs. dual-cell `2×` wattage, trapezoidal `Wh`/`mAh` integration, thermal/phase classification, auto-scale stepping, capacity & time-to-full estimation (including mega-batteries up to `50,000 mAh` / `62,500 mAh` headroom), session analytics, charger leaderboard (charging-only), Deep-Sleep & DrainMarker reboot fallback, and span-weighted multi-session capacity wear (`>= 20%`) |
| `ChargingAlertEvaluatorTest.kt` | 10 | 15s plug-in warm-up, 10s slow-charge sustain, 85% CV-taper suppression, 3s target-speed milestone, 50% mid-charge power-drop rule, unplug session reset, Charge Limit reminder (`80%`/`85%`), configurable High-Temp alert (`38`/`40 °C`), and decoupled Safety vs. Speed alert evaluation |
| `DefaultMeterRepositoryTest.kt` | 12 | Non-reading trigger deduplication, sticky `µA` latch, weak-port net-drain `Wh` exclusion, 3s sample persistence & `AutoStoppedOnUnplug`, `< 15s` short-unplug auto-discard, `stopRecordingIfSession`, cold-start AC inverted-polarity fallback, decoupled High-Temp banner persistence, Discharge session recording + `AutoStoppedOnPlugIn` + `deepSleepRatio`, and unplug `DrainMarker` auto-capture |
| `LocalSessionRepositoryTest.kt` | 5 | UTF-8 CSV header & elapsed time formatting with `charger_tag` & `notes`, RFC-4180 escaping, all-sessions benchmark summary CSV, JSON backup `schemaVersion: 2` round-trip (discharge type, `accumulatedMah`, `deepSleepRatio`), and forward/backward-compatible v1 JSON import |
| `DrainViewModelTest.kt` | 2 | Deep-Sleep % calculation, `6h`/`24h` top-app window switching, `Stop` background cache trim + `OpenAppInfo` effect, and overlapping multi-activity `UsageEvents` interval merging |
| `MeterViewModelTest.kt` | 6 | Manual scale override & Settings scale re-sync, `Reset Peak` repository call & snackbar effect, `Record Session` start/stop Foreground Service effects, `AutoStoppedOnUnplug` snackbar, foreground auto-start on plug-in, and `DiscardedShortSession` snackbar |
| `HistoryViewModelTest.kt` | 3 | Session loading, active-session stop-before-delete confirmation, charger tag filter chips & toggle-off, and Side-by-Side Compare mode 2-session selection |
| `SessionDetailViewModelTest.kt` | 3 | Opening/saving charger tag & notes metadata, active-session stop-before-delete confirmation navigation, CSV export effect handling |
| `SessionComparisonViewModelTest.kt` | 1 | Side-by-side dual-session loading from `SavedStateHandle` and Power/Temperature metric toggle |
| `ChargeWattDatabaseTest.kt` *(androidTest)* | 3 | Room `MIGRATION_1_2` on v1 SQLite database, `updateSessionTelemetry` preserving `chargerTag`/`notes`, cascade sample deletion & `observeRecentChargerTags` |

Total: **61 JVM unit tests** + **3 instrumented Room tests**.

---

## Code Standards and Guardrails

Before merging any Kotlin or Compose change, verify all items below:

- **Zero hardcoded UI strings**: put all user-visible text and content descriptions in `app/src/main/res/values/strings.xml`. Use `LocalResources.current` (not `LocalContext.current.getString`) when resolving strings inside effects.
- **Atomic MVI state**: update `MutableStateFlow` only via `_state.update { ... }`.
- **Lifecycle collection**: use `collectAsStateWithLifecycle()` everywhere in Compose screens.
- **Lazy lists**: supply stable `key` and `contentType` on every `LazyColumn` item.
- **Room migrations**: export schemas (`app/schemas/`) and write explicit `Migration` objects for any database version bump; never use `fallbackToDestructiveMigration()`.
- **No unsafe `!!` or `GlobalScope`**: use smart casts, `requireNotNull`, `viewModelScope`, or injected `CoroutineScope`.

