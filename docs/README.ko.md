# Galaxy Game Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-game-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-game-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-game-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-game-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-game-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-game-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · **한국어** · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Game Diet은 Samsung Galaxy / One UI용 루트 모듈과 관리 앱입니다. **게임 본체를 변조하지 않고** 대상 게임이 전면에서 실행되는 동안에만 CPU·메모리·I/O를 조정해 발열로 인한 성능 저하와 끊김을 줄이며, 게임을 벗어나면 기존 설정으로 자동 복원합니다.

- **지원 OS** · Android 17(API 37) 이상(`minSdk 37` / `targetSdk 37`)
- **필요한 root 환경** · KernelSU, APatch 또는 Magisk

## 다운로드 및 설치

서명된 릴리스 APK 에셋에 루트 모듈(`galaxy_game_diet.zip`)이 내장되어 있어 APK만으로 간편하게 설치할 수 있습니다.

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 또는 [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases)에서 서명된 릴리스 APK를 설치합니다.
2. Galaxy Game Diet을 열고 루트 관리 앱에서 슈퍼유저 권한을 허용합니다.
3. 모듈이 설치되어 있지 않다면 **내장 모듈 설치**를 탭합니다. 앱이 KernelSU(`ksud`), APatch(`apd`), Magisk(`magisk`) 중 하나를 사용해 자동으로 설치합니다.
4. 설치 후 **기기 재부팅 없이** 데몬이 즉시 시작되어 게임 자동 감지를 시작합니다. **모듈 / 데몬** 항목에 **감시 중**이 표시되는지 확인하세요.

### 모듈 업데이트 및 수동 설치

- **자동 업데이트** — APK를 업데이트한 뒤 앱을 열면, 활성 모듈의 `versionCode`가 내장판보다 낮을 때 자동으로 업데이트합니다(비활성 모듈 제외).
- **재시도** — 자동 업데이트에 실패하면 **모듈 업데이트**를 탭하세요.
- **ZIP 수동 설치** — [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases)의 단일 모듈 ZIP이나 `scripts/build-zip.py`로 생성한 ZIP을 루트 관리 앱에서 설치할 수도 있습니다.

## 게임 최적화

- **저부하 자동 게임 감지 및 설정 자동 복원**
  - 데몬은 `/dev/cpuctl/top-app/cgroup.procs`와 `/proc/<pid>/cmdline`으로 전면 게임을 식별합니다. 설정, PID, 대상 게임 목록을 메모리에 캐시해 대기 및 화면 꺼짐 중 외부 명령을 띄우지 않는 제로 포크 폴링으로 동작합니다.
  - 다중 백라이트를 지원하며 하나라도 켜져 있으면 화면 켜짐으로 판단합니다. 일반 유휴 시 5초, 화면 꺼짐 시 30초 간격으로 대기해 웨이크업을 줄이고, `packages.xml`이 변경될 때만 게임 목록을 다시 읽습니다.
  - 게임 종료, 홈 복귀, 화면 꺼짐을 감지하면 CPU·VM·I/O 및 스레드 `nice` 값을 게임 시작 전 상태로 복원합니다(`Galaxy Memory Diet` 설정 포함). 배타적 락 보호와 부스트 중단 자동 복구로 안전성을 유지합니다.
- **게임에 CPU 발열 여유 확보 및 지연 감소**
  - `top-app/cpu.uclamp.latency_sensitive = 1`로 전면 앱의 저지연 처리를 우선합니다.
  - `system-background/cpu.uclamp.max` 상한을 설정합니다(권장 `35%`).
  - 허용된 온라인 코어 중 `cpu_capacity`가 가장 낮은 코어가 두 개 이상이면 그중 두 개로 `restricted/cpus`를 제한합니다.
- **렌더링·메인 스레드 우선순위 상향(`thread_boost`)**
  - 게임을 변조하지 않고 커널 수준에서 Unity/Unreal 주요 스레드(`UnityMain`, `UnityGfxDeviceW`, `Vulkan Submission`, `RenderThread` 등)의 우선순위를 높입니다. 이미 목표 `nice = -4` 이상이면 변경하지 않으며, 게임 종료 시 원래 `nice` 값으로 복원합니다.
- **끊김을 줄이는 VM / I/O 프로파일**
  - 게임 중 `vm.swappiness`를 낮추고(권장 `15`), `vm.stat_interval = 60`, UFS/eMMC `read_ahead_kb = 128`을 적용해 `kswapd0`로 인한 스터터링을 완화합니다.
- **게임 시작 시 안전한 메모리 확보(독립 토글 2종)**
  - **캐시된 백그라운드 앱 정리**(`am kill-all`): 알림·IME·런처를 유지하면서 캐시된 백그라운드 프로세스만 종료합니다.
  - **불필요한 Slab 회수**(`drop_caches=2`): 앱을 종료하지 않고 회수 가능한 dentry/inode 캐시를 해제합니다.
- **대상 게임 관리**
  - Android `CATEGORY_GAME` 또는 `GameManagerService` 등록 정보로 게임을 자동 인식하며, 관리 앱에서 원하는 앱을 수동 추가·제외할 수 있습니다.

## 관리 앱 특징

- **Material 3 및 Material You** — 전체 UI를 Material 3로 통일했으며 지원 기기에서 **Material You(Dynamic Color)**를 켜면 배경화면 색상에 맞춰 테마가 변경됩니다.
- **전체 화면 라이선스 보기** — **오픈소스 라이선스**에서 앱 본체와 라이브러리의 라이선스 목록을 확인하고 전문을 복사할 수 있습니다.
- **경량 릴리스 APK** — R8 코드·리소스 축소를 적용하고 지원되는 10개 언어 리소스만 포함합니다. 순수 Kotlin / AndroidX 앱으로 네이티브 `.so`를 포함하지 않습니다.

## 지원 언어

관리 앱 UI는 다음 10개 언어를 지원합니다.

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Android 13 이상 OS의 앱별 언어 설정(**설정 → 애플리케이션 → Galaxy Game Diet → 언어**)에서 앱 단위로 언어를 전환할 수 있습니다.

## 프로젝트 구조

- `module/` — KernelSU / APatch / Magisk 공통 모듈(`module.prop`, `customize.sh`, `service.sh`, `daemon.sh`, `common.sh`, `apply.sh`, `action.sh`, `uninstall.sh`)
- `app/` — Kotlin 기반 Material 3 관리 앱(`net.ryuya_dev.galaxygamediet`)
- `scripts/build-zip.py` — 단일 모듈 ZIP과 `SHA256SUMS.txt`를 `dist/`에 생성하며 서명된 `app-release.apk`가 있으면 함께 복사·해시합니다.

## 빌드

Android SDK 37.2, Build Tools 37.0.0, JDK 17 이상 및 Python 3가 필요합니다. APK 빌드 시 Gradle 태스크 `packageModuleAsset`이 Python 3로 내장 ZIP을 자동 생성합니다. 서명 APK를 빌드하려면 `GALAXY_GAME_DIET_SIGNING_PROPS`에 서명 속성 경로를 지정하거나 `~/.android/keystores/galaxy-game-diet-signing.properties`에 배치하세요.

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## 라이선스 및 관련 링크

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)

## 개발 후원하기

이 프로젝트가 도움이 되었다면 [GitHub Sponsors](https://github.com/sponsors/ryuya0124)를 통해 개발을 후원해 주세요.

[![개발 후원하기](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
