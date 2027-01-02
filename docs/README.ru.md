# Galaxy Game Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-game-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-game-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-game-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-game-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-game-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-game-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · **Русский** · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Game Diet — root-модуль и приложение-менеджер для Samsung Galaxy / One UI. **Не модифицируя сами игры**, он настраивает CPU, память и I/O только пока целевая игра находится на переднем плане, снижая троттлинг и микрофризы, а после выхода автоматически восстанавливает прежние параметры.

- **Поддерживаемая ОС** · Android 17 (API 37) или выше (`minSdk 37` / `targetSdk 37`)
- **Требуемый root** · KernelSU, APatch или Magisk

## Загрузка и установка

Подписанный релизный APK уже содержит встроенный root-модуль (`galaxy_game_diet.zip`), поэтому достаточно установить только APK.

1. Установите подписанный релизный APK через [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) или [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases).
2. Откройте Galaxy Game Diet и выдайте права суперпользователя в root-менеджере.
3. Если модуль ещё не установлен, нажмите **Установить встроенный модуль**. Приложение установит его через KernelSU (`ksud`), APatch (`apd`) или Magisk (`magisk`).
4. Демон запустится сразу **без перезагрузки** и начнёт отслеживать игры. Убедитесь, что в поле **Модуль / Демон** отображается **Наблюдение**.

### Обновление модуля и ручная установка

- **Автообновление** — после обновления APK откройте приложение: если `versionCode` активного модуля ниже встроенного, он обновится автоматически (отключённые модули пропускаются).
- **Повтор** — при ошибке автообновления нажмите **Обновить модуль**.
- **Ручная установка ZIP** — можно также установить автономный ZIP из [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) или собранный скриптом `scripts/build-zip.py`.

## Оптимизации для игр

- **Низконагрузочное автоопределение игр и автоматический откат**
  - Демон определяет активную игру по `/dev/cpuctl/top-app/cgroup.procs` и `/proc/<pid>/cmdline`, кэшируя настройки, PID и список игр в памяти для опроса без порождения процессов (zero-fork) в простое и при выключенном экране.
  - Поддерживается несколько контроллеров подсветки (экран считается включённым, если светится хотя бы один). Интервал опроса снижается до 5 секунд в простое и 30 секунд при выключенном экране, а список игр перечитывается только при изменении `packages.xml`.
  - При выходе из игры, возврате на рабочий стол или выключении экрана восстанавливаются сохранённые параметры CPU, VM, I/O и приоритеты `nice` (включая настройки `Galaxy Memory Diet`). Эксклюзивная блокировка и восстановление после прерванного буста обеспечивают стабильность.
- **Тепловой запас CPU и снижение задержек**
  - Задаёт `top-app/cpu.uclamp.latency_sensitive = 1` для приоритета низкой задержки.
  - Ограничивает `system-background/cpu.uclamp.max` (рекомендуется `35%`).
  - Если доступны два разрешённых активных ядра с минимальным значением `cpu_capacity`, ограничивает `restricted/cpus` этими ядрами.
- **Повышение приоритета потоков рендера и логики (`thread_boost`)**
  - Без вмешательства в файлы игры повышает приоритет ключевых потоков Unity/Unreal (`UnityMain`, `UnityGfxDeviceW`, `Vulkan Submission`, `RenderThread` и др.) на уровне ядра. Потоки с приоритетом `nice = -4` и выше не затрагиваются, а после выхода из игры исходные значения `nice` восстанавливаются.
- **Профиль VM / I/O против микрофризов**
  - Во время игры снижает `vm.swappiness` (рекомендуется `15`), устанавливает `vm.stat_interval = 60` и UFS/eMMC `read_ahead_kb = 128`, уменьшая подвисания из-за `kswapd0`.
- **Безопасная очистка памяти при запуске игры (2 независимых переключателя)**
  - **Очистка кэшированных фоновых приложений** (`am kill-all`) завершает кэшированные фоновые процессы, не трогая уведомления, клавиатуру и лаунчер.
  - **Освобождение кэша Slab** (`drop_caches=2`) освобождает кэш dentry/inode без закрытия приложений.
- **Управление списком игр**
  - Игры распознаются автоматически по `CATEGORY_GAME` или `GameManagerService`; любые приложения можно вручную добавить или исключить в менеджере.

## Особенности приложения-менеджера

- **Material 3 и Material You** — единый интерфейс Material 3; на поддерживаемых устройствах переключатель **Material You (Dynamic Color)** подстраивает цвета под обои.
- **Полноэкранный просмотр лицензий** — раздел **Лицензии открытого ПО** объединяет лицензии приложения и библиотек с чтением и копированием текста.
- **Компактный релизный APK** — R8 сжимает код и ресурсы и сохраняет только 10 поддерживаемых языков; приложение на Kotlin / AndroidX не содержит нативных библиотек `.so`.

## Поддерживаемые языки

Интерфейс приложения-менеджера поддерживает 10 языков:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Язык приложения можно выбрать отдельно в настройках Android 13+ (**Настройки → Приложения → Galaxy Game Diet → Язык**).

## Структура проекта

- `module/` — общий модуль для KernelSU, APatch и Magisk (`module.prop`, `customize.sh`, `service.sh`, `daemon.sh`, `common.sh`, `apply.sh`, `action.sh`, `uninstall.sh`).
- `app/` — приложение-менеджер Material 3 на Kotlin (`net.ryuya_dev.galaxygamediet`).
- `scripts/build-zip.py` — создаёт автономный ZIP-модуль и `SHA256SUMS.txt` в `dist/`, а также копирует туда подписанный `app-release.apk` при его наличии.

## Сборка

Требуются Android SDK 37.2, Build Tools 37.0.0, JDK 17+ и Python 3. Во время сборки APK задача Gradle `packageModuleAsset` автоматически собирает встроенный ZIP с помощью Python 3. Для подписи укажите путь в `GALAXY_GAME_DIET_SIGNING_PROPS` или разместите файл по пути `~/.android/keystores/galaxy-game-diet-signing.properties`.

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## Лицензия и ссылки

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)

## Поддержать разработку

Если этот проект вам полезен, вы можете поддержать мою работу через [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Поддержать разработку](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
