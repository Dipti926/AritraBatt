<div align="center">
  <img src="docs/assets/banner.png" alt="AritraBatt v2.21 — Physics-Exact 2S Telemetry, Deep Doze & Dynamic Widgets on iQOO 13 and vivo X300" width="100%" />

  <br />

  <h1>AritraBatt</h1>
  <p><strong>Physics-exact Android battery telemetry, dual-cell <code>2S</code>/<code>2P</code> pack calibration, OLS regression health math (<code>ΔSoC ≥ 65%</code>), energy forensics, Recents-proof Deep Doze, and 5 zero-polling Material 3 Expressive widgets — with zero <code>INTERNET</code> permission.</strong></p>

  <p>
    <a href="https://github.com/Dipti926/AritraBatt/releases/latest"><img src="https://img.shields.io/github/v/release/Dipti926/AritraBatt?style=flat-square&color=FF9F0A&label=Release" alt="Latest release" /></a>
    <a href="https://github.com/Dipti926/AritraBatt/actions/workflows/ci.yml"><img src="https://github.com/Dipti926/AritraBatt/actions/workflows/ci.yml/badge.svg?style=flat-square" alt="CI status" /></a>
    <img src="https://img.shields.io/badge/Android-15–17%20(API%2035%2B)-30D158?style=flat-square&logo=android&logoColor=white" alt="Android 15–17" />
    <img src="https://img.shields.io/badge/Kotlin-Material%203%20Expressive-4DA3FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin Material 3 Expressive" />
    <img src="https://img.shields.io/badge/Tests-117%20Passing-30D158?style=flat-square" alt="117 unit tests passing" />
    <img src="https://img.shields.io/badge/Network-Zero%20INTERNET-18181C?style=flat-square" alt="Zero internet permission" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="MIT License" /></a>
  </p>

  <p>
    <a href="https://github.com/Dipti926/AritraBatt/releases/latest"><strong>⬇ Download v2.21 APK</strong></a>
    &nbsp;·&nbsp;
    <a href="https://dipti926.github.io/AritraBatt/"><strong>🌐 Interactive Landing Page</strong></a>
    &nbsp;·&nbsp;
    <a href="#complete-features"><strong>⚡ Features</strong></a>
    &nbsp;·&nbsp;
    <a href="#math-behind-every-metric"><strong>📐 Math &amp; Formulas</strong></a>
    &nbsp;·&nbsp;
    <a href="#widgets"><strong>🧩 5 Widgets</strong></a>
    &nbsp;·&nbsp;
    <a href="#screenshots"><strong>📱 Mockups</strong></a>
    &nbsp;·&nbsp;
    <a href="README.pl.md"><strong>🇵🇱 Polski</strong></a>
  </p>
</div>

---

> **100% On-Device Privacy & Zero Uninstall Upgrades.** AritraBatt does **not** declare the `INTERNET` permission — no cloud sync, no ads, no analytics, no trackers. Every release since `v1.60` is signed with the same permanent certificate (SHA-256 `8b195d9b…0ea5`) and ships with SHA-256 checksums + GitHub build provenance attestations.

---

## Why AritraBatt?

Most battery monitor apps assume every phone is a single-cell (`1S`) battery. On modern dual-cell flagships like the **iQOO 13** (`2S` silicon-carbon, `2 × 3,000 mAh` in series) or **vivo X300** (OriginOS 7), naive apps halve capacity readings, double-count charging watts, let 5-minute top-ups destroy battery health estimates, stitch afternoon naps into fake overnight reports, and drain idle battery with polling loops.

**AritraBatt** replaces guesswork with physics-based telemetry, strict statistical gating, transparent scaling notes, and ultra-low-drain background automation.

---

<h2 id="complete-features">⚡ Complete Feature Inventory</h2>

