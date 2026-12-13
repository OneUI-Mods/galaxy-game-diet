package net.ryuya_dev.galaxygamediet

import android.content.Context
import java.io.File
import java.io.IOException

enum class BundledModuleAction { NONE, INSTALL, UPDATE }

fun determineBundledModuleAction(
    snapshot: GameDietRepository.DeviceSnapshot,
    bundledVersionCode: Int,
): BundledModuleAction =
    when {
        !snapshot.hasRoot -> BundledModuleAction.NONE
        !snapshot.moduleInstalled -> BundledModuleAction.INSTALL
        !snapshot.moduleDisabled && snapshot.moduleVersionCode < bundledVersionCode ->
            BundledModuleAction.UPDATE
        else -> BundledModuleAction.NONE
    }

/**
 * Galaxy Game Diet の KernelSU モジュール状態・対象ゲーム一覧・ライブ指標を読み書きするリポジトリ。
 */
class GameDietRepository {

    /**
     * 端末のゲーム最適化状態スナップショット。
     */
    data class DeviceSnapshot(
        val hasRoot: Boolean,
        val moduleInstalled: Boolean,
        val moduleDisabled: Boolean,
        val moduleVersion: String,
        val daemonRunning: Boolean,
        val activeGame: String,
        val memAvailableKb: Long,
        val slabKb: Long,
        val gpuClockHz: Long,
        val gpuTempMilliC: Int,
        val cpuTempMilliC: Int,
        val liveTopAppLat: String,
        val liveSysbgMax: String,
        val liveRestrictedCpus: String,
        val liveSwappiness: Int,
        val liveStatInterval: Int,
        val liveReadAheadKb: Int,
        val config: GameDietConfig,
        val autoGames: Set<String>,
        val includeGames: Set<String>,
        val excludeGames: Set<String>,
        val lastEventLog: String,
        val moduleVersionCode: Int = 0,
        val pendingReboot: Boolean = false,
    ) {
        companion object {
            /** Root 未取得時のスナップショットを返す。 */
            fun noRoot(): DeviceSnapshot =
                DeviceSnapshot(
                    hasRoot = false,
                    moduleInstalled = false,
                    moduleDisabled = false,
                    moduleVersion = "",
                    daemonRunning = false,
                    activeGame = "",
                    memAvailableKb = 0L,
                    slabKb = 0L,
                    gpuClockHz = 0L,
                    gpuTempMilliC = 0,
                    cpuTempMilliC = 0,
                    liveTopAppLat = "",
                    liveSysbgMax = "",
                    liveRestrictedCpus = "",
                    liveSwappiness = -1,
                    liveStatInterval = -1,
                    liveReadAheadKb = -1,
                    config = GameDietConfig.defaults(),
                    autoGames = emptySet(),
                    includeGames = emptySet(),
                    excludeGames = emptySet(),
                    lastEventLog = "",
                )
        }
    }

