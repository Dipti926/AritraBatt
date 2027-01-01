# Changelog

All notable changes to BatteryWatch (Strażnik Baterii) are listed here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [2.40] - 2027-01-01

### Changed
- **Redesigned Health screen**: one large health ring with a plain verdict (Good, Fair or Degraded) and a tick for the system's own figure; System SoH, cycles and confidence underneath; live temperature, pack voltage, screen-on time and use since charge as tiles. Top apps show share bars. Calculation details, design capacity, saved readings and the explanation are collapsed until tapped.
- The two comparison bars under design capacity were removed; the ring shows both values.
- **Smoother, consistent motion across the app**: tabs and Usage sub-tabs slide in the direction of travel and keep their scroll position; cards rise in one after another; charts draw in; bars, the care score and health percentage count up; tappable cards and rows respond to press. Follows the system animation scale.
- Hero cards have a softer gradient rim.

## [2.30] - 2026-12-30

### Fixed
- **Always-On Deep Doze Engine (Blocks Light Doze & Screen-On Drops)**:
  - Prevented Light Doze from preempting Deep Doze by running `dumpsys deviceidle disable light`, raising `light_after_inactive_to` to `300000`, and setting `wait_for_unlock=true`.
  - Defaulted `DozePrefs.keepForcedOnUnlock` to `true` (**Always-On Deep Doze (Screen On Too)**) so Deep Doze stays locked ON continuously — even while the screen is on — until explicitly paused with **Exit Doze**.
  - Fixed false **`Profile: Pending`** pill caused by Android's `+0ms` duration formatting by adding `DozeConstantsProfile.parseDurationMs()` and checking immediate-entry and long-sleep windows accurately.
  - Updated API 34+ `applyCommands()` to write **both** `settings put global device_idle_constants` and `device_config put device_idle` in one batched Shizuku call, and added `force-inactive; force-idle deep` + `step deep` fallbacks.
  - Added event-driven drop guards in `EnforceDozeService` listening for `ACTION_DEVICE_IDLE_MODE_CHANGED`, `ACTION_LIGHT_DEVICE_IDLE_MODE_CHANGED`, `ACTION_USER_PRESENT`, and power connect/disconnect (`RECEIVER_NOT_EXPORTED`), serialized with `enforceMutex` and `@Volatile` flags to avoid `EXIT_NOW`/`FORCE_NOW` races.
  - Added zero-shell `PowerManager.isDeviceIdleMode` fast paths, exponential circuit-breaker backoff (`enforceBackoffMs`: `0s → 5s → 15s → 60s → 300s`), and a passive `HistoryWorker` Deep Doze check so maximum battery savings hold with near-zero idle overhead.
  - Removed broken `.github/workflows/blank.yml` that failed YAML validation on every push.

### Added
- **Dynamic Wallpaper-Tinted Material 3 Expressive UI**:
  - Added `WallpaperThemeEngine` (`DynamicColorSynthesizer` + `WallpaperPaletteReader`) combining Android 12+ Monet tokens with zero-permission `WallpaperManager.getWallpaperColors(FLAG_SYSTEM)` fallback for OEM ROMs (OriginOS, HyperOS) that lag behind live wallpaper changes.
  - Defaulted appearance to **`Dynamic AMOLED`** (pure `#000000` OLED black with wallpaper-tinted surfaces, borders, accents, and semantic tokens), alongside `Dynamic Auto`, `Dynamic Light`, and `AMOLED Amber`, with one-time migration and a **Live Wallpaper Palette** swatch preview in Settings.
  - Modernized navigation bar, status bar edge-to-edge style, sliders, chips, progress markers, chart reference lines, and button contrast across all screens with zero background polling (`OnColorsChangedListener` + `ON_RESUME` signature check only).
- **Dynamic Wallpaper Colors on All 5 Home-Screen Widgets**:
  - Enabled wallpaper-adaptive theming by default across **Live (`4×1`)**, **Health (`2×2`)**, **Doze & Overnight (`4×2`)**, **Drain Graph (`4×2`)**, and **Dynamic Summary (`4×2`)** with automatic one-time migration and shared `ResolvedWidgetColors`.
  - Replaced static pill/tile XML drawables with safe `FrameLayout` + `ImageView` tonal bitmaps (never `setBackgroundTintList`), added wallpaper-tinted card rims and tinted refresh icon bitmaps, tightened bitmap sizes for Android 17 RemoteViews memory limits, and updated `EnforceDozeService` to refresh widgets immediately on wallpaper changes.
  - Updated `WidgetConfigActivity` to inherit the user's dynamic theme, expose the **Match Wallpaper Colors** toggle for all 5 widget types, and render dynamic live previews.

### Changed
- **Codebase Streamlining & Cleanup**:
  - Removed obsolete `LiveScreen.kt`, unused `LineChart` composable, dead helpers (`queryForegroundPackage`, `forceStopPackage`, `buildStatusText`, `deleteReading`/`deleteHealthReading`, `appChargedMahTotal`), 7 unused drawables (`ic_tab_{live,diagnosis,history,actions}`, `widget_pill_{amber,blue,green}`), and 61 unused string keys identically from both English and Polish `strings.xml` resources (325 keys remaining in each).
  - Updated Force Deep Doze and Appearance UI copy for clarity; all existing features preserved intact.

