package net.ryuya_dev.galaxygamediet

/**
 * Galaxy Game Diet の設定モデル。
 * module/apply.sh のバリデーション仕様と完全に一致する制約を保持する。
 */
data class GameDietConfig(
    val enabled: Boolean = DEFAULT_ENABLED,
    val cpuFocus: Boolean = DEFAULT_CPU_FOCUS,
    val sysbgUclampMax: String = DEFAULT_SYSBG_UCLAMP_MAX,
    val vmIoTune: Boolean = DEFAULT_VM_IO_TUNE,
    val gameSwappiness: Int = DEFAULT_GAME_SWAPPINESS,
    val trimCachedOnEnter: Boolean = DEFAULT_TRIM_CACHED_ON_ENTER,
    val dropSlabOnEnter: Boolean = DEFAULT_DROP_SLAB_ON_ENTER,
    val threadBoost: Boolean = DEFAULT_THREAD_BOOST,
) {
    /**
     * 不正な値を安全域へ正規化したコピーを返す。
     */
    fun normalized(): GameDietConfig =
        GameDietConfig(
            enabled = enabled,
            cpuFocus = cpuFocus,
            sysbgUclampMax = normalizeSysbgMax(sysbgUclampMax),
            vmIoTune = vmIoTune,
            gameSwappiness =
                if (gameSwappiness in MIN_GAME_SWAPPINESS..MAX_GAME_SWAPPINESS) {
                    gameSwappiness
                } else {
                    DEFAULT_GAME_SWAPPINESS
                },
            trimCachedOnEnter = trimCachedOnEnter,
            dropSlabOnEnter = dropSlabOnEnter,
            threadBoost = threadBoost,
        )

    /**
     * config.conf へ保存可能な key=value 形式文字列へ変換する。
     */
    fun serialize(): String {
        val safe = normalized()
        return buildString {
            append("# Galaxy Game Diet 設定ファイル\n")
            append("enabled=").append(if (safe.enabled) "1" else "0").append('\n')
            append("cpu_focus=").append(if (safe.cpuFocus) "1" else "0").append('\n')
            append("sysbg_uclamp_max=").append(safe.sysbgUclampMax).append('\n')
            append("vm_io_tune=").append(if (safe.vmIoTune) "1" else "0").append('\n')
            append("game_swappiness=").append(safe.gameSwappiness).append('\n')
            append("trim_cached_on_enter=").append(if (safe.trimCachedOnEnter) "1" else "0").append('\n')
            append("drop_slab_on_enter=").append(if (safe.dropSlabOnEnter) "1" else "0").append('\n')
            append("thread_boost=").append(if (safe.threadBoost) "1" else "0").append('\n')
        }
    }

    companion object {
        const val DEFAULT_ENABLED = true
        const val DEFAULT_CPU_FOCUS = true
        const val DEFAULT_SYSBG_UCLAMP_MAX = "35"
        const val DEFAULT_VM_IO_TUNE = true
        const val DEFAULT_GAME_SWAPPINESS = 15
        const val DEFAULT_TRIM_CACHED_ON_ENTER = true
        const val DEFAULT_DROP_SLAB_ON_ENTER = true
        const val DEFAULT_THREAD_BOOST = true

        const val MIN_SYSBG_UCLAMP = 15
        const val MAX_SYSBG_UCLAMP = 100
        const val MIN_GAME_SWAPPINESS = 1
        const val MAX_GAME_SWAPPINESS = 60

        private val WHITESPACE_REGEX = Regex("[\\s\\r]+")
        private val SAFE_PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")

        /**
         * 実機検証で効果を確認済みの既定設定を返す。
         */
        fun defaults(): GameDietConfig = GameDietConfig()

        /**
         * config.conf のテキスト内容を安全にパースし、不正値は既定値へフォールバックする。
         */
        fun parse(rawText: String?): GameDietConfig {
            if (rawText.isNullOrEmpty()) return defaults()

            var enabled = DEFAULT_ENABLED
            var cpuFocus = DEFAULT_CPU_FOCUS
            var sysbgMax = DEFAULT_SYSBG_UCLAMP_MAX
            var vmIoTune = DEFAULT_VM_IO_TUNE
            var gameSwap = DEFAULT_GAME_SWAPPINESS
            var trimCached = DEFAULT_TRIM_CACHED_ON_ENTER
            var dropSlab = DEFAULT_DROP_SLAB_ON_ENTER
            var threadBoost = DEFAULT_THREAD_BOOST

            for (line in rawText.lineSequence()) {
                val clean = line.substringBefore('#')
                val eqIdx = clean.indexOf('=')
                if (eqIdx <= 0) continue

                val key = clean.substring(0, eqIdx).replace(WHITESPACE_REGEX, "")
                val value = clean.substring(eqIdx + 1).replace(WHITESPACE_REGEX, "")
                if (key.isEmpty() || value.isEmpty()) continue

                when (key) {
                    "enabled" -> if (value == "0" || value == "1") enabled = value == "1"
                    "cpu_focus" -> if (value == "0" || value == "1") cpuFocus = value == "1"
                    "sysbg_uclamp_max" -> {
                        if (isValidSysbgMax(value)) sysbgMax = value
                    }
                    "vm_io_tune" -> if (value == "0" || value == "1") vmIoTune = value == "1"
                    "game_swappiness" ->
                        parseIntInRange(value, MIN_GAME_SWAPPINESS, MAX_GAME_SWAPPINESS)?.let {
                            gameSwap = it
                        }
                    "mem_clean_on_enter" ->
                        if (value == "0" || value == "1") {
                            val flag = value == "1"
                            trimCached = flag
                            dropSlab = flag
                        }
                    "trim_cached_on_enter" ->
                        if (value == "0" || value == "1") trimCached = value == "1"
                    "drop_slab_on_enter" ->
                        if (value == "0" || value == "1") dropSlab = value == "1"
                    "thread_boost" ->
                        if (value == "0" || value == "1") threadBoost = value == "1"
                }
            }

            return GameDietConfig(
                enabled = enabled,
                cpuFocus = cpuFocus,
                sysbgUclampMax = sysbgMax,
                vmIoTune = vmIoTune,
                gameSwappiness = gameSwap,
                trimCachedOnEnter = trimCached,
                dropSlabOnEnter = dropSlab,
                threadBoost = threadBoost,
            ).normalized()
        }

        /**
         * パッケージ一覧テキストを安全なパッケージ名集合へパースする。
         */
        fun parsePackageSet(rawText: String?): Set<String> {
            if (rawText.isNullOrBlank()) return emptySet()
            val set = LinkedHashSet<String>()
            for (line in rawText.lineSequence()) {
                val pkg = line.substringBefore('#').trim()
                if (SAFE_PACKAGE_REGEX.matches(pkg)) {
                    set.add(pkg)
                }
            }
            return set
        }

        /**
         * パッケージ名集合を安全な改行区切りテキストへシリアライズする。
         */
        fun serializePackageSet(packages: Collection<String>): String =
            packages
                .asSequence()
                .map { it.trim() }
                .filter { SAFE_PACKAGE_REGEX.matches(it) }
                .distinct()
                .sorted()
                .joinToString(separator = "\n", postfix = if (packages.isEmpty()) "" else "\n")

        private fun isValidSysbgMax(raw: String): Boolean {
            if (raw == "max") return true
            return parseIntInRange(raw, MIN_SYSBG_UCLAMP, MAX_SYSBG_UCLAMP) != null
        }

        private fun normalizeSysbgMax(raw: String): String =
            if (isValidSysbgMax(raw)) raw else DEFAULT_SYSBG_UCLAMP_MAX

        private fun parseIntInRange(raw: String, min: Int, max: Int): Int? {
            if (raw.isEmpty() || !raw.all { it in '0'..'9' }) return null
            val parsed = raw.toIntOrNull() ?: return null
            return parsed.takeIf { it in min..max }
        }
    }
}