    /**
     * 1 回の Root シェル呼び出しでモジュール状態・ゲームリスト・ライブ指標をまとめて取得する。
     */
    fun loadSnapshot(): DeviceSnapshot {
        if (!RootShell.hasRoot()) {
            return DeviceSnapshot.noRoot()
        }

        val script =
            """
            MOD='$MOD_DIR'
            UPD='$MOD_UPDATE_DIR'
            ACTIVE_DIR=''
            if [ -d "${'$'}UPD" ]; then
              ACTIVE_DIR="${'$'}UPD"
              echo 'MOD_PENDING=1'
            else
              if [ -d "${'$'}MOD" ]; then ACTIVE_DIR="${'$'}MOD"; fi
              echo 'MOD_PENDING=0'
            fi
            if [ -n "${'$'}ACTIVE_DIR" ]; then echo 'MOD_INSTALLED=1'; else echo 'MOD_INSTALLED=0'; fi
            if [ -f "${'$'}MOD/disable" ] || [ -f "${'$'}UPD/disable" ]; then echo 'MOD_DISABLED=1'; else echo 'MOD_DISABLED=0'; fi
            if [ -n "${'$'}ACTIVE_DIR" ] && [ -f "${'$'}ACTIVE_DIR/module.prop" ]; then
              awk -F= '/^version=/{print "MOD_VERSION=" ${'$'}2}
                       /^versionCode=/{print "MOD_VERSION_CODE=" ${'$'}2}' "${'$'}ACTIVE_DIR/module.prop" 2>/dev/null
            fi
            DAEMON_UP=0
            if [ -f '$PID_FILE' ]; then
              DPID=${'$'}(cat '$PID_FILE' 2>/dev/null)
              if [ -n "${'$'}DPID" ] && kill -0 "${'$'}DPID" 2>/dev/null; then DAEMON_UP=1; fi
            fi
            echo "DAEMON_UP=${'$'}DAEMON_UP"
            if [ -f '$ACTIVE_FILE' ]; then echo "ACTIVE_GAME=${'$'}(cat '$ACTIVE_FILE' 2>/dev/null)"; fi
            awk '/^(MemAvailable|Slab):/{gsub(":","",${'$'}1); print "MEM_" ${'$'}1 "=" ${'$'}2}' /proc/meminfo 2>/dev/null
            if [ -r /sys/class/kgsl/kgsl-3d0/gpuclk ]; then echo "GPU_CLK=${'$'}(cat /sys/class/kgsl/kgsl-3d0/gpuclk 2>/dev/null)"; fi
            GPU_T=0; CPU_T=0
            for z in /sys/class/thermal/thermal_zone*; do
              t=${'$'}(cat "${'$'}z/type" 2>/dev/null)
              case "${'$'}t" in
                gpuss-4|gpuss-0|gpu*)
                  v=${'$'}(cat "${'$'}z/temp" 2>/dev/null)
                  [ "${'$'}v" -gt "${'$'}GPU_T" ] 2>/dev/null && GPU_T="${'$'}v"
                  ;;
                cpu-0-4-1|cpu-1-0-0|cpullc-0-0)
                  v=${'$'}(cat "${'$'}z/temp" 2>/dev/null)
                  [ "${'$'}v" -gt "${'$'}CPU_T" ] 2>/dev/null && CPU_T="${'$'}v"
                  ;;
              esac
            done
            echo "GPU_TEMP=${'$'}GPU_T"
            echo "CPU_TEMP=${'$'}CPU_T"
            echo "CG_TOP_LAT=${'$'}(cat /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive 2>/dev/null)"
            echo "CG_SYSBG_MAX=${'$'}(cat /dev/cpuctl/system-background/cpu.uclamp.max 2>/dev/null)"
            echo "CG_REST_CPUS=${'$'}(cat /dev/cpuset/restricted/cpus 2>/dev/null)"
            echo "VM_SWAPPINESS=${'$'}(sysctl -n vm.swappiness 2>/dev/null)"
            echo "VM_STAT_INT=${'$'}(sysctl -n vm.stat_interval 2>/dev/null)"
            echo "IO_READAHEAD=${'$'}(cat /sys/block/sda/queue/read_ahead_kb 2>/dev/null)"
            echo '$MARKER_BEGIN_CONF'
            [ -f '$CONF_FILE' ] && cat '$CONF_FILE' 2>/dev/null
            echo '$MARKER_END_CONF'
            echo '$MARKER_BEGIN_AUTO'
            [ -f '$AUTO_LIST' ] && cat '$AUTO_LIST' 2>/dev/null
            echo '$MARKER_END_AUTO'
            echo '$MARKER_BEGIN_INC'
            [ -f '$INCLUDE_LIST' ] && cat '$INCLUDE_LIST' 2>/dev/null
            echo '$MARKER_END_INC'
            echo '$MARKER_BEGIN_EXC'
            [ -f '$EXCLUDE_LIST' ] && cat '$EXCLUDE_LIST' 2>/dev/null
            echo '$MARKER_END_EXC'
            echo '$MARKER_BEGIN_LOG'
            if [ -n "${'$'}ACTIVE_DIR" ] && [ -f "${'$'}ACTIVE_DIR/last_event.log" ]; then tail -n 25 "${'$'}ACTIVE_DIR/last_event.log" 2>/dev/null; fi
            echo '$MARKER_END_LOG'
            """.trimIndent()

        val res = RootShell.run(script, RootShell.DEFAULT_TIMEOUT_MS)
        if (!res.isSuccess) return DeviceSnapshot.noRoot()
        return parseSnapshotOutput(res.stdout)
    }

