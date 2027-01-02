# Galaxy Game Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-game-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-game-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-game-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-game-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-game-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-game-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · **Português (Brasil)** · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Game Diet é um módulo root e app gerenciador para Samsung Galaxy com One UI. **Sem modificar os jogos**, ajusta CPU, memória e I/O apenas enquanto um jogo selecionado está em primeiro plano para reduzir throttling térmico e engasgos, restaurando automaticamente os valores anteriores ao sair.

- **SO suportado** · Android 17 (API 37) ou superior (`minSdk 37` / `targetSdk 37`)
- **Root necessário** · KernelSU, APatch ou Magisk

## Download e instalação

O APK de lançamento assinado já traz o módulo root (`galaxy_game_diet.zip`) embutido nos assets — basta instalar o APK.

1. Instale o APK assinado pelo [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) ou em [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases).
2. Abra o Galaxy Game Diet e conceda permissão de superusuário no seu gerenciador de root.
3. Se o módulo ainda não estiver instalado, toque em **Instalar módulo embutido**. O app instala automaticamente via KernelSU (`ksud`), APatch (`apd`) ou Magisk (`magisk`).
4. O daemon inicia a detecção imediatamente **sem reiniciar**. Verifique se **Módulo / Daemon** exibe **Monitorando**.

### Atualização do módulo e instalação manual

- **Atualização automática** — Ao abrir o app após atualizar o APK, um módulo ativo com `versionCode` menor que o embutido é atualizado automaticamente (módulos desativados são ignorados).
- **Tentar novamente** — Se a atualização automática falhar, toque em **Atualizar módulo**.
- **Instalação manual via ZIP** — Também é possível instalar pelo gerenciador de root o ZIP avulso em [Releases](https://github.com/OneUI-Mods/galaxy-game-diet/releases) ou gerado por `scripts/build-zip.py`.

## Otimizações para jogos

- **Detecção leve e restauração automática**
  - O daemon identifica o jogo em primeiro plano por `/dev/cpuctl/top-app/cgroup.procs` e `/proc/<pid>/cmdline`, mantendo configurações, PIDs e lista de jogos em cache na memória para polling sem fork em espera e tela desligada.
  - Suporta múltiplos backlights (considera a tela ligada se qualquer um estiver aceso). Reduz a frequência para 5 segundos em ociosidade e 30 segundos com a tela apagada para poupar bateria, recarregando a lista somente quando `packages.xml` muda.
  - Ao sair do jogo, voltar à tela inicial ou apagar a tela, restaura CPU, VM, I/O e valores `nice` salvos antes da partida (incluindo ajustes do `Galaxy Memory Diet`), com bloqueio exclusivo e recuperação automática de boost interrompido.
- **Folga térmica de CPU e menor latência**
  - Define `top-app/cpu.uclamp.latency_sensitive = 1` para priorizar baixa latência no app em foco.
  - Impõe limite em `system-background/cpu.uclamp.max` (recomendado `35%`).
  - Quando disponíveis, limita `restricted/cpus` a dois núcleos permitidos e ativos com o menor valor de `cpu_capacity`.
- **Prioridade para threads principais e de renderização (`thread_boost`)**
  - Eleva no kernel a prioridade de threads centrais da Unity/Unreal (`UnityMain`, `UnityGfxDeviceW`, `Vulkan Submission`, `RenderThread` etc.) sem alterar o jogo. Threads já em `nice = -4` ou superior não são alteradas, e os valores originais são restaurados ao sair.
- **Perfil VM / I/O para jogabilidade mais fluida**
  - Reduz `vm.swappiness` (recomendado `15`), define `vm.stat_interval = 60` e UFS/eMMC `read_ahead_kb = 128` durante a partida para reduzir travamentos causados pelo `kswapd0`.
- **Limpeza segura de memória ao abrir o jogo (duas opções independentes)**
  - **Limpar apps em cache em segundo plano** (`am kill-all`): encerra processos em cache preservando notificações, teclado e launcher.
  - **Liberar cache Slab obsoleto** (`drop_caches=2`): libera caches dentry/inode sem encerrar aplicativos.
- **Gerenciamento de jogos alvo**
  - Detecta jogos automaticamente via `CATEGORY_GAME` ou `GameManagerService`, permitindo adicionar ou excluir qualquer app manualmente.

## Destaques do gerenciador

- **Material 3 e Material You** — Interface padronizada em Material 3 com **Material You (Dynamic Color)** seguindo o papel de parede em aparelhos compatíveis.
- **Visualizador de licenças em tela cheia** — A tela **Licenças de código aberto** reúne as licenças do app e das bibliotecas com leitura e cópia do texto completo.
- **APK de lançamento enxuto** — R8 compacta código e recursos e mantém apenas os 10 idiomas suportados; app em Kotlin / AndroidX sem bibliotecas nativas `.so`.

## Idiomas suportados

A interface do gerenciador oferece suporte a 10 idiomas:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Você pode escolher o idioma individualmente nas configurações de idioma por aplicativo do Android 13+ (**Configurações → Aplicativos → Galaxy Game Diet → Idioma**).

## Estrutura do projeto

- `module/` — Módulo compartilhado por KernelSU, APatch e Magisk (`module.prop`, `customize.sh`, `service.sh`, `daemon.sh`, `common.sh`, `apply.sh`, `action.sh`, `uninstall.sh`).
- `app/` — App gerenciador Material 3 em Kotlin (`net.ryuya_dev.galaxygamediet`).
- `scripts/build-zip.py` — Gera o ZIP avulso e `SHA256SUMS.txt` em `dist/`, copiando também o `app-release.apk` assinado quando presente.

## Compilação

Requer Android SDK 37.2, Build Tools 37.0.0, JDK 17+ e Python 3. A tarefa Gradle `packageModuleAsset` gera o ZIP embutido automaticamente via Python 3. Para compilar um APK assinado, aponte `GALAXY_GAME_DIET_SIGNING_PROPS` para seu arquivo de assinatura ou coloque-o em `~/.android/keystores/galaxy-game-diet-signing.properties`.

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

## Licença e links

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-game-diet/issues)

## Apoie o desenvolvimento

Se este projeto é útil para você, considere apoiar meu trabalho pelo [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoie o desenvolvimento](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