### Verification
- All **124 unit tests passing** (0 failures, 0 errors), including new `WallpaperThemeEngineTest` (purple AMOLED/light palette, WCAG `>= 4.5` contrast across 6 seeds, OEM override detection) and expanded `DozeParserTest` (dual API 34+ commands, `parseDurationMs`, `+0ms` dump verification, `shouldEnforceDeepDoze`, `enforceBackoffMs`).
- Release APK compiled cleanly with `assembleRelease` (R8 minify + resource shrinking enabled).
- Signed via GitHub Actions `release.yml` using the **permanent release signing key** (SHA-256 `8b195d9b…0ea5`) so `v2.30` installs cleanly over `v2.21`.
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [2.21] - 2026-12-29

### Changed
- **Lowered Battery Health Charging Threshold from `85%` (`<15% → 100%`) to `65%` Continuous Charge**:
  - Updated `BatteryMath.FULL_CHARGE_MIN_DELTA_SOC = 65` and relaxed `isQualifyingFullChargeSession()` so **any continuous charging session gaining at least `65%` of capacity** (for example `20% → 85%`, `35% → 100%`, or `10% → 100%`) is saved and included in **Real Battery Health** calculations and the Health page chart.
  - Shorter quick top-ups (`<65%`), partial discharge tests, mismatched-topology legacy readings, and single-point snapshots continue to be excluded.
  - Updated all matching UI labels, weekly calibration reminder text, and Health widget descriptions (`Charge ≥65% continuously`) with matching English & Polish strings.
  - Zero extra background work or battery drain; all existing features remain untouched.

### Verification
- All **117 unit tests passing** (updated `BatteryMathTest` to verify `65%` qualifies, `64%` is excluded, and `BatteryWidgetFormatterTest` matches the updated label).
- Signed with the **permanent release signing key** (SHA-256 `8b195d9b…0ea5`) so `v2.21` installs smoothly right over `v2.20`.
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [2.20] - 2026-12-27

### Added
- **New `AritraBatt · Dynamic Summary` Widget (`4×2`, resizable, Material 3 Expressive Dynamic Color)**:
  - Automatically adopts your phone's **live wallpaper color palette** via Android 12+ Material You tokens (`system_accent1_*`, `system_accent2_*`, `system_neutral1_*`, `system_neutral2_*`) in both light and dark modes — with tonal pill containers and expressive rounded geometry.
  - Displays **battery lost since unplugged** (e.g. `−22%`, `100% → 78%`), **estimated backup hours left** (e.g. `~14h 20m left`), **Screen-On Time (SoT)**, **Screen-Off Time**, and the **Top 3 battery-burning apps**.
  - **Zero extra battery drain**: never runs `dumpsys batterystats` or Shizuku in the background. Passively caches exact `2S`-scaled top-3 apps from `MainViewModel.analyze()` (`WidgetSummaryCache`), and gracefully falls back to zero-shell `UsageStatsManager` active-time ranking before your first analysis.
  - Includes a crisp wallpaper-tinted **widget picker preview** (`widget_preview_dynamic_summary.png` + `previewLayout`) for OriginOS 7 & all launchers.
  - Full customization in `WidgetConfigActivity` with a **Match Wallpaper Colors** toggle (enabled by default for this widget), **Background Opacity slider (`0%–100%`)**, and optional manual color overrides.
- Exposed `screenOffMs` / `screenOffText` in `DrainStatsCalculator`.

### Verification
- All **117 unit tests passing** (including new `TopAppsFormatterTest` and expanded `DrainStatsCalculatorTest` assertions for `screenOffMs`/`screenOffText`).
- Signed with the **permanent release signing key** (SHA-256 `8b195d9b…0ea5`) so `v2.20` installs smoothly right over `v2.10`.
- Zero `INTERNET` permission — all existing features preserved unchanged.

## [2.10] - 2026-12-27

### Fixed
- **Accurate Bedtime → Morning Wake-Up Overnight Drain**: Fixed the bug where daytime/afternoon Doze naps (e.g. `3:08 PM`) were stitched together with late-night sleep (e.g. `12:27 AM`) into a fake overnight report.
  - Added exact bedtime (`SCREEN_NON_INTERACTIVE` at night) → morning wake-up (`SCREEN_INTERACTIVE`, prioritizing `≥ 7:00 AM`) detection via zero-shell `UsageStatsManager.queryEvents()`, ignoring brief `<45s` clock-check glances during the night.
  - Shifted the automatic morning delivery window to `07:00–13:59` local time and enforced `strictNightOnly = true` plus contiguous sleep-session clustering (never gluing disjoint afternoon and night sessions).
  - Updated `BatteryMath.detectOvernightDrain()` with night-window filtering (`preferNightWindow = true`) across the morning report, main app, and Doze widget so daytime naps never skew overnight drain.
- **Widget Picker Previews on OriginOS 7 & All Launchers**: Added both high-resolution transparent `android:previewImage` PNGs and `android:previewLayout` declarations to every widget so you see the real widget design before placing it (instead of a blank icon box).
- **Cleaned `widget_health_desc` Resource Warning**: Marked `widget_health_desc` as `formatted="false"` in both English and Polish `strings.xml`.

