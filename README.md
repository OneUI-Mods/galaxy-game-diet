# Galaxy Game Diet

[日本語](README.md) · [English](README.en.md)

Samsung Galaxy / One UI（Android 17 / API 37 以降、KernelSU 環境）向けに、**ゲーム本体を一切改変せず**にゲーム実行中だけ軽量化・熱枠集中・スタッター低減を自動適用し、終了後に元の設定へ完全復帰する KernelSU モジュール＋Kotlin Material 3 管理アプリです。

## 主な機能

- **超低負荷ポーリングによる自動ゲーム検知＆終了時自動復元**
  - `/dev/cpuctl/top-app/cgroup.procs` と `/proc/<pid>/cmdline` のみでフォアグラウンドを監視し、対象ゲーム起動時だけ最適化を適用します。
  - 設定と対象ゲーム一覧をメモリ上にキャッシュし、通常待機時・画面オフ時の外部コマンド起動（fork）をゼロに抑えます。複数バックライト環境での画面オフ判定と待機間隔の延長により、消灯中のウェイクアップも最小限にします。
  - ホーム復帰や画面オフを検知すると、ゲーム突入前に保存した元の値（`Galaxy Memory Diet` の設定値を含む）へ自動で完全復帰します。
- **CPU 熱枠＆低遅延集中**
  - `top-app/cpu.uclamp.latency_sensitive = 1`
  - `system-background/cpu.uclamp.max` の上限設定（推奨: `35%`）
  - `restricted/cpus = 0-1`（プライムコアから隔離）
- **描画・メインスレッド優先（`thread_boost`）**
  - ゲーム本体を改変せず、Unity / Unreal 等の主要スレッド（`UnityMain`・`UnityGfxDeviceW`・`Vulkan Submission`・`RenderThread` 等）のカーネル優先度を冪等に引き上げ、同一プロセス内の裏スレッドとの競合を抑えます。
- **スタッター防止 VM / I/O プロファイル**
  - ゲーム中のみ `vm.swappiness` 低下（推奨: `15`）、`vm.stat_interval = 60`、UFS `read_ahead_kb = 128` へ切り替え、`kswapd0` 起因のカクつきを抑制します。
- **ゲーム開始時の安全メモリ確保（2 トグル分離）**
  - **キャッシュ済み裏アプリの整理**（`am kill-all`：通知・IME・ランチャーは維持）と、**不要 Slab 回収**（`drop_caches=2`：アプリを落とさず dentry/inode キャッシュのみ解放）を個別に ON / OFF できます。
- **対象ゲーム管理**
  - Android `CATEGORY_GAME` と `GameManagerService` 登録ゲームを自動認識し、管理アプリから任意のアプリを手動追加・除外できます。

## 構成

- `module/`: KernelSU モジュール（`module.prop`, `customize.sh`, `service.sh`, `daemon.sh`, `apply.sh`, `action.sh`, `uninstall.sh`）
- `app/`: Kotlin 製 Material 3 管理アプリ（`net.ryuya_dev.galaxygamediet`）
- `scripts/build-zip.py`: KernelSU 用 ZIP・署名済み release APK・`SHA256SUMS.txt` を `dist/` へ生成

## ビルド

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```
