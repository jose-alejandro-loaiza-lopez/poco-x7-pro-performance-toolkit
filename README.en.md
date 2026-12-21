# Rodin Control

**Español:** [Leer este README en español](README.md)

Android application built with **Kotlin + Jetpack Compose** to control **CPU and GPU** frequencies at runtime, governors, editable profiles, forced refresh rate (60/90/120 Hz or Auto), GPU/CPU POWERHAL limit bypass, charge watchdog and thermal guard on the **POCO X7 Pro** (`rodin`, MediaTek MT6899 / Dimensity 8400-Ultra, Mali-G720 MC7). It works with standard root (KernelSU / Magisk) and is **compatible with temporary root obtained via CVE-2026-43499 or CVE-2026-98260 and a locked bootloader**, Android 16/17.

> **Warning:** root tool. It can raise temperatures, drain more battery and affect stability if misused. It does not modify `boot`, AVB, `dtbo` or system partitions: all CPU/GPU changes are runtime-only and are lost after reboot. Use at your own risk.

---

## Features

- **Live dashboard:** CPU frequencies and load per cluster, GPU frequency/usage/ceiling, temperatures (GPU, Big, SoC, battery), `mi_thermald` status, battery/charger, charge watchdog, thermal guard, refresh rate and GPU/CPU POWERHAL limit status.
- **First run:** welcome window with disclaimer and mandatory acceptance before entering the app. It recommends disabling battery optimization and offers a button that adjusts both Android (`dumpsys deviceidle whitelist +pkg`) and HyperOS/MIUI (PowerKeeper to `noRestrict` through its provider and autostart `MIUIOP 10008`), without modifying system partitions.
- **HyperOS game tweak (120 fps):** on the welcome screen and in Settings, an optional button closes games open in the background, revokes the Battery and performance authorization, clears its data, uninstalls Joyose (user 0) and re-enables Wild Boost in Game Turbo at the end, plus a button to restore the authorization and reinstall Joyose. Intended for games on the list HyperOS caps at 60 fps (such as Clash of Clans); it can increase heat and battery drain, and data already cleared from Battery and performance cannot be recovered.
- **CPU:** governor (from those available in the kernel), per-cluster min/max limits with discrete sliders over actual frequencies, MediaTek QoS release (`thermal_message/cpu_limits`), POWERHAL CPU limit bypass, `mi_thermald` control and charge watchdog. When returning to the CPU tab, the editor syncs with changes applied from other screens.
- **GPU:** full OPP table read from the kernel, OPP pinning with the same safe write sequence as the original scripts (with retry if the thermal HAL overwrites the limit), stock restore (754 MHz + `mi_thermald`), POWERHAL GPU limit bypass and `ceiling` warning when the thermal HAL limits the GPU.
- **Profiles:** 4 built-in profiles (Stock, Eco, Performance, Gaming). **Stock is the only non-editable profile**; the rest and custom profiles can be edited, duplicated, deleted (custom profiles), created from scratch, exported/imported as JSON and restored to factory defaults.
- **Bypass GPU POWERHAL limit (all apps):** MediaTek/Xiaomi applies per-app power profiles (for example, Genshin Impact is limited by POWERHAL to OPP 21 = 754 MHz even if you pin 1300 MHz). The **“Evade POWERHAL GPU limit”** option disables only the POWERHAL GPU ceiling (limiter 12) through the kernel debug node (`switch 12 0 1` in `/proc/gpufreqv2/limit_table`), regardless of which app or game applies it; it takes effect immediately with no daemon. Available as a switch in **Settings** and **GPU**, and as a profile field (**disabled by default**; use it only when needed). It is automatically restored with stock profiles/GPU stock/factory restore. Kernel/HAL thermal limits (`THERMAL_AP`, `PEAK_POWER`, etc.) remain active.
- **Bypass CPU POWERHAL limit (all apps):** per-app profiles also clamp the CPU (Genshin Impact to 1500/2600/2600 MHz). The **“Evade POWERHAL CPU limit”** option keeps `/proc/powerhal_cpu_ctrl/perfserv_freq` at hardware maxima with a daemon that only acts when POWERHAL applies a cap (it does nothing when no app is capping the CPU). Available in **Settings**, **CPU** and as a profile field (**disabled by default**; use it only when needed). Your CPU ranges and thermal limits still apply; restored with stock/factory restore.
- **Protections:**
  - **Charge watchdog:** if `mi_thermald` is stopped, connecting the charger applies the **Stock** profile, restarts `mi_thermald`, stops the thermal guard and keeps the preferred refresh rate from Settings to recover **~90 W fast charging**. The active profile switches to Stock in the dashboard.
  - **Thermal guard:** configurable limit (55–90 °C, 72 °C by default); if the maximum core temperature reaches it, stock is restored automatically.
  - **High-risk confirmation:** warning before stopping `mi_thermald` or pinning the GPU (can be disabled in Settings).
  - **Validation and normalization:** ranges, governor, OPP and the invariant *fixed GPU ⇒ `mi_thermald` stopped*.