| Area | Capabilities |
|---|---|
| **1. Health Tab** | **Real Battery Health (`%` & `mAh`)** using precision-weighted OLS regression across continuous `≥65%` charging sessions; **System SoH** shown separately for comparison; **2S/2P/1S Cell Topology Detector** with signal audit log; **Battery Care Score (`0–100`)** across 5 scored habits; **Time To 80%** CC-CV estimator; **Health History** area chart; **Saved Full-Charge Readings** log (showing included vs excluded legacy/partial sessions); **Discharge Test** tracker; **Weekly Calibration Reminder** (zero extra wakeups). |
| **2. Charging Tab** | Auto-starts **only while plugged in** (idle-at-100% backoff to 60s + releases wakelock); logs level, current, voltage, exact pack power, temp, and screen state every 10s; detects **thermal throttling** and charging pauses; computes peak/avg W, `mAh` added, `Wh` energy, time above `40 °C`, CC-CV ETA to 80%/100%; **Charge History** with session power & thermal curves + **CSV export**; interactive **Charger & Cable Benchmark**; configurable threshold (`80/85/90/100%`) & overheat alerts. |
| **3. Usage → Forensics** | **Deep Sleep ON vs OFF Energy Table** reconciling time, `mAh`, avg `mA`, and `%/h` across **Deep Doze**, **Light Doze**, **Awake (Screen-Off)**, and **Screen-On**; transparent `BatteryStatsScaler` disclosure badge (e.g. `Dual-cell 2S ×2 scaling`); **2×2 legend** proportional bar; **Baseline / Delta checkpoints** to measure exact drain between two moments; **CSV export**. |
| **4. Usage → Doze & Wakeups** | Dedicated culprit-hunting screen showing **% of screen-off spent in Deep Doze**, efficiency rating (`Excellent`/`Good`/`Fair`/`Poor`), total wakeup alarms, partial wakelock counts & durations, **Avg Deep vs Awake mA**, **Apps That Woke Up in Doze** ranked by alarms/wakelocks/mAh/resists (tap any app → **AppControlSheet**), **Hardware & Kernel Wakeups** (IRQ/modem/alarm sources), and recorded Doze session timeline. |
| **5. Usage → Apps & Overview** | Full per-app battery usage, background time, wakeup alarms, network bytes, 30-day **History** charts (screen-off vs screen-on drain rates, level, temperature, per-day summaries), repair **Diagnosis** plan with reversible one-tap fixes. |
| **6. App Control Sheet** | Inspect and act directly on any app via **Shizuku**: toggle **Allow CPU Wakelocks**, restrict background (`RUN_ANY_IN_BACKGROUND`), set standby bucket (`restricted`/`rare`/`active`), force-stop, whitelist/remove Doze exemption, or add to **Auto-Close on leave / Recents removal**. |
| **7. EnforceDoze & Automation** | Forces Deep Doze on screen-off with **Comatose+** `device_idle_constants` / `DeviceConfig` overrides (API 31–37); suspends motion sensors safely (with OOM restart recovery); **active-call guard** (`MODE_IN_CALL` / `MODE_IN_COMMUNICATION`); configurable screen-off delay (`Immediate`, `30s`, `1m`, `2m`, `5m`, …); optional **Keep Forced Across Unlock**; blocks restricted apps on screen-off; **Recents-proof survival** (`stopWithTask="false"` + exponential `AlarmManager.setAndAllowWhileIdle` backoff); **zero shade clutter** (alerts only if the OS kills protection or revokes Shizuku). |
| **8. Live Status Bar & Morning Report** | Ongoing customizable **Live Monitor Notification** with **live battery % icon directly in the status bar** (no need to pull down the shade!), drain rate, signed current, pack voltage, temperature, and estimated time left; optional **floating overlay** (screen-on only); **exact bedtime → morning wake-up (`≥7:00 AM`) Overnight Drain Report** (ignores afternoon naps & `<45s` clock-check glances, lists Deep Doze %, wakelocks, and resisting apps). |
| **9. Settings & Themes** | 3 Material 3 Expressive themes (**AMOLED Amber**, **Dynamic System**, **Expressive Light**); manual topology & design capacity overrides; per-metric live notification toggles; overnight report preview & toggle; weekly calibration reminder toggle; Auto-Close app picker; reversible applied-actions log; English & Polish localization. |
| **10. 5 Home-Screen Widgets** | Pure Android `RemoteViews` with **zero polling, zero wakelocks, zero shell calls**. Real widget picker previews (`previewImage` + `previewLayout`) for OriginOS 7 & all launchers. Per-widget live customizer (**Background Opacity `0%–100%`**, **Text Color**, **Accent Color**, and **Material You Wallpaper Colors**). |

