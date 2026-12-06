# Galaxy Game Diet

Samsung Galaxy / One UI（Android 17 / API 37 以降、KernelSU 環境）向けに、**ゲーム本体を一切改変せず**にゲーム実行中だけ軽量化・熱枠集中・スタッター低減を自動適用し、終了後に元の設定へ完全復帰する KernelSU モジュール＋Kotlin Material 3 管理アプリです。

## 主な機能

- **超軽量な自動ゲーム検知＆終了時自動復元**
  - `/dev/cpuctl/top-app/cgroup.procs` と `/proc/<pid>/cmdline` のみでフォアグラウンドを監視し、対象ゲーム起動時だけ最適化を適用します。
  - ホーム復帰や画面オフを検知すると、ゲーム突入前に保存した元の値（`Galaxy Memory Diet` の設定値を含む）へ自動で完全復帰します。
- **CPU 熱枠＆低遅延集中**
  - `top-app/cpu.uclamp.latency_sensitive = 1`
  - `system-background/cpu.uclamp.max` の上限設定（推奨: `35%`）
  - `restricted/cpus = 0-1`（プライムコアから隔離）
- **スタッター防止 VM / I/O プロファイル**
  - ゲーム中のみ `vm.swappiness` 低下（推奨: `15`）、`vm.stat_interval = 60`、UFS `read_ahead_kb = 128` へ切り替え、`kswapd0` 起因のカクつきを抑制します。
- **ゲーム開始時の安全メモリ確保**
  - 初回突入時にキャッシュ済み裏アプリのみの穏やかな整理（`am kill-all`）と不要 Slab 回収（`drop_caches=2`）を実行します。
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
