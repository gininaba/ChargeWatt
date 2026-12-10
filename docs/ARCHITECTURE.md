# Architecture

電荷Watt separates hardware acquisition, pure power physics, persistence, and Compose UI into strict layers. Data flows down through immutable `StateFlow` snapshots; user intents flow up through typed event sealed interfaces.

---

## Layer Diagram

```mermaid
flowchart TD
    subgraph UI["UI Layer (Jetpack Compose + Material 3)"]
        M["MeterScreen & AnalogWattageGauge"]
        HI["HistoryScreen & SessionDetailScreen"]
        HE["HealthScreen"]
        SE["SettingsScreen"]
    end

    subgraph VM["Presentation Layer (Hilt MVI ViewModels)"]
        MVM["MeterViewModel"]
        HIVM["HistoryViewModel / SessionDetailViewModel"]
        HEVM["HealthViewModel"]
        SVM["SettingsViewModel"]
    end

    subgraph DOMAIN["Domain Layer (Pure Kotlin)"]
        PC["PowerCalculator"]
        AE["ChargingAlertEvaluator"]
        MOD["@Immutable MeterModels"]
    end

    subgraph DATA["Data & Service Layer"]
        MR["DefaultMeterRepository"]
        SR["LocalSessionRepository"]
        PR["UserPreferencesRepository (DataStore)"]
        TS["AndroidBatteryTelemetrySource"]
        DB["ChargeWattDatabase (Room)"]
        FGS["ChargingSessionService"]
        NOT["AndroidSpeedAlertNotifier"]
    end

    M <--> MVM
    HI <--> HIVM
    HE <--> HEVM
    SE <--> SVM

    MVM --> MR
    MVM --> PR
    HIVM --> SR
    HEVM --> MR
    HEVM --> PR
    SVM --> PR

    MR --> TS
    MR --> PR
    MR --> PC
    MR --> AE
    MR --> DB
    MR --> NOT
    FGS --> MR
    SR --> DB
```

---

## Strict MVI Contract

Every screen ViewModel follows four rules:

1. **Atomic state updates**: ViewModels mutate `MutableStateFlow` only via `_state.update { it.copy(...) }`. Naked `_state.value = ...` assignments are prohibited.
2. **Lifecycle-aware collection**: Composables collect state through `collectAsStateWithLifecycle()`, preventing background recomposition when the Activity enters `ON_STOP`.
3. **One-shot effects**: Navigation, snackbars, CSV share intents, and Foreground Service start/stop triggers flow through buffered `Channel<Effect>` streams exposed via `receiveAsFlow()`.
4. **Immutable UI contracts**: Domain and UI models carry `@Immutable` so Compose skips unchanged subtrees during high-frequency `250 ms – 500 ms` telemetry ticks.

---

## Reactive Lifecycle and Battery Efficiency

`DefaultMeterRepository.liveTelemetry` runs as a shared hot `StateFlow` using `SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L)`.

- **App in foreground**: `MeterViewModel` and `HealthViewModel` subscribe while `STARTED`, keeping `AndroidBatteryTelemetrySource` active at the user's chosen sampling interval (`250 ms`, `500 ms`, or `1000 ms`).
- **App backgrounded (not recording)**: UI collectors unsubscribe on `ON_STOP`. After 5 seconds, `callbackFlow` cancels its ticker coroutine and unregisters `ACTION_BATTERY_CHANGED`, dropping background polling to zero.
- **App backgrounded (recording active)**: `ChargingSessionService` collects `liveTelemetry` in `lifecycleScope`, keeping the stream hot while the screen stays locked.

---

## Local Persistence (Room & DataStore)

### Room Database (`chargewatt.db`, version `1`)

Schema JSON exports live in `app/schemas/com.aipos.chargewatt.data.local.ChargeWattDatabase/1.json`. The builder does not call `fallbackToDestructiveMigration()`; future schema updates require explicit `Migration` objects.

```mermaid
erDiagram
    charging_sessions ||--o{ telemetry_samples : "sessionId (CASCADE)"
    charging_sessions {
        INTEGER id PK
        INTEGER startTimeEpochMs
        INTEGER endTimeEpochMs
        INTEGER startLevelPct
        INTEGER endLevelPct
        REAL peakWatts
        REAL avgWatts
        REAL maxTempCelsius
        REAL accumulatedWh
        TEXT plugSourceName
        INTEGER sampleCount
        INTEGER isActive
    }
    telemetry_samples {
        INTEGER id PK
        INTEGER sessionId FK
        INTEGER timestampEpochMs
        REAL watts
        REAL voltageVolts
        REAL currentMa
        REAL tempCelsius
        INTEGER levelPct
    }
```

- While recording, `DefaultMeterRepository` inserts a `TelemetrySampleEntity` row every 3 seconds and updates the parent session aggregates (`peakWatts`, `avgWatts`, `maxTempCelsius`, `accumulatedWh`, `endLevelPct`).
- Deleting a session cascades to its `telemetry_samples` rows via foreign key constraint.

### Preferences DataStore (`chargewatt_preferences`)

`UserPreferencesRepository` stores theme, temperature unit, gauge scale, sampling interval, calibration flags, design capacity, and speed alert settings asynchronously via `DataStore<Preferences>`. `SharedPreferences` is not used anywhere in the project.

---

## Foreground Service (`ChargingSessionService`)

Android 14+ (API 34–37) requires an explicit foreground service type. `ChargingSessionService` declares:

- Permission: `android.permission.FOREGROUND_SERVICE_SPECIAL_USE`
- Manifest property: `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE` documenting continuous battery wattage telemetry recording while the screen is off.
- Notification channel: `charging_session_recording` with `IMPORTANCE_LOW` and `setSilent(true)` so periodic 1.5-second wattage updates do not chime or vibrate.
- Lock-screen Stop action: a `PendingIntent` targeting `ChargingSessionService.ACTION_STOP` finalizes the Room row and stops the service cleanly.

---

## Navigation and Edge-to-Edge

- **Type-Safe Routes**: `AppDestinations.kt` defines `@Serializable` route types (`MeterRoute`, `HistoryRoute`, `SessionDetailRoute(val sessionId: Long)`, `HealthRoute`, `SettingsRoute`). Only primitive IDs cross navigation boundaries; `SessionDetailViewModel` loads data from Room via `savedStateHandle.toRoute<SessionDetailRoute>()`.
- **Adaptive Shell**: `ChargeWattApp.kt` uses Material 3 `NavigationSuiteScaffold`, rendering a bottom `NavigationBar` on compact portrait phones and adapting to a `NavigationRail` on wider windows.
- **Edge-to-Edge**: `MainActivity` calls `enableEdgeToEdge()` and updates `SystemBarStyle` whenever `ThemeMode` toggles between Light and Dark.

---

## Dependency Injection (Hilt)

`AppModule.kt` splits bindings into two modules:

- `AppProvidesModule` (`object`): provides singleton `CoroutineScope`, Android `BatteryManager`, `DataStore<Preferences>`, `ChargeWattDatabase`, and `ChargingSessionDao`.
- `AppBindsModule` (`abstract class`): uses `@Binds` (zero extra wrapper allocations) to bind `BatteryTelemetrySource`, `PreferencesRepository`, `MeterRepository`, `SessionRepository`, and `SpeedAlertNotifier`.

