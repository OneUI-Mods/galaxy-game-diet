# Galaxy Game Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-game-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-game-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-game-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-game-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-game-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-game-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · **Español**

Galaxy Game Diet es un módulo root y app administradora para dispositivos Samsung Galaxy con One UI. **Sin modificar el juego**, ajusta la CPU, la memoria y la E/S únicamente mientras un juego objetivo está en primer plano para reducir el throttling térmico y los tirones, y restaura automáticamente los ajustes previos al salir.

- **SO compatible** · Android 17 (API 37) o posterior (`minSdk 37` / `targetSdk 37`)
- **Root necesario** · KernelSU, APatch o Magisk

## Descarga e instalación

El APK de lanzamiento firmado ya incluye el módulo root (`galaxy_game_diet.zip`) en sus recursos; solo necesitas instalar el APK.

1. Instala el APK firmado desde [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) o [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases).
2. Abre Galaxy Game Diet y concede acceso de superusuario en tu gestor de root.
3. Si el módulo no está instalado, toca **Instalar módulo integrado**. La app lo instala mediante KernelSU (`ksud`), APatch (`apd`) o Magisk (`magisk`).
4. El demonio comienza a detectar juegos de inmediato **sin reiniciar**. Comprueba que **Módulo / Demonio** muestre **Supervisando**.

### Actualizaciones del módulo e instalación manual

- **Actualización automática** — Abre la app tras actualizar el APK; si el `versionCode` de un módulo activo es inferior al integrado, se actualiza automáticamente (los módulos desactivados se omiten).
- **Reintentar** — Si falla la actualización automática, toca **Actualizar módulo**.
- **Instalación manual de ZIP** — También puedes instalar el ZIP independiente de [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) o el generado con `scripts/build-zip.py` desde tu gestor de root.

## Optimizaciones para juegos

- **Detección ligera y restauración automática**
  - El demonio identifica el juego en primer plano mediante `/dev/cpuctl/top-app/cgroup.procs` y `/proc/<pid>/cmdline`, almacenando en caché ajustes, PID y lista de juegos en memoria para un sondeo sin forks en reposo y con pantalla apagada.
  - Compatible con múltiples retroiluminaciones (considera la pantalla encendida si cualquiera está activa). Espacia el sondeo a 5 segundos en reposo y 30 segundos con la pantalla apagada para reducir despertares, y solo recarga la lista cuando cambia `packages.xml`.
  - Al salir del juego, volver al inicio o apagar la pantalla, restaura los valores de CPU, VM, E/S y `nice` guardados antes de jugar (incluidos los de `Galaxy Memory Diet`), con bloqueo exclusivo y recuperación automática ante interrupciones.
- **Margen térmico de CPU y menor latencia**
  - Activa `top-app/cpu.uclamp.latency_sensitive = 1` para priorizar baja latencia en primer plano.
  - Limita `system-background/cpu.uclamp.max` (recomendado `35%`).
  - Limita `restricted/cpus` a dos núcleos permitidos y activos con el menor valor de `cpu_capacity`, si hay dos disponibles.
- **Impulso de prioridad para hilos principales y de render (`thread_boost`)**
  - Eleva en el kernel la prioridad de hilos clave de Unity/Unreal (`UnityMain`, `UnityGfxDeviceW`, `Vulkan Submission`, `RenderThread`, etc.) sin alterar el juego. No modifica hilos que ya estén en `nice = -4` o superior y restaura el valor `nice` original al terminar.
- **Perfil VM / E/S para mayor fluidez**
  - Durante el juego reduce `vm.swappiness` (recomendado `15`), fija `vm.stat_interval = 60` y UFS/eMMC `read_ahead_kb = 128` para disminuir los tirones provocados por `kswapd0`.
- **Limpieza segura de memoria al iniciar un juego (dos interruptores independientes)**
  - **Limpiar apps en caché en segundo plano** (`am kill-all`): detiene procesos en caché manteniendo notificaciones, teclado y lanzador.
  - **Liberar caché Slab obsoleta** (`drop_caches=2`): libera caché dentry/inode sin cerrar aplicaciones.
- **Gestión de juegos objetivo**
  - Detecta juegos automáticamente mediante `CATEGORY_GAME` o `GameManagerService`, y permite incluir o excluir cualquier app manualmente.

## Aspectos destacados de la app

- **Material 3 y Material You** — Interfaz uniforme en Material 3 con **Material You (Dynamic Color)** adaptado al fondo de pantalla en dispositivos compatibles.
- **Visor de licencias a pantalla completa** — **Licencias de código abierto** agrupa las licencias de la app y sus bibliotecas con lectura y copia del texto completo.
- **APK de lanzamiento reducido** — R8 reduce código y recursos e incluye solo los 10 idiomas compatibles; app Kotlin / AndroidX sin bibliotecas nativas `.so`.

## Idiomas compatibles

La interfaz de la app administradora es compatible con 10 idiomas:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Puedes cambiar el idioma de forma independiente mediante los ajustes de idioma por aplicación de Android 13+ (**Ajustes → Aplicaciones → Galaxy Game Diet → Idioma**).

## Estructura del proyecto

- `module/` — Módulo compartido para KernelSU, APatch y Magisk (`module.prop`, `customize.sh`, `service.sh`, `daemon.sh`, `common.sh`, `apply.sh`, `action.sh`, `uninstall.sh`).
- `app/` — App administradora Material 3 en Kotlin (`net.ryuya_dev.galaxygamediet`).
- `scripts/build-zip.py` — Crea el ZIP independiente y `SHA256SUMS.txt` en `dist/`, copiando también el `app-release.apk` firmado si existe.

## Compilación

Requiere Android SDK 37.2, Build Tools 37.0.0, JDK 17+ y Python 3. Durante la compilación del APK, la tarea Gradle `packageModuleAsset` genera automáticamente el ZIP integrado con Python 3. Para compilar un APK firmado, define `GALAXY_GAME_DIET_SIGNING_PROPS` o coloca el archivo en `~/.android/keystores/galaxy-game-diet-signing.properties`.

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## Licencia y enlaces

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)

## Apoya el desarrollo

Si este proyecto te resulta útil, puedes apoyar mi trabajo a través de [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoya el desarrollo](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
