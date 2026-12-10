# Development & Testing

This guide covers local toolchain requirements, Gradle commands, test suites, and coding standards for **電荷Watt**.

---

## Toolchain

| Component | Version | Notes |
|---|---|---|
| Gradle Wrapper | `9.6.0` | Daemon JVM configured via `gradle/gradle-daemon-jvm.properties` |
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

# Full local verification pass
./gradlew testDebugUnitTest lintDebug assembleDebug --no-daemon

# Install and launch on a connected device via ADB
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.aipos.chargewatt/.MainActivity
```

---

## Test Suite

Unit tests run on the JVM with `kotlinx-coroutines-test` (`StandardTestDispatcher`) and `app.cash.turbine` for `StateFlow`/`Channel` verification, using lightweight fakes rather than heavy mocking frameworks:

| Test File | Tests | Scope |
|---|---|---|
| `PowerCalculatorTest.kt` | 9 | `µA`/`mA` auto-detection, polarity alignment, single vs. dual-cell `2×` wattage, trapezoidal `Wh` integration, thermal/phase classification, auto-scale stepping, capacity & time-to-full estimation, `°C`/`°F` conversion |
| `ChargingAlertEvaluatorTest.kt` | 5 | 15s plug-in warm-up, 10s slow-charge sustain, 85% CV-taper suppression, 3s target-speed milestone, 50% mid-charge power-drop rule, unplug session reset |
| `MeterViewModelTest.kt` | 3 | Manual scale override, `Reset Peak` repository call & snackbar effect, `Record Session` start/stop Foreground Service effects |
| `HistoryViewModelTest.kt` | 1 | Session loading and two-step delete dialog confirmation |

---

## Code Standards and Guardrails

Before merging any Kotlin or Compose change, verify all items below:

- **Zero hardcoded UI strings**: put all user-visible text and content descriptions in `app/src/main/res/values/strings.xml`. Use `LocalResources.current` (not `LocalContext.current.getString`) when resolving strings inside effects.
- **Atomic MVI state**: update `MutableStateFlow` only via `_state.update { ... }`.
- **Lifecycle collection**: use `collectAsStateWithLifecycle()` everywhere in Compose screens.
- **Lazy lists**: supply stable `key` and `contentType` on every `LazyColumn` item.
- **Room migrations**: export schemas (`app/schemas/`) and write explicit `Migration` objects for any database version bump; never use `fallbackToDestructiveMigration()`.
- **No unsafe `!!` or `GlobalScope`**: use smart casts, `requireNotNull`, `viewModelScope`, or injected `CoroutineScope`.

