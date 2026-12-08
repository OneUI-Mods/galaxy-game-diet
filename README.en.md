# Galaxy Game Diet

[日本語](README.md) · [English](README.en.md)

A KernelSU module and Kotlin Material 3 manager app for Samsung Galaxy / One UI (Android 17 / API 37 or later, KernelSU) that automatically applies thermal headroom focus, stutter reduction, and lightweight memory cleanup **only while a game is in the foreground—without modifying any game binaries**—and cleanly restores your previous baseline on exit.

## Features

- **Ultra-low-overhead polling & automatic baseline restore**
  - Monitors foreground apps using only `/dev/cpuctl/top-app/cgroup.procs` and `/proc/<pid>/cmdline`, activating tuning only when a target game launches.
  - Caches configuration and target game lists in memory for zero-fork polling during standby and screen-off states. Accurate multi-backlight screen-off detection and extended sleep intervals minimize wakeups while the screen is off.
  - Returning Home or turning off the screen automatically restores the saved baseline values (including settings applied by `Galaxy Memory Diet`).
- **CPU thermal headroom & low-latency focus**
  - `top-app/cpu.uclamp.latency_sensitive = 1`
  - Caps `system-background/cpu.uclamp.max` (recommended: `35%`)
  - Isolates `restricted/cpus = 0-1` away from prime cores
- **Render & main thread priority boost (`thread_boost`)**
  - Idempotently raises kernel scheduling priority for key Unity / Unreal game threads (`UnityMain`, `UnityGfxDeviceW`, `Vulkan Submission`, `RenderThread`, etc.) without touching game binaries, reducing contention with background threads inside the same process.
- **Stutter-free VM / I/O profile**
  - Lowers `vm.swappiness` (recommended: `15`), extends `vm.stat_interval = 60`, and sets UFS `read_ahead_kb = 128` during gameplay to reduce `kswapd0`-related hitches.
- **Safe launch-time memory prep (2 independent toggles)**
  - **Trim cached background apps** (`am kill-all`, keeping notifications, IME, and launcher intact) and **Reclaim stale Slab cache** (`drop_caches=2`, freeing only kernel dentry/inode caches without stopping any app) can be toggled independently.
- **Target game management**
  - Automatically detects games registered via Android `CATEGORY_GAME` and `GameManagerService`, with manual include and exclude controls in the manager app.

## Project Structure

- `module/`: KernelSU module (`module.prop`, `customize.sh`, `service.sh`, `daemon.sh`, `apply.sh`, `action.sh`, `uninstall.sh`)
- `app/`: Kotlin Material 3 manager app (`net.ryuya_dev.galaxygamediet`)
- `scripts/build-zip.py`: Packages the KernelSU ZIP, signed release APK, and `SHA256SUMS.txt` into `dist/`

## Build

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```
