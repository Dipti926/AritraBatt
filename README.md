<div align="center">
  <img src="docs/assets/banner.png" alt="AritraBatt — Dual-Cell 2S Telemetry & True Deep Doze Control on iQOO 13 and vivo X300" width="100%" />

  <br />

  <h1>AritraBatt</h1>
  <p><strong>Mathematically exact Android battery telemetry, dual-cell <code>2S</code> silicon-carbon calibration, energy forensics, and Recents-proof Deep Doze control — with zero <code>INTERNET</code> permission.</strong></p>

  <p>
    <a href="https://github.com/Dipti926/AritraBatt/releases/latest"><img src="https://img.shields.io/github/v/release/Dipti926/AritraBatt?style=flat-square&color=FF9F0A&label=Release" alt="Latest release" /></a>
    <a href="https://github.com/Dipti926/AritraBatt/actions/workflows/ci.yml"><img src="https://github.com/Dipti926/AritraBatt/actions/workflows/ci.yml/badge.svg?style=flat-square" alt="CI status" /></a>
    <img src="https://img.shields.io/badge/Android-15–17%20(API%2035%2B)-30D158?style=flat-square&logo=android&logoColor=white" alt="Android 15–17" />
    <img src="https://img.shields.io/badge/Kotlin-Material%203%20Expressive-4DA3FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin Material 3 Expressive" />
    <img src="https://img.shields.io/badge/Network-Zero%20INTERNET-18181C?style=flat-square" alt="Zero internet permission" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="MIT License" /></a>
  </p>

  <p>
    <a href="https://github.com/Dipti926/AritraBatt/releases/latest"><strong>⬇ Download Latest APK</strong></a>
    &nbsp;·&nbsp;
    <a href="https://dipti926.github.io/AritraBatt/"><strong>🌐 Landing Page</strong></a>
    &nbsp;·&nbsp;
    <a href="#screenshots"><strong>📱 Screenshots</strong></a>
    &nbsp;·&nbsp;
    <a href="#widgets"><strong>🧩 Widgets</strong></a>
    &nbsp;·&nbsp;
    <a href="#quick-setup"><strong>⚡ Setup</strong></a>
    &nbsp;·&nbsp;
    <a href="README.pl.md"><strong>🇵🇱 Polski</strong></a>
  </p>
</div>

---

> **100% On-Device Privacy.** AritraBatt does **not** declare the `INTERNET` permission. No analytics, no ads, no cloud sync, no trackers. Release APKs are permanently signed (SHA-256 `8b195d9b…0ea5`) with provenance attestations so every update installs smoothly over the previous version with zero uninstall.

---

## Why AritraBatt?

Most battery monitor apps treat modern flagship phones like single-cell (`1S`) devices — halving capacities, miscalculating watts, letting partial 5-minute top-ups wreck battery health estimates, and burning idle battery with aggressive polling.

**AritraBatt** is engineered specifically for modern Android 15–17 flagships (tuned and tested daily on the **iQOO 13** / OriginOS 7 with a **6,000 mAh dual-cell series `2S` silicon-carbon** pack, and compatible with **vivo X300** and other `1S`/`2S`/`2P` Android phones).

### Core Highlights

| Pillar | What AritraBatt Does |
|---|---|
| **Dual-Cell `2S` / `2P` Math** | Automatically detects series dual-cell packs (e.g. iQOO 13: `2 × 3,000 mAh`, `7.74 V` nominal) via hardware database, `dumpsys battery`, and sysfs signals. Applies exact conservation-of-energy pack power ($P = V_{\text{pack}} \times I_{\text{series}}$) and `×2` charge-counter scaling without double-counting. |
| **Strict `<15% → 100%` Health** | Real Battery Health uses **only** full-charge calibration sessions started below `15%` and completed to `100%` (`ΔSoC ≥ 85%`) with matching cell topology. Quick top-ups and single-point snapshots **never** skew your health estimate. Includes a zero-wakeup **weekly calibration reminder**. |
| **Energy Forensics (`Doze ON vs OFF`)** | Breaks down screen-off consumption between **Deep Doze**, **Light Doze**, and **Awake (Screen-Off)** with `mAh`, `%/h`, duration, and `2S ×2` scaling transparency. Export full session history to CSV anytime. |
| **Doze & Wakeup Culprits** | Dedicated **Usage → Doze** screen showing Deep Doze efficiency since unplugged, total wakeup alarms, partial wakelocks, resisting apps ranked by alarms/wakelocks/mAh, and kernel/hardware IRQ sources. Tap any app to restrict, force-stop, or revoke wakelocks directly via **AppControlSheet**. |
| **Recents-Proof `EnforceDoze`** | Forces Deep Doze on screen-off via Shizuku with **Comatose+** `device_idle_constants` / `DeviceConfig` overrides, motion-sensor suspension, active-call safety, auto-close on leave/recents, and zero-polling recovery (`stopWithTask="false"` + `AlarmManager.setAndAllowWhileIdle` backoff). **Zero shade clutter** — alerts only if the OS actually stops protection or revokes Shizuku. |
| **Live Status Bar % & Morning Report** | Customizable ongoing notification showing live **battery % icon** directly in the status bar, drain rate, current, pack voltage, temperature, and estimated time remaining. Plus a zero-extra-wakeup **morning overnight drain report** summarizing Deep Doze %, wakelocks, and resisting apps. |
| **Minimal Battery Footprint** | Adaptive Doze watchdog backoff (`3m → 30m`), zero-shell `UsageStatsManager` checks, cached 15-min `HistoryWorker` sampling, idle-at-100% charging monitor backoff, and **passive home-screen widgets** with zero polling or wakelocks. |