---

<h2 id="math-behind-every-metric">📐 Exact Math Behind Every Metric</h2>

Every calculation lives in pure, JVM unit-tested Kotlin (`app/src/main/java/pl/foxsoftware/batterywatch/domain/` & `widgets/`), verified by **117 automated unit tests**.

### 1. Dual-Cell `2S` / `2P` Pack Power & Energy (`BatteryTopology.kt`)
Modern series (`2S`) phones (e.g., **iQOO 13**: `2 × 3,000 mAh` cells at `3.87 V` nominal = `7.74 V` pack, `23.2 Wh`) can report either per-cell voltage (`~4.08 V`) or full pack voltage (`≥5.4 V`), and either series current or `1S`-equivalent current:

$$V_{\text{pack}} = \begin{cases} V_{\text{raw}} & \text{if } V_{\text{raw}} \ge 5.4\text{ V} \\ 2 \times V_{\text{raw}} & \text{if } 2S \text{ and per-cell voltage} \\ V_{\text{raw}} & \text{otherwise} \end{cases}$$

$$P_{\text{pack}}(\text{W}) = \begin{cases} \dfrac{V_{\text{raw}} \cdot I_{\text{raw}}}{10^6} & \text{if } V_{\text{raw}} \ge 5.4\text{ V or } I_{\text{raw}} \text{ already } 1S\text{-equiv.} \\[8pt] \dfrac{(2 \cdot V_{\text{raw}}) \cdot I_{\text{raw}}}{10^6} & \text{if } 2S \text{ with per-cell } V \text{ and series } I \end{cases}$$

- **Energy (Wh)**: $E = \dfrac{Q_{\text{equiv}}(\text{mAh})}{1000} \times V_{\text{nom,cell}}$ (e.g., $\frac{6000}{1000} \times 3.87 = 23.22\text{ Wh}$).
- **Multi-signal detection**: Combines direct pack voltage threshold (`≥5.4 V`), kernel sysfs nodes (`battery_num`, `dual_cell`, `fg_slave`, `charge_full_design`), curated dual-cell database (iQOO 13/12/11/Neo, vivo X, OnePlus 13/12/11/10, realme GT, OPPO Find X), system SoH cross-validation, and `Q_raw_full / Q_design ≈ 0.5×` ratio check.

---

### 2. Trapezoidal Coulomb & Energy Integration (`BatteryMath.kt`)
For every consecutive sample pair $(a, b)$ separated by $0 < \Delta t \le 120\text{ s}$ (skipping long gaps):

$$\Delta t_h = \frac{t_b - t_a}{3{,}600{,}000}$$

$$Q_{\text{raw}}(\text{mAh}) = \sum \frac{I_a + I_b}{2} \cdot \Delta t_h \qquad\qquad E(\text{Wh}) = \sum \frac{P_a + P_b}{2} \cdot \Delta t_h$$

---

### 3. Real Battery Health — Ordinary Least Squares (OLS) Regression (`BatteryMath.kt`)
Instead of fragile two-endpoint division (which amplifies `±1%` integer SoC rounding), AritraBatt fits a linear regression line across **all** charge-counter samples $Q_i = \text{charge\_counter}_i \times m_{\text{topo}}$:

$$Q(\text{SoC}) = \alpha + \beta \cdot \text{SoC}$$

$$\beta = \frac{\sum (x_i - \bar{x})(y_i - \bar{y})}{\sum (x_i - \bar{x})^2} \qquad \alpha = \bar{y} - \beta\bar{x} \qquad \hat{Q}_{\text{full}} = 100 \cdot \beta$$

