# Galaxy Game Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-game-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-game-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-game-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-game-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-game-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-game-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · **简体中文** · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Game Diet 是一款面向 Samsung Galaxy / One UI 的 Root 模块与管理应用。它在**不修改游戏本体**的前提下，仅在目标游戏处于前台时动态调优 CPU、内存与 I/O，减轻发热降频与掉帧卡顿；离开游戏后自动恢复原有设置。

- **支持系统** · Android 17（API 37）及以上（`minSdk 37` / `targetSdk 37`）
- **所需 Root 环境** · KernelSU、APatch 或 Magisk

## 获取与安装

已签名的正式版 APK 资源中已内置 Root 模块（`galaxy_game_diet.zip`），仅安装 APK 即可完成部署。

1. 从 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) 安装已签名的正式版 APK。
2. 打开 Galaxy Game Diet，并在 Root 管理应用中授予超级用户权限。
3. 若尚未安装模块，点击**安装内置模块**。应用将自动调用 KernelSU（`ksud`）、APatch（`apd`）或 Magisk（`magisk`）完成安装。
4. 安装后**无需重启设备**，守护进程立即启动并开始自动检测游戏。请确认**模块 / 守护进程**栏显示为**监控中**。

### 模块更新与手动安装

- **自动更新** — 更新 APK 后打开应用，若已启用模块的 `versionCode` 低于内置版本将自动更新（已禁用模块除外）。
- **重试** — 若自动更新失败，点击**更新模块**即可重试。
- **手动刷入 ZIP** — 也可通过 Root 管理应用刷入 [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) 中的独立模块 ZIP 或由 `scripts/build-zip.py` 生成的 ZIP。

## 游戏优化特性

- **低开销自动游戏检测与自动恢复**
  - 守护进程通过 `/dev/cpuctl/top-app/cgroup.procs` 与 `/proc/<pid>/cmdline` 识别前台游戏，并在内存中缓存配置、PID 与游戏列表，待机和熄屏时不启动外部进程（零 fork 轮询）。
  - 支持多背光节点判定，只要任一背光点亮即视为亮屏；常规空闲时放宽至 5 秒、熄屏时放宽至 30 秒轮询以减少唤醒，仅在 `packages.xml` 更新时重新加载游戏列表。
  - 检测到退出游戏、返回桌面或熄屏时，自动恢复游戏前保存的 CPU、VM、I/O 与线程 `nice` 值（兼容恢复 `Galaxy Memory Diet` 的设定），并通过排他锁与中断恢复机制保障状态安全。
- **为游戏保留 CPU 散热预算并降低延迟**
  - 设置 `top-app/cpu.uclamp.latency_sensitive = 1` 优先保障前台低延迟响应。
  - 限制 `system-background/cpu.uclamp.max` 上限（推荐 `35%`）。
  - 在允许使用且在线的核心中，若有至少两个核心的 `cpu_capacity` 为最低值，则将 `restricted/cpus` 限制为其中两个。
- **渲染与主线程优先级提升（`thread_boost`）**
  - 不修改游戏本身，在内核侧提升 Unity / Unreal 核心线程（如 `UnityMain`、`UnityGfxDeviceW`、`Vulkan Submission`、`RenderThread`）的调度优先级；已达到或高于 `nice = -4` 的线程不会重复叠加，退出游戏时恢复原 `nice` 值。
- **减少卡顿的 VM / I/O 配置**
  - 游戏期间降低 `vm.swappiness`（推荐 `15`），设置 `vm.stat_interval = 60` 与 UFS/eMMC `read_ahead_kb = 128`，抑制 `kswapd0` 引发的卡顿。
- **游戏启动时安全释放内存（两个独立开关）**
  - **清理缓存后台应用**（`am kill-all`）：在不影响通知、输入法与桌面的前提下结束已缓存的后台进程。
  - **回收冗余 Slab 缓存**（`drop_caches=2`）：不结束任何应用，仅释放可回收的 dentry / inode 缓存。
- **目标游戏管理**
  - 通过 Android `CATEGORY_GAME` 或 `GameManagerService` 自动识别游戏，也可在管理应用中手动添加或排除任意应用。

## 管理应用亮点

- **Material 3 与 Material You** — 界面全面采用 Material 3；在支持的设备上开启 **Material You（动态配色）** 即可跟随壁纸变换主题色，关闭或不支持时使用默认蓝色主题。
- **全屏许可协议查看器** — **开源许可**页面集中展示应用本体与依赖库许可，支持阅读与复制全文。
- **轻量化正式版 APK** — 启用 R8 代码与资源压缩，仅收录支持的 10 种语言资源；纯 Kotlin / AndroidX 实现，不含原生 `.so` 库。

## 支持语言

管理应用界面支持以下 10 种语言：

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

支持通过 Android 13 及以上系统的应用独立语言设置（**设置 → 应用程序 → Galaxy Game Diet → 语言**）按应用切换语言。

## 项目结构

- `module/` — KernelSU / APatch / Magisk 通用模块（`module.prop`、`customize.sh`、`service.sh`、`daemon.sh`、`common.sh`、`apply.sh`、`action.sh`、`uninstall.sh`）。
- `app/` — Kotlin 编写的 Material 3 管理应用（`net.ryuya_dev.galaxygamediet`）。
- `scripts/build-zip.py` — 在 `dist/` 中生成独立模块 ZIP 与 `SHA256SUMS.txt`；若存在已签名的 `app-release.apk`，也会一并复制并计算校验和。

## 构建

需要 Android SDK 37.2、Build Tools 37.0.0、JDK 17 及以上以及 Python 3。构建 APK 时 Gradle 任务 `packageModuleAsset` 会自动调用 Python 3 生成内置 ZIP。如需构建签名 APK，请通过 `GALAXY_GAME_DIET_SIGNING_PROPS` 指定签名配置文件路径，或放置于 `~/.android/keystores/galaxy-game-diet-signing.properties`。

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## 许可协议与相关链接

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)

## 支持开发

如果这个项目对你有帮助，欢迎通过 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的开发工作。

[![支持开发](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