    /** 内蔵 ZIP を管理ツールに渡し、再起動を待たずに新しいスクリプトへ切り替える。 */
    fun installBundledModule(context: Context): RootShell.Result {
        val zipName = "${BuildConfig.BUNDLED_MODULE_ID}.zip"
        val cacheZip = File(context.cacheDir, "module-install/$zipName")
        return try {
            cacheZip.parentFile?.mkdirs()
            context.assets.open("module/$zipName").use { input ->
                cacheZip.outputStream().use { output -> input.copyTo(output) }
            }
            val result = RootShell.run(installScript(cacheZip), 60_000L)
            // タイムアウトで su が強制終了した場合は終了トラップが動かないことがある。
            if (result.timedOut) RootShell.run("rm -f '$INSTALL_ZIP'", 5_000L)
            when (result.stderr.trim().substringAfterLast('\n')) {
                "GGD_NO_INSTALLER" -> result.copy(stderr = context.getString(R.string.msg_module_no_installer))
                "GGD_INVALID_MODULE" -> result.copy(stderr = context.getString(R.string.msg_module_invalid))
                "GGD_DAEMON_FAILED" -> result.copy(stderr = context.getString(R.string.msg_module_daemon_failed))
                else -> result
            }
        } catch (e: IOException) {
            RootShell.Result(-1, "", e.message ?: zipName, false)
        } finally {
            cacheZip.delete()
        }
    }

    private fun installScript(cacheZip: File): String =
        $$"""
        set -e
        ZIP='$$INSTALL_ZIP'
        rm -f "$ZIP"
        trap 'rm -f "$ZIP"' EXIT
        (umask 077; set -C; cat '$${cacheZip.absolutePath}' > "$ZIP")
        chmod 0600 "$ZIP"

        install_module() {
          for tool in /data/adb/ksud /data/adb/ksu/bin/ksud /data/adb/apd /data/adb/ap/bin/apd; do
            if [ -x "$tool" ]; then
              "$tool" module install "$ZIP"
              return
            fi
          done
          if command -v magisk >/dev/null 2>&1; then
            magisk --install-module "$ZIP"
          elif [ -x /data/adb/magisk/magisk ]; then
            /data/adb/magisk/magisk --install-module "$ZIP"
          else
            echo 'GGD_NO_INSTALLER' >&2
            exit 127
          fi
        }
        install_module

        NEW_DIR='$$MOD_DIR'
        if [ -d '$$MOD_UPDATE_DIR' ]; then NEW_DIR='$$MOD_UPDATE_DIR'; fi
        if [ ! -f "$NEW_DIR/apply.sh" ] || [ ! -f "$NEW_DIR/daemon.sh" ] ||
           ! grep -qx 'versionCode=$${BuildConfig.BUNDLED_MODULE_VERSION_CODE}' "$NEW_DIR/module.prop"; then
          echo 'GGD_INVALID_MODULE' >&2
          exit 1
        fi

        # 古い PID が再利用されていても無関係なプロセスを停止しない。
        is_old_daemon() {
          case "$OLD_PID" in ''|0*|1|*[!0-9]*) return 1 ;; esac
          [ -r "/proc/$OLD_PID/cmdline" ] || return 1
          {
            IFS= read -r -d '' cmd && IFS= read -r -d '' script
          } < "/proc/$OLD_PID/cmdline" 2>/dev/null || return 1
          case "$cmd" in sh|*/sh) ;; *) return 1 ;; esac
          [ "$script" = '$$MOD_DIR/daemon.sh' ] || [ "$script" = '$$MOD_UPDATE_DIR/daemon.sh' ]
        }
        PID_FILE='$$PID_FILE'
        OLD_PID=$(cat "$PID_FILE" 2>/dev/null || true)
        if is_old_daemon; then
          kill "$OLD_PID" 2>/dev/null || true
          i=0
          while [ "$i" -lt 10 ] && kill -0 "$OLD_PID" 2>/dev/null; do
            sleep 0.1
            i=$((i + 1))
          done
          # 旧版は TERM で PID ファイルだけを削除してループを続けるため、再確認して停止する。
          if is_old_daemon && ! kill -9 "$OLD_PID" 2>/dev/null && is_old_daemon; then
            echo 'GGD_DAEMON_FAILED' >&2
            exit 1
          fi
        fi
        if [ -f "$PID_FILE" ] && [ "$(cat "$PID_FILE")" = "$OLD_PID" ]; then rm -f "$PID_FILE"; fi
        sh "$NEW_DIR/apply.sh" sync-games >/dev/null 2>&1 || true
        sh "$NEW_DIR/apply.sh" reload >/dev/null 2>&1 || true
        nohup sh "$NEW_DIR/daemon.sh" >/dev/null 2>&1 </dev/null &
        NEW_PID=$!
        i=0
        while [ "$i" -lt 10 ] && kill -0 "$NEW_PID" 2>/dev/null; do
          if [ "$(cat "$PID_FILE" 2>/dev/null)" = "$NEW_PID" ]; then exit 0; fi
          sleep 0.1
          i=$((i + 1))
        done
        echo 'GGD_DAEMON_FAILED' >&2
        exit 1
        """.trimIndent()