- **Goodness of fit & standard error**:
  $$R^2 = \text{clamp}\!\left(1 - \frac{\sum (y_i - \hat{y}_i)^2}{\sum (y_i - \bar{y})^2},\; 0,\; 1\right) \qquad \text{SE}(\hat{Q}_{\text{full}}) = 100 \cdot \sqrt{\frac{\text{SSE}/(n-2)}{\sum(x_i-\bar{x})^2}}$$

- **Qualification rule (`v2.21`)**: Only **continuous charging sessions gaining $\Delta\text{SoC} \ge 65\%$** (e.g., `20% → 85%`, `35% → 100%`, `10% → 100%`) with matching cell multiplier (`|m_r - m_pack| ≤ 0.1`) and physically valid bounds (`45%–125%` of design) enter health estimation. Quick top-ups (`<65%`), discharge tests, and live snapshots are strictly excluded.

- **Precision-weighted multi-session aggregation**:
  $$w_i = \left(\frac{\text{clamp}(\Delta\text{SoC}_i, 65, 100)}{100}\right)^2 \cdot w_{\text{src}} \cdot w_{\text{temp}} \cdot \text{clamp}(R_i^2, 0.4, 1.0)$$
  $$\bar{Q} = \frac{\sum w_i Q_i}{\sum w_i} \qquad \text{Health}(\%) = \frac{\bar{Q}}{Q_{\text{design}}} \times 100 \qquad \sigma = \sqrt{\frac{\sum w_i (Q_i - \bar{Q})^2}{\sum w_i}}$$
  where source weights are `counter_ols = 1.0`, `counter_delta = 0.85`, `coulomb_integral = 0.65`, and temperature weights are `18–38 °C = 1.0`, `10–43 °C = 0.75`, else `0.45`.

---

### 4. OEM / Dual-Cell `dumpsys batterystats` Calibration (`BatteryStatsScaler.kt`)
Some OEM HALs (like OriginOS 7 on iQOO 13) under-report `Discharge: mAh` in `dumpsys batterystats`. AritraBatt cross-checks the implied full pack against the true pack capacity:

$$Q_{\text{implied}} = \frac{\text{Discharge}_{\text{raw}}}{\text{midPct}/100}$$

- Within `0.82–1.18×` of pack → **`factor = 1.0`** (raw reading untouched).
- Dual-cell half-pack (`0.42–0.58×`) → **`factor = 2.0`** (`Dual-cell 2S ×2 pack scaling`).
- Other OEM mismatch → **`factor = clamp((midPct/100 × Q_pack) / Discharge_raw, 0.4, 5.0)`**, transparently disclosed on the Forensics banner.

---

### 5. CC-CV Charge Time Estimator (`BatteryMath.kt`)
Above `80%` SoC, lithium-ion cells enter the Constant-Voltage (CV) taper phase where current drops exponentially. AritraBatt splits the remaining charge into two regimes:

$$t_{\text{ETA}}(\text{h}) = \frac{Q_{\text{cap}} \cdot \Delta\text{CC}/100}{I_{\text{equiv}}} + \left(\frac{Q_{\text{cap}} \cdot \Delta\text{CV}/100}{I_{\text{equiv}}}\right) \times 1.65$$

---

### 6. Battery Care Score (`0–100`, `BatteryMath.kt`)
Scored transparently from completed charging sessions (all 5 factors shown individually in the app):

| Factor | Max Points | Best Tier | Worst Tier |
|---|---:|---|---|
| **Charge Limit** (avg end SoC) | 25 | `≤ 82%` → 25 pts | `> 96%` → 7 pts |
| **Time at 100%** (avg minutes) | 20 | `≤ 5 min` → 20 pts | `> 60 min` → 2 pts |
| **Cool Charging** (avg peak °C) | 25 | `< 35 °C` → 25 pts | `≥ 44 °C` → 3 pts |
| **Thermal Throttling** (avg min) | 15 | `≤ 0.5 min` → 15 pts | `> 8 min` → 3 pts |
| **Avoiding Deep Discharge** (`<15%`) | 15 | `0%` of charges → 15 pts | `> 35%` → 4 pts |