- **Extras:** forced refresh rate at **60, 90 or 120 Hz** or **Auto** (Android preferred display mode + system settings, no watchdog), button to open the [GitHub repository](https://github.com/jose-alejandro-loaiza-lopez/poco-x7-pro-performance-toolkit), telemetry interval (1/2/3 s), app language (System/English/Español) and full factory restore.
- **Bilingual ES/EN** following the system language, and **Material 3 Expressive dark theme** with per-cluster accents.
- **No special permissions:** it does not request Internet, storage or notifications, and backups/device transfer are disabled. All control goes through root shells managed with LibSU.

---

## Requirements

- POCO X7 Pro (`rodin`) running Android 16/17 and HyperOS 3/4 (the shell engine expects MT6899 nodes).
- Root with a working `su` for the app (managed with **KernelSU** or **Magisk**). Compatible with both standard root/unlocked bootloader and **temporary root via CVE-2026-43499 or CVE-2026-98260 with a locked bootloader**.
- To build: JDK 17+ (tested with JDK 21), Android SDK with platform 36 and build-tools 36.0.0.

### Tested device software

Tested on a real **POCO X7 Pro Global** (`rodin`, model `2412DPC0AG`), with **Genshin Impact** installed to validate GPU/CPU POWERHAL bypass:

**Current version (Android 17 / HyperOS 4):**
- **Android:** 17 (SDK 37, security patch `2026-11-01`)
- **HyperOS:** 4.0 (`OS4.0.2.0.XOJMIXM`, build `CP2A.260605.016`)
- **Kernel:** `6.6.118-android15-8-g0908354dac1b-ab16143355-4k` (`#1 SMP PREEMPT Thu Aug 20 09:40:32 UTC 2026 aarch64`)
- **Build fingerprint:** `POCO/rodin_global/rodin:17/CP2A.260605.016/OS4.0.2.0.XOJMIXM:user/release-keys`
- **Device state:** locked bootloader (`ro.boot.flash.locked=1`), verified boot `green`; temporary root via **CVE-2026-98260** with **KernelSU** (`me.weishu.kernelsu`, `v3.3.2`).

**Previously tested (Android 16 / HyperOS 3):**
- Android 16 (SDK 36, security patch `2026-08-01`), HyperOS 3.0 (`OS3.0.302.0.WOJMIXM`, build `BP2A.250605.031.A3`), kernel `6.6.118-android15-8-ge56cf6b09cca-ab15511674-4k`, temporary root via CVE-2026-43499 with ReSukiSU (`com.resukisu.resukisu`).
- It also worked on **HyperOS 3.0.304.0**.

## Installation

### From source

```bash
git clone https://github.com/jose-alejandro-loaiza-lopez/poco-x7-pro-performance-toolkit.git
cd poco-x7-pro-performance-toolkit
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

You can also open the project in Android Studio (Ladybug or newer) and run the `app` configuration, or download the **signed release APK** from **Releases**.

### Build a signed release

Create `key.properties` in the repository root (it is ignored by Git) with:

```properties
storePassword=...
keyPassword=...
keyAlias=...
storeFile=C:/path/to/your-keystore.jks
```

and run:

```bash
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

If `key.properties` does not exist, `assembleRelease` generates an unsigned APK and `assembleDebug` still works normally.

On first launch the welcome window with the disclaimer and the battery optimization suggestion is shown; once accepted it is saved in `settings.json` and no longer appears. KernelSU/Magisk will ask for superuser permission. The app installs its embedded shell engine in `/data/local/tmp/rodin-control/rodin.sh` (root-only `0700` directory, `0700` script, atomic replacement; only `/data/local/tmp`, nothing in `/system`, `/vendor` or boot). If you deny access, grant it again and the app will retry automatically.

---

## Quick usage

1. **Welcome (first run):** disclaimer, mandatory acceptance and optional button to disable battery optimization via `su`/shell. Shown only once.
2. **Home:** live telemetry, active profile, quick profiles (without duplicating Stock) and protection status. The gear button opens Settings; **Restore stock** returns CPU, GPU and `mi_thermald` to factory values, re-enables POWERHAL limits and stops watchdogs and forced refresh rate.
3. **CPU:** choose governor, move the per-cluster sliders (actual kernel values), decide whether `mi_thermald` stays active, whether MTK QoS is released and whether the POWERHAL CPU limit is evaded. Applying stops the previous watchdog and, if left enabled, starts a new one. When re-entering the tab, current real values are loaded.
4. **GPU:** choose an OPP from the table (1300 MHz = real chip ceiling, 1222, 1040 balanced, 754 stock). Pinning an OPP stops `mi_thermald`; if the MediaTek thermal HAL throttles it you will see the `ceiling` warning and can return to stock or evade POWERHAL.
5. **Profiles:** apply, edit, duplicate, create or delete profiles; export/import JSON; reset built-ins. **Stock cannot be modified**.
6. **Settings:** default forced refresh rate (60/90/120 Hz or Auto), GPU and CPU POWERHAL limits, thermal guard (switch + limit), charge watchdog, high-risk confirmation, telemetry interval, language (System/English/Español), repository button and factory restore.

### Built-in profiles

| Profile | CPU | GPU | `mi_thermald` | POWERHAL GPU / CPU | Watchdog | Refresh | Risk |
|---|---|---|---|---|---|---|---|
| **Stock** (read-only) | `sugov_ext`, HW range | Stock 754 MHz | Running | Normal / Normal | No | Auto | Low |
| **Eco** | `sugov_ext`, 1.0 / 1.4 / 1.4 GHz caps | Stock 754 MHz | Running | Normal / Normal | No | Auto | Low |
| **Performance** | `schedutil`, HW maximums, QoS released | Stock 754 MHz | Stopped | Normal / Normal | Yes | Auto | High |
| **Gaming** | `schedutil`, HW maximums, QoS released | Fixed OPP 10 = 1040 MHz | Stopped | Normal / Normal | Yes | 120 Hz | High |

**Stock cannot be modified** (neither edited nor overwritten by JSON import). The other built-ins can be edited and restored later with **Profiles → Reset built-ins**; they can also be duplicated to create variants. `0`/Auto values in a range mean “hardware minimum/maximum”.

### Charge watchdog and fast charging

`mi_thermald` enforces the factory thermal policy and also pins the GPU to 754 MHz. The original scripts stop it to pin OPPs/performance, but with `mi_thermald` stopped charging becomes slow. That is why the **charge watchdog** is enabled per profile (Performance/Gaming and new profiles by default) or from CPU: every 5 s it checks the battery and `online` nodes; when it detects a charger it applies full stock, restarts `mi_thermald`, stops the thermal guard and exits. The UI notifies when it triggers and syncs the active profile to **Stock** in the dashboard (including on app launch if it fired in the background). Restoring stock keeps the preferred refresh rate from Settings instead of reverting to Auto.

### GPU POWERHAL limit in games

On `rodin`, `/vendor/etc/power_app_cfg.xml` defines per-app power profiles; the Genshin Impact block includes `PERF_RES_GPU_FREQ_MAX=21` (OPP 21 = 754 MHz) and CPU caps. When the game comes to the foreground, `MTK_APPList`/`libPowerHal` write a `perf_lock` with `setGPUFreq max:21` (limiter `POWERHAL`, id 12) that wins over `fix_target_opp_index`, `devfreq` and `mi_thermald`: that is why `gpu 1300` has no effect while the game is active (the `ceiling=21` already reflected it). When leaving the game, POWERHAL returns to ceiling 0.

The app exposes the **“Evade POWERHAL GPU limit”** option (switch in Settings and GPU, badge/field in profiles; disabled by default, use only when needed), which executes at runtime:

```sh
echo "switch 12 0 1" > /proc/gpufreqv2/limit_table   # disables POWERHAL ceiling (c_enable=0)
echo "switch 12 1 1" > /proc/gpufreqv2/limit_table   # restores factory limiter
```

It is global for all apps/games (it does not depend on the game name and does not touch `/vendor`), so it evades any per-app profile. When applied, the `limit_table` line goes from `12 POWERHAL 2 21 40 1 1` to `12 POWERHAL 2 21 40 0 1` and the snapshot shows `gpu.powerhal=0` (the dashboard shows it as **Evaded**). **Warning:** it disables all POWERHAL GPU ceilings, not only Genshin's; kernel thermal limiters (`THERMAL_AP`, `THERMAL_EB`, `PEAK_POWER`, etc.) and the thermal HAL remain active, but keeping the thermal guard enabled and watching temperatures is recommended when playing at high OPPs. It is automatically restored when applying a profile with the option off, tapping **Restore GPU stock** or **Restore stock/factory**.

### CPU POWERHAL limit in games

`power_app_cfg.xml` also limits the CPU with `PERF_RES_CPUFREQ_MAX_CLUSTER_*` (the Genshin Impact block sets 1500/2600/2600 MHz). The `powerhal_cpu_ctrl` driver exposes those limits in `/proc/powerhal_cpu_ctrl/perfserv_freq` with `min max` pairs per core; to write them you must send **one triple per cluster** (`<cpu> <min> <max>` with CPU 0/4/7), because the driver silently ignores flat lists. POWERHAL reapplies the caps when opening the game and at certain moments during the game, so the bypass uses a lightweight daemon (`cpu_bypass.pid`) that:

1. Detects when `perfserv_freq` has any maximum below the hardware maximum.
2. Remembers the lowest cap seen per cluster and the foreground package (to restore the app profile if disabled while the game is still in front).
3. Rewrites the POWERHAL maximum to the hardware maxima (2100/3000/3250 MHz), without touching the profile's `scaling_min_freq`/`scaling_max_freq` or thermal limits.

The **“Evade POWERHAL CPU limit”** option is available as a switch in **Settings** and **CPU**, and as a profile field (`bypassPowerHalCpuLimit`, disabled by default; use it only when needed). The snapshot exposes `cpu.powerhal_bypass=1|0`. When disabled, applying a profile with the option off, tapping **Restore stock** or **Restore factory values** stops the daemon and restores the POWERHAL app caps if the same game is still in the foreground; otherwise hardware maxima are left (factory state at idle). **Warning:** it disables POWERHAL CPU caps for all apps; the CPU ranges you choose and kernel/HAL thermal limits remain active.

### Forced refresh rate (60/90/120 Hz or Auto)

The `rodin` panel is used at `60`, `90` or `120` Hz (`30 Hz` was removed because the panel is not meant to run at that rate except in AOD). In **Settings** you choose the default rate (`60`, `90`, `120` or `Auto`); choosing it applies it immediately and saves it as your preference. In each profile's Extras you choose `Auto` (uses the Settings preference) or a fixed rate that overrides it while that profile is active. The **Stock** profile and any profile set to **Auto** restore the rate configured in Settings; `Auto` in Settings leaves system automatic refresh. The engine applies the rate once through `cmd display set-user-preferred-display-mode <w> <h> <hz>` (with the exact HAL fps) and the system settings (`thermal_limit_refresh_rate`, `min_refresh_rate`, `peak_refresh_rate`, `secure user_refresh_rate`, `miui_refresh_rate`); it does not spawn any watchdog, because DisplayManager keeps the preferred mode persistently. Before forcing for the first time it saves the original values of those settings and props in `refresh.saved`. Choosing **Auto**, applying a profile without a forced rate or restoring stock removes the preferred mode, restores original values and stops any legacy `force120`/`__refresh` daemon that could be interfering. Rate changes are done in a single step (no flicker between rates) and the snapshot reads the actual SurfaceFlinger rate.

### Thermal guard

An independent root daemon (lives in `/data/local/tmp/rodin-control`, stops on reboot) reads the thermal zones (`gpu*`, `cpu-big*`, `cpu-medium*`, `cpu-little*`, `soc*`) every 3 s and, if the maximum exceeds the configured limit, applies stock, stops the charge watchdog and logs the trigger. It is restarted with each profile/setting application according to the global Settings toggle.

---

## Architecture

Clean, multi-module MVVM architecture with unidirectional data flow (UDF):

```
┌──────────────────────────────────────────────────────────────────────┐
│ app           MainActivity · RodinNavHost (Compose) · AppContainer   │
├──────────────────────────────────────────────────────────────────────┤
│ feature/*     dashboard · cpu · gpu · profiles · settings            │
│               Screens (Compose) + ViewModels (StateFlow/UiState)     │
├──────────────────────────────────────────────────────────────────────┤
│ domain        Use cases (interactors) · repository interfaces        │
│               ProfileValidator · DefaultProfiles (pure Kotlin)       │
├──────────────────────────────────────────────────────────────────────┤
│ data          Repository implementations · JSON DTOs/mappers         │
│               LibSU RootShell · ScriptManager · SnapshotParser       │
│               assets/rodin.sh (embedded POSIX engine)                │
├──────────────────────────────────────────────────────────────────────┤
│ core          model (pure Kotlin) · common (Result/Dispatcher)       │
│               designsystem (M3 Expressive theme + components)        │
└──────────────────────────────────────────────────────────────────────┘
```

**Dependency rule:** `feature → domain ← data`; `domain` and `core:model`/`core:common` are pure Kotlin without Android (JVM-testable); `data` and `ui` depend on the domain, never the other way around. `app` is the only module that knows all implementations and builds the graph in `AppContainer`.

### Design patterns used

- **Clean Architecture / layer and Gradle module separation.**
- **MVVM + UDF:** each screen has a `ViewModel` with an immutable `data class UiState` exposed as `StateFlow` and one-shot events through a `Channel`.
- **Repository:** `TelemetryRepository`, `DeviceControlRepository`, `ProfileRepository`, `SettingsRepository` abstract sysfs, root, JSON files and scripts.
- **Use Case / Interactor:** `ApplyProfileUseCase`, `ApplyCpuManualUseCase`, `SetGpuOppUseCase`, `UpdateGuardSettingsUseCase`, profile CRUD, etc.
- **Result pattern:** sealed `AppResult<T>` + `AppError`/`ErrorCode`; errors are translated to localized UI messages.
- **Composition Root / manual DI:** `AppContainer` + factories (`viewModelFactory`) without codegen frameworks.
- **Adapter / Mapper:** `@Serializable` DTOs (`ProfileDto`, `SettingsDto`) separated from the domain model.
- **Facade:** the control repository exposes high-level operations over the shell engine; the engine concentrates the safe write sequences (three consecutive GPU writes, retry with `sleep 6`, `cpu_limits`, etc.).
- **State hoisting** and reusable components in `core:designsystem`.
- **Lifecycle-aware observation:** `OnLifecycleStart` starts/pauses root polling when the screen goes to the background, avoiding unnecessary `su` processes.

### Modules

| Module | Type | Responsibility |
|---|---|---|
| `core:model` | Kotlin JVM | Domain models: snapshots, CPU/GPU, profiles, settings, constants. |
| `core:common` | Kotlin JVM | `AppResult`, `AppError`, `DispatcherProvider`. |
| `core:designsystem` | Android Lib | Dark M3 Expressive theme, palette, typography, cards, sliders, dialogs, banners, `OnLifecycleStart`. |
| `domain` | Kotlin JVM | Repository interfaces, use cases, profile validation/normalization and built-in profiles. |
| `data` | Android Lib | Repositories, `LibSuRootShell` ([LibSU](https://github.com/topjohnwu/libsu), command allowlist and quoting), `ScriptManager` (installs the engine), snapshot parser, JSON persistence, `rodin.sh`. |
| `feature:dashboard` | Android Lib | Live telemetry, active profile, quick profiles, restore stock, trigger notifications. |
| `feature:cpu` | Android Lib | CPU editor and application (governor, ranges, QoS, `mi_thermald`, watchdog). |
| `feature:gpu` | Android Lib | OPP table, GPU pinning/restore, ceiling status and warnings. |
| `feature:profiles` | Android Lib | List, editor, duplicate, delete, reset, JSON export/import. |
| `feature:settings` | Android Lib | Forced refresh rate (60/90/120 Hz or Auto), GPU/CPU POWERHAL limits, thermal guard, watchdog, general and language settings, repository and device/safety. |
| `app` | Android App | `MainActivity`, Compose navigation, `AppContainer`, Android theme/icon. |

### Embedded shell engine

`data/src/main/assets/rodin.sh` is a POSIX script (`/system/bin/sh`) with the embedded engine. Main commands:

| Command | Purpose |
|---|---|
| `snapshot` | Emits `key=value` telemetry in a single root call (CPU, GPU, temps, battery, watchdogs, refresh rate, GPU/CPU POWERHAL). |
| `opps` | GPU OPP table (`opp=idx:khz`). |
| `profile-apply` | Applies a complete profile atomically (CPU, GPU, `mi_thermald`, GPU/CPU POWERHAL bypass, refresh rate, watchdog, guard). |
| `cpu-manual` / `gpu-opp` / `gpu-stock` | Manual applications from the CPU/GPU screens (`gpu-stock` also restores the GPU POWERHAL limiter). |
| `powerhal-bypass <0\|1>` | `1` disables the POWERHAL GPU ceiling (`switch 12 0 1`); `0` restores the factory limiter (`switch 12 1 1`). |
| `powerhal-cpu-bypass <0\|1>` | `1` starts the daemon that keeps `perfserv_freq` at hardware maxima; `0` stops it and restores app caps if the same game is still in front. |
| `refresh-rate <60\|90\|120\|off>` | Applies the refresh rate once (settings, `cmd display`, `resetprop`) without a watchdog; `off` restores original values and returns to automatic refresh. `force120` is kept as a legacy alias. |
| `guard-set` / `watch-stop` | Thermal guard and charge watchdog control. |
| `battery-optimization-ignore <package>` | Adds the app to Android's Doze whitelist (`dumpsys deviceidle whitelist +pkg`), sets its PowerKeeper policy to `noRestrict` ("No restrictions" on HyperOS/MIUI) and allows autostart `MIUIOP 10008`. Only changes runtime system settings; does not modify partitions. |
| `hyperos-game-tweak <1\|0>` | `1` closes running Game Turbo games, revokes the Battery and performance authorization, clears its data, uninstalls Joyose (user 0) and re-enables Wild Boost in Game Turbo; `0` restores the authorization and reinstalls Joyose. Does not modify partitions. |
| `restore-all` | Restores CPU/GPU/`mi_thermald`, re-enables POWERHAL limits and stops watchdogs and forced refresh rate. |
| `__watch` / `__guard` / `__cpubypass` | Internal daemons launched with `nohup setsid`, PID/log in `/data/local/tmp/rodin-control/`. Refresh no longer uses a daemon. |

Engine safety details:

- It does not write to `/system`, `/vendor`, `/product`, boot, DT or AVB; everything is runtime or `/data/local/tmp`.
- GPU writes (`cooling=0`, `max_freq`, `fix_target_opp_index`) are consecutive, without `sleep`, and retried after `reset_stock` + `sleep 6` if `PPM Ceiling` does not match.
- `mi_thermald` is stopped before pinning the GPU; if a fixed GPU is requested while `mi_thermald` is running, the profile is normalized to stopped.
- Daemons validate PID + `cmdline` before killing processes and clean their PID file on `EXIT`/signals. PID files must be regular root-owned files and not symlinks.
- CPU: `scaling_min_freq` is lowered to the hardware minimum before writing the new maximum, and values are clamped to the real cluster limits.
- The engine starts with `umask 077`, validates numeric/OPP/governor/package arguments and does not use `eval`; `/data/local/tmp/rodin-control` is a root-only directory (`root:root`, `0700`) and symlinks are removed before using its state files.

### App security

- The app declares no `INTERNET` permission, blocks cleartext traffic (`usesCleartextTraffic=false`) and disables backups and device-to-device transfer (`allowBackup=false` plus full exclusion rules).
- The persistent root shell uses [LibSU](https://github.com/topjohnwu/libsu) (`LibSuRootShell`): every argument is single-quoted, only allowlisted engine commands are accepted, output is bounded and every job has a timeout. The engine is installed with atomic replacement, `root:root` ownership and `0700` permissions without writing to system partitions.
- JSON profile import is capped at 256 KiB and 200 profiles, every profile is validated with `ProfileValidator`, and **Stock** cannot be overwritten.

---

## Build and test

```bash
./gradlew test assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug   # optional
```

Included unit tests (JVM, no device):

- `domain`: `ProfileValidatorTest` (built-in profile rules, ranges, OPP, refresh rate, invariants), `ApplyProfileUseCaseTest` (thermal guard propagation, prior validation, read-only Stock, rate validation, root failure does not mark a profile active) and `SyncChargeWatchUseCaseTest` (the charge watchdog switches the active profile to Stock, restores the preferred refresh rate and does not override profiles applied later).
- `data`: `SnapshotParserTest` (snapshot parsing, units, ceiling mismatch, POWERHAL growth, refresh rate and legacy compatibility, cluster load calculation, DTO ↔ domain roundtrip) and `RootShellHardeningTest` (argument quoting, command allowlist and output bound).

The `.github/workflows/android.yml` workflow runs tests, lint and debug build on every push/PR and uploads the debug APK as an artifact.

## Local storage layout

- `filesDir/profiles.json`: profiles (built-in + custom) with schema version (v4; imports v1/v2/v3 automatically and leaves POWERHAL bypasses of built-ins disabled).
- `filesDir/settings.json`: app settings (thermal guard, confirmation, interval, last applied profile, preferred refresh rate, language and first-run acceptance).
- `/data/local/tmp/rodin-control/`: root-only directory (`0700`) containing `rodin.sh` (`0700`) and runtime state; `filesDir/*.json` is excluded from backups and device transfer.
- `/data/local/tmp/rodin-control/*.pid|*.log|*.last|*.limit|*.pkg|refresh.*|cpu_bypass.*`: runtime daemon state, created with `umask 077`.

## Notes and limitations

- Choosing **Auto** in Settings or restoring stock with the preference set to Auto returns the refresh rate to automatic mode (the preferred mode and forcing settings are cleared); if the system decides another dynamic rate, that is its normal behavior. If the preference is 90 Hz, restoring stock forces 90 Hz again.
- The MediaTek/vendor thermal HAL remains active even when `mi_thermald` is stopped; at high temperatures it can limit GPU/CPU (the UI shows it as `ceiling` / temperatures). POWERHAL bypass does not disable those thermal limits.
- GPU (`switch 12 0 1`) and CPU (`/proc/powerhal_cpu_ctrl/perfserv_freq`) POWERHAL bypass depends on `rodin` kernel nodes; if a future kernel does not expose them, the option fails with an unsupported-device notice and does not break the rest of the settings. It is runtime-only: a reboot restores the limiters.
- At 1300 MHz GPU + maximum CPU the device gets quite hot; use 1222/1040 or `gpu stock` if you need less heat and keep the thermal guard enabled.
- The engine is tuned for `rodin`/MT6899. On another device the app warns that it is not supported; do not use it without reviewing paths, OPP table and thermal zones.
- Daemons (watchdog, guard, CPU bypass) die on reboot just like temporary root; the engine detects the `boot_id` change on the first command after a reboot: it removes stale PID/state, restores the original refresh settings and leaves the snapshot in stock. The app also stores `boot_id` in its settings to mark **Stock** as the active profile after a reboot. The persistent `user_preferred_refresh_rate` value is kept at its original value while forcing the rate, so the forced mode does not survive a reboot.
- Forced refresh does not use a daemon: Android's preferred mode stays in memory until choosing Auto or restoring stock. If the phone is turned off with forced refresh, it returns to automatic refresh on boot; if persisted refresh settings from a previous session remain, they are restored automatically as soon as the app runs the engine with root.
- Disabling battery optimization is optional but recommended: it prevents Android/HyperOS from restricting the app and its root management in the background. On HyperOS the Android whitelist is not enough: PowerKeeper keeps its own per-app policy (`bgControl`), and the first-run button changes it to `noRestrict` in addition to adding the app to Doze and allowing autostart (`MIUIOP 10008`). CPU/GPU changes do persist without the app open; this helps keep telemetry and app-managed processes from being cut off. The “No restrictions” status in the welcome window is only marked when both Android and HyperOS are configured.
- `devfreq: dummy` on GPU is the normal factory state on `rodin`: the `dummy` governor does not scale the GPU on its own; the frequency is controlled by MediaTek's `gpufreqv2` driver through `fix_target_opp_index` and the OPP table. The engine writes `dummy` just like the original `gpu-core` when returning to stock.

## Disclaimer

This project is not affiliated with Xiaomi, POCO, MediaTek or Android. Use it only on your own device and understand the risks of running commands as root. CPU/GPU/thermal changes are runtime-only and non-persistent; forced refresh rate modifies display settings/props that may persist until restored.

## License

MIT — see [LICENSE](LICENSE).
