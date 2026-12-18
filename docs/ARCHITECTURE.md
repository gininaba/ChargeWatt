# Architecture

電荷Watt separates hardware acquisition, pure power physics, persistence, and Compose UI into strict layers. Data flows down through immutable `StateFlow` snapshots; user intents flow up through typed event sealed interfaces.

---

## Layer Diagram

```mermaid
flowchart TD
    subgraph UI["UI Layer (Jetpack Compose + Material 3)"]
        M["MeterScreen & AnalogWattageGauge"]
        DR["DrainScreen (Deep Sleep & App Inspector)"]
        HI["HistoryScreen & SessionDetailScreen"]
        HE["HealthScreen & CapacityWearTrendChart"]
        SE["SettingsScreen"]
    end

    subgraph VM["Presentation Layer (Hilt MVI ViewModels)"]
        MVM["MeterViewModel"]
        DRVM["DrainViewModel"]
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
        PR["UserPreferencesRepository + StartupPrefs"]
        TS["AndroidBatteryTelemetrySource & ClockProvider"]
        US["AndroidAppUsageSource"]
        DB["ChargeWattDatabase (Room v3)"]
        FGS["ChargingSessionService"]
        OVL["FloatingMeterOverlayService"]
        NOT["AndroidSpeedAlertNotifier"]
    end

    M <--> MVM
    DR <--> DRVM
    HI <--> HIVM
    HE <--> HEVM
    SE <--> SVM

    MVM --> MR
    MVM --> PR
    DRVM --> MR
    DRVM --> PR
    DRVM --> US
    HIVM --> SR
    HEVM --> MR
    HEVM --> SR
    HEVM --> PR
    SVM --> PR

    MR --> TS
    MR --> PR
    MR --> PC
    MR --> AE
    MR --> DB
    MR --> NOT
    FGS --> MR
    OVL --> MR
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

- **App in foreground**: `MeterViewModel`, `DrainViewModel`, and `HealthViewModel` subscribe while `STARTED`, keeping `AndroidBatteryTelemetrySource` active at the user's chosen sampling interval (`250 ms`, `500 ms`, or `1000 ms`).
- **App backgrounded (not recording & overlay off)**: UI collectors unsubscribe on `ON_STOP`. After 5 seconds, `callbackFlow` cancels its ticker coroutine and unregisters `ACTION_BATTERY_CHANGED`, dropping background polling to zero.
- **App backgrounded (recording or floating overlay active)**: `ChargingSessionService` and/or `FloatingMeterOverlayService` collect `liveTelemetry` in `lifecycleScope`, keeping the stream hot while the screen stays locked or while using other apps.

---

## Local Persistence (Room & DataStore)

### Room Database (`chargewatt.db`, version `3`)

Schema JSON exports live in `app/schemas/com.aipos.chargewatt.data.local.ChargeWattDatabase/` (`1.json`, `2.json`, `3.json`). The builder registers explicit `MIGRATION_1_2` (`chargerTag`, `notes`) and `MIGRATION_2_3` (`sessionType`, `accumulatedMah`, `deepSleepRatio`) and does not call `fallbackToDestructiveMigration()`. `DefaultMeterRepository` injects `dagger.Lazy<ChargingSessionDao>` so opening the Meter tab never initializes SQLite on the cold-start critical path.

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
        TEXT chargerTag
        TEXT notes
        TEXT sessionType
        REAL accumulatedMah
        REAL deepSleepRatio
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

- While recording, `DefaultMeterRepository` inserts a `TelemetrySampleEntity` row every 3 seconds and updates live aggregates via `ChargingSessionDao.updateSessionTelemetry(...)` so user-edited `chargerTag` and `notes` on an active session are never overwritten.
- Sessions started while plugged in record as `SessionType.CHARGING` (auto-stopping on unplug); sessions started while unplugged record as `SessionType.DISCHARGE` (auto-stopping on plug-in) and capture session `deepSleepRatio`.
- Deleting a session cascades to its `telemetry_samples` rows via foreign key constraint.

### Preferences DataStore (`chargewatt_preferences`) & `StartupPrefs`

- `UserPreferencesRepository` is the single source of truth for theme, temperature unit, gauge scale, sampling interval, calibration flags, design capacity, independent speed/safety alert settings, `skipSplashAnimation`, and persisted `DrainMarker` snapshots via `DataStore<Preferences>`.
- `StartupPrefs` maintains a tiny synchronous `SharedPreferences` mirror (`chargewatt_startup_prefs`) of just three launch-critical values (`themeMode`, `useDynamicColor`, `skipSplashAnimation`) so `MainActivity.onCreate()` can skip the splash pre-draw hold and render Frame 1 in the user's saved theme with zero flash.

---

## Foreground Services (`ChargingSessionService` & `FloatingMeterOverlayService`), Quick Settings Tile & Glance Widget

Android 14+ (API 34–37) requires an explicit foreground service type. Both services declare `android.permission.FOREGROUND_SERVICE_SPECIAL_USE` with explicit `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` descriptions:

- **`ChargingSessionService`**: returns `START_NOT_STICKY`, awaits an initial hardware telemetry reading (up to 2s) before starting a cold session, adapts its silent `IMPORTANCE_LOW` notification title for Charging vs. Discharge sessions, and cleanly shuts down on manual stop, unplug/plug-in auto-stop, `< 15s` short-session discard, or active-session deletion.
- **`FloatingMeterOverlayService`**: displays a lightweight `WindowManager` pill (`TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_FOCUSABLE`) with live `W • °C • %`, drag + magnetic horizontal edge snap, `onConfigurationChanged` portrait/landscape clamping, tap-to-expand Mini-HUD (`mA`, `V`, charging phase, **Open App**), and **Lock Touch** gaming passthrough (`FLAG_NOT_TOUCHABLE`) unlockable from its `IMPORTANCE_LOW` notification (`ID 4202`) or Meter's TopAppBar overlay icon.

`ChargeWattTileService` (`android.permission.BIND_QUICK_SETTINGS_TILE`) collects `MeterRepository.liveTelemetry` only between `onStartListening()` and `onStopListening()`. Because `liveTelemetry` uses `WhileSubscribed(5_000L)`, expanding the Quick Settings shade shows live charging wattage (`Tile.subtitle` on API 29+) and provides one-tap recording start/stop while dropping back to zero background polling once the shade closes.

`ChargeWattGlanceWidget` (`androidx.glance:glance-appwidget` + `glance-material3`) uses `SizeMode.Exact` for compact (`2×1`/`3×1`) and expanded (`4×1`/`4×2`) responsive home-screen cards, Dynamic Color with Cobalt Volt fallback, zero-bitmap vector UI + zero-bitmap `onCompositionError` fallback, and an Android 12–16 FGS-safe `ToggleRecordingWidgetAction` that falls back to launching `MainActivity` with `EXTRA_AUTO_START_RECORDING` if background FGS start is restricted.

---

## Navigation and Edge-to-Edge

- **Type-Safe Routes**: `AppDestinations.kt` defines `@Serializable` route types (`MeterRoute`, `DrainRoute`, `HistoryRoute`, `SessionDetailRoute(val sessionId: Long)`, `SessionComparisonRoute(val sessionAId: Long, val sessionBId: Long)`, `HealthRoute`, `SettingsRoute`). Only primitive IDs cross navigation boundaries, and unfolding/rotating from mobile `SessionDetailRoute` to wide-screen two-pane History preserves the viewed `sessionId` via `SavedStateHandle`.
- **Adaptive Shell**: `ChargeWattApp.kt` uses Material 3 `NavigationSuiteScaffold` with 5 top-level tabs (`Meter · Drain · History · Health · Settings`), rendering a bottom `NavigationBar` on compact portrait phones and adapting to a `NavigationRail` on wider windows.
- **Edge-to-Edge**: `MainActivity` calls `enableEdgeToEdge()` and updates `SystemBarStyle` whenever `ThemeMode` toggles between Light and Dark.

---

## Dependency Injection (Hilt)

`AppModule.kt` splits bindings into two modules:

- `AppProvidesModule` (`object`): provides singleton `CoroutineScope`, Android `BatteryManager`, `ClockProvider`, `DataStore<Preferences>`, `ChargeWattDatabase` (with `MIGRATION_1_2` & `MIGRATION_2_3`), and `ChargingSessionDao`.
- `AppBindsModule` (`abstract class`): uses `@Binds` (zero extra wrapper allocations) to bind `BatteryTelemetrySource`, `PreferencesRepository`, `MeterRepository`, `SessionRepository`, `SpeedAlertNotifier`, and `AppUsageSource`.