---

### 7. Energy Forensics & Doze Attribution (`ForensicsEngine.kt` & `DozeStatsAnalyzer.kt`)
Overlapping OEM Doze counters are strictly clamped so durations never exceed total screen-off time:

$$T_{\text{deep}} = \text{clamp}(T_{\text{deep,raw}}, 0, T_{\text{off}}) \qquad T_{\text{light}} = \text{clamp}(T_{\text{light,raw}}, 0, T_{\text{off}} - T_{\text{deep}}) \qquad T_{\text{awake}} = T_{\text{off}} - T_{\text{deep}} - T_{\text{light}}$$

If reported `mAh_deep + mAh_light > mAh_off`, both are proportionally normalized so the table reconciles to `100%`. Each state's average draw and percentage rate are:

$$I_{\text{avg}}(\text{mA}) = \frac{Q_{\text{state}}}{T_{\text{state}}(\text{h})} \qquad R(\%/\text{h}) = \frac{(Q_{\text{state}} / Q_{\text{design}}) \times 100}{T_{\text{state}}(\text{h})}$$

**Doze Efficiency Rating** (from `deepPctOfScreenOff`): `≥75%` **Excellent**, `≥50%` **Good**, `≥25%` **Fair**, `<25%` **Poor**.

---

### 8. True Bedtime → Morning Wake-Up Overnight Drain (`OvernightReport.kt`)
Uses zero-shell `UsageStatsManager.queryEvents()` (`SCREEN_NON_INTERACTIVE` / `SCREEN_INTERACTIVE`) to measure strictly from when you put your phone down at night to when you actually wake up in the morning:
- **Glance merging**: Brief screen-on checks **`< 45 s`** (e.g., checking the clock at 3 AM) do not split one sleep window.
- **Night-span filter**: Requires start hour `19:00–04:59`, wake hour `04:00–13:59`, midpoint inside `21:00–07:59`, and duration `≥ 3 h` (prioritizing wake-ups **`≥ 07:00 AM`**).
- **Contiguous clustering**: Doze sessions separated by `> 20 min` of screen use are never stitched together — eliminating daytime nap contamination.
- **Drain rating (`%/h`)**: `≤0.4` **Excellent**, `≤0.8` **Good**, `≤1.5` **Fair**, `>1.5` **High**.

---

### 9. Endurance Projection & SoT Estimation (`DrainStatsCalculator.kt`)
Measured strictly from the last charging sample in `HistoryDb` (unplugged cycle):

$$\text{Rate}(\%/\text{h}) = \frac{\text{SoC}_{\text{start}} - \text{SoC}_{\text{now}}}{T_{\text{unplugged}}(\text{h})} \qquad \text{ETA}_{\text{left}} = \frac{\text{SoC}_{\text{now}}}{\text{Rate}}$$

$$\text{SoT}_{\text{total}} = \text{SoT}_{\text{now}} \times \frac{\text{SoC}_{\text{start}}}{\Delta\text{SoC}} \qquad \text{SoT}_{\text{left}} = \max(0,\; \text{SoT}_{\text{total}} - \text{SoT}_{\text{now}})$$

Screen-off time is $T_{\text{off}} = \max(0,\; T_{\text{unplugged}} - \text{SoT}_{\text{now}})$.

---

<h2 id="screenshots">📱 Flagship Mockup Showcase</h2>

<p align="center">Real, unedited AritraBatt captures running on OriginOS 7 (Android 17), framed in <strong>iQOO 13</strong> and <strong>vivo X300</strong> studio mockups.</p>

