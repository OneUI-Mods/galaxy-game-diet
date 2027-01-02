# Galaxy Game Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-game-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-game-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-game-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-game-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-game-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-game-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · **繁體中文** · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Game Diet 是專為 Samsung Galaxy / One UI 設計的 Root 模組與管理應用程式。**無須修改遊戲本體**，僅於目標遊戲位於前景時調校 CPU、記憶體與 I/O，降低發熱降頻與卡頓；離開遊戲後自動還原先前設定。

- **支援系統** · Android 17（API 37）以上（`minSdk 37` / `targetSdk 37`）
- **所需 Root 環境** · KernelSU、APatch 或 Magisk

## 下載與安裝

已簽署的正式版 APK 資產內已包含 Root 模組（`galaxy_game_diet.zip`），只需安裝 APK 即可完成部署。

1. 從 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) 安裝已簽署的正式版 APK。
2. 開啟 Galaxy Game Diet，並於 Root 管理應用程式授予超級使用者權限。
3. 若尚未安裝模組，點選**安裝內建模組**。應用程式會自動透過 KernelSU（`ksud`）、APatch（`apd`）或 Magisk（`magisk`）完成安裝。
4. 安裝完成後**無須重新開機**，背景常駐程式會立即啟動並開始自動偵測遊戲。請確認**模組 / 常駐程式**欄位顯示為**監控中**。

### 模組更新與手動安裝

- **自動更新** — 更新 APK 後開啟應用程式，若啟用中模組的 `versionCode` 低於內建版將自動更新（停用的模組不列入）。
- **重試** — 若自動更新失敗，點選**更新模組**即可重試。
- **手動安裝 ZIP** — 亦可透過 Root 管理應用程式安裝 [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) 的獨立模組 ZIP，或由 `scripts/build-zip.py` 產生的 ZIP。

## 遊戲最佳化

- **低負載自動遊戲偵測與設定自動還原**
  - 常駐程式透過 `/dev/cpuctl/top-app/cgroup.procs` 與 `/proc/<pid>/cmdline` 辨識前景遊戲，並於記憶體快取設定、PID 與遊戲清單，待機與熄屏期間不啟動外部指令（零 fork 輪詢）。
  - 支援多背光裝置，任一背光亮起即視為螢幕開啟；一般閒置時以 5 秒、熄屏時以 30 秒間隔輪詢以減少喚醒，僅在 `packages.xml` 變更時重新載入遊戲清單。
  - 偵測到結束遊戲、返回主螢幕或關閉螢幕時，自動還原遊戲前保存的 CPU、VM、I/O 與執行緒 `nice` 值（包含 `Galaxy Memory Diet` 的設定），並透過獨佔鎖定與中斷復原機制維持安全狀態。
- **為遊戲保留 CPU 散熱餘裕並降低延遲**
  - 設定 `top-app/cpu.uclamp.latency_sensitive = 1`，優先處理前景低延遲任務。
  - 限制 `system-background/cpu.uclamp.max` 上限（建議 `35%`）。
  - 在允許使用且上線的核心中，若至少有兩個核心的 `cpu_capacity` 為最低值，則將 `restricted/cpus` 限制為其中兩個。
- **算繪與主執行緒優先權提升（`thread_boost`）**
  - 不修改遊戲本身，在核心端提高 Unity / Unreal 主要執行緒（`UnityMain`、`UnityGfxDeviceW`、`Vulkan Submission`、`RenderThread` 等）的排程優先權；已高於或等於 `nice = -4` 時不會重複疊加，結束遊戲後還原原 `nice` 值。
- **減少卡頓的 VM / I/O 設定檔**
  - 遊戲期間降低 `vm.swappiness`（建議 `15`），設定 `vm.stat_interval = 60` 與 UFS/eMMC `read_ahead_kb = 128`，減緩 `kswapd0` 造成的頓挫。
- **啟動遊戲時安全釋放記憶體（兩個獨立開關）**
  - **清理快取背景應用程式**（`am kill-all`）：保留通知、輸入法與啟動器，僅結束已快取的背景程序。
  - **回收多餘 Slab 快取**（`drop_caches=2`）：不結束任何應用程式，僅釋放可回收的 dentry / inode 快取。
- **目標遊戲管理**
  - 自動依據 Android `CATEGORY_GAME` 或 `GameManagerService` 登錄資料辨識遊戲，亦可於管理應用程式手動新增或排除任意應用程式。

## 管理應用程式特色

- **Material 3 與 Material You** — 全面採用 Material 3 介面；於支援裝置開啟 **Material You（動態色彩）** 可隨桌布變更主題色，關閉或不支援時則使用預設藍色主題。
- **全螢幕授權條款檢視器** — **開源授權**畫面統一列出應用程式本體與使用函式庫的授權條款，支援瀏覽與複製全文。
- **輕量化正式版 APK** — 啟用 R8 程式碼與資源縮減，僅收錄支援的 10 種語言資源；純 Kotlin / AndroidX 開發，不含原生 `.so` 函式庫。

## 支援語言

管理應用程式 UI 支援以下 10 種語言：

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

可透過 Android 13 以上系統的個別應用程式語言設定（**設定 → 應用程式 → Galaxy Game Diet → 語言**）獨立切換語言。

## 專案結構

- `module/` — KernelSU / APatch / Magisk 共用模組（`module.prop`、`customize.sh`、`service.sh`、`daemon.sh`、`common.sh`、`apply.sh`、`action.sh`、`uninstall.sh`）。
- `app/` — Kotlin 撰寫的 Material 3 管理應用程式（`net.ryuya_dev.galaxygamediet`）。
- `scripts/build-zip.py` — 於 `dist/` 產生獨立模組 ZIP 與 `SHA256SUMS.txt`；若有已簽署的 `app-release.apk`，會一併複製並納入校驗。

## 建置

需要 Android SDK 37.2、Build Tools 37.0.0、JDK 17 以上與 Python 3。建置 APK 時 Gradle 任務 `packageModuleAsset` 會自動呼叫 Python 3 產生內建 ZIP。若要建置已簽署 APK，請設定 `GALAXY_GAME_DIET_SIGNING_PROPS` 指向簽署設定檔，或將檔案置於 `~/.android/keystores/galaxy-game-diet-signing.properties`。

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## 授權與相關連結

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)

## 支持開發

如果這個專案對你有幫助，歡迎透過 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的開發工作。

[![支持開發](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
