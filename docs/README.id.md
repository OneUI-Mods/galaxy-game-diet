# Galaxy Game Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-game-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-game-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-game-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-game-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-game-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-game-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · **Bahasa Indonesia** · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Game Diet adalah modul root dan aplikasi pengelola untuk perangkat Samsung Galaxy dengan One UI. **Tanpa memodifikasi game**, modul ini menyesuaikan CPU, memori, dan I/O hanya saat game target berada di latar depan guna mengurangi thermal throttling dan patah-patah, lalu mengembalikan pengaturan semula secara otomatis saat game ditutup.

- **OS yang didukung** · Android 17 (API 37) atau lebih baru (`minSdk 37` / `targetSdk 37`)
- **Akses root** · KernelSU, APatch, atau Magisk

## Unduh dan instal

APK rilis bertanda tangan sudah menyertakan modul root (`galaxy_game_diet.zip`) di dalam asetnya, sehingga cukup menginstal APK saja.

1. Instal APK rilis bertanda tangan dari [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) atau [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases).
2. Buka Galaxy Game Diet dan berikan izin superuser di pengelola root Anda.
3. Jika modul belum terpasang, ketuk **Instal modul bawaan**. Aplikasi akan memasangnya melalui KernelSU (`ksud`), APatch (`apd`), atau Magisk (`magisk`).
4. Daemon langsung aktif mendeteksi game **tanpa perlu reboot**. Pastikan **Modul / Daemon** menampilkan **Memantau**.

### Pembaruan modul dan pemasangan manual

- **Pembaruan otomatis** — Buka aplikasi setelah memperbarui APK; modul aktif dengan `versionCode` lebih rendah dari versi bawaan akan diperbarui otomatis (modul nonaktif dilewati).
- **Coba lagi** — Jika pembaruan otomatis gagal, ketuk **Perbarui modul**.
- **Pemasangan ZIP manual** — Anda juga dapat memasang ZIP mandiri dari [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) atau hasil `scripts/build-zip.py` melalui pengelola root.

## Optimasi game

- **Deteksi game ringan & pemulihan otomatis**
  - Daemon mengenali game latar depan lewat `/dev/cpuctl/top-app/cgroup.procs` dan `/proc/<pid>/cmdline`, menyimpan pengaturan, PID, dan daftar game di memori untuk polling zero-fork saat siaga maupun layar mati.
  - Mendukung banyak backlight (layar dianggap menyala jika salah satunya menyala). Interval diperpanjang menjadi 5 detik saat idle dan 30 detik saat layar mati untuk menekan wakeup, serta hanya memuat ulang daftar game saat `packages.xml` berubah.
  - Saat keluar dari game, kembali ke Beranda, atau mematikan layar, daemon memulihkan nilai CPU, VM, I/O, dan `nice` thread sebelum bermain (termasuk nilai `Galaxy Memory Diet`), dilindungi kunci eksklusif serta pemulihan otomatis bila boost terputus.
- **Ruang termal CPU & latensi lebih rendah**
  - Menetapkan `top-app/cpu.uclamp.latency_sensitive = 1` untuk memprioritaskan latensi rendah.
  - Membatasi `system-background/cpu.uclamp.max` (disarankan `35%`).
  - Jika tersedia, membatasi `restricted/cpus` ke dua inti aktif yang diizinkan dengan nilai `cpu_capacity` terendah.
- **Peningkatan prioritas thread utama & render (`thread_boost`)**
  - Menaikkan prioritas penjadwalan kernel untuk thread penting Unity/Unreal (`UnityMain`, `UnityGfxDeviceW`, `Vulkan Submission`, `RenderThread`, dll.) tanpa mengubah file game. Thread yang sudah berada di `nice = -4` atau lebih tinggi tidak diubah, dan nilai `nice` awal dipulihkan saat selesai bermain.
- **Profil VM / I/O lebih mulus**
  - Menurunkan `vm.swappiness` (disarankan `15`), mengatur `vm.stat_interval = 60`, serta UFS/eMMC `read_ahead_kb = 128` saat bermain untuk mengurangi lag akibat `kswapd0`.
- **Pembersihan memori aman saat game dibuka (dua sakelar terpisah)**
  - **Bersihkan aplikasi latar belakang dalam cache** (`am kill-all`): menghentikan proses cache tanpa mengganggu notifikasi, IME, dan peluncur.
  - **Bebaskan cache Slab lama** (`drop_caches=2`): membebaskan cache dentry/inode tanpa menutup aplikasi.
- **Pengelolaan game target**
  - Mengenali game otomatis lewat `CATEGORY_GAME` atau `GameManagerService`, serta mendukung penambahan atau pengecualian manual.

## Keunggulan aplikasi pengelola

- **Material 3 dan Material You** — Tampilan seragam Material 3 dengan **Material You (Dynamic Color)** yang mengikuti warna wallpaper pada perangkat yang mendukung.
- **Penampil lisensi layar penuh** — Layar **Lisensi sumber terbuka** memuat lisensi aplikasi dan pustaka secara terpadu lengkap dengan salin teks.
- **APK rilis ringkas** — R8 mengecilkan kode dan sumber daya serta hanya menyertakan 10 bahasa yang didukung; aplikasi Kotlin / AndroidX tanpa pustaka native `.so`.

## Bahasa yang didukung

Antarmuka aplikasi pengelola mendukung 10 bahasa:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Anda dapat mengganti bahasa khusus aplikasi melalui pengaturan bahasa per aplikasi Android 13+ (**Pengaturan → Aplikasi → Galaxy Game Diet → Bahasa**).

## Struktur proyek

- `module/` — Modul bersama untuk KernelSU, APatch, dan Magisk (`module.prop`, `customize.sh`, `service.sh`, `daemon.sh`, `common.sh`, `apply.sh`, `action.sh`, `uninstall.sh`).
- `app/` — Aplikasi pengelola Material 3 dalam Kotlin (`net.ryuya_dev.galaxygamediet`).
- `scripts/build-zip.py` — Membuat ZIP mandiri dan `SHA256SUMS.txt` di `dist/`, serta menyalin `app-release.apk` bertanda tangan bila tersedia.

## Build

Memerlukan Android SDK 37.2, Build Tools 37.0.0, JDK 17+, dan Python 3. Tugas Gradle `packageModuleAsset` otomatis membuat ZIP bawaan dengan Python 3. Untuk APK bertanda tangan, atur `GALAXY_GAME_DIET_SIGNING_PROPS` ke berkas properti tanda tangan Anda atau letakkan di `~/.android/keystores/galaxy-game-diet-signing.properties`.

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## Lisensi dan tautan

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)

## Dukung pengembangan

Jika proyek ini bermanfaat bagi Anda, Anda bisa mendukung pengembangannya melalui [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Dukung pengembangan](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