### Added
- **Live Widget Customizer (`WidgetConfigActivity`)**: Customize every placed widget individually with a live dark/bright wallpaper preview, **Background Opacity slider (`0%` Glass → `100%` Solid AMOLED)**, **Text Color swatches** (White, Amber, Mint, Sky, Rose, Charcoal), and **Accent & Graph Color swatches** (Amber, Green, Blue, Coral, Violet). Reconfigurable anytime via `reconfigurable|configuration_optional`.
- **New `AritraBatt · Drain Graph` Widget (`4×2`, resizable)**: Renders a smooth discharge curve since last unplugged directly inside the widget, plus **estimated time left**, **Screen-On Time (SoT) so far**, **estimated SoT left**, **drain rate (`%/h`)**, and **time off charger** — zero background polling, zero wakelocks, and full opacity/color customization.

### Verification
- All **116 unit tests passing** (including new `DrainStatsCalculatorTest` and bedtime→wakeup / afternoon-rejection tests in `OvernightReportTest`).
- Signed with the **permanent release signing key** (SHA-256 `8b195d9b…0ea5`) so `v2.10` installs smoothly right over `v2.00`.
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [2.00] - 2026-12-26

### Added
- **Ultra-Low-Drain Material 3 Expressive Home-Screen Widgets** (`RemoteViews`, zero polling, zero wakelocks, zero shell calls):
  - **AritraBatt · Live (`4×1`, resizable)**: Displays battery %, status pill (`Charging` / `On Battery` / `Full`), exact pack power (`W`), signed current (`mA`), true pack voltage (`V` with `2S` scaling), temperature (`°C`), and tap-to-refresh button.
  - **AritraBatt · Health (`2×2`, resizable)**: Shows strict `<15% → 100%` calibrated battery health (or `Calibrating`), cell topology badge (`2S`/`2P`/`1S`), measured capacity vs design, live level %, and temperature.
  - **AritraBatt · Doze (`4×2`, resizable)**: Shows `EnforceDoze ON/OFF` status pill, overnight drain rate (`%/h` & drop), last recorded Doze session mode/duration/drop, and tap-to-inspect wakeups.
  - Refreshes passively via the OS 30-minute widget window (`updatePeriodMillis="1800000"`), existing 15-minute `HistoryWorker` runs, boot/update (`BootReceiver`), and manual refresh button taps — updating only widget types currently placed on the launcher.
- **Flagship Repository Homepage & Landing Page**:
  - Redesigned `README.md` (and synced `README.pl.md`) featuring a custom studio cover banner (`docs/assets/banner.png`), real OriginOS 7 screenshots framed in **iQOO 13** and **vivo X300** flagship mockups (`docs/assets/mockup-*.png`), rendered widget showcase (`docs/assets/widgets-preview.png`), dual-cell `2S` math overview, setup guide, and full open-source credits.
  - Added self-contained AMOLED + amber interactive landing page at `docs/index.html` (GitHub Pages–ready, zero trackers) with tabbed phone mockup switcher.

### Verification
- All **113 unit tests passing** (including new `BatteryWidgetFormatterTest` and bilingual `TranslationsTest`).
- Signed with the **permanent release signing key** (SHA-256 `8b195d9b…0ea5`) so `v2.00` installs smoothly right over `v1.91` with zero uninstall.
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [1.91] - 2026-12-26

### Fixed
- **Crash on Opening `Usage → Doze` Page**: Fixed an immediate `UnknownFormatConversionException` force-close when opening the **Doze** tab with live `batterystats` data. The 3 state summary cards (`Deep Doze`, `Light Doze`, `Awake (Off)`) interpolated a `%` string (e.g. `"83%"`) directly into `.format()`, which Java's formatter interpreted as an invalid `% ` specifier. Replaced with pure-Kotlin, unit-tested `DozeStatsAnalyzer.formatOffSummary()` and audited the entire codebase for similar format-string crashes (hardening `BatteryMath` and `BatteryStatsScaler` as well).
- **`Forensics` & `Doze` Card Layout Polish**: Switched the 4-segment bar legend in `Forensics` to a clean **2×2 grid** so percentages no longer truncate (`Deep 8…`, `Awake …`), tightened summary card typography so `mAh` and durations stay on a single line, added non-breaking `%/h` formatting so units don't split across lines, and ensured the `Doze` header status pill never squeezes the **Refresh** button.

### Verification
- All **111 unit tests passing** (including new `DozeStatsAnalyzer.formatOffSummary()` assertions).
- Signed with the **permanent release signing key** (SHA-256 `8b195d9b…0ea5`) so `v1.91` installs smoothly right over `v1.90` with zero uninstall.
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [1.90] - 2026-12-26

### Fixed
- **Inaccurate Battery Health (`43.9%` / `2,636 mAh` Bug)**: Fixed Real Battery Health being skewed by partial quick top-ups, live single-point counter snapshots, and legacy `×1` dual-cell readings.
  - Battery health is **now strictly calculated only from full-charge sessions started below `15%` and completed to `100%` (`ΔSoC ≥ 85%`)** whose topology multiplier matches the current pack (`×2` on `2S` devices like iQOO 13).
  - Quick top-ups, partial discharge tests, and single-point snapshot readings no longer enter or influence battery health calculations.
  - Shows a clean **Calibrating** status (with **System SoH** still displayed separately) until a qualifying `<15% → 100%` charge is recorded, and clearly badges any legacy/partial saved readings as **Excluded**.
- **Vertical Single-Letter Label Wrapping in `MetricRow`**: Fixed the layout bug where long values (e.g., `OLS Regression (Charge Counter)`, `Device Spec (iQOO 13 (India/Global))`) squeezed left-column labels down to 1 letter per line.