<table align="center">
  <tr>
    <th align="center">Real Battery Health<br /><sub>iQOO 13 · 2S Scaling</sub></th>
    <th align="center">Charging &amp; Live Drain<br /><sub>vivo X300 · Pack Power</sub></th>
    <th align="center">Charge History &amp; Curves<br /><sub>iQOO 13 · CSV Export</sub></th>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/mockup-health.png" width="230" alt="Real Battery Health screen on iQOO 13" /></td>
    <td align="center"><img src="docs/assets/mockup-charging.png" width="230" alt="Charging and Live Drain screen on vivo X300" /></td>
    <td align="center"><img src="docs/assets/mockup-history.png" width="230" alt="Charge History and Power Curves on iQOO 13" /></td>
  </tr>
  <tr>
    <th align="center">Energy Forensics<br /><sub>vivo X300 · Doze ON vs OFF</sub></th>
    <th align="center">Doze &amp; Wakeups<br /><sub>iQOO 13 · 100% Deep Doze</sub></th>
    <th align="center">EnforceDoze Controls<br /><sub>vivo X300 · Comatose+</sub></th>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/mockup-forensics.png" width="230" alt="Energy Forensics screen on vivo X300" /></td>
    <td align="center"><img src="docs/assets/mockup-doze.png" width="230" alt="Doze and Wakeups screen on iQOO 13" /></td>
    <td align="center"><img src="docs/assets/mockup-settings.png" width="230" alt="EnforceDoze settings on vivo X300" /></td>
  </tr>
</table>

---

<h2 id="widgets">🧩 All 5 Material 3 Expressive Widgets</h2>

<p align="center">
  <img src="docs/assets/widgets-preview.png" alt="All 5 AritraBatt v2.21 Material 3 Expressive Home-Screen Widgets" width="100%" />
</p>

All five widgets use pure Android `RemoteViews`, include high-res **picker previews** (`previewImage` + `previewLayout`), and support live **per-widget customization** (`WidgetConfigActivity`: `0%–100%` glass opacity slider, text color & accent color swatches, and **Material You wallpaper colors**).

| Widget | Size | Data Shown | Background Cost |
|---|---|---|---|
| **AritraBatt · Live** | `4 × 1` | Battery %, status pill, pack power (`W`), signed current (`mA`), `2S`-scaled voltage (`V`), temp (`°C`), refresh | Zero polling / zero shell |
| **AritraBatt · Health** | `2 × 2` | `≥65%` calibrated health (`%` / `Calibrating`), topology badge (`2S`/`2P`/`1S`), capacity vs design, level & temp | Zero polling / zero shell |
| **AritraBatt · Doze** | `4 × 2` | `EnforceDoze ON/OFF`, true bedtime→`≥7 AM` overnight drain (`%/h`), last Doze session & wakeup shortcut | Zero polling / zero shell |
| **AritraBatt · Drain Graph** | `4 × 2` | Smooth discharge curve since unplug, backup ETA, drain rate (`%/h`), SoT so far, est. SoT left, time off | Zero polling / zero shell |
| **AritraBatt · Dynamic Summary** | `4 × 2` | **Material You wallpaper palette**, battery lost since unplug, backup ETA pill, SoT & Screen-Off chips, **Top 3 draining apps** | Passive cache + zero-shell `UsageStats` fallback |

---

## 🔋 Zero-Waste Battery Architecture

| Component | Design Choice |
|---|---|
| **History sampling** | One `WorkManager` sample every `15 min` — no permanent background service, no `dumpsys` call. |
| **EnforceDoze watchdog** | Adaptive backoff (`3m → 10m → 20m → 30m`), `awk`-filtered `dumpsys` output, 10-min restricted-app cache. |
| **Recents recovery** | One-shot `AlarmManager.setAndAllowWhileIdle` with exponential backoff (`2s → 10s → 30s → 60s`). |
| **Charging Monitor** | Runs strictly while plugged in; backs off to `60s` and releases wakelock when idle at `100%`. |
| **Auto-Close loop** | Screen-on only; uses zero-shell `UsageStatsManager` events and pauses immediately when screen turns off. |
| **Morning report & weekly reminder** | Zero extra alarms — piggybacks directly on screen-on and the existing `15-min` `HistoryWorker`. |
| **5 Home-Screen Widgets** | Passive `30-min` OS window + `HistoryWorker` + tap refresh; unplaced widgets do zero work. |

---

