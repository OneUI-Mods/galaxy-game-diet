# Galaxy Game Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-game-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-game-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-game-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-game-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-game-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-game-diet/releases/latest)

**日本語** · [English](README.en.md) · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

Galaxy Game Diet は Samsung Galaxy / One UI 向けのルートモジュールと管理アプリです。**ゲーム本体を改変せず**、対象ゲームが前面にある間だけ CPU・メモリ・I/O を調整して、発熱による性能低下やカクつきを抑えます。ゲームを離れると、保存した設定に自動で戻します。

- **対応 OS** · Android 17（API 37）以降（`minSdk 37` / `targetSdk 37`）
- **必要な root 環境** · KernelSU / APatch / Magisk のいずれか

## 入手・導入手順

署名済み release APK のアセットにルートモジュール（`galaxy_game_diet.zip`）を内蔵しているため、APK だけで導入できます。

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
  - デーモンは `/dev/cpuctl/top-app/cgroup.procs` と `/proc/<pid>/cmdline` から前面のゲームを識別します。設定・PID・対象ゲーム一覧をメモリにキャッシュし、通常待機時・画面オフ時の検知処理では外部コマンドを起動しません（ゼロフォーク・ポーリング）。
  - 複数のバックライトに対応し、1 つでも点灯していれば画面オンと判定します。通常アイドル時は 5 秒間隔、画面消灯中は 30 秒間隔へ待機を延ばしてウェイクアップを抑え、`packages.xml` の更新を検知したときだけ対象ゲーム一覧を再読み込みします。
  - ゲーム終了、ホームへの復帰、画面オフを検知すると、CPU・VM・I/O・スレッド `nice` 値の設定をゲーム開始前の値に戻します。`Galaxy Memory Diet` が設定した値も復元し、排他ロック保護とブースト中断からの自動復旧により安全な状態を維持します。
- **ゲーム側に CPU の熱枠を確保し、遅延を軽減**
  - `top-app/cpu.uclamp.latency_sensitive = 1` で前面アプリの低遅延処理を優先します。
  - `system-background/cpu.uclamp.max` に上限を設定します（推奨 `35%`）。
  - 許可済みでオンラインのコアから、端末の `cpu_capacity` が最小の 2 コアを `restricted/cpus` に指定します。性能情報が不足する場合や候補が 2 つ未満の場合は変更しません。
- **描画・メインスレッドの優先度引き上げ（`thread_boost`）**
  - ゲーム本体を変更せず、Unity / Unreal の主要スレッド（`UnityMain`、`UnityGfxDeviceW`、`Vulkan Submission`、`RenderThread` など）の優先度をカーネル側で引き上げます。すでに目標の `nice = -4` 以上の優先度なら変更せず、繰り返し適用しても効果は重複しません。ゲーム終了時は元の `nice` 値へ戻します。
- **スタッターを抑える VM / I/O プロファイル**
  - ゲーム中は `vm.swappiness` を下げ（推奨 `15`）、`vm.stat_interval = 60`、UFS/eMMC の `read_ahead_kb = 128` を設定して、`kswapd0` によるカクつきを抑えます。
- **ゲーム開始時の安全なメモリ確保（独立した 2 つのトグル）**
  - **キャッシュ済み裏アプリの整理**（`am kill-all`）は、通知・IME・ランチャーを維持しながら、キャッシュ済みのバックグラウンドプロセスを終了します。
  - **不要 Slab の回収**（`drop_caches=2`）は、アプリを終了せずに回収可能な dentry / inode キャッシュを解放します。
- **対象ゲームの管理**
  - Android の `CATEGORY_GAME` または `GameManagerService` の登録情報からゲームを自動認識します。管理アプリで任意のアプリを手動で追加・除外できます。

## 管理アプリの特徴

- **Material 3 と Material You** — 画面全体を Material 3 で統一しています。対応端末で **Material You（Dynamic Color）** をオンにすると、壁紙に合わせてテーマカラーが変わります。オフ時や非対応端末では標準のブルーテーマを使います。
- **フルスクリーンのライセンス画面** — **「オープンソースライセンス」** でアプリ本体と利用ライブラリのライセンスをまとめて一覧表示し、各ライセンスの本文を閲覧・コピーできます。
- **release APK の軽量化** — R8 によるコード縮小とリソース縮小を有効にし、収録する言語を対応する 10 言語に限定しています。Kotlin / AndroidX 製のアプリで、ネイティブ `.so` は含みません。

## 対応言語

管理アプリの UI は以下の 10 言語に対応しています。

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Android 13 以降の OS「アプリの言語」設定（**設定 → アプリ → Galaxy Game Diet → 言語**）からアプリ単位で言語を切り替えられます。

## 構成

- `module/` は KernelSU / APatch / Magisk 共通のモジュールです（`module.prop`、`customize.sh`、`service.sh`、`daemon.sh`、`common.sh`、`apply.sh`、`action.sh`、`uninstall.sh`）。
- `app/` は Kotlin 製の Material 3 管理アプリです（`net.ryuya_dev.galaxygamediet`）。
- `scripts/build-zip.py` は単体モジュール ZIP と `SHA256SUMS.txt` を `dist/` に生成します。署名済みの `app-release.apk` があれば、同じ場所にコピーしてチェックサムの対象に含めます。

## ビルド

Android SDK 37.2、Build Tools 37.0.0、JDK 17 以上と Python 3 が必要です。APK のビルド時に Gradle タスク `packageModuleAsset` が Python 3 を使って内蔵 ZIP を自動生成します。署名済み APK を作るには、署名設定ファイルのパスを `GALAXY_GAME_DIET_SIGNING_PROPS` に指定するか、既定の `~/.android/keystores/galaxy-game-diet-signing.properties` に配置します。

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## ライセンス・関連リンク

[MIT License](LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)

## 開発を応援する

このプロジェクトが役に立ったら、[GitHub Sponsors](https://github.com/sponsors/ryuya0124) で開発を応援していただけるとうれしいです。

[![開発を応援する](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
