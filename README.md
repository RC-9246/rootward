<a id="en"></a>

<h1 align="center">
  <img src="docs/readme/rootward-icon.svg" alt="Rootward app icon" width="52" height="52"> Rootward · 归根
</h1>
<p align="center">
  <sub>Set a daily charge range, top up for a trip, and check what actually happened.</sub>
</p>
<hr>
<p align="center">
  Rootward is an Android battery care app with charge scheduling, battery diagnostics, and charging history. Basic monitoring and reminders do not require Shizuku. Stopping charge requires a supported device or outlet.
</p>
<p align="center">
  <b>ACC</b> · Android 6.0+ (root for control) &nbsp;|&nbsp; <b>Shizuku</b> · Android 7.0+ (monitor without root)
</p>
<p align="center">
  <strong>Stable</strong> · <a href="https://github.com/RC-9246/rootward/releases/download/v2.3.1/Rootward-2.3.1.apk">Download ACC 2.3.1</a> ·
  <a href="https://github.com/RC-9246/rootward/releases/download/v2.3.1/Rootward-Shizuku-1.9.apk">Download Shizuku 1.9</a> ·
  <a href="https://github.com/RC-9246/rootward/releases/tag/v2.3.1">Release notes and source</a> ·
  <a href="https://github.com/RC-9246/rootward/releases/download/v2.3.1/SHA256SUMS">SHA-256</a>
</p>
<p align="center">
  <strong>English</strong> · <a href="#zh-cn">简体中文</a>
</p>

## [Preview · ACC 2.5 and Shizuku 2.1](https://github.com/RC-9246/rootward/releases/tag/v2.5-preview.1)