---

<h2 id="screenshots">📱 Flagship Mockup Showcase</h2>

<p align="center">Real, unedited AritraBatt captures running on OriginOS 7 (Android 17), framed in <strong>iQOO 13</strong> and <strong>vivo X300</strong> studio mockups.</p>

<table align="center">
  <tr>
    <th align="center">Real Battery Health<br /><sub>iQOO 13 · 2S Scaling</sub></th>
    <th align="center">Charging & Live Drain<br /><sub>vivo X300 · Pack Power</sub></th>
    <th align="center">Charge History & Curves<br /><sub>iQOO 13 · CSV Export</sub></th>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/mockup-health.png" width="230" alt="Real Battery Health screen on iQOO 13" /></td>
    <td align="center"><img src="docs/assets/mockup-charging.png" width="230" alt="Charging and Live Drain screen on vivo X300" /></td>
    <td align="center"><img src="docs/assets/mockup-history.png" width="230" alt="Charge History and Power Curves on iQOO 13" /></td>
  </tr>
  <tr>
    <th align="center">Energy Forensics<br /><sub>vivo X300 · Doze ON vs OFF</sub></th>
    <th align="center">Doze & Wakeups<br /><sub>iQOO 13 · 100% Deep Doze</sub></th>
    <th align="center">EnforceDoze Controls<br /><sub>vivo X300 · Comatose+</sub></th>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/mockup-forensics.png" width="230" alt="Energy Forensics screen on vivo X300" /></td>
    <td align="center"><img src="docs/assets/mockup-doze.png" width="230" alt="Doze and Wakeups screen on iQOO 13" /></td>
    <td align="center"><img src="docs/assets/mockup-settings.png" width="230" alt="EnforceDoze settings on vivo X300" /></td>
  </tr>
</table>

---

<h2 id="widgets">🧩 Material 3 Expressive Widgets (v2.00)</h2>

<p align="center">
  <img src="docs/assets/widgets-preview.png" alt="AritraBatt v2.00 Material 3 Expressive Home-Screen Widgets" width="100%" />
</p>

Three resizable, AMOLED-dark home-screen widgets built with pure Android `RemoteViews` — **zero background services, zero wakelocks, zero shell calls, and zero polling overhead**:

| Widget | Size | Data Shown | Refresh Strategy |
|---|---|---|---|
| **AritraBatt · Live** | `4 × 1` | Battery %, status pill (`Charging` / `On Battery`), pack power (`W`), signed current (`mA`), true pack voltage (`V`), temperature (`°C`), manual refresh button | Passive 30-min OS schedule + piggybacks on 15-min `HistoryWorker` + tap refresh |
| **AritraBatt · Health** | `2 × 2` | Strict `<15% → 100%` calibrated health (`%` or `Calibrating`), cell topology badge (`2S` / `2P` / `1S`), measured capacity vs design, current level & temp | Passive 30-min OS schedule + `HistoryWorker` + boot/update |
| **AritraBatt · Doze** | `4 × 2` | `EnforceDoze ON/OFF` pill, overnight drain rate (`%/h` & sleep drop), last recorded Doze session mode/duration/drop, tap-to-inspect wakeups | Passive 30-min OS schedule + `HistoryWorker` + tap refresh |

---

<h2 id="dual-cell">⚡ How Dual-Cell `2S` Math Works</h2>

A series dual-cell phone like the **iQOO 13** puts two `3,000 mAh` (`3.87 V`) cells **in series**:
- **Pack voltage**: $V_{\text{pack}} = 2 \times V_{\text{cell}} \approx 7.74\text{ V nominal}$ (up to $\approx 8.8\text{ V}$ full).
- **Series loop capacity**: $3,000\text{ mAh}$ at $7.74\text{ V} = 23.2\text{ Wh}$, marketed as **$6,000\text{ mAh}$ (`1S`-equivalent)**.
- Many Android HALs report per-cell `charge_counter` (`~3,000 mAh`) or per-cell `voltage` (`~4.08 V`). AritraBatt inspects hardware metadata, sysfs nodes, and live voltage/current ratios to apply exact scaling — never halving your battery health and never double-counting charging watts.

