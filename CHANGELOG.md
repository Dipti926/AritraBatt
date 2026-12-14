# Changelog

All notable changes to BatteryWatch (Strażnik Baterii) are listed here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Changed
- Without Shizuku, "Restrict in background" and "Stop" now open the app's own battery screen (Restricted / Don't allow and Force stop in one place) instead of the general App info page. Phones without that screen still get App info.
- Apps that already have background work restricted show "Restricted in background" instead of the button, on the Actions and Diagnosis screens. The state is read with the existing DUMP permission (`dumpsys appops`), so no new permission or Shizuku is needed, and it refreshes when you come back from Settings.
- The current home screen app (e.g. Moto App Launcher) no longer gets "Restrict in background" or "Stop", so the launcher cannot be stopped or restricted by accident. The same applies to the enabled keyboards (e.g. Gboard), since a stopped keyboard leaves you unable to type. On the Diagnosis screen "Stop" now follows the same exclusions as "Restrict" (system core, Google services, the launcher).
- Apps that are currently stopped (after "Stop" here or Force stop in Settings) are hidden from the Actions list until they run again. The list refreshes right after "Stop" and when you come back from Settings.
- Chrome (`com.android.chrome`) can now get "Restrict in background" and "Stop". Its package name starts with `com.android`, so it was treated like a part of the system and never offered them.
- A vendor package name (e.g. `com.oneplus`, `com.coloros`, `com.oplus`) now protects an app only when it is a system app. Apps from these vendors installed from a store, such as OnePlus Notes, Recorder or ColorOS Translate, can get "Restrict in background" and "Stop" like any other app.
- The default SMS app and the default phone app no longer get "Restrict in background" or "Stop", so messages and calls keep arriving. The same applies to apps with an enabled accessibility service (e.g. a call recorder) and to companion apps of paired devices (a watch or band app, Android Auto), read from `dumpsys companiondevice` with the existing DUMP permission.

### Fixed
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

[1.3.2]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.3.1...v1.3.2
[1.3.1]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.3.0...v1.3.1
[1.3.0]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.2.0...v1.3.0
[1.2.0]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/FoxSoftware-code/BatteryWatch/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/FoxSoftware-code/BatteryWatch/releases/tag/v1.0.0