[ACC 2.5 APK](https://github.com/RC-9246/rootward/releases/download/v2.5-preview.1/Rootward-ACC-2.5-preview.apk) · [Shizuku 2.1 APK](https://github.com/RC-9246/rootward/releases/download/v2.5-preview.1/Rootward-Shizuku-2.1-preview.apk) · [Source](https://github.com/RC-9246/rootward/releases/download/v2.5-preview.1/Rootward-2.5-2.1-source.zip) · [SHA-256](https://github.com/RC-9246/rootward/releases/download/v2.5-preview.1/SHA256SUMS)

Open **Battery health** from Home to inspect capacity estimates, sample quality and confidence intervals. **Trends** compares sessions and **Planner** estimates a top-up. Drag across the bottom tabs to switch pages. For simpler visuals, turn on **Low-performance mode** under **Theme**.

**Keep your stable installation.** These previews install alongside it with separate data. ACC asks before requesting root on refresh. Both versions share the device's ACC service. Use only one controller at a time. [Installation, backups and limitations](docs/preview-2.5.md)

**Jump to:** [Why Rootward?](#why-en) · [Download](#download-en) · [Find your setup](#start-en) · [Battery health](#health-en) · [Charge-cycle diagram](#flow-en) · [Comparisons](#compare-en) · [First-run verification](#verify-en) · [FAQ](#faq-en) · [Report a device](#report-en)

<a id="why-en"></a>

## Why choose Rootward?

**Example: 50–75% every day, 90% just for a trip.** After reaching 75%, charge-range control can keep waiting for 50% even if you reconnect at 60%. Set a one-time 90% trip target without changing the daily rule. The override ends when it reaches the target, expires or is canceled.

| If you currently use… | What Rootward adds |
| --- | --- |
| **A fixed limit in Android Settings** | A daily range with separate stop and resume levels on a compatible control path, a remembered cycle after reconnecting, and a temporary higher target that leaves the daily rule intact. |
| **ACC configured by hand** | Save and switch named profiles covering battery and temperature thresholds, then read back all four values after applying. Use a one-time top-up or follow the next system alarm without rewriting your normal thresholds. |
| **A battery monitor or a charge alarm** | Keep the charts **and** use a supported controller when one is available. In the Shizuku edition, inspect the rule decision, driver or outlet acknowledgment, and subsequent Android reading separately, then compare sessions or export CSV. |
| **A dedicated USB charging controller** | On a compatible phone, control charging without buying a separate USB device. Otherwise, reuse a supported dedicated Home Assistant/Shelly outlet, or stay in reminder-only mode. An independent USB controller can still be a better choice when the phone/app must be out of the loop. |

**The difference is control plus verification:** use the level of control your phone supports, change it temporarily without losing your daily policy, and check the result. Actual charging control is hardware- and firmware-dependent. [See the full comparison ↓](#compare-en)

<a id="download-en"></a>

## Download and choose an edition

| Edition | Install requirement | What can actually stop charging? |
| --- | --- | --- |
| **[ACC 2.3.1 APK](https://github.com/RC-9246/rootward/releases/download/v2.3.1/Rootward-2.3.1.apk)** | Android **6.0+** (API 23); working root and ACC for control | ACC operates a supported hardware charging switch. Root access alone does not guarantee this switch exists or works. |
| **[Shizuku 1.9 APK](https://github.com/RC-9246/rootward/releases/download/v2.3.1/Rootward-Shizuku-1.9.apk)** | Android **7.0+** (API 24); no root; Shizuku is optional | A supported shell-writable kernel interface, a supported manufacturer protection setting, or a configured dedicated Home Assistant/Shelly outlet, depending on the device and mode. Without a compatible control path, the app **monitors and reminds; it does not stop charging**. |

For **stable ACC 2.3.1** only, if you already use Rootward to hold charging across USB reconnects, install the ACC update, open **巡航运行检查与恢复**, and tap **载入新版插件**. Your charge range and current cycle carry over.

### Physical-device compatibility

| Phone / ROM | Control path and tested build | Confirmed on that phone | Not confirmed by this test |
| --- | --- | --- | --- |
| **OnePlus 8T (KB2000)** / Android 11 | Root + ACC, **2.2.2 → 2.3.1** with **60% resume / 75% stop** | At 74%, Android returned to “Not charging” 2.8 seconds after USB reconnection. The driver kept charging disabled for the next 3 min 35 s. | A full discharge to 60% and physical resumption at that level. |
| **OnePlus 8T** / exact ROM build not listed in the [test record](docs/care-extensions.md#本次验证) | Root + ACC; Rootward ACC **2.0 → 2.1** in-place upgrade | The new plugin was loaded, the daemon was running, and the existing **50% resume / 75% stop** and temperature configuration was preserved. | A complete physical **stop → reconnect and wait → resume** cycle, or equivalent results on other builds. |

**Don't see your phone? Treat physical charging control as unverified.** The Shizuku edition can still be used for monitoring and reminders on a supported Android version. [Emulator and controlled tests](docs/android-compatibility.md) are separate from phone results. [Add a device report](#report-en).

Both builds target Android 17 and use separate package IDs. You can install both, but avoid having multiple controllers manage the same charging path. In the preview, use **Language** on Home to follow Android or select Simplified Chinese or English. Some advanced hardware dialogs and archived events are still in Chinese.

<a id="start-en"></a>

## Start with what you want to do

| Your goal | Start here | What to look for |
| --- | --- | --- |
| **Measure overnight drain without root** | Shizuku edition, with no Shizuku authorization. Turn on local recording or take a standby snapshot before and after sleep. | Battery change, observed time and deep-sleep share; gaps or a reboot can limit what the record means. |
| **Keep an older rooted phone on a charger** | ACC edition. Check that the daemon sees a working charging switch before relying on a saved range. | Distinct stop/resume thresholds, configuration readback, and the retained cycle phase on reconnect. |
| **Automate a stock phone whose driver cannot stop charging** | Use a documented OEM protection preset if it suits you; otherwise check a compatible dedicated outlet, or use reminders. | An OEM preset and a switched wall outlet are different. The outlet can cut external power without writing to the phone's driver. |
| **Compare two chargers or cables** | Name two sessions, then compare samples with similar battery level and temperature while the screen is off. | The app requires at least three minutes of matched coverage for this comparison. The result is battery-side, not a claim about USB or wall efficiency. |

<a id="health-en"></a>

## Battery health details

In either edition, tap **电池健康详情** (Battery health details) on the home screen. The first card shows the condition Android reports alongside the current charge level, temperature and voltage. When the battery driver exposes full-charge and design capacity, the driver card shows the two readings, their ratio and the time they were read. Open the page without granting additional permissions to see the system readings and your local history.

The **30-day capacity estimate** uses charging records from the current battery. Tap **查看估算依据** to see how sessions qualify. A capacity estimate appears once at least three sessions pass the quality checks and their values agree closely enough. The monthly report groups results by battery replacement so you can follow each battery over time.

The scatter plot shows which sessions contributed to the estimate. With at least six qualifying charges separated by recorded disconnects, the page can show a 95% confidence interval for the median, computed before trimming outliers. It assumes comparable, independent sessions. Meter bias remains possible. No design capacity is inferred from these samples.

<p align="center">
  <img src="docs/readme/preview/acc-health-ci.png" width="30%" alt="Battery health in ACC">
  <img src="docs/readme/preview/acc-trends.png" width="30%" alt="Battery levels in ACC">
  <img src="docs/readme/preview/acc-match.png" width="30%" alt="Charger comparison in ACC">
</p>

Preview screenshots from an Android 15 emulator using synthetic records. The measurements illustrate the interface only.

### Trends and planning in the preview

- **Trends** covers 1 hour, 24 hours, 7 days or 30 days. Inspect a point, jump to peak temperature or export the selected time range to CSV. Recording gaps break the line. Charger comparisons use matched screen-off charging time in similar temperature and battery-level ranges.
- **Planner** works backwards from a departure time or Android’s next alarm. It needs three comparable observations for each 10% band on the same power source. Saving a draft leaves alarms and charge limits unchanged. Use the existing controls for an actual schedule.
- **Appearance** includes seven themes, light and dark palettes and system animation preferences. The full-size widgets open Health and Trends. Compact widgets keep the main action and refresh.
- **Protection** blocks automatic top-ups when readings are unavailable or unsafe. Reconnecting preserves the normal cycle. After updating ACC with the original key, confirm the v7 plugin update in the cruise checks and verify the readback.

<a id="flow-en"></a>

## See a charge cycle

```mermaid
flowchart LR
  A["Charge toward 75%"] --> B["75%: stop charging"]
  B --> C["Reconnect at 60%: keep waiting"]
  C --> D["50% or lower: resume when protection allows"]
  D --> A
```

*Illustration, not a device trace.* This example assumes an active compatible control path and a 50–75% range. Reconnecting **before** the battery has reached 75% is different: it is still charging toward the upper limit, not waiting for the lower one. In reminder-only mode, Rootward records the same type of decision but does not cut power.

## Feature and compatibility matrix

| Capability | ACC edition | Shizuku edition |
| --- | --- | --- |
| Daily range and temperature protection | Separate resume/stop levels; named four-threshold profiles; low-temperature pause and recovery; ACC daemon diagnostics | Charge/temperature rules and reminders; applies control only when an appropriate backend is available |
| Reconnect behavior | Daemon retains the charge-cycle phase through disconnect/reconnect when strict range control is enabled | Retains the observed policy phase; reminder-only mode does not cut power |
| Departure and top-up | Manual continuation to the existing cap, a one-time scheduled window, a one-off trip target and system-alarm top-up | One-time trip target, per-day departure planning, system-alarm top-up and skip/undo controls |
| Charging controls | Bundled upstream ACC module; optional reversible charge-current limit on a supported standard driver | Standard `charge_behaviour` control where shell can write; selected OEM settings; external outlet control |
| Diagnostics and history | Battery-side trends, ACC configuration and driver readback, cycle verification | Local history and CSV, in-app session comparison, policy/action/observation timeline, optional Shizuku driver diagnostics and system-estimated per-UID battery use |
| Battery and accessory analysis | Capacity trends and replacement records, overnight snapshots and matched charger/cable comparison when readings are available | The same diagnostic categories, plus local session exploration and CSV export |
| Widgets and themes | Charge control and battery-side power widgets | Battery-care and battery-side power widgets work without Shizuku |

### Stock Android: what each control path means

- **Standard Android, no root or Shizuku for battery monitoring:** use readings, reminders and local history. Notification visibility and background recording depend on Android settings and OEM restrictions.
- **Shizuku + supported driver:** direct charging control requires an identifiable battery driver exposing `auto` and `inhibit-charge` through a shell-writable `charge_behaviour` interface. ADB-mode Shizuku does **not** grant that hardware interface to a phone that lacks it. Android 11+ can use wireless debugging where supported; Android 7–10 can start Shizuku from a computer. It generally needs restarting after a reboot.
- **Shizuku + OEM setting:** selected One UI 4–5, One UI 8 and ColorOS/OxygenOS 15 configurations are documented. Supported Pixel configurations can be **checked read-only** in Rootward. An OEM setting uses that firmware's own preset and behavior, not Rootward's arbitrary range. Verify actual current afterward.
- **Dedicated external outlet:** use Home Assistant or supported metering Shelly Plug S models/firmware. This switches power **at the wall**, not charging inside the phone. Supported Shelly setups expose wall watts and cumulative Wh; automatic restoration is constrained to an outlet still marked as switched off by Rootward. Local-network access on Android 17 may require permission. Use a dedicated charger outlet, not one serving other equipment.

[Shizuku setup and ROM-specific details](shizuku/README.md) · [Home Assistant setup](shizuku/home-assistant/README.md) · [Android compatibility and test scope](docs/android-compatibility.md)

<a id="compare-en"></a>

## How it compares

| Alternative | Where it fits well | When Rootward adds value |
| --- | --- | --- |
| **[Manufacturer protection, e.g. Pixel](https://support.google.com/pixelphone/answer/6090612)** | Prefer the built-in option if your phone has it and you only need a supported fixed limit. It requires no extra controller. | Custom lower/upper thresholds on a compatible backend, reconnection-aware rules, distinct trip goals, and a history you can inspect. Built-in limits still make sense on unsupported phones. |
| **[ACC upstream](https://github.com/VR-25/acc/tree/v2023.10.16)** | The underlying charging engine for rooted phones; a good fit if you want to configure it directly. | A native interface with named threshold profiles, readback, trip workflows and diagnostics. Rootward uses ACC; it does not replace ACC or bypass kernel limits. |
| **[Amply](https://github.com/d4rken-org/amply)** | Focuses on firmware charging controls with its own device list, quick toggles and a one-time full charge. It documents direct control on some devices Rootward only reads or does not cover. | Choose Rootward for ACC integration, a persisted lower/upper range, arbitrary temporary trip targets where supported, or an external outlet path. |
| **[Chargie](https://chargie.org/chargie-app-android/)** | Dedicated USB hardware, weekly scheduling and hardware limiting that can work without the app running. | Use a compatible phone driver without new hardware, or reuse a dedicated Home Assistant/Shelly outlet. Rootward does not replace an independent USB hardware limiter. |
| **[AccuBattery](https://accubattery.zendesk.com/hc/en-us/articles/210226445-Tab-4-charge-history-screen)** | Battery health and charging-session analysis; choose it if the analysis is the main goal. | Rootward pairs session analysis and local CSV with charge policies and supported execution paths, and distinguishes policy from measured results. |
| **[AlDente](https://apphousekitchen.com/aldente-overview/features/)** | A macOS tool with features such as Sailing, Top Up and schedules. It is a design reference, not an Android alternative. | Rootward brings a comparable everyday range-and-top-up workflow to Android with ACC, supported firmware/driver paths and optional outlet control. |

This is a feature comparison against published documentation, not a universal ranking or a battery-life benchmark. See the [detailed comparison and historical version notes](docs/five-round-comparison.md) and [capability review](docs/capability-review.md).

## Quick start

Choose the [side-by-side preview](https://github.com/RC-9246/rootward/releases/tag/v2.5-preview.1) for the features above. The following upgrade instructions apply to the stable releases.

1. Download the **signed APK for your edition** from the release. The same release provides matching source archives and [SHA256SUMS](https://github.com/RC-9246/rootward/releases/download/v2.3.1/SHA256SUMS). The edition’s existing signing key is retained for in-place upgrades.
2. **ACC:** grant root. If ACC is already running, refresh to read its configuration. Otherwise, open **充电控制 → 内置 ACC 模块 → 导出模块 ZIP** and install the bundled upstream module through Magisk. Non-Magisk setups must still meet [ACC's root, BusyBox and daemon requirements](https://github.com/VR-25/acc/blob/v2023.10.16/README.md#requirements).
3. **Shizuku:** start with recording and reminders. If you want direct or outlet control, read the [setup guide](shizuku/README.md), verify the selected control path, then check the device's observed charging state. Do not infer compatibility from Android version alone.

<a id="verify-en"></a>

## First run: confirm which layer worked

1. **Read first.** Confirm that the phone reports a plausible battery level and temperature. For ACC, refresh and read the current thresholds; for Shizuku driver control, use the read-only check before requesting a write.
2. **Test one path at a time.** With the phone supervised and no conflicting controller changing the same rule, observe an ordinary plug-in session. Note the state before and after the configured cap. Never change thermal protections for the sake of a demo.
3. **Separate three results.** “Policy says wait,” “driver/outlet acknowledged,” and “Android later reports paused charging or a matching battery-current trend” are different. If the action was not performed or later observations are missing, record the result as **unverified**.
4. **Check reconnect separately.** Once the cap has actually been reached and the battery has naturally fallen into the middle of the range, reconnect and observe. Compare again when it reaches the resume line. A quick glance during USB renegotiation is not the whole test.

The Shizuku edition keeps up to 30 days of local sample history for CSV export. The separately logged policy/action history keeps up to 500 entries within that window. [See what the app records](shizuku/README.md#读数与记录).

## What has been verified

In earlier builds, the health page was tested on Android 6 (ACC), Android 7 (Shizuku) and Android 17 (both editions) in emulators. Android 17 checks covered all six themes in light and dark mode, with system animations enabled for the light-mode runs and disabled for the dark-mode runs.

The [2.2.2 / 1.8.4 release](https://github.com/RC-9246/rootward/releases/tag/v2.2.2) records the six themes, resizable widgets and retained signing. The [earlier detailed validation](docs/care-extensions.md) separately documents an **ACC 2.0 → 2.1 in-place upgrade on a OnePlus 8T**, with the daemon/plugin observed and ACC configuration unchanged, plus repeated tests using controlled battery inputs, emulators and a local plug-protocol test service. The [Android test matrix](docs/android-compatibility.md) distinguishes old-API installs, newer display/16 KB tests and preview-image coverage. These are not physical charging tests for every ROM, a complete natural discharge cycle on the OnePlus, or validation of all real Shelly hardware.

Battery-side power is estimated from the phone's voltage and net battery current. It is not charger input power. Capacity is a trend estimate where the device supplies usable charge counters, not a laboratory health measurement. Missing readings are shown as missing.

[Charging experiments and limits](docs/care-extensions.md) · [Offline CSV session viewer](shizuku/tools/session-viewer.html) · [Build the Shizuku edition](shizuku/README.md)

<a id="faq-en"></a>

## FAQ

<details>
<summary><strong>Does it stop charging on my phone without root?</strong></summary>

Install the Shizuku edition to use monitoring and reminders first. Actual control needs a supported OEM setting, a compatible writable driver or a dedicated supported outlet. If you're testing a driver, run the read-only compatibility check first. An Android version number, a successful Shizuku grant, or a confirmed OEM setting does not prove the battery stopped charging.

</details>

<details>
<summary><strong>I reconnected below the cap. Why did charging resume?</strong></summary>

The two thresholds describe a cycle, not a universal block between the two numbers. If the battery never reached the upper limit on this cycle, it can keep charging. If it had reached the cap, check the saved phase, whether the controller was active, and the later battery reading. A short change while USB renegotiates is not the same as sustained charging. Also check for another app or OEM feature setting a conflicting limit.

</details>

<details>
<summary><strong>Can I tell if my charger or cable is faster?</strong></summary>

Compare two recorded sessions under similar battery level, temperature and screen-use conditions. Rootward can compare matched samples, but the reported battery-side current includes the phone's own load. Use an independent USB meter for charger-side measurements, or a metering outlet for wall power.

</details>

<a id="report-en"></a>

## Help test a device

A useful [compatibility report](https://github.com/RC-9246/rootward/issues/new) names the **phone model, exact ROM/Android build, Rootward edition/version and control path**. Include the two thresholds, whether the cap had already been reached before reconnecting, what you expected, and what actually happened. If possible, attach a redacted screenshot or short log excerpt showing the policy, readback and observed state. Remove device identifiers, outlet addresses and credentials.

<a id="zh-cn"></a>

<h1 align="center">
  <img src="docs/readme/rootward-icon.svg" alt="归根 App 图标" width="52" height="52"> 归根 · Rootward
</h1>
<p align="center">
  <sub>按日常区间充电，出门临时补电，事后用记录核对。</sub>
</p>
<hr>
<p align="center">
  归根是一款 Android 电池养护应用，提供充电策略、电池诊断与充电记录。基础监测和提醒无需 Shizuku 授权；能否实际停充取决于设备或插座兼容性。
</p>
<p align="center">
  <b>ACC</b> · Android 6.0+（控充需 Root） &nbsp;|&nbsp; <b>Shizuku</b> · Android 7.0+（可免 Root 监测）
</p>
<p align="center">
  <strong>正式版</strong> · <a href="https://github.com/RC-9246/rootward/releases/download/v2.3.1/Rootward-2.3.1.apk">下载 ACC 2.3.1</a> ·
  <a href="https://github.com/RC-9246/rootward/releases/download/v2.3.1/Rootward-Shizuku-1.9.apk">下载 Shizuku 1.9</a> ·
  <a href="https://github.com/RC-9246/rootward/releases/tag/v2.3.1">发行说明与源码</a> ·
  <a href="https://github.com/RC-9246/rootward/releases/download/v2.3.1/SHA256SUMS">SHA-256</a>
</p>
<p align="center">
  <a href="#en">English</a> · <strong>简体中文</strong>
</p>

## [预发布版 · ACC 2.5 与 Shizuku 2.1](https://github.com/RC-9246/rootward/releases/tag/v2.5-preview.1)

[下载 ACC 2.5](https://github.com/RC-9246/rootward/releases/download/v2.5-preview.1/Rootward-ACC-2.5-preview.apk) · [下载 Shizuku 2.1](https://github.com/RC-9246/rootward/releases/download/v2.5-preview.1/Rootward-Shizuku-2.1-preview.apk) · [源码](https://github.com/RC-9246/rootward/releases/download/v2.5-preview.1/Rootward-2.5-2.1-source.zip) · [SHA-256](https://github.com/RC-9246/rootward/releases/download/v2.5-preview.1/SHA256SUMS)

从首页点「**电池健康详情**」查看容量估算、样本质量和置信区间。「历史趋势」可对比不同充电记录，「补电规划」可估算到达目标的时间。拖动底栏即可切页，较慢的设备可在「主题包」中开启默认关闭的「低性能模式」。

**请保留原安装。** 预览版可和正式版并装，数据独立。ACC 预览版点击刷新并确认后才请求 root。两者共用手机上的 ACC 服务，同一时间只用一个版本控充。[安装、备份与适用条件](docs/preview-2.5.md)

**快速导航：** [为什么选归根](#why-zh) · [下载与选版](#download-zh) · [按场景选](#start-zh) · [电池健康详情](#health-zh) · [充电过程示意](#flow-zh) · [竞品对照](#compare-zh) · [首次试用](#verify-zh) · [常见问题](#faq-zh) · [反馈机型](#report-zh)

<a id="why-zh"></a>

## 为什么选归根？

**举个实际例子：平时用 50–75%，出门那天才充到 90%。** 到过 75% 后，60% 重插仍可继续等到 50% 才复充；临时设 90% 出行目标，不需要改掉日常规则。达标、到期或取消后，自动退出本次临时策略。

| 如果你现在用的是… | 归根实际多做了什么 |
| --- | --- |
| **系统自带的固定限充** | 在兼容的控制路径上分别设停充线、复充线；记住这一轮是否已到上限，重插不从头算；临时提一次目标也不用改日常区间。 |
| **手动配置 ACC** | 把电量和温度的四个阈值存成命名方案，切换后逐项读回。要提前充电，可以用单次补电或跟随下一个系统闹钟，不必反复手改日常设置。 |
| **电池监测工具或充电提醒** | 归根保留曲线和记录，有兼容方式还能执行。Shizuku 版分开显示「策略为什么这么判断」「驱动或插座有没有响应」「Android 后来测到什么」，还能在应用内对比两段记录或导出 CSV。 |
| **专用 USB 充电控制器** | 内核支持时，不用再买专用硬件。不支持时，可以复用受支持的 Home Assistant／Shelly 专用插座，或者只开提醒。若需要脱离手机和 App 独立控制，专用 USB 硬件依然有优势。 |

**归根的优势是把控制和验证放在一起：**按设备能力选路径，临时补电不破坏日常规则，执行完还能核对效果。真正能否停充仍取决于机型、固件和所用路径。[看完整竞品对照 ↓](#compare-zh)

<a id="download-zh"></a>

## 下载与选版

| 版本 | 安装条件 | 什么情况下能真正停充？ |
| --- | --- | --- |
| **[ACC 2.3.1 APK](https://github.com/RC-9246/rootward/releases/download/v2.3.1/Rootward-2.3.1.apk)** | **Android 6.0+**（API 23）；控制需可用的 Root 和 ACC | ACC 经设备支持的硬件充电开关执行。**能 Root 不等于内核能停充。** |
| **[Shizuku 1.9 APK](https://github.com/RC-9246/rootward/releases/download/v2.3.1/Rootward-Shizuku-1.9.apk)** | **Android 7.0+**（API 24）；无需 Root，Shizuku 可选 | 视机型和模式而定：兼容的可写内核接口、受支持的原厂保护设置，或已配置的 Home Assistant／Shelly 专用插座。没有可用执行路径时，**只能监测和提醒，不会切断充电**。 |

仅适用于**正式版 ACC 2.3.1**。已开启跨插拔巡航的用户，覆盖安装正式版后，打开「巡航运行检查与恢复」，点「载入新版插件」。升级会沿用原有充电区间和本轮停充状态。

### 实机兼容表

| 机型／ROM | 控制方式与受测版本 | 真机确认到哪一步 | 这次未确认什么 |
| --- | --- | --- | --- |
| **一加 8T（KB2000）**／Android 11 | Root＋ACC，**2.2.2 → 2.3.1**，**60% 复充／75% 停充** | 74% 重插 USB 后，系统在 2.8 秒后恢复「未充电」。随后观察了 3 分 35 秒，驱动一直保持停充。 | 本轮真机观察未覆盖自然掉电至 60% 后恢复充电。 |
| **一加 8T**／[测试记录](docs/care-extensions.md#本次验证)未注明具体 ROM 版本号 | Root＋ACC；归根 ACC **2.0 → 2.1** 覆盖升级 | 新插件载入、守护进程运行，原有 **50% 复充／75% 停充**和温控配置保持不变。 | 未在该次真机测试中跑完整的**实际停充 → 重插仍等 → 恢复充电**。 |

**没列出你的机型，就先把实际控充视为未验证。** 在支持的 Android 版本上，仍可用 Shizuku 版做监测和提醒。[模拟器和受控测试](docs/android-compatibility.md)不算真机结果。[提交机型实测](#report-zh)。

两版目标系统均为 Android 17，包名独立，可并存，但不建议让多个控制器同时管理同一路充电。预览版可在首页「语言」里选择跟随系统、简体中文或英语。部分高级硬件弹窗、旧事件和底层诊断仍为中文。

<a id="start-zh"></a>

## 按使用场景选

| 你的目标 | 从哪开始 | 最值得看的结果 |
| --- | --- | --- |
| **不 Root，查一晚上掉了多少电** | 用 Shizuku 版，不必授权 Shizuku。开启本机记录，或在睡前、起床各取一次待机快照。 | 电量变化、实际观测时长和深睡比例；重启或漏采会限制结论。 |
| **旧 Root 手机长期插电** | 用 ACC 版。先确认守护进程实际读到可用的停充开关，再依赖保存的区间。 | 停充线和复充线、应用后的阈值读回，以及重插后保留的周期阶段。 |
| **原厂手机没有可写停充驱动，又想自动控制** | 原厂保护预设够用就用原厂；否则看是否有兼容的专用插座，或保留提醒模式。 | 原厂预设和墙端断电不是一回事：插座不写手机驱动，而是直接切换外部电源。 |
| **对比充电器或线材** | 给两段记录命名，挑出电量、温度相近且息屏的样本再比。 | 该比较至少需要三分钟匹配数据；结果是电池端表现，不是 USB 或墙端效率。 |

<a id="health-zh"></a>

## 电池健康详情

两版首页都有 **「电池健康详情」** 入口，点一次即可打开。第一张卡显示 Android 报告的健康状态，以及当前电量、温度和电压。如果已授权的驱动能读到满充容量和设计容量，驱动卡片会显示这两个值、两者的比值和读取时间。查看系统读数和本机记录无需额外授权。

**「近 30 天容量估算」** 只使用当前这块电池的充电记录。点「查看估算依据」可以了解筛选方法。至少有三段充电记录通过质量检查，且估值足够一致时，页面才给出容量估算。下方的容量月报按换电记录分组，可以分别查看每块电池的变化。

散点图区分纳入和剔除的片段。至少六次合格接电且有明确拔线记录分隔后，可用剔除离群值前的样本计算中位数的 95% 置信区间。区间假设各次条件相近且相互独立，无法消除电量计的系统偏差。缺少驱动读数时不会推算设计容量或虚构健康百分比。

<p align="center">
  <img src="docs/readme/preview/shz-dark-health.png" width="30%" alt="电池健康详情与置信区间">
  <img src="docs/readme/preview/shz-dark-power.png" width="30%" alt="功率曲线与采样点">
  <img src="docs/readme/preview/shz-dark-planner.png" width="30%" alt="补电规划和临时目标">
</p>

以下为 Shizuku 版在 Android 15 模拟器的深色截图，使用合成记录演示页面。

### 预览版的趋势与规划

- **历史趋势**可看最近 1 小时、24 小时、7 天和 30 天的电量、温度、净功率及电流。点选读数、定位最高温或导出所选时间段的 CSV。长时间缺测会断线。充电器和线材按相近电量、温度及共同息屏充电时长比较。
- **补电规划**可选临时目标、自选出发时间或读取下个闹钟。每个经过的 10% 电量段至少需要三次同类电源的合格记录。保存草稿只用于本机参考，实际预约仍由原来的控充入口设置。
- **显示与组件**支持七套主题、深浅色与系统动画偏好。详情页换主题后首页和组件沿用新配色。完整组件可以直达健康或趋势，紧凑组件保留主入口和刷新。
- **保护与权限**在读数缺失、健康异常、冷热保护或配置冲突时限制主动复充。重新插线保留原充电阶段。ACC 用原密钥升级后，可在「巡航运行检查与恢复」确认载入 v7 插件并核对读回。

<a id="flow-zh"></a>

## 看一次完整充电过程

```mermaid
flowchart LR
  A["向 75% 充电"] --> B["达到 75%：停充"]
  B --> C["回落到 60% 后重插：仍继续等待"]
  C --> D["降到 50% 或以下：保护条件允许时复充"]
  D --> A
```

*这是工作流程示意，不是实机采样。* 示例假定已开启兼容的执行路径，日常区间设为 50–75%。如果重插时**本轮还未到过 75%**，则继续充向上限，不必先等到 50%。仅提醒模式会按规则提示，但不会切断供电。

## 两版功能对照

| 能力 | ACC 版 | Shizuku 版 |
| --- | --- | --- |
| 日常电量与温控 | 分设恢复线、停充线；四阈值命名方案；低温暂停和回温恢复；ACC 守护诊断 | 电量和温度策略及提醒；仅有可用执行路径时才实际控制 |
| 跨插拔巡航 | 开启严格巡航后，守护进程保留本轮充电阶段 | 记录观察到的策略阶段；仅提醒模式不能断电 |
| 出发与补电 | 手动充到原上限、一次预约、临时出行目标、跟随系统闹钟 | 临时出行目标、逐日出发计划、跟随系统闹钟、跳过与撤销 |
| 控制方式 | 内置原版 ACC；兼容标准恒流驱动时可用可撤销慢充 | 兼容的 `charge_behaviour` 接口、部分原厂设置、专用外接插座 |
| 诊断和记录 | 电池端趋势、ACC 配置与驱动读回、跨插拔巡航实测记录 | 本机历史、CSV、两段会话对比、策略与执行记录；Shizuku 可选读驱动和系统 UID 耗电估算 |
| 电池与配件分析 | 可用读数下支持容量趋势、换电分档、夜间待机和匹配条件下的充电器／线材比较 | 同类诊断，并可在应用内查看会话、导出 CSV |
| 小组件与主题 | 充电控制、电池端功率 | 电池养护、电池端功率，均可不授权 Shizuku 使用 |

### 无 Root 的几种方式有什么区别？

- **只用 Android 标准接口：**读取电池信息、记录和提醒。通知权限及厂商后台管理会影响提醒和采样。
- **Shizuku＋兼容驱动：**实际停充要求内核提供可识别的电池节点，支持 `auto` 和 `inhibit-charge`，并允许 ADB shell 写入 `charge_behaviour`。Shizuku 不会替手机凭空增加停充接口。Android 11 及以上可在支持的设备上无线调试启动，Android 7–10 可由电脑启动；重启后通常需要重新启动 Shizuku。
- **Shizuku＋原厂设置：**文档列有部分 One UI 4–5、One UI 8、ColorOS／OxygenOS 15 配置；受支持的 Pixel 配置在归根里是**只读检查**。走原厂设置就采用该固件的预设和行为，不等于任意上下限。是否真的停充仍要看读数。
- **专用外接插座：**支持 Home Assistant 或文档列明的 Shelly 计量插座与固件。切断的是**墙端供电**，不是手机内部的充电通路。兼容的 Shelly 可读墙端 W 和累计 Wh；只有仍带归根本次断电标记的插座才会自动恢复。Android 17 的局域网访问可能需要授权。请给充电器使用专用插座，不要连带其他设备。

[Shizuku 操作与固件范围](shizuku/README.md) · [Home Assistant 配置](shizuku/home-assistant/README.md) · [Android 版本与验证矩阵](docs/android-compatibility.md)

<a id="compare-zh"></a>

## 与其他工具怎么选？

| 方案 | 对方更适合什么 | 归根多解决什么 |
| --- | --- | --- |
| **[原厂电池保护，以 Pixel 为例](https://support.google.com/pixelphone/answer/6090612)** | 手机自带、只需固定预设上限时最省事，不用加控制器。 | 兼容路径下支持自定义上下限、跨插拔等待、临时出行目标及可核对的记录。设备不兼容时优先用原厂保护。 |
| **[ACC 上游](https://github.com/VR-25/acc/tree/v2023.10.16)** | Root 设备上的底层控制引擎，适合愿意直接配置 ACC 的用户。 | 在同一底层上加可视化配置、命名方案、逐项读回、出行补电和诊断；不替代 ACC，也不能绕过内核限制。 |
| **[Amply](https://github.com/d4rken-org/amply)** | 偏向原厂保护设置、快速切换和充满一次；其部分支持机型在归根里只读或未适配。 | 更侧重 ACC、保留跨插拔的上下限状态，以及兼容路径下的自定义出行目标和外接插座。 |
| **[Chargie](https://chargie.org/chargie-app-android/)** | 专用 USB 硬件、每周计划，以及 App 不运行时也能工作的硬件限制模式。 | 有兼容驱动可不买额外硬件，或复用现有 Home Assistant／Shelly 专用插座；不等同于独立 USB 硬件限流器。 |
| **[AccuBattery](https://accubattery.zendesk.com/hc/en-us/articles/210226445-Tab-4-charge-history-screen)** | 如果主要想看电池健康与充电会话，专注统计的工具就合适。 | 把本机记录、CSV 和养护策略、执行回执接在一起，便于区分「发了动作」和「后续观察到什么」。 |
| **[AlDente](https://apphousekitchen.com/aldente-overview/features/)** | macOS 上的 Sailing、Top Up 和定时任务工具，是设计参照，不是 Android 竞品。 | 把日常区间和临时补电的工作流带到 Android，并提供 ACC、兼容固件／驱动或外接插座等路径。 |

对照基于各项目公开文档，不是所有设备的实机排名，也不承诺延长电池寿命多少。[历版逐项对照](docs/five-round-comparison.md) · [竞品与原厂能力调研](docs/capability-review.md)

## 快速开始

体验上述新功能请安装[独立预览版](https://github.com/RC-9246/rootward/releases/tag/v2.5-preview.1)。下面的覆盖升级步骤仅适用于正式版。

1. 从发布页下载对应的**签名 APK**。同页提供匹配的源码包和 [SHA256SUMS](https://github.com/RC-9246/rootward/releases/download/v2.3.1/SHA256SUMS)；两版沿用各自原签名，可分别覆盖旧版。
2. **ACC 版：**授权 Root。已安装并运行 ACC 的设备，先点刷新读取配置；没有 ACC 的设备，从「充电控制 → 内置 ACC 模块 → 导出模块 ZIP」导出原版模块，再通过 Magisk 安装。其他 Root 方案仍须满足 [ACC 的权限、BusyBox 和守护进程要求](https://github.com/VR-25/acc/blob/v2023.10.16/README.md#requirements)。
3. **Shizuku 版：**先开记录与提醒。若需要驱动或插座执行，按[使用指南](shizuku/README.md)确认路径，再观察充电状态。不要仅凭系统版本判断能否停充。

<a id="verify-zh"></a>

## 首次试用：怎么确认不只是界面显示成功？

1. **先读再改。** 确认手机电量和温度读数合理。ACC 版先刷新并读回当前阈值；Shizuku 驱动控制先做只读兼容检查，再决定是否执行写入。
2. **一次只试一种控制路径。** 在方便观察的普通充电过程中，用一套规则观察到达上限前后的状态，不要让多个工具同时改同一项。不要为了演示改动温控保护。
3. **分开三种证据。**「策略要求等候」「驱动或插座确认收到动作」「随后 Android 报告未在充电或电池端电流走势相符」不是一回事。动作未执行或缺少后续观测，就记为**未确认**。
4. **跨插拔单独测。** 实际到过上限、自然回落到区间中间再重接，观察是否继续等；到复充线时再核对。USB 刚重接时的一眼读数不能代表整段表现。

Shizuku 版的本机采样记录保留最近 30 天，可导出 CSV；策略与执行记录在同一时间范围内另存，最多 500 条。[查看记录说明](shizuku/README.md#读数与记录)。

## 实测过什么，哪些仍需实机确认？

此前发布版的健康详情页已在 Android 6（ACC）、Android 7（Shizuku）和 Android 17（两版）模拟器上验证。Android 17 上逐一检查了六套主题，浅色测试开启系统动画，深色测试关闭系统动画。

[2.2.2／1.8.4 发布说明](https://github.com/RC-9246/rootward/releases/tag/v2.2.2)记录了六套主题、小组件及保留原签名。[早期详细验收](docs/care-extensions.md)另记录了**一加 8T 实机从 ACC 2.0 覆盖到 2.1**：核对了新插件、运行进程和未变更的 ACC 配置；策略与异常场景另外在模拟器、受控电池输入和自建插座协议服务上重复测试。[系统验证矩阵](docs/android-compatibility.md)区分低版本、较新系统的显示／16 KB 检查及预览镜像覆盖。不把这些结果说成新版已在所有 ROM 实测停充、该一加已完成一次自然回落全程，或所有 Shelly 实物均已验证。

电池端功率用手机报告的电压与电池净电流估算，不是充电器输入功率。容量需要有效的电荷计数，只用于同一设备的趋势参考。缺测不填零。

[养护功能与实测范围](docs/care-extensions.md) · [离线 CSV 会话查看器](shizuku/tools/session-viewer.html) · [Shizuku 版构建文档](shizuku/README.md)

<a id="faq-zh"></a>

## 常见问题

<details>
<summary><strong>我的手机不 Root，归根能真的停充吗？</strong></summary>

可以先装 Shizuku 版使用监测和提醒。是否能真正控制取决于是否支持原厂设置、可写驱动或独占的兼容插座。测试驱动前先做只读兼容检查。Android 版本够新、Shizuku 授权成功、原厂设置读回成功，都不等于电池已经停充。

</details>

<details>
<summary><strong>我在上限以下重插，为什么又开始充了？</strong></summary>

上下限对应的是一个充电周期，不是区间内任何时候都禁止充电。本轮从未碰到上限，就可以继续向上限充；如果已到过上限，核对保存的阶段、执行路径当时是否可用，以及稍后的电池读数。USB 重新协商时的短暂状态变化不等于持续充电。也检查是否有另一个 App 或原厂功能在设不同的阈值。

</details>

<details>
<summary><strong>能看出充电器或线材哪一个更快吗？</strong></summary>

挑电量、温度和亮灭屏条件接近的两段记录再比。归根能比较匹配样本，但电池端净电流还受到手机自身负载影响。要看充电器输出，用独立 USB 表；要看墙端输入，用计量插座或功率计。

</details>

<a id="report-zh"></a>

## 欢迎提交机型实测

提交 [兼容性反馈](https://github.com/RC-9246/rootward/issues/new) 时，请注明 **机型、ROM／Android 具体版本、归根版本、所用控制路径**。说明上下限、重插前是否到过上限、预期和实际表现。可以附一张脱敏截图或短日志，尽量同时保留策略、回执和实际状态。请删除设备标识、插座地址和访问凭据。

## Build · 构建与上游

ACC build requirements: Bash, JDK 17, Android SDK Platform 37.2, Build Tools 37.0.0, `zip` and `openssl`. Set `ANDROID_HOME`, then run from the repository root:

```bash
./build.sh
```

The script builds and verifies `build/Rootward.apk`. Preserve the existing signing key to upgrade app ID `io.local.accpanel`; keep the keystore and passphrase private. See the [Shizuku build guide](shizuku/README.md) for the separate package.

ACC 版构建依赖 Bash、JDK 17、Android SDK Platform 37.2、Build Tools 37.0.0、`zip` 和 `openssl`。设置 `ANDROID_HOME` 后在仓库根目录运行上面的命令。构建输出为 `build/Rootward.apk`；覆盖更新需沿用原签名，请勿提交密钥库或口令。

Build the side-by-side previews with `./build-previews.sh`. See [the preview guide](docs/preview-2.5.md) for their app IDs and installation limits.

用 `./build-previews.sh` 构建独立预览版。包名和安装条件见[预览版指南](docs/preview-2.5.md)。

For updates to the stable editions, set `ACC_SIGNING_DIR` to the original private signing directory and run `./build-updates.sh`. The script checks both certificates before accepting the APKs. Personal test builds can use `./build.sh` and `./shizuku/build.sh` with an isolated signing directory.

为已发布版构建覆盖更新时，先在本机将 `ACC_SIGNING_DIR` 指向原签名目录，再运行 `./build-updates.sh`。该入口校验原证书，缺少密钥或证书不符时会退出。独立测试可另设签名目录并分别运行两版构建脚本。

## License / 许可证

[MITNC-1.0](LICENSE) covers RC-9246’s original Rootward code and documentation. ACC, Shizuku, AndroidX and the desugaring libraries retain their upstream terms. See the [Shizuku and AndroidX notices](shizuku/app/src/main/res/raw/) and [OpenJDK and R8 licenses](shizuku/desugar-licenses/).

[MITNC-1.0](LICENSE) 适用于 RC-9246 原创的 Rootward 代码与文档。ACC、Shizuku、AndroidX 和脱糖库继续适用各自的上游许可证。

The ACC APK includes the original **VR25 ACC v2023.10.16** ZIP, distributed under GNU GPL v3 or later with original notices and sources. ACC 版内置上游原版模块，保留原署名、源码及许可证。 [Upstream release · 上游发行包](https://github.com/VR-25/acc/releases/tag/v2023.10.16) · [Source and license · 源码与许可证](https://github.com/VR-25/acc/tree/v2023.10.16)
