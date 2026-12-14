# Changelog

All notable changes to Circadian Display will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
This project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

## [2.0.5] - 2026-12-14

### Fixed
- Native Mode works again on Android 16+/17 devices where `ColorDisplayManager` reflection is access-denied but the system night-display transform is available (e.g. Nothing Phone; #11). The `Settings.Secure` fallback is now gated on the device actually implementing the night-display transform (`config_nightDisplayAvailable`), so the Samsung/Android 16 black screen (#1) stays fixed instead of reappearing.

## [2.0.4] - 2026-11-28

### Fixed
- Native Mode no longer blacks out the screen on Samsung/Android 16 devices when warmth is above 0. The controller now detects that `ColorDisplayManager` is access-denied (`CONTROL_DISPLAY_COLOR_TRANSFORMS`, a signature-level permission regular apps cannot hold) and gracefully falls back to Overlay Mode instead of writing raw `Settings.Secure` keys that corrupt the display (Fixes #1).

## [2.0.3] - 2026-11-25

### Changed
- Battery optimization is now optional and managed through system settings. Exact alarms keep curve updates on schedule, including in Doze.
- App Exclusions now shows a prominent disclosure before opening Usage Access settings.

### Removed
- Removed the `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` permission and the direct battery-exemption prompt. This does not affect the exact-alarm scheduling introduced in 2.0.1 (see DECISIONS.md #014).

## [2.0.2] - 2026-11-15

### Fixed
- Native Mode: corrected the reflection API names for Android 11+ and reordered the control strategy to use the validated system manager before raw settings writes. This prevents the black screen reported on Samsung devices when warmth is above 0 (Fixes #1).
- Native Mode: the resolved color-temperature range is now sanity-checked (1,000 K floor), so an unsafe near-0 K value can never reach the display driver.

## [2.0.1] - 2026-11-13

### Fixed
- Background updates in Native mode are now driven by exact alarms (Fixes #7). On strict devices like GrapheneOS or those with aggressive OEM power management, the previous periodic job could be deferred for hours. The app now schedules the next curve change precisely, keeping the periodic job only as a fallback.
- Touches are no longer blocked when using Overlay mode with high warmth and dimming settings on some Android 15/16 devices (Fixes #8). The app now ensures the combined opacity of the overlay layers never exceeds the system's touch-blocking threshold.

## [2.0.0] - 2026-10-18

### Added
- In-app appearance setting (Settings → Appearance): **System**, **Light**, or **Dark**. System follows the device and is the default, including for existing installs, so nothing changes until the user chooses.
- Dark colour scheme built on a warm carbon/amber palette. Light mode keeps the Material 3 baseline colours and is unchanged.

### Changed
- The status and navigation bars are now derived from the app's own resolved theme instead of the system night mode, so the window chrome cannot disagree with the content in either mode.
- The window theme follows the system setting again (`DayNight`), so the launch frame matches the device's mode.

### Fixed
- Curve Editor: the graph grid, dimming curve, and point handles were hardcoded for a light background and were invisible or wrong in dark mode.

## [1.0.4] - 2026-10-10

### Fixed
- Status bar clock and icons are now legible on devices using the system dark mode. The window chrome previously followed the system's night mode while the in-app UI stayed light, which drew light status-bar glyphs on the app's near-white background (measured contrast ~1.03:1, against a 3:1 accessibility floor for UI components).
- Removed the brief dark flash when launching the app on a device using the system dark mode: the window background now matches the app's light UI.

## [1.0.3] - 2026-10-04

### Fixed
- Curve Editor: tapping an empty area of the graph now adds a point. Previously the tap could be treated as the start of a drag and ignored.
- Curve Editor: dragging a point is no longer interrupted when the curve is redrawn mid-gesture.

## [1.0.2] - 2026-09-19

### Fixed
- Overlay Mode: the warmth/dimming layer no longer blocks touch input on Android 12+ (it is now drawn as a single, non-touchable window).
- Native Mode: colour temperature is clamped to the device's supported range, fixing a black screen on some devices.
- Build: `core:curve` now emits Java 17 bytecode so it can be consumed by the Android modules and built with a JDK 17 toolchain.

## [1.0.1] - 2026-09-12

### Fixed
- Clarified Native Mode's Android 10+ (API 29+) requirement in the Settings screen and split native-mode error messaging so API-level and ADB-permission issues are reported separately.
- Removed the unused `ACCESS_NETWORK_STATE` permission pulled in by WorkManager.

## [1.0.0] - 2026-09-06

### Added
- Project vision, product requirements, and architecture documentation.
- Architectural Decision Records (ADRs) for SDK target, dual-mode support, WorkManager, Room + DataStore, Hilt, and MVVM.
- Testing strategy with coverage targets, fake/mock approach, and full manual QA checklist.
- Release process documentation including branch strategy, changelog management, and F-Droid metadata requirements.
- Debugging guide with OEM-specific notes and known issue log.
- Contributing guidelines.
- Apache 2.0 License.
- Android project skeleton with multi-module Gradle setup (`app`, `core:curve`).
- Gradle version catalog (`libs.versions.toml`) for centralized dependency management.
- Core domain models: `CurvePoint`, `CurveProfile`, `DisplayState`, `DisplayMode`, `DisplayController` interface.
- `CurveEngine` with linear interpolation and full edge-case handling (empty, single point, clamping, duplicates, out-of-order).
- Comprehensive `CurveEngineTest` suite with 100% coverage of documented edge cases.
- GitHub Actions CI pipeline with build, test, and lint jobs.
- Adaptive launcher icon (crescent moon).
- ADR 007: Midnight wrap-around interpolation decision (linear, not circular).
- ADR 008: Native Mode API constraints (`WRITE_SECURE_SETTINGS` requirement, reflection-based access).
- Static analysis tooling: ktlint and detekt with project-specific configuration.
- `.editorconfig` for consistent code formatting across editors.
- Instrumented test dependencies (AndroidX Test, Compose UI Test, Room Testing, WorkManager Testing).
- MockK and Robolectric dependencies for unit testing Android-dependent code.
- Native Mode (`system:native` module): `NativeDisplayController` using `ColorDisplayManager` reflection with a `Settings.Secure` fallback, gated by `WRITE_SECURE_SETTINGS` (see Decision 008).
- Runtime display-mode routing via `CompositeDisplayController`, switching between overlay and native controllers based on the `mode` setting.
- Settings screen: Overlay/Native mode selector, overlay-permission and battery-optimization status with grant actions, and version/ADB instructions.
- Top-level navigation (`AppNavHost`) with Dashboard and Settings destinations.

### Changed
- CI pipeline now runs `ktlintCheck` and `detekt` before build.
- `.gitignore` now excludes `docs/Internal/` meta content.
- Active profile is now tracked solely via `CurveProfile.isActive` in Room; the redundant `active_profile_id` DataStore key was removed.

### Fixed
- `settings.gradle.kts`: Fixed `dependencyResolution` → `dependencyResolutionManagement` (build-breaking typo).
- Compose Compiler: Migrated from deprecated `composeOptions { kotlinCompilerExtensionVersion }` to the `org.jetbrains.kotlin.plugin.compose` Gradle plugin (required for Kotlin 2.0+).
- App theme: Changed parent from `android:Theme.Material.Light.NoActionBar` to `Theme.Material3.DayNight.NoActionBar` for proper Compose compatibility.
- `compileSdk` and `targetSdk` bumped from 34 to 35 (Android 15).
- ProGuard rules expanded to cover Coroutines, WorkManager, and domain model preservation.
- `ARCHITECTURE.md`: Removed `mode` from `DisplayState` documentation to match implementation (mode is determined by settings, not by the curve).
- `ARCHITECTURE.md`: Data flow sequence diagram updated to include `points` parameter in `calculateDisplayState` call and remove `mode` from return value.
- Overlay dimming now darkens the screen (black layer) instead of washing it out; warmth and dimming are applied as independent layers.

---

<!--
  HOW TO USE THIS FILE
  ====================
  - Every PR that changes user-facing behaviour must include a CHANGELOG.md update under [Unreleased].
  - At release time: rename [Unreleased] to [x.y.z] - YYYY-MM-DD, then add a fresh empty [Unreleased] above it.
  - Use these categories: Added | Changed | Deprecated | Removed | Fixed | Security.
  - Keep the categories in the fixed order above (Added first, Security last) and omit empty ones.
  - Add new entries to the TOP of their category (newest first).
  - Keep entries short and written from the user's perspective, not the implementer's.
    Good:  "Fixed overlay not reappearing after returning from an excluded app on Samsung devices."
    Bad:   "Fixed null pointer exception in OverlayDisplayController.onForegroundAppChanged()."
-->
