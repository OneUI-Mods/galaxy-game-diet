# Galaxy Game Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-game-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-game-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-game-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-game-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-game-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-game-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · **Türkçe** · [Español](README.es.md)

Galaxy Game Diet, One UI çalıştıran Samsung Galaxy cihazlar için bir root modülü ve yönetim uygulamasıdır. **Oyunu değiştirmeden** yalnızca hedef oyun ön plandayken CPU, bellek ve I/O ayarlarını düzenleyerek ısınma kaynaklı performans düşüşünü ve takılmaları azaltır; oyundan çıkıldığında önceki ayarları otomatik geri yükler.

- **Desteklenen OS** · Android 17 (API 37) veya üzeri (`minSdk 37` / `targetSdk 37`)
- **Gerekli root ortamı** · KernelSU, APatch veya Magisk

## İndirme ve kurulum

İmzalı sürüm APK’sı root modülünü (`galaxy_game_diet.zip`) içinde barındırır; kurulum için yalnızca APK yeterlidir.

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) veya [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) üzerinden imzalı sürüm APK’sını kurun.
2. Galaxy Game Diet’i açıp root yöneticinizde süper kullanıcı izni verin.
3. Modül kurulu değilse **Yerleşik modülü kur**’a dokunun. Uygulama KernelSU (`ksud`), APatch (`apd`) veya Magisk (`magisk`) ile kurulumu yapar.
4. Arka plan servisi **yeniden başlatma gerekmeden** hemen çalışır. **Modül / Arka plan servisi** alanında **İzleniyor** yazdığını doğrulayın.

### Modül güncelleme ve manuel kurulum

- **Otomatik güncelleme** — APK güncellendikten sonra uygulamayı açın; etkin modülün `versionCode` değeri yerleşik sürümden düşükse otomatik güncellenir (devre dışı modüller atlanır).
- **Yeniden dene** — Otomatik güncelleme başarısız olursa **Modülü güncelle**’ye dokunun.
- **Manuel ZIP kurulumu** — [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) sayfasındaki bağımsız ZIP’i veya `scripts/build-zip.py` çıktısını root yöneticinizden de kurabilirsiniz.

## Oyun optimizasyonları

- **Düşük yüklü otomatik oyun algılama ve otomatik geri yükleme**
  - Servis, ön plandaki oyunu `/dev/cpuctl/top-app/cgroup.procs` ve `/proc/<pid>/cmdline` üzerinden belirler; ayarları, PID’leri ve oyun listesini bellekte önbelleğe alarak bekleme ve ekran kapalı durumlarında harici süreç açmadan (zero-fork) çalışır.
  - Çoklu arka aydınlatmayı destekler (herhangi biri açıksa ekran açık sayılır). Boşta 5 saniye, ekran kapalıyken 30 saniye aralığa geçerek uyandırmaları azaltır ve yalnızca `packages.xml` değiştiğinde oyun listesini yeniler.
  - Oyundan çıkıldığında, ana ekrana dönüldüğünde veya ekran kapandığında oyun öncesi CPU, VM, I/O ve iş parçacığı `nice` değerlerini geri yükler (`Galaxy Memory Diet` değerleri dahil). Özel kilit koruması ve yarıda kesilen hızlandırma kurtarmasıyla güvenliği korur.
- **Oyunlar için CPU termal payı ve düşük gecikme**
  - Ön plan uygulaması için `top-app/cpu.uclamp.latency_sensitive = 1` ayarlar.
  - `system-background/cpu.uclamp.max` üst sınırını uygular (önerilen `%35`).
  - Uygun olduğunda `restricted/cpus` değerini izin verilen çevrimiçi çekirdekler arasından en düşük `cpu_capacity` değerine sahip iki çekirdekle sınırlar.
- **Çizim ve ana iş parçacığı öncelik artırımı (`thread_boost`)**
  - Oyuna müdahale etmeden Unity/Unreal temel iş parçacıklarının (`UnityMain`, `UnityGfxDeviceW`, `Vulkan Submission`, `RenderThread` vb.) çekirdek önceliğini artırır; zaten `nice = -4` veya üzerinde olanlara dokunmaz ve oyun bitince eski `nice` değerini geri yükler.
- **Takılmayı azaltan VM / I/O profili**
  - Oyun sırasında `vm.swappiness` değerini düşürür (önerilen `15`), `vm.stat_interval = 60` ve UFS/eMMC `read_ahead_kb = 128` ayarlayarak `kswapd0` kaynaklı takılmaları azaltır.
- **Oyun açılışında güvenli bellek temizliği (iki bağımsız anahtar)**
  - **Önbellekteki arka plan uygulamalarını temizle** (`am kill-all`): bildirimler, klavye ve başlatıcıyı koruyarak önbellekli süreçleri sonlandırır.
  - **Eski Slab önbelleğini temizle** (`drop_caches=2`): uygulama kapatmadan dentry/inode önbelleğini boşaltır.
- **Hedef oyun yönetimi**
  - Android `CATEGORY_GAME` veya `GameManagerService` kayıtlarıyla oyunları otomatik tanır; yönetim uygulamasından herhangi bir uygulamayı manuel ekleyip çıkarabilirsiniz.

## Yönetim uygulaması öne çıkanları

- **Material 3 ve Material You** — Tutarlı Material 3 arayüzü ve desteklenen cihazlarda duvar kağıdına uyan **Material You (Dynamic Color)** desteği.
- **Tam ekran lisans görüntüleyici** — **Açık kaynak lisansları** ekranı uygulama ve kitaplık lisanslarını bir arada listeler ve kopyalamaya olanak tanır.
- **Hafif sürüm APK’sı** — R8 kod/kaynak küçültme uygular ve yalnızca desteklenen 10 dil kaynağını içerir; yerel `.so` barındırmayan Kotlin / AndroidX uygulamasıdır.

## Desteklenen diller

Yönetim uygulaması arayüzü şu 10 dili destekler:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Android 13+ uygulama bazlı dil ayarları (**Ayarlar → Uygulamalar → Galaxy Game Diet → Dil**) üzerinden uygulama dilini ayrı olarak seçebilirsiniz.

## Proje yapısı

- `module/` — KernelSU, APatch ve Magisk için ortak modül (`module.prop`, `customize.sh`, `service.sh`, `daemon.sh`, `common.sh`, `apply.sh`, `action.sh`, `uninstall.sh`).
- `app/` — Kotlin ile yazılmış Material 3 yönetim uygulaması (`net.ryuya_dev.galaxygamediet`).
- `scripts/build-zip.py` — `dist/` içine bağımsız modül ZIP’i ve `SHA256SUMS.txt` üretir; imzalı `app-release.apk` varsa onu da kopyalayıp sağlama toplamına ekler.

## Derleme

Android SDK 37.2, Build Tools 37.0.0, JDK 17+ ve Python 3 gereklidir. APK derlemesi sırasında `packageModuleAsset` Gradle görevi yerleşik ZIP’i Python 3 ile otomatik üretir. İmzalı APK için `GALAXY_GAME_DIET_SIGNING_PROPS` değişkenini ayarlayın veya dosyayı `~/.android/keystores/galaxy-game-diet-signing.properties` konumuna koyun.

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## Lisans ve bağlantılar

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)

## Geliştirmeye destek olun

Bu projeyi yararlı bulduysanız çalışmalarıma [GitHub Sponsors](https://github.com/sponsors/ryuya0124) üzerinden destek olabilirsiniz.

[![Geliştirmeye destek olun](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