### Added
- **Weekly Full-Charge Calibration Reminder (Zero Extra Wakeups)**: Piggybacks on the existing 15-minute `HistoryWorker` to remind once per week (`08:00–20:59`, separate notification group `aritrabatt_alerts`) to charge from `<15%` to `100%` (`≥85%`) for accurate battery health. Automatically resets when a qualifying full charge finishes, with a toggle in **Settings → Weekly Health Calibration Reminder**.
- **Dedicated `Usage → Doze` Sub-Tab (`DozeDetailScreen` & `DozeStatsAnalyzer`)**: New detailed page inside the **Usage** tab showing since-unplugged data to pinpoint battery-hogging culprits:
  - Proportional bar & summary cards for **Deep Doze**, **Light Doze**, **Awake (Screen-Off)**, and **Screen-On** duration, percentage, and `mAh`.
  - **Apps That Woke Up in Doze** ranked by **Alarms**, **Wakelocks**, **Screen-Off mAh**, or **Doze Resists**, displaying wakeup alarm counts, partial wakelock counts/durations, and top wakelock tag names — tap any app to open **AppControlSheet** directly.
  - **Hardware & Kernel Wakeups** section (top IRQ/modem/alarm wakeup reasons & kernel wakelocks) plus the recorded **Doze Sessions & Event Timeline**.

### Verification
- All **111 unit tests passing** (including new `DozeStatsAnalyzerTest` and updated strict full-charge + weekly reminder tests in `BatteryMathTest`).
- Signed with the **permanent release signing key** (SHA-256 `8b195d9b…0ea5`) so `v1.90` installs smoothly right over `v1.80` with zero uninstall.
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [1.80] - 2026-12-25

### Fixed
- **EnforceDoze Survives Clearing App from Recents**: Fixed the bug where swiping AritraBatt away from Recents stopped Force Deep Doze (`EnforceDoze`).
  - Added `android:stopWithTask="false"` to `EnforceDozeService`, `LiveMonitorService`, `OverlayService`, and `ChargingMonitorService` in `AndroidManifest.xml`.
  - Added zero-polling one-shot recovery (`EnforceDozeKeepAlive` via `AlarmManager.setAndAllowWhileIdle` + `WorkManager` backup + `EnforceDozeRestartReceiver`) triggered on `onTaskRemoved()` and unexpected `onDestroy()` with exponential backoff (`2s → 10s → 30s → 60s`) so a hostile OEM can never cause a battery-draining restart loop.
  - Eliminated false *"EnforceDoze was turned off by phone"* alerts on normal Recents swipes — the alert now fires only if automatic recovery fails or Shizuku access is actually lost.
  - Expanded Shizuku self-exemption (`RUN_IN_BACKGROUND=allow`, `START_FOREGROUND=allow`, plus existing Doze whitelist, `RUN_ANY_IN_BACKGROUND=allow`, `WAKE_LOCK=allow`, standby bucket `active`).
  - Automatically restores motion sensors on service startup if the previous run was SIGKILLed/OOM-killed with `mMotionEnabled=false` while unlocked (inspired by `Drsexo/Frosty`).
- **Active Call Safety**: Skips forcing Deep Doze and Auto-Close when a phone or VoIP call is active (`AudioManager.MODE_IN_CALL` / `MODE_IN_COMMUNICATION`), preventing proximity screen-off from disrupting calls or fighting call wakelocks (inspired by `Drsexo/Frosty`).

### Changed
- **Further Idle & Active Battery Drain Improvements**:
  - **In-Shell `awk` Filtering for `dumpsys power` & `dumpsys deviceidle`** (with automatic fallback): transfers only the `Wake Locks:` section and relevant Doze state/whitelist/timeout lines across Shizuku Binder IPC (~90–95% less IPC payload).
  - **Fewer `dumpsys` Forks on Every Lock/Unlock**: Skips redundant `applyDozeConstants()` on screen-off when already applied, caches `queryManuallyRestrictedPackages()` for 10 minutes, and reuses the single `endState` snapshot on screen-on (cutting screen-on/off Shizuku forks in half).
  - **Smarter Auto-Close Polling**: Slows foreground tracking intervals (`5s → 8s` with UsageStats, `10s → 12s` fallback) and skips `UsageStatsManager.queryEvents()` entirely when grace delay is `Screen Off` (`0s`).
  - **Immediate Quick Doze Transition**: Added standard AOSP `quick_doze_delay_to=0` to `DozeConstantsProfile`.

### Verification
- All **110 unit tests passing** (including new `recoveryDelayMs_backsOffSafelyWithoutTightLoops` and `quick_doze_delay_to` check).
- Signed with the **permanent release signing key** (SHA-256 `8b195d9b…0ea5`) so `v1.80` installs smoothly right over `v1.70` with zero uninstall.
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [1.70] - 2026-12-25

### Changed
- **Removed Persistent `EnforceDoze active` Shade Notification**: `EnforceDoze active` no longer occupies the notification shade or bundles/hides the rich **Live Battery Monitor** telemetry notification (eliminating the `2` stack badge on OriginOS 7).
  - When **Live Running Notification** is enabled, `EnforceDozeService` runs silently inside the same foreground process with zero extra notification, and `LiveMonitorService` uses its own isolated notification group (`aritrabatt_live`).
  - When **Live Running Notification** is disabled, `EnforceDozeService` runs silently as a Doze-exempted service (cancelling any legacy notification `212` immediately on upgrade).
  - Cold-boot / background restarts reuse the live notification ID (`205`) or detach cleanly so `EnforceDoze active` never lingers in the shade.
