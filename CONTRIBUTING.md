# Contributing to 電荷Watt

Contributions, device calibration reports, and bug fixes are welcome.

---

## Getting Started

1. Fork the repository and create a feature branch from `main`:
   ```bash
   git checkout -b feat/your-feature-name
   ```
2. Follow the toolchain setup in [docs/DEVELOPMENT_AND_TESTING.md](docs/DEVELOPMENT_AND_TESTING.md).
3. Keep changes scoped to one logical fix or feature per pull request.

---

## Commit Convention

Use concise Conventional Commits prefixes:

- `feat:` new user-facing capability
- `fix:` bug fix or OEM sensor quirk fix
- `docs:` documentation updates
- `test:` unit or instrumented test additions
- `refactor:` internal restructuring without behavior change

---

## Pre-PR Verification Checklist

Run the full verification command and confirm zero failures or lint errors before opening a pull request:

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug --no-daemon
```

Confirm your changes satisfy these rules:

- [ ] All user-facing strings live in `app/src/main/res/values/strings.xml`.
- [ ] ViewModels mutate state atomically via `_state.update { ... }` and expose `@Immutable` models.
- [ ] Composables collect state via `collectAsStateWithLifecycle()`.
- [ ] New domain calculations (`PowerCalculator`, `ChargingAlertEvaluator`) include JVM unit tests.
- [ ] UI changes preserve Light and Dark contrast, `48dp` minimum touch targets, and reduced-motion behavior.
- [ ] No `local.properties`, `keystore.properties`, `build/`, `.gradle/`, `.kotlin/`, or IDE files are staged.