---

<h2 id="quick-setup">🚀 Quick Setup</h2>

1. **Install the APK** from [GitHub Releases](https://github.com/Dipti926/AritraBatt/releases/latest) (all releases since `v1.60` share the same permanent signing key for seamless in-place updates).
2. **Grant elevated read permissions** via **Shizuku** (recommended, no PC needed after Wireless Debugging) *or* **ADB**:
   ```bash
   adb shell pm grant pl.foxsoftware.batterywatch android.permission.DUMP
   adb shell pm grant pl.foxsoftware.batterywatch android.permission.BATTERY_STATS
   adb shell pm grant pl.foxsoftware.batterywatch android.permission.WRITE_SECURE_SETTINGS
   adb shell appops set pl.foxsoftware.batterywatch GET_USAGE_STATS allow
   ```
3. *(Optional)* Enable **Shizuku** for one-tap app restriction, wakelock blocking, `EnforceDoze` (Comatose+ profile), and Auto-Close on recents removal.
4. *(OriginOS / Vivo tip)* Lock **AritraBatt** in Recents and set battery usage to **Unrestricted / High background power allowed** so the OEM task killer doesn't interrupt your EnforceDoze recovery guard.

### Requirements

- **Android 15 (API 35) – Android 17 (API 37)** *(minSdk 31 supported for basic telemetry; full features tuned on API 35+)*
- Tested daily on **iQOO 13 (`I2401`, OriginOS 7, Android 17)**
- Optional: [Shizuku](https://shizuku.rikka.app/) for shell-level actions and EnforceDoze

---

## 🛠 Building From Source

```bash
git clone https://github.com/Dipti926/AritraBatt.git
cd AritraBatt
./gradlew testDebugUnitTest assembleDebug
```

- Requires **JDK 17+** and Android SDK (`compileSdk 36`).
- All unit tests run strictly on the JVM with zero device required (including `TranslationsTest`, `BatteryMathTest`, `DozeStatsAnalyzerTest`, `OvernightReportTest`, and `BatteryWidgetFormatterTest`).
- CI builds, tests, signs, and attaches SHA-256 checksums + provenance attestations automatically via `.github/workflows/release.yml` on every tagged release.

---

## 🔒 Security & Privacy

- **Zero `INTERNET` permission** — enforced in `AndroidManifest.xml`.
- **Fixed allowlisted shell commands** — no arbitrary shell injection path via Shizuku.
- **Reversible actions** — every setting change logs its previous state so you can undo it from the app.
- **Verifiable releases** — every APK is signed with permanent certificate SHA-256 `8b195d9b5ca20391c286ee1c4e25be694e2757ee3aab4ea15786a1540f390ea5` and ships with a `.sha256` checksum file.

---

## 🏆 Credits & Acknowledgments

AritraBatt stands on the shoulders of outstanding open-source Android engineering:

- **[Dipti926](https://github.com/Dipti926)** — Maintainer & creator of AritraBatt (dual-cell `2S` telemetry engine, Energy Forensics, `EnforceDoze` integration, Recents-proof keep-alive, strict `<15% → 100%` health calibration, `Usage → Doze` analyzer, morning overnight report, Material 3 Expressive UI & widgets, landing page).
- **[FoxSoftware-code/BatteryWatch](https://github.com/FoxSoftware-code/BatteryWatch)** — Upstream open-source foundation (MIT License) for `batterystats` parsing, repair plan, charging monitor, history worker, and Polish/English localization.
- **[RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku)** — Safe, rootless elevated shell API powering direct app controls and `deviceidle` management.
- **[Akylas/EnforceDoze](https://github.com/Akylas/EnforceDoze)** — Architectural inspiration for aggressive screen-off Deep Doze enforcement and motion-sensor suspension.
- **[jkmungara/comatose-plus](https://github.com/jkmungara/comatose-plus)** — Inspiration for Android version-aware `device_idle_constants` / `DeviceConfig` tuning profiles.
- **[burakgon/stop](https://github.com/burakgon/stop)** & **[aistra0528/Hail](https://github.com/aistra0528/Hail)** — Reference patterns for reliable Shizuku background restriction and app auto-stop workflows.
- **[Drsexo/Frosty](https://github.com/Drsexo/Frosty)** — Active-call safety guards and OOM motion-sensor restoration ideas.
- **[fluxism/wattwatch](https://github.com/fluxism/wattwatch)** — Dual-cell power and charging telemetry validation reference.

---

<div align="center">
  <p>Released under the <a href="LICENSE">MIT License</a> · Made with precision for Android battery enthusiasts.</p>
  <p><a href="https://github.com/Dipti926/AritraBatt/releases/latest">Download v2.00</a> · <a href="CHANGELOG.md">Changelog</a> · <a href="https://github.com/Dipti926/AritraBatt/issues">Report an Issue</a></p>
</div>