- **Alert-Only System-Stop Detection (Zero Extra Wakeups)**: Posts a one-shot alert notification (**EnforceDoze was turned off by phone** with a direct **Restore** button) *only* when the OS stops `EnforceDozeService`, clears the app from recents, disables Deep Doze, or revokes Shizuku access—using passive checks inside `onDestroy()`, `onTaskRemoved()`, `onScreenOn()`, and the existing 15-min `HistoryWorker` with a 15-minute cooldown and zero new alarms or polling loops.

### Added
- **Morning Overnight Battery Drain Report (Zero Extra Wakeups)**: Delivers one rich, expandable summary notification every local morning (`05:00–13:59`, once per day) summarizing:
  - Sleep window, total duration, battery `%` drop, calibrated `mAh`, `%/h` drain rate, average `mA`, and rating (`Excellent` / `Good` / `Fair` / `High`).
  - **Deep Doze ON vs Light/Off** duration & percentage breakdown, plus event counts (`forced`, `re-enforced`, `maint.`, `auto-closed`).
  - Average overnight temperature, captured **wakelocks**, and **background apps** that resisted Doze (with graceful fallback to `HistoryDb` estimates on nights without `DozeDb` sessions).
  - Piggybacks purely on screen-on and the existing 15-minute `HistoryWorker`—zero new `AlarmManager` timers or wakeups.
  - Controlled via **Settings → Usage Access & Overnight Drain → Morning Overnight Report** (default ON) with a **Preview Report Now** button.

### Verification
- All **109 unit tests passing** (including new `OvernightReportTest` covering `DozeDb` breakdown, wakelocks/apps, `HistoryDb` fallback, short-session guard, and morning window).
- Signed with the **permanent release signing key** (SHA-256 `8b195d9b…0ea5`) so `v1.70` installs smoothly right over `v1.61` with zero uninstall required.
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [1.61] - 2026-12-25

### Changed
- **Permanent Release Signing Key**: All GitHub Releases and local/Drive debug builds now share a single permanent 4096-bit RSA release keystore (SHA-256 `8b195d9b…0ea5`), verified by an `apksigner` certificate gate in CI. Note: updating from ephemeral-key `v1.60` to `v1.61` is a one-time uninstall; all future updates install smoothly in place.
- **Lower Screen-Off & Screen-On Battery Drain**:
  - **Adaptive Doze Watchdog Backoff (`EnforceDozeService`)**: Screen-off watchdog checks back off from `3m → 10m → 20m → 30m` once Deep Doze is steady (resetting immediately on any drop or `RE_ENFORCE`), cutting overnight Shizuku wakeups by ~10× while keeping Deep Doze protection intact.
  - **Zero-Shell Auto-Close Tracking (`EnforceDozeService` / `DozeController`)**: Prefers in-process `UsageStatsManager.queryEvents()` for foreground app tracking when granted (zero shell forks), runs grep-filtered `dumpsys activity recents` every 15s instead of full dumps every 5s, and falls back to a single combined grep-filtered Shizuku snapshot every 10s when UsageStats is unavailable—cutting screen-on shell forks and IPC traffic by ~80–95%.
  - **Live Monitor Notification Caching (`LiveMonitorService`)**: Caches `NotificationManager`, `BatteryTopologyResult` (5-minute TTL, invalidated on manual refresh), and reusable `Paint`/`Rect` objects for the monochrome `%` status bar icon, and deduplicates `notify()` calls when displayed text/icon values haven't changed.
  - **Idle-at-100% Charging Optimization (`ChargingMonitorService`)**: Releases the `PARTIAL_WAKE_LOCK` and slows polling from `10s → 60s` while plugged in at `100%` (`STATUS_FULL`), caches `NotificationManager`, and deduplicates notification updates.
  - **Overlay & Reader Micro-Optimizations (`OverlayService` / `DeviceReader`)**: Deduplicates `TextView` text/color updates to skip unnecessary layout passes every 2s and reuses a static `IntentFilter` for sticky battery broadcasts.

### Verification
- All **105 unit tests passing** (`DozeParserTest`, `BatteryStatsScalerTest`, `ForensicsEngineTest`, `AppControlCodecTest`, `BatteryTopologyTest`, `BatteryMathTest`, `SysfsReaderTest`, `ShellRunnerTest`, `TranslationsTest`).
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [1.60] - 2026-12-25

### Fixed
- **Persistent Forced Deep Doze (EnforceDoze + Comatose+ patterns)**: Fixed Deep Doze turning off automatically on OriginOS 7 / Android 14–17.
  - Self-exempts AritraBatt from Doze and background restrictions via Shizuku (`dumpsys deviceidle whitelist`, `RUN_ANY_IN_BACKGROUND=allow`, `WAKE_LOCK=allow`, standby bucket `active`), inspired by `burakgon/stop`.
  - Adds Android version-aware `device_idle_constants` / `DeviceConfig` tuning with live `dumpsys deviceidle` verification (`Profile: Tuned ✓`), inspired by `jkmungara/comatose-plus`, and restores OEM defaults cleanly when turned off or when tapping **Exit Doze**.
  - Persists `forcedActive` across `START_STICKY` restarts, steps to `IDLE` up to 4× after `force-idle deep`, and runs a persistent 3-minute screen-off watchdog that logs breaking wakelocks, re-stops restricted/auto-close apps, and re-enforces Deep Doze (`RE_ENFORCE`).
  - Adds **Keep Forced Across Unlock** toggle for keeping `mForceIdle=true` locked across unlocks until **Exit Doze** is tapped.