    /**
     * 設定を保存し、モジュールの reload を実行して即時反映する。
     */
    fun saveAndReload(config: GameDietConfig): RootShell.Result {
        val serialized = config.serialize()
        val script = buildString {
            append("set -e\n")
            append("mkdir -p '").append(CONF_DIR).append("'\n")
            append("cat <<'GGD_EOF' > '").append(CONF_FILE).append(".tmp'\n")
            append(serialized)
            append("GGD_EOF\n")
            append("chmod 0644 '").append(CONF_FILE).append(".tmp'\n")
            append("mv '").append(CONF_FILE).append(".tmp' '").append(CONF_FILE).append("'\n")
            append(resolveApplyInvocation("reload")).append('\n')
        }
        return RootShell.run(script, RootShell.DEFAULT_TIMEOUT_MS)
    }

    /**
     * 対象ゲームの手動追加・除外リストおよびアプリ側で検出した CATEGORY_GAME 一覧を保存・同期する。
     */
    fun saveGameLists(
        detectedGames: Collection<String>,
        includeGames: Collection<String>,
        excludeGames: Collection<String>,
    ): RootShell.Result {
        val autoText = GameDietConfig.serializePackageSet(detectedGames)
        val incText = GameDietConfig.serializePackageSet(includeGames)
        val excText = GameDietConfig.serializePackageSet(excludeGames)
        val script = buildString {
            append("set -e\n")
            append("mkdir -p '").append(CONF_DIR).append("'\n")
            append("cat <<'GGD_AUTO' > '").append(AUTO_LIST).append("'\n")
            append(autoText)
            append("GGD_AUTO\n")
            append("cat <<'GGD_INC' > '").append(INCLUDE_LIST).append("'\n")
            append(incText)
            append("GGD_INC\n")
            append("cat <<'GGD_EXC' > '").append(EXCLUDE_LIST).append("'\n")
            append(excText)
            append("GGD_EXC\n")
            append("chmod 0644 '").append(AUTO_LIST).append("' '").append(INCLUDE_LIST)
                .append("' '").append(EXCLUDE_LIST).append("'\n")
            append(resolveApplyInvocation("sync-games")).append('\n')
        }
        return RootShell.run(script, RootShell.DEFAULT_TIMEOUT_MS)
    }

    /**
     * 手動でゲームブーストをテスト適用する。
     */
    fun enterManualBoost(): RootShell.Result =
        RootShell.run(resolveApplyInvocation("enter manual"), RootShell.DEFAULT_TIMEOUT_MS)

    /**
     * 手動でベースラインへ復元する。
     */
    fun exitToBaseline(): RootShell.Result =
        RootShell.run(resolveApplyInvocation("exit app-manual"), RootShell.DEFAULT_TIMEOUT_MS)

    /**
     * 端末の CATEGORY_GAME 検出結果をマージして自動ゲーム一覧を同期する。
     */
    fun syncAutoGames(detectedGames: Collection<String>): RootShell.Result {
        val autoText = GameDietConfig.serializePackageSet(detectedGames)
        val script = buildString {
            append("set -e\n")
            append("mkdir -p '").append(CONF_DIR).append("'\n")
            append("cat <<'GGD_AUTO' >> '").append(AUTO_LIST).append("'\n")
            append(autoText)
            append("GGD_AUTO\n")
            append(resolveApplyInvocation("sync-games")).append('\n')
        }
        return RootShell.run(script, RootShell.DEFAULT_TIMEOUT_MS)
    }

