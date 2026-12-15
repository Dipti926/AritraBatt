# BatteryWatch (Strażnik Baterii)

🇬🇧 English · 🇵🇱 [Polski](README.pl.md)

[![CI](../../actions/workflows/ci.yml/badge.svg)](../../actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/FoxSoftware-code/BatteryWatch)](../../releases/latest)
![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

An Android app that shows **what is really draining your battery** and helps you fix it.
It reads the same data the system uses (`dumpsys batterystats`, `dumpsys cpuinfo`),
turns it into a readable diagnosis and suggests concrete fixes. Every fix can be undone.

> **No internet permission.** All measurements and history stay on your phone. No ads, no trackers.

> The interface is available in **English** and **Polish** and follows the system language.
> On Android 13+ you can also pick it per app: Settings → Apps → BatteryWatch → Language.

## Screenshots

<table>
<tr><th align="center">Live</th><th align="center">Charging</th><th align="center">Diagnosis</th><th align="center">History</th><th align="center">Actions</th></tr>
<tr><td><img src="docs/screenshots/live.png" width="160" alt="Live"></td><td><img src="docs/screenshots/charging.png" width="160" alt="Charging"></td><td><img src="docs/screenshots/diagnosis.png" width="160" alt="Diagnosis"></td><td><img src="docs/screenshots/history.png" width="160" alt="History"></td><td><img src="docs/screenshots/actions.png" width="160" alt="Actions"></td></tr>
</table>

## Features

| Screen | What it shows |
|---|---|
| **Live** | Charge level, current draw (mA / W), temperature, drain rate in %/h and the processes using the most CPU (live list needs Shizuku; without it, apps by battery use since the last charge). Refreshes only while the screen is open. Optional **floating overlay** shows the current mA, W and °C over other apps (green while charging, orange on battery); turn it off with ✕ (long-press the bubble), the notification or the switch. |
| **Charging** | A monitor that runs only while plugged in and starts automatically when you connect a charger. Every 10 s it records level, current, voltage, power, temperature and screen state. For each session it computes the rate in %/h, time to 80% and 100%, mAh added and estimated battery capacity, peak and average power, and time above 40 °C. It detects thermal throttling and charging pauses. Includes charts, 30-day history and alerts for charge thresholds (80/85/90/100%) and overheating. |
| **Diagnosis** | A repair plan built from `batterystats` since the last full charge: numbered steps with the estimated gain in %/h and one-tap fixes, the biggest causes of screen-off drain, hardware wakeup sources (modem, Wi-Fi, Bluetooth, sensors, alarms) and a before/after comparison with the previous charge cycle. Detailed data (apps, wakelocks, wakeups, network) is below the plan. |
| **History** | A sample every 15 minutes (WorkManager, no permanent background service), kept for 30 days. Separate drain rates for screen off and screen on, time-based charts of level and temperature, and a per-day summary: battery used, screen-on time, charges and max temperature. |
| **Actions** | Auto-brightness, screen timeout, background Wi-Fi/Bluetooth scanning, shortcuts to gestures and AOD, and restricting apps in the background. Every change asks for confirmation and is logged, so you can undo it. |

## Requirements

- Android 12 (API 31) or newer. Developed and tested on a **OnePlus CPH2609 running Android 16**. On other phones some data may be missing or formatted differently. Please [report it](../../issues).
- A computer with [ADB](https://developer.android.com/tools/adb), and USB or wireless debugging enabled on the phone.
- Optional: [Shizuku](https://shizuku.rikka.app/) for actions that need shell privileges.

## Installation

### Download

Get the signed APK from [**Releases**](../../releases/latest), install it, then grant the permissions (see below).

> Download the **`.apk`** file from *Assets*, not "Source code (zip)"; the source archive can't be installed.
> **"There was a problem parsing the package"** usually means Android older than 12 or an incomplete download.
> The **Play Protect** warning appears for every app installed outside the Play Store; it is not a detected threat.

From version 1.4.1 on, Release APKs are built by GitHub Actions from a tagged commit and come with a SHA-256 checksum and a
[build provenance attestation](../../attestations). You can check that a file was built from this repository:

```bash
gh attestation verify BatteryWatch-*.apk --repo FoxSoftware-code/BatteryWatch
```

### Build from source

```bash
# JDK 17+ (e.g. the one bundled with Android Studio) and the Android SDK
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Grant permissions

```bash
./setup_permissions.sh
```

Battery data on Android is protected by system permissions that a normal app cannot request.
[`setup_permissions.sh`](setup_permissions.sh) grants them once over ADB:

| Permission | Why |
|---|---|
| `DUMP`, `BATTERY_STATS`, `PACKAGE_USAGE_STATS` | read `dumpsys batterystats` and `cpuinfo` |
| `WRITE_SECURE_SETTINGS`, `WRITE_SETTINGS` | actions: brightness, screen timeout, Wi-Fi/BT scanning |
| `POST_NOTIFICATIONS` | charging monitor notifications |
| `INTERACT_ACROSS_USERS` | names of apps in Private Space or a work profile (optional; without it they show as UID numbers) |
| `SYSTEM_ALERT_WINDOW` | floating overlay (optional; the app can also ask for it) |
| battery optimization exemption | start the charging monitor from the background when a charger is connected |

The permissions survive reboots. You only need to grant them again after uninstalling the app.

> **OnePlus / OPPO / realme:** before running the script, enable
> **"Disable permission monitoring"** in Developer options. Without it the system rejects the ADB commands.
> You can turn the switch back off afterwards.

#### Without a computer: Shizuku

[Shizuku](https://shizuku.rikka.app/) can be started on the phone itself through **Wireless debugging**
(Developer options), no computer needed. Allow BatteryWatch access in Shizuku, then tap **"Grant via Shizuku"** on the
"Missing permissions" banner: the app runs the same commands as `setup_permissions.sh` through Shizuku. The permissions
stay after Shizuku is stopped and after a reboot. Even before that, while Shizuku is running, Diagnosis reads
`dumpsys batterystats` through it, so it works without the `DUMP` permission. The OnePlus / OPPO / realme note
above applies here as well.

### Shizuku (optional)

When [Shizuku](https://shizuku.rikka.app/) is running, **"Restrict in background"** and **"Force stop"** run directly
(`appops RUN_ANY_IN_BACKGROUND`, `standby-bucket restricted`, `am force-stop`). Without Shizuku the app
opens that app's settings page and you make the change yourself.

Shizuku also enables the live **Top processes** list on the Live screen. Android doesn't let regular apps read
`dumpsys cpuinfo`, even with the `DUMP` permission, so without Shizuku that section shows apps by battery use
since the last charge instead.

## Project structure

```
app/src/main/java/pl/foxsoftware/batterywatch/
├── data/       device readers, dumpsys parsers, history and charging session databases
├── domain/     diagnosis rules (FindingsEngine), charging analysis, applying and undoing actions
├── charging/   charging monitor service and its automatic start
└── ui/         Jetpack Compose screens and the ViewModel
```

## Tests

```bash
./gradlew testDebugUnitTest
```

The parser and diagnosis rules are tested against a real, **anonymized** `batterystats` dump
from a OnePlus CPH2609 ([`app/src/test/resources`](app/src/test/resources)). Email addresses and
third-party app names were replaced with `example.com` and `com.example.appNN`.

To add a dump from your own phone (`adb shell dumpsys batterystats > dump.txt`), remove email
addresses and the list of installed apps before sharing it.

## Contributing

Contributions are welcome, especially:

- **Testing on other phones** (Samsung, Pixel, Xiaomi…) and reporting what's missing
- **Translations** into other languages: copy [`res/values/strings.xml`](app/src/main/res/values/strings.xml) to `res/values-xx/` and add the language to [`locales_config.xml`](app/src/main/res/xml/locales_config.xml). `TranslationsTest` checks that every language has the same keys and format arguments
- New diagnosis rules in [`FindingsEngine`](app/src/main/java/pl/foxsoftware/batterywatch/domain/FindingsEngine.kt)

Look for issues labeled [`good first issue`](../../issues?q=is%3Aopen+label%3A%22good+first+issue%22),
or ask in [Discussions](../../discussions). When reporting a bug, include your phone model, Android
version and what doesn't show up. Don't paste a full `batterystats` dump, because it contains personal data.

## FAQ

**How is this different from Settings → Battery, AccuBattery or Battery Guru?**
The built-in screen and most apps show a percentage per app or estimate battery health. BatteryWatch reads the full
`dumpsys batterystats` and shows *causes*: who holds wakelocks and wakes the phone with the screen off, what runs in the
background, how much the cellular radio, flashlight or GPS use. Most findings come with a ready, reversible action.
No ads, no paywall, no internet.

**How much battery does the app itself use?**
Very little: live data refreshes only while the screen is open, history is one sample every 15 min (WorkManager, no
permanent service), the charging monitor runs only while plugged in, and the optional floating overlay refreshes only while the screen is on.
On the author's phone it is about 0.5% of total
drain. You can also install it, review the diagnosis, apply fixes and uninstall it.

**Is it safe? The ADB permissions are powerful.**
They are, which is why the code is open and the app has **no `INTERNET` permission**, so it can't send anything.
System data is read with `dumpsys` (`batterystats`, `appops`, `companiondevice`) only while the app is open; the
15-minute history sample doesn't call it. Changes (`appops`, `am set-standby-bucket`, `am force-stop`, settings) run
only after you tap and confirm. With Shizuku, commands run as the shell user, which does have network access, so
there the guarantee is the code itself: a fixed list of commands, no arbitrary input.
Release APKs can be verified (see [Download](#download)). An AI code review helps but proves nothing: a model can be
manipulated by text inside the repository itself.

**Nothing shows up on my Samsung / Pixel / Xiaomi.**
Usually the permissions are missing: run `setup_permissions.sh` (see [Grant permissions](#grant-permissions)), or,
without a computer, start Shizuku and tap "Grant via Shizuku" (see [Without a computer](#without-a-computer-shizuku)). The app was
mostly tested on OnePlus; if something is still missing after granting them, [report it](../../issues) with your model and Android version.

**How does it detect, say, a flashlight turned on in a pocket?**
`batterystats` counts flashlight time with the screen off. Above a threshold, Diagnosis shows a "flashlight with screen
off" finding (high severity above 20 min) naming the app that turned it on, and on OnePlus/OPPO links to the screen-off
gestures that can trigger it.

**Is the capacity in mAh an exact measurement?**
No, it's an estimate from the charge counter, not a model of the cell chemistry. The diagnosis doesn't need exact mAh:
wakelocks, wakeups and run times are event counters. Ideas for a better capacity estimate are welcome as an issue or PR.

**Will it be on Google Play / F-Droid / iOS?**
F-Droid is in progress. Google Play: the app relies on permissions granted over ADB, which the Store can't grant, so
most of it wouldn't work from there anyway. iOS doesn't give apps this kind of data, so there won't be an iPhone version.

## Security

- The app doesn't connect to the internet and doesn't send any data.
- Every settings change asks for confirmation and stores the previous value, so you can undo it from the app.
- The ADB permissions are powerful (`WRITE_SECURE_SETTINGS`, `DUMP`). Only install APKs built from this source, or Release APKs (1.4.1+) verified with `gh attestation verify`.

## License

[MIT](LICENSE)