- **Accurate Dual-Cell (`2S`) & OriginOS 7 `mAh` Calibration**: Added `BatteryStatsScaler` to fix under-reported `mAh` values on dual-cell phones (e.g., iQOO 13 `I2401` reporting `1,637 mAh` for `69–70%` on a `6,000 mAh` pack → calibrated to `~4,170 mAh` consistently across `Forensics`, `Usage`, and `Health` with a transparent calibration note pill). Accurate single-cell HALs remain untouched (`1.0×`).
- **Reconciled Forensics Breakdown**: Clamped overlapping Deep + Light Doze durations and `mAh` to screen-off totals, separated **Light Doze** from **Awake** in a 4-segment bar (`Deep`, `Light`, `Awake`, `Screen`), and aligned Screen-On `%/h` with `batterystats` reported screen-on percentage.
- **Dual-Cell Topology Edge Case**: Tightened the ambiguous `0.58–0.72` counter ratio range on known `2S` devices so packs like the iQOO 13 don't falsely fall back to `×1`.
- **UI Polish**: Fixed the truncated `"Force Deep"` button label in Settings (`Force Now`) and color-coded `RE_ENFORCE` / `KEEP_FORCED` events in the Doze event timeline.

### Verification
- All **104 unit tests passing** (`BatteryStatsScalerTest`, `DozeParserTest`, `ForensicsEngineTest`, `AppControlCodecTest`, `BatteryTopologyTest`, `BatteryMathTest`, `SysfsReaderTest`, `ShellRunnerTest`, `TranslationsTest`).
- Zero `INTERNET` permission — 100% on-device telemetry and math.

## [1.5.0] - 2026-12-23

### Added
- Renamed project to **AritraBatt**, updated release workflow for automated signed/debug-fallback APK publishing with SHA-256 checksums and Sigstore build provenance attestation.

## [1.4.6] - 2026-12-23

### Added
- Immediate Deep Doze enforcement, **Block Restricted Apps on Screen Off** (batch `am set-standby-bucket restricted`, Doze whitelist removal, `WAKE_LOCK ignore`, `am force-stop`), and `BootReceiver` recovery after reboot.

## [1.4.5] - 2026-12-22

