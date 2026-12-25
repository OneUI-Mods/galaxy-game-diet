# Galaxy Game Diet

[日本語](README.md) · [English](README.en.md)

Galaxy Game Diet は Samsung Galaxy / One UI 向けのルートモジュールと管理アプリです。**ゲーム本体を改変せず**、対象ゲームが前面にある間だけ CPU・メモリ・I/O を調整して、発熱による性能低下やカクつきを抑えます。ゲームを離れると、保存した設定に自動で戻します。

- **最新版** · `v1.0.12`
- **対応 OS** · Android 17（API 37）以降（`minSdk 37` / `targetSdk 37`）
- **必要な root 環境** · KernelSU / APatch / Magisk のいずれか

## 入手・導入手順

`v1.0.9` から、署名済み release APK のアセットにルートモジュール（`galaxy_game_diet.zip`）を内蔵しています。APK だけで導入できます。

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) または [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) から署名済み release APK をインストールします。
2. Galaxy Game Diet を開き、ルート管理アプリでスーパーユーザー権限を許可します。
3. モジュールが未導入の場合は **「内蔵モジュールを導入」** をタップします。アプリが KernelSU（`ksud`）、APatch（`apd`）、Magisk（`magisk`）のいずれかを使って導入します。
4. 導入後は **端末の再起動を待たずに** デーモンが起動し、ゲームの自動検知を開始します。**「モジュール / デーモン」** 欄に **「監視中」** と表示されることを確認します。

### モジュールの更新・手動導入

- **自動更新** — APK を更新したらアプリを開きます。起動時に、有効なモジュールの `versionCode` が APK 内蔵版より小さければ、自動で内蔵版に更新します。無効なモジュールは自動更新の対象外です。
- **再試行** — 自動更新に失敗した場合は **「モジュールを更新」** をタップします。
- **ZIP での手動導入** — [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) の単体モジュール ZIP または `scripts/build-zip.py` で生成した ZIP をルート管理アプリからインストールすることもできます。

## ゲームの最適化

- **低負荷の自動ゲーム検知と設定の自動復元**
  - デーモンは `/dev/cpuctl/top-app/cgroup.procs` と `/proc/<pid>/cmdline` から前面のゲームを識別します。設定と対象ゲーム一覧をメモリにキャッシュし、通常待機時・画面オフ時の検知処理では外部コマンドを起動しません（ゼロフォーク・ポーリング）。
  - 複数のバックライトに対応し、1つでも点灯していれば画面オンと判定します。消灯中は監視間隔を延ばしてウェイクアップを減らします。
  - ゲーム終了、ホームへの復帰、画面オフを検知すると、CPU・VM・I/O の設定をゲーム開始前の値に戻します。`Galaxy Memory Diet` が設定した値も復元します。
- **ゲーム側に CPU の熱枠を確保し、遅延を軽減**
  - `top-app/cpu.uclamp.latency_sensitive = 1` で前面アプリの低遅延処理を優先します。
  - `system-background/cpu.uclamp.max` に上限を設定します（推奨 `35%`）。
  - `restricted/cpus = 0-1` で制限対象の処理をプライムコアから外します。
- **描画・メインスレッドの優先度引き上げ（`thread_boost`）**
  - ゲーム本体を変更せず、Unity / Unreal の主要スレッド（`UnityMain`、`UnityGfxDeviceW`、`Vulkan Submission`、`RenderThread` など）の優先度をカーネル側で引き上げます。すでに目標の `nice = -4` 以上の優先度なら変更せず、繰り返し適用しても効果は重複しません。
- **スタッターを抑える VM / I/O プロファイル**
  - ゲーム中は `vm.swappiness` を下げ（推奨 `15`）、`vm.stat_interval = 60`、UFS の `read_ahead_kb = 128` を設定して、`kswapd0` によるカクつきを抑えます。
- **ゲーム開始時の安全なメモリ確保（独立した2つのトグル）**
  - **キャッシュ済み裏アプリの整理**（`am kill-all`）は、通知・IME・ランチャーを維持しながら、キャッシュ済みのバックグラウンドプロセスを終了します。
  - **不要 Slab の回収**（`drop_caches=2`）は、アプリを終了せずに回収可能な dentry / inode キャッシュを解放します。
- **対象ゲームの管理**
  - Android の `CATEGORY_GAME` または `GameManagerService` の登録情報からゲームを自動認識します。管理アプリで任意のアプリを手動で追加・除外できます。

## 管理アプリの改善（`v1.0.6`〜`v1.0.8`）

- **Material 3 と Material You** — 画面全体を Material 3 で統一しました。対応端末で **Material You（Dynamic Color）** をオンにすると、壁紙に合わせてテーマカラーが変わります。オフ時や非対応端末では標準のブルーテーマを使います。
- **フルスクリーンのライセンス画面** — **「オープンソースライセンス」** でアプリ本体と利用ライブラリのライセンスをまとめて一覧表示し、各ライセンスの本文を閲覧・コピーできます。
- **release APK の軽量化** — R8 によるコード縮小とリソース縮小を有効にし、収録する言語を日本語と英語に限定しました。Kotlin / AndroidX 製のアプリで、ネイティブ `.so` は含みません。

## 構成

- `module/` は KernelSU / APatch / Magisk 共通のモジュールです（`module.prop`、`customize.sh`、`service.sh`、`daemon.sh`、`common.sh`、`apply.sh`、`action.sh`、`uninstall.sh`）。
- `app/` は Kotlin 製の Material 3 管理アプリです（`net.ryuya_dev.galaxygamediet`）。
- `scripts/build-zip.py` は単体モジュール ZIP と `SHA256SUMS.txt` を `dist/` に生成します。署名済みの `app-release.apk` があれば、同じ場所にコピーしてチェックサムの対象に含めます。

## ビルド

APK のビルド時に Gradle タスク `packageModuleAsset` が Python 3 を使って内蔵 ZIP を自動生成します。署名済み APK を作るには、署名設定ファイルのパスを `GALAXY_GAME_DIET_SIGNING_PROPS` に指定するか、既定の `~/.android/keystores/galaxy-game-diet-signing.properties` に配置します。

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## ライセンス・関連リンク

[MIT License](LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)
