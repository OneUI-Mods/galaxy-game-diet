package net.ryuya_dev.galaxygamediet

import android.content.Context
import java.io.File
import java.io.IOException

enum class BundledModuleAction { NONE, INSTALL, UPDATE, RESTART }

fun determineBundledModuleAction(
    snapshot: GameDietRepository.DeviceSnapshot,
    bundledVersionCode: Int,
): BundledModuleAction =
    when {
        !snapshot.hasRoot -> BundledModuleAction.NONE
        !snapshot.moduleInstalled -> BundledModuleAction.INSTALL
        snapshot.moduleDisabled -> BundledModuleAction.NONE
        snapshot.moduleVersionCode < bundledVersionCode -> BundledModuleAction.UPDATE
        !snapshot.daemonRunning && snapshot.moduleVersionCode == bundledVersionCode ->
            BundledModuleAction.RESTART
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
        val gpuClockHz: Long?,
        val gpuTempMilliC: Int?,
        val cpuTempMilliC: Int?,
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
        val restorePending: Boolean = false,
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
                    gpuClockHz = null,
                    gpuTempMilliC = null,
                    cpuTempMilliC = null,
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

    private var thermalZones = emptyList<String>()

    /** 権限確認と状態取得を同じシェルで実行する。 */
    fun loadSnapshot(): DeviceSnapshot {
        val result = RootShell.run(snapshotScript(thermalZones))
        if (!result.isSuccess) return DeviceSnapshot.noRoot()
        thermalZones = result.stdout.lineSequence()
            .takeWhile { it != MARKER_BEGIN_CONF }
            .filter { it.startsWith("ZONE=") }
            .map { it.removePrefix("ZONE=") }
            .filter { ZONE_PATH.matches(it) }
            .distinct()
            .toList()
        return parseSnapshotOutput(result.stdout)
    }

    internal fun snapshotScript(zones: List<String>): String {
        val paths = zones.filter { ZONE_PATH.matches(it) }.joinToString(" ")
        return $$"""
            [ "$(id -u)" = 0 ] || exit 1
            MOD='$$MOD_DIR'
            UPD='$$MOD_UPDATE_DIR'
            MODDIR="$MOD"
            if [ -d "$UPD" ]; then MODDIR="$UPD"; echo MOD_PENDING=1; fi
            if [ -d "$MODDIR" ]; then echo MOD_INSTALLED=1; fi
            if [ -f "$MOD/disable" ] || [ -f "$UPD/disable" ]; then echo MOD_DISABLED=1; fi
            if [ -f "$MODDIR/module.prop" ]; then
              while IFS= read -r line || [ -n "$line" ]; do
                case "$line" in
                  version=*) echo "MOD_VERSION=${line#*=}" ;;
                  versionCode=*) echo "MOD_VERSION_CODE=${line#*=}" ;;
                esac
              done < "$MODDIR/module.prop"
            fi
            if [ -r "$MODDIR/common.sh" ]; then
              . "$MODDIR/common.sh"
              if read_boot_id && read_value "$BOOT_FILE" && [ "$value" = "$boot_id" ]; then
                if daemon_running; then echo DAEMON_UP=1; fi
                if read_value "$ACTIVE_FILE"; then echo "ACTIVE_GAME=$value"; fi
                if needs_recovery; then echo RESTORE_PENDING=1; fi
              fi
            fi
            awk '/^(MemAvailable|Slab):/{gsub(":","",$1); print "MEM_" $1 "=" $2}' /proc/meminfo 2>/dev/null

            metric() {
              key=$1
              shift
              for node in "$@"; do
                reading=""
                { read -r reading || [ -n "$reading" ]; } 2>/dev/null < "$node" || continue
                [ -n "$reading" ] || continue
                if [ "$key" = GPU_CLK ]; then
                  case "$reading" in *[!0-9]*) continue ;; esac
                fi
                echo "$key=$reading"
                return
              done
            }
            metric GPU_CLK \
              /sys/class/kgsl/kgsl-3d0/gpuclk \
              /sys/class/kgsl/kgsl-3d0/clock_mhz \
              /sys/kernel/gpu/gpu_clock \
              /sys/class/misc/mali0/device/clock \
              /sys/class/devfreq/*sgpu*/cur_freq \
              /sys/class/devfreq/*mali*/cur_freq \
              /sys/class/devfreq/*gpu*/cur_freq
            metric CG_TOP_LAT /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive
            metric CG_SYSBG_MAX /dev/cpuctl/system-background/cpu.uclamp.max
            metric CG_REST_CPUS /dev/cpuset/restricted/cpus
            metric VM_SWAPPINESS /proc/sys/vm/swappiness
            metric VM_STAT_INT /proc/sys/vm/stat_interval
            if command -v select_read_ahead >/dev/null 2>&1; then
              if select_read_ahead; then metric IO_READAHEAD "$path"; fi
            else
              # 未導入時と旧版では表示用の読み取りだけを行う。
              metric IO_READAHEAD /sys/block/sda/queue/read_ahead_kb \
                /sys/block/ufs0/queue/read_ahead_kb /sys/block/ufs/queue/read_ahead_kb \
                /sys/block/mmcblk0/queue/read_ahead_kb
            fi

            scan_zones() {
              # ゾーンごとに外部コマンドを起動せず、種類を確認してから温度を読む。
              LC_ALL=C awk -v cached="$cached" '
                function read_line(path, line) {
                  if ((getline line < path) <= 0) line = ""
                  close(path)
                  gsub(/^[[:space:]]+|[[:space:]]+$/, "", line)
                  return line
                }
                function classify(name) {
                  if (name ~ /batt|charg|chg|skin|surface|ambient|pmic|usb|board/) return ""
                  if (name ~ /^(gpu|g3d|sgpu|mali|mtktsgpu)/) return "GPU"
                  if (name ~ /^(big|mid[0-9]*|little|prime)$/) return "CPU"
                  if (name ~ /^mtktscpu/ || name ~ /^cpu($|[0-9_-]|llc|ss|big|little|mid|prime|thermal|temp|cluster|core)/) return "CPU"
                  return ""
                }
                BEGIN {
                  for (i = 1; i < ARGC; i++) {
                    zone = ARGV[i]
                    kind = classify(tolower(read_line(zone "/type")))
                    if (kind == "") {
                      if (cached != "") exit 1
                      continue
                    }
                    # 一時的に温度を読めないセンサーも次回の対象に残す。
                    print "ZONE=" zone
                    temp = read_line(zone "/temp")
                    if (temp ~ /^-?[0-9]+$/) print kind "_TEMP=" temp
                  }
                  exit 0
                }
              ' "$@"
            }
            cached='$$paths'
            if [ -n "$cached" ] && readings=$(scan_zones $cached); then
              printf '%s\n' "$readings"
            else
              cached=""
              scan_zones /sys/class/thermal/thermal_zone*
            fi

            section() {
              echo "$1"
              if [ -f "$2" ]; then cat "$2" 2>/dev/null; echo; fi
              echo "$3"
            }
            section '$$MARKER_BEGIN_CONF' '$$CONF_FILE' '$$MARKER_END_CONF'
            section '$$MARKER_BEGIN_AUTO' '$$AUTO_LIST' '$$MARKER_END_AUTO'
            section '$$MARKER_BEGIN_INC' '$$INCLUDE_LIST' '$$MARKER_END_INC'
            section '$$MARKER_BEGIN_EXC' '$$EXCLUDE_LIST' '$$MARKER_END_EXC'
            echo '$$MARKER_BEGIN_LOG'
            if [ -f "$MODDIR/last_event.log" ]; then tail -n 25 "$MODDIR/last_event.log" 2>/dev/null; echo; fi
            echo '$$MARKER_END_LOG'
        """.trimIndent()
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
           [ ! -f "$NEW_DIR/common.sh" ] || [ ! -f "$NEW_DIR/service.sh" ] ||
           ! grep -qx 'versionCode=$${BuildConfig.BUNDLED_MODULE_VERSION_CODE}' "$NEW_DIR/module.prop"; then
          echo 'GGD_INVALID_MODULE' >&2
          exit 1
        fi

        sh "$NEW_DIR/apply.sh" stop-daemon
        reload_code=0
        sh "$NEW_DIR/apply.sh" reload || reload_code=$?
        sh "$NEW_DIR/service.sh" restart
        exit "$reload_code"
        """.trimIndent()

    /** 設定と一覧はすべてモジュールのロック取得後に書き込む。 */
    fun saveAndReload(config: GameDietConfig): RootShell.Result =
        runWithInput("save-config", config.serialize())

    fun saveGameLists(
        detectedGames: Collection<String>,
        includeGames: Collection<String>,
        excludeGames: Collection<String>,
    ): RootShell.Result =
        runWithInput(
            "save-games",
            packages("auto", detectedGames) +
                packages("include", includeGames) + packages("exclude", excludeGames),
        )

    fun syncAutoGames(detectedGames: Collection<String>): RootShell.Result =
        runWithInput("merge-games", packages("auto", detectedGames))

    private fun packages(kind: String, names: Collection<String>): String =
        GameDietConfig.serializePackageSet(names).lineSequence()
            .filter { it.isNotEmpty() }
            .joinToString("") { "$kind $it\n" }

    private fun runWithInput(command: String, input: String): RootShell.Result =
        RootShell.run("${resolveApplyInvocation(command)} <<'GGD_INPUT'\n${input}GGD_INPUT\n", 30_000L)

    fun enterManualBoost(): RootShell.Result = RootShell.run(resolveApplyInvocation("manual-enter"))

    fun exitToBaseline(): RootShell.Result = RootShell.run(resolveApplyInvocation("exit app-manual"))

    fun restartDaemon(): RootShell.Result =
        RootShell.run(resolveApplyInvocation("restart", "service.sh"), 30_000L)

    companion object {
        private const val INSTALL_ZIP = "/data/local/tmp/ggd_module_install.zip"
        const val MOD_DIR = "/data/adb/modules/${BuildConfig.BUNDLED_MODULE_ID}"
        const val MOD_UPDATE_DIR = "/data/adb/modules_update/${BuildConfig.BUNDLED_MODULE_ID}"
        const val CONF_DIR = "/data/adb/${BuildConfig.BUNDLED_MODULE_ID}"
        const val CONF_FILE = "$CONF_DIR/config.conf"
        private val ZONE_PATH = Regex("/sys/class/thermal/thermal_zone[0-9]+")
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

        private fun resolveApplyInvocation(args: String, script: String = "apply.sh"): String =
            """
            if [ -f '$MOD_UPDATE_DIR/$script' ]; then
              sh '$MOD_UPDATE_DIR/$script' $args
            elif [ -f '$MOD_DIR/$script' ]; then
              sh '$MOD_DIR/$script' $args
            else
              echo '$script not found' >&2
              exit 127
            fi
            """.trimIndent()

        // 単位表記のないドライバでも値域から判定し、停止中の 0 Hz は欠測と区別する。
        private fun gpuClockHz(raw: String?): Long? {
            val value = raw?.toLongOrNull() ?: return null
            return when (value) {
                in 0L..5_000L -> value * 1_000_000L
                in 10_000L..5_000_000L -> value * 1_000L
                in 10_000_000L..5_000_000_000L -> value
                else -> null
            }
        }

        // 同じ端末でも単位が異なるため、センサーごとにミリ℃に換算してから比較する。
        private fun highestTemperatureMilliC(previous: Int?, raw: String): Int? {
            val value = raw.toIntOrNull() ?: return previous
            val milliC = when (value) {
                in -50..150 -> value * 1_000
                in -500..1_499 -> value * 100
                in -50_000..150_000 -> value
                else -> return previous
            }
            return if (previous == null || milliC > previous) milliC else previous
        }

        /** シェル出力を解析して DeviceSnapshot を構築する。 */
        internal fun parseSnapshotOutput(rawOutput: String?): DeviceSnapshot {
            val kv = HashMap<String, String>()
            var gpuTempMilliC: Int? = null
            var cpuTempMilliC: Int? = null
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
                                    val value = line.substring(eq + 1).trim()
                                    when (val key = line.substring(0, eq).trim()) {
                                        "GPU_TEMP" -> gpuTempMilliC = highestTemperatureMilliC(gpuTempMilliC, value)
                                        "CPU_TEMP" -> cpuTempMilliC = highestTemperatureMilliC(cpuTempMilliC, value)
                                        else -> kv[key] = value
                                    }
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
                restorePending = kv["RESTORE_PENDING"] == "1",
                daemonRunning = kv["DAEMON_UP"] == "1",
                activeGame = kv["ACTIVE_GAME"].orEmpty(),
                memAvailableKb = kv["MEM_MemAvailable"]?.toLongOrNull() ?: 0L,
                slabKb = kv["MEM_Slab"]?.toLongOrNull() ?: 0L,
                gpuClockHz = gpuClockHz(kv["GPU_CLK"]),
                gpuTempMilliC = gpuTempMilliC,
                cpuTempMilliC = cpuTempMilliC,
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