### Added
- Dual-cell `2S`/`2P`/`1S` topology detector (iQOO 13 / OriginOS 7 support) & OLS/trapezoidal battery math.
- Material 3 Expressive 5-tab UI (`Health`, `Charging`, `Usage`, `Info`, `Settings`) + `Forensics` Deep Sleep ON/OFF breakdown.
- Per-app control sheet with UID-level `WAKE_LOCK` & `RUN_ANY_IN_BACKGROUND` enforcement, inline feedback banner, and `FlowRow` standby buckets.
- Customizable live running notification with cached monochrome battery `%` status bar icon.
- `EnforceDoze` automation, `Auto-Close` on Leave/Recents via Shizuku, and full Doze session/event SQLite logging.
- Export to CSV (#29). "Export CSV" buttons on History, Charging, and Diagnosis/Forensics.

## [1.4.2] - 2026-12-15

### Added
- App icon: a shield with a lightning bolt (the app guards the battery against what drains it), adaptive, with a monochrome layer for themed icons (Android 13+). Before, the app used a system bitmap.
- F-Droid metadata: icon and five screenshots in `fastlane/metadata/android/en-US/images`.

### Changed
- The release APK no longer contains the dependency info block, which only Google can read. F-Droid flags that block.

## [1.4.1] - 2026-12-15

### Added
- Diagnosis: new "Weak cellular signal" finding when the signal was weak at least 20% of the time on battery (high severity from 40%), or when the phone searched for a network at least 5% of the time (high from 15%). It explains why a weak signal drains the battery. With two active SIM cards it suggests turning off the one you don't need at the moment. It also suggests Wi-Fi calling plus airplane mode with Wi-Fi where the signal is weak but Wi-Fi is good, and has buttons for mobile network and airplane mode settings. The SIM count comes from the SIM state, so no new permission is needed. Phones without the RSRP breakdown (AOSP, Pixel) are read from "Phone signal levels" and "Signal scanning time".
- The gestures shortcut (flashlight with the screen off, sensor wakeups, Actions screen) is no longer OnePlus/OPPO only. The app checks the phone for a gestures screen it can really open: OnePlus/OPPO/realme screen-off gestures, Moto Actions on Motorola, Settings → Gestures on Pixel and other AOSP-based phones. Where none opens, the flashlight finding names the menu path for that brand instead (Samsung: Advanced features → Motions and gestures; Motorola: Moto app → Gestures; Pixel; Xiaomi; or a hint to search Settings for "gestures").
- No computer needed for setup: with Shizuku running (it can be started through Wireless debugging), the "Missing permissions" banner has a "Grant via Shizuku" button that runs the same commands as `setup_permissions.sh`. The permissions stay after Shizuku is stopped. If the phone still rejects some of them, the message names which ones and points to "Disable permission monitoring" on OnePlus / OPPO / realme.
- Without the `DUMP` permission, Diagnosis and the other `dumpsys` reads fall back to Shizuku when it is running with access, so they work on phones where ADB was never used (e.g. Samsung). After Shizuku access is allowed, a diagnosis that failed on missing permissions runs again by itself.
- Release workflow: APKs in Releases are built by GitHub Actions from a version tag, with a SHA-256 checksum and a build provenance attestation (`gh attestation verify`).
- README: FAQ (differences from the system screen and other apps, the app's own battery use, safety, capacity estimate, platforms) and install notes (which file to download, "problem parsing the package", Play Protect).

### Changed
- Bottom bar: own 24 dp vector icons instead of the system bitmaps, which came in different sizes (the Charging icon was tiny and its label sat higher than the others, and the selection indicator on Live went past the screen edge).
- Actions screen: screen timeout options are one row of equal buttons (30 s to 10 min) with the current value highlighted. The settings shortcuts (Gestures, Display / AOD, Wi-Fi) are one even row. In the app list, name and mAh share a line, the stats fit on one line (alarms only when there are any), the buttons line up with the text, and the entries are separated by dividers.

## [1.4.0] - 2026-12-15

### Added
- Diagnosis is now a "Repair plan". At the top: screen-off drain now and the estimate after the steps, progress ("Done: 2 of 6") and an "Apply settings" button that applies the reversible setting changes from the plan in one go, after confirmation (restricting apps is left to each step). Below it, numbered steps sorted by severity and estimated gain in %/h, each with its buttons. A step is marked done from the phone's real state (setting value, app restricted in background); steps that only open a settings screen can be marked done by hand. Findings without an action are under "Other findings", the tiles and raw data under "Detailed data".
- Repair plan: after the next full charge, the plan compares screen-off drain with the previous charge cycle ("Previous charge cycle: 4.5%/h → now 2.1%/h"). The cycle is recognized by the stats reset time in batterystats; hand-made marks are cleared when a new cycle starts.
- Diagnosis: the "Screen off" finding now names the three biggest causes (apps and the flashlight) with their share in %/h, estimates the drain without them, and has a "Restrict <app>" button for each. When apps explain only part of the drain, it points to the modem, Wi-Fi and wakeup findings.
- Diagnosis: new per-app findings for GPS used with the screen off (opens the app's permissions to set location to "only while using") and for mobile data with the screen off (opens the app's background data screen, plus "Restrict in background").
- Diagnosis: kernel wakelocks and wakeup reasons are grouped by hardware source (modem, Wi-Fi, Bluetooth, sensors, app alarms). Each group that wakes the phone often gets a finding with a step-by-step plan and buttons: mobile network settings, Wi-Fi or Bluetooth settings, Bluetooth scanning off, screen-off gestures and display settings, or "Restrict" for the apps with the most alarms.

### Changed
- Live screen: while plugged in, the current chart is titled "Charging current" instead of "Current draw".
- Without Shizuku, "Restrict in background" and "Stop" now open the app's own battery screen (Restricted / Don't allow and Force stop in one place) instead of the general App info page. Phones without that screen still get App info.
- Apps that already have background work restricted show "Restricted in background" instead of the button, on the Actions and Diagnosis screens. The state is read with the existing DUMP permission (`dumpsys appops`), so no new permission or Shizuku is needed, and it refreshes when you come back from Settings.
- The current home screen app (e.g. Moto App Launcher) no longer gets "Restrict in background" or "Stop", so the launcher cannot be stopped or restricted by accident. The same applies to the enabled keyboards (e.g. Gboard), since a stopped keyboard leaves you unable to type. On the Diagnosis screen "Stop" now follows the same exclusions as "Restrict" (system core, Google services, the launcher).
- Apps that are currently stopped (after "Stop" here or Force stop in Settings) are hidden from the Actions list until they run again. The list refreshes right after "Stop" and when you come back from Settings.
- Chrome (`com.android.chrome`) can now get "Restrict in background" and "Stop". Its package name starts with `com.android`, so it was treated like a part of the system and never offered them.
- A vendor package name (e.g. `com.oneplus`, `com.coloros`, `com.oplus`) now protects an app only when it is a system app. Apps from these vendors installed from a store, such as OnePlus Notes, Recorder or ColorOS Translate, can get "Restrict in background" and "Stop" like any other app.
- The default SMS app and the default phone app no longer get "Restrict in background" or "Stop", so messages and calls keep arriving. The same applies to apps with an enabled accessibility service (e.g. a call recorder) and to companion apps of paired devices (a watch or band app, Android Auto), read from `dumpsys companiondevice` with the existing DUMP permission.

### Fixed
- Live screen: while charging, the current chart was a flat line at 0, because charging current is negative and the chart started at 0. The chart now includes negative values.
- Charging monitor: after pressing "Stop", auto-start came back only with the next history sample (15 minutes or more, much later in Doze), so unplugging and plugging in again soon after did not start the monitor. The same happened after the system blocked a start in the background. Auto-start is now re-armed as soon as the charger is unplugged.
- The "Wi-Fi scanning" switch on the Actions screen and the scanning finding read a setting that Android 11+ no longer keeps up to date, so the switch could show the wrong state and not move after being changed. The state now comes from the Wi-Fi service.
- After opening the app from a notification, rotating the phone switched back to the notification's tab.
- "Undo" for a setting that had no value before wrote 0 instead of restoring the system default.
- The "Screen-off gestures" button, and the same action on the flashlight finding, opened the main Settings on phones other than OnePlus/OPPO. They are now shown only on phones that have this screen.
- On phones that report the battery current in µA, small currents (below 20 mA, e.g. at 100% or in deep sleep) were read as mA, so 8 mA showed as 8000 mA on the Live screen, in the overlay, in History and in the charging monitor. The app now learns the unit from the readings and remembers it.
- The direction of the current was taken from the battery status, so while plugged in (also at "Full") a phone using more than the charger gives was still shown as charging. The app now learns the sign convention of the phone (on battery, and confirmed once while charging) and shows the real direction; the Live screen labels it "Draw" in that case. Phones that always report a positive value keep the old behaviour.
- Charging monitor: stopping it ("Stop" or unplugging) while it was taking a sample could still save that sample under no session (it stayed in the database forever) and bring back the removed monitor notification. Saving a sample and ending the session no longer overlap, and the session is ended only once.
- Shizuku commands could hang forever when a command wrote more than ~64 KB to stderr, because stdout was read to the end before stderr. Both are now read at the same time, and the command's input is closed so it cannot wait for it.
- The Actions screen asked the system for the home screen app and the enabled keyboards for every app on every redraw. They are now read once per analysis, and the Actions and Diagnosis screens use that result.
- Every wakelock finding said "Audio/music playback is a normal reason", also for wakelocks that have nothing to do with audio (e.g. a background job of an ad library). The sentence is now shown only for audio wakelocks (AudioMix, AudioOffload and similar).
- Motorola "Battery care" (`com.motorola.batterycare`) was offered "Restrict in background" when it set many wakeup alarms. It is a system app that handles charging protection, so it is now protected like other system apps.
- OnePlus/OPPO system services outside the protected vendor prefixes (AON service `com.aiunit.aon`, WAPI certificates, carrier notifications `com.cota`, FIDO) could get "Restrict in background". They are now protected like other system apps.

## [1.3.2] - 2026-12-09

### Fixed
- Diagnosis failed with "getPackagesForUid … requires INTERACT_ACROSS_USERS" when Private Space (or another profile) was set up, e.g. on Pixel with Android 15+ (#13). Apps from another profile are now marked "(other profile)" instead of "(clone)" and are not offered for background restriction, because the commands act on the main profile.

### Added
- `setup_permissions.sh` optionally grants `INTERACT_ACROSS_USERS`, so apps in Private Space or a work profile show their names instead of UID numbers.

## [1.3.1] - 2026-12-08

### Fixed
- The floating overlay could disappear off screen: a position saved in landscape, or after dragging past the right edge, left the bubble outside the screen in portrait while its notification stayed on. The bubble now always stays fully on screen, also after rotating the phone; an existing wrong position is corrected on the next start.

### Changed
- The Live and Charging screens refresh only while the app is visible. Before, they kept reading the battery, CPU and charging state every few seconds in the background and with the screen off.
- The APK is much smaller (about 2.6 MB instead of 21.7 MB): the release build is now minified and unused resources are removed.

## [1.3.0] - 2026-12-04

### Added
- **Floating overlay** on the Live screen. Shows current (mA), power (W) and temperature (°C) over other apps; level (%) and voltage (V) can be turned on too. Green while charging, orange on battery. Close it with ✕ (long-press the bubble), from its notification or with the switch.
- **App search in Diagnosis.** Find any app by name or package name, not only the top 25 by battery use.
- **App details in Diagnosis.** Tap an app to see battery use on battery, screen on, screen off and while charging; what used power with the screen off; time in foreground, foreground service, background and cached; CPU time; wakeup alarms; data downloaded over Wi-Fi and mobile; its wakelocks. With **Restrict background** and **Stop** buttons.
- `setup_permissions.sh` also grants `SYSTEM_ALERT_WINDOW` for the overlay (optional; the app can ask for it itself).

## [1.2.0] - 2026-12-02

### Added
- History keeps 30 days of samples (was 14), with a new "30 days" range.
- Battery level and temperature charts use a real time axis; gaps in the data show as gaps in the line.
- Per-day summary: battery used, screen-off drain rate, screen-on time, number of charges and max temperature.

### Fixed
- Empty "Top processes" section on the Live screen ([#4](https://github.com/FoxSoftware-code/BatteryWatch/issues/4)). The live list needs Shizuku; without it the section shows apps by battery use since the last charge.

### Changed
- Clearer names for system components (e.g. "Media codecs" instead of "UID 1046"); apps that share a name are told apart.

## [1.1.0] - 2026-11-25

### Added
- English interface. The app follows the system language: English by default, Polish on Polish phones.
- Per-app language on Android 13+.
- `TranslationsTest` checks that every language has the same strings and format arguments.

### Changed
- Dates and times use the locale's format.

## [1.0.0] - 2026-11-25

First public release.

### Added
- **Live**: current draw (mA/W), temperature, drain rate, top CPU processes.
- **Charging**: monitoring while plugged in, charge rate, time to 80%/100%, estimated capacity, overheating and throttling detection, 30-day history, alerts.
- **Diagnosis**: `batterystats` analysis with findings sorted by severity and one-tap fixes.
- **History**: screen-on vs screen-off drain, sampled every 15 minutes.
- **Actions**: brightness, timeout, background scanning, restricting apps. Every change can be undone.

[1.4.2]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.4.1...v1.4.2
[1.4.1]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.4.0...v1.4.1
[1.4.0]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.3.2...v1.4.0
[1.3.2]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.3.1...v1.3.2
[1.3.1]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.3.0...v1.3.1
[1.3.0]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.2.0...v1.3.0
[1.2.0]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/FoxSoftware-code/BatteryWatch/releases/tag/v1.0.0