## 🚀 Quick Setup

1. **Install the APK** from [GitHub Releases](https://github.com/Dipti926/AritraBatt/releases/latest) (all builds since `v1.60` share the same permanent key — install right over older versions without uninstalling).
2. **Grant elevated read permissions** via **Shizuku** *(recommended)* or once over **ADB**:
   ```bash
   adb shell pm grant pl.foxsoftware.batterywatch android.permission.DUMP
   adb shell pm grant pl.foxsoftware.batterywatch android.permission.BATTERY_STATS
   adb shell pm grant pl.foxsoftware.batterywatch android.permission.WRITE_SECURE_SETTINGS
   adb shell appops set pl.foxsoftware.batterywatch GET_USAGE_STATS allow
   ```
3. *(OriginOS / Vivo tip)* Lock **AritraBatt** in Recents and set battery usage to **High background power / Unrestricted** so the OEM killer never interrupts EnforceDoze recovery.

### Building & Testing From Source

```bash
git clone https://github.com/Dipti926/AritraBatt.git
cd AritraBatt
./gradlew testDebugUnitTest assembleDebug
```

- Requires **JDK 17+** and Android SDK (`compileSdk 36`).
- All **117 unit tests** run cleanly on the JVM (including `BatteryMathTest`, `BatteryStatsScalerTest`, `BatteryTopologyTest`, `DozeStatsAnalyzerTest`, `OvernightReportTest`, `DrainStatsCalculatorTest`, `TopAppsFormatterTest`, `BatteryWidgetFormatterTest`, and bilingual `TranslationsTest`).

---

## 🔒 Security & Privacy

- **Zero `INTERNET` permission** verified in `AndroidManifest.xml`.
- **Fixed allowlisted Shizuku commands** — no arbitrary shell input path.
- **Reversible fixes** — previous system values are saved so every action can be undone.
- **Permanent signing key**: SHA-256 `8b195d9b5ca20391c286ee1c4e25be694e2757ee3aab4ea15786a1540f390ea5` with published `.sha256` checksums and GitHub provenance attestations.

---

## 🏆 Credits & Acknowledgments

- **[Dipti926](https://github.com/Dipti926)** — Maintainer & creator of AritraBatt (dual-cell `2S` telemetry engine, OLS health math, Energy Forensics, `Doze & Wakeups`, Recents-proof `EnforceDoze`, bedtime→wakeup overnight engine, 5 Expressive widgets, banner & landing page).
- **[FoxSoftware-code/BatteryWatch](https://github.com/FoxSoftware-code/BatteryWatch)** — Upstream MIT foundation for `batterystats` parsing, repair plan, charging monitor, history worker, and EN/PL localization.
- **[RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku)** — Safe, rootless elevated shell API powering direct app controls and `deviceidle` management.
- **[Akylas/EnforceDoze](https://github.com/Akylas/EnforceDoze)** — Deep Doze enforcement & motion-sensor suspension patterns.
- **[jkmungara/comatose-plus](https://github.com/jkmungara/comatose-plus)** — Android version-aware `device_idle_constants` / `DeviceConfig` tuning profiles.
- **[burakgon/stop](https://github.com/burakgon/stop)** & **[aistra0528/Hail](https://github.com/aistra0528/Hail)** — Shizuku background restriction & app auto-stop references.
- **[Drsexo/Frosty](https://github.com/Drsexo/Frosty)** — Active-call safety guards and OOM motion-sensor recovery ideas.
- **[fluxism/wattwatch](https://github.com/fluxism/wattwatch)** — Dual-cell wattage & charging telemetry validation reference.

---

<div align="center">
  <p>MIT License · Engineered for Android battery enthusiasts.</p>
  <p><a href="https://github.com/Dipti926/AritraBatt/releases/latest">Download v2.21</a> · <a href="https://dipti926.github.io/AritraBatt/">Landing Page</a> · <a href="CHANGELOG.md">Changelog</a> · <a href="https://github.com/Dipti926/AritraBatt/issues">Report an Issue</a></p>
</div>