    companion object {
        private const val INSTALL_ZIP = "/data/local/tmp/ggd_module_install.zip"
        const val MOD_DIR = "/data/adb/modules/${BuildConfig.BUNDLED_MODULE_ID}"
        const val MOD_UPDATE_DIR = "/data/adb/modules_update/${BuildConfig.BUNDLED_MODULE_ID}"
        const val CONF_DIR = "/data/adb/${BuildConfig.BUNDLED_MODULE_ID}"
        const val CONF_FILE = "$CONF_DIR/config.conf"
        const val PID_FILE = "$CONF_DIR/daemon.pid"
        const val ACTIVE_FILE = "$CONF_DIR/active_game"
        const val AUTO_LIST = "$CONF_DIR/auto_games.list"
        const val INCLUDE_LIST = "$CONF_DIR/include_games.list"
        const val EXCLUDE_LIST = "$CONF_DIR/exclude_games.list"

        private const val MARKER_BEGIN_CONF = "===BEGIN_CONF==="
        private const val MARKER_END_CONF = "===END_CONF==="
        private const val MARKER_BEGIN_AUTO = "===BEGIN_AUTO==="
        private const val MARKER_END_AUTO = "===END_AUTO==="
        private const val MARKER_BEGIN_INC = "===BEGIN_INC==="
        private const val MARKER_END_INC = "===END_INC==="
        private const val MARKER_BEGIN_EXC = "===BEGIN_EXC==="
        private const val MARKER_END_EXC = "===END_EXC==="
        private const val MARKER_BEGIN_LOG = "===BEGIN_LOG==="
        private const val MARKER_END_LOG = "===END_LOG==="

        private fun resolveApplyInvocation(args: String): String =
            """
            if [ -f '$MOD_UPDATE_DIR/apply.sh' ]; then
              sh '$MOD_UPDATE_DIR/apply.sh' $args
            elif [ -f '$MOD_DIR/apply.sh' ]; then
              sh '$MOD_DIR/apply.sh' $args
            else
              echo 'apply.sh not found' >&2
              exit 127
            fi
            """.trimIndent()

        /**
         * シェル出力を解析して DeviceSnapshot を構築する（テスト可能）。
         */
        internal fun parseSnapshotOutput(rawOutput: String?): DeviceSnapshot {
            val kv = HashMap<String, String>()
            val conf = StringBuilder()
            val auto = StringBuilder()
            val inc = StringBuilder()
            val exc = StringBuilder()
            val log = StringBuilder()

            var mode = 0
            for (line in (rawOutput ?: "").lineSequence()) {
                when (line) {
                    MARKER_BEGIN_CONF -> mode = 1
                    MARKER_END_CONF -> mode = 0
                    MARKER_BEGIN_AUTO -> mode = 2
                    MARKER_END_AUTO -> mode = 0
                    MARKER_BEGIN_INC -> mode = 3
                    MARKER_END_INC -> mode = 0
                    MARKER_BEGIN_EXC -> mode = 4
                    MARKER_END_EXC -> mode = 0
                    MARKER_BEGIN_LOG -> mode = 5
                    MARKER_END_LOG -> mode = 0
                    else ->
                        when (mode) {
                            1 -> conf.append(line).append('\n')
                            2 -> auto.append(line).append('\n')
                            3 -> inc.append(line).append('\n')
                            4 -> exc.append(line).append('\n')
                            5 -> log.append(line).append('\n')
                            else -> {
                                val eq = line.indexOf('=')
                                if (eq > 0) {
                                    kv[line.substring(0, eq).trim()] =
                                        line.substring(eq + 1).trim()
                                }
                            }
                        }
                }
            }

            return DeviceSnapshot(
                hasRoot = true,
                moduleInstalled = kv["MOD_INSTALLED"] == "1",
                moduleDisabled = kv["MOD_DISABLED"] == "1",
                moduleVersion = kv["MOD_VERSION"].orEmpty(),
                moduleVersionCode = kv["MOD_VERSION_CODE"]?.toIntOrNull() ?: 0,
                pendingReboot = kv["MOD_PENDING"] == "1",
                daemonRunning = kv["DAEMON_UP"] == "1",
                activeGame = kv["ACTIVE_GAME"].orEmpty(),
                memAvailableKb = kv["MEM_MemAvailable"]?.toLongOrNull() ?: 0L,
                slabKb = kv["MEM_Slab"]?.toLongOrNull() ?: 0L,
                gpuClockHz = kv["GPU_CLK"]?.toLongOrNull() ?: 0L,
                gpuTempMilliC = kv["GPU_TEMP"]?.toIntOrNull() ?: 0,
                cpuTempMilliC = kv["CPU_TEMP"]?.toIntOrNull() ?: 0,
                liveTopAppLat = kv["CG_TOP_LAT"].orEmpty(),
                liveSysbgMax = kv["CG_SYSBG_MAX"].orEmpty(),
                liveRestrictedCpus = kv["CG_REST_CPUS"].orEmpty(),
                liveSwappiness = kv["VM_SWAPPINESS"]?.toIntOrNull() ?: -1,
                liveStatInterval = kv["VM_STAT_INT"]?.toIntOrNull() ?: -1,
                liveReadAheadKb = kv["IO_READAHEAD"]?.toIntOrNull() ?: -1,
                config = GameDietConfig.parse(conf.toString()),
                autoGames = GameDietConfig.parsePackageSet(auto.toString()),
                includeGames = GameDietConfig.parsePackageSet(inc.toString()),
                excludeGames = GameDietConfig.parsePackageSet(exc.toString()),
                lastEventLog = log.toString().trim(),
            )
        }
    }
}
