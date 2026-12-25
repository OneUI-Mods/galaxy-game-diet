package net.ryuya_dev.galaxygamediet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GameDietConfig と GameDietRepository のパーサ検証用ユニットテスト。
 */
class GameDietConfigTest {

    @Test
    fun defaults_matchVerifiedProfile() {
        val cfg = GameDietConfig.defaults()
        assertTrue(cfg.enabled)
        assertTrue(cfg.cpuFocus)
        assertEquals("35", cfg.sysbgUclampMax)
        assertTrue(cfg.vmIoTune)
        assertEquals(15, cfg.gameSwappiness)
        assertTrue(cfg.trimCachedOnEnter)
        assertTrue(cfg.dropSlabOnEnter)
        assertTrue(cfg.threadBoost)
    }

    @Test
    fun parse_validConfigAndComments() {
        val raw =
            """
            # コメント
            enabled = 0
            cpu_focus=1
            sysbg_uclamp_max = 25 # 厳しめ
            vm_io_tune=0
            game_swappiness = 10
            trim_cached_on_enter=0
            drop_slab_on_enter=1
            thread_boost=0
            """.trimIndent()

        val cfg = GameDietConfig.parse(raw)
        assertFalse(cfg.enabled)
        assertTrue(cfg.cpuFocus)
        assertEquals("25", cfg.sysbgUclampMax)
        assertFalse(cfg.vmIoTune)
        assertEquals(10, cfg.gameSwappiness)
        assertFalse(cfg.trimCachedOnEnter)
        assertTrue(cfg.dropSlabOnEnter)
        assertFalse(cfg.threadBoost)
    }

    @Test
    fun parse_usesLastValidValueIncludingUnterminatedLine() {
        val config = GameDietConfig.parse(
            "enabled=1\r\nenabled = 0 # 停止\nenabled=2\n" +
                "sysbg_uclamp_max=50\nsysbg_uclamp_max=1 5\n" +
                "game_swappiness=9\ngame_swappiness=61\nthread_boost=1\nthread_boost=0",
        )
        assertFalse(config.enabled)
        assertFalse(config.threadBoost)
        assertEquals("50", config.sysbgUclampMax)
        assertEquals(9, config.gameSwappiness)
    }

    @Test
    fun parse_legacyMemCleanKeyMapsToBothToggles() {
        val raw =
            """
            mem_clean_on_enter=0
            """.trimIndent()

        val cfg = GameDietConfig.parse(raw)
        assertFalse(cfg.trimCachedOnEnter)
        assertFalse(cfg.dropSlabOnEnter)
    }

    @Test
    fun parse_invalidValuesFallbackToDefaults() {
        val raw =
            """
            enabled=yes
            cpu_focus=9
            sysbg_uclamp_max=35;rm -rf /
            vm_io_tune=true
            game_swappiness=999
            trim_cached_on_enter=-1
            drop_slab_on_enter=2
            """.trimIndent()

        assertEquals(GameDietConfig.defaults(), GameDietConfig.parse(raw))
    }

    @Test
    fun serializeAndParse_roundTrip() {
        val original =
            GameDietConfig(
                enabled = true,
                cpuFocus = false,
                sysbgUclampMax = "max",
                vmIoTune = true,
                gameSwappiness = 20,
                trimCachedOnEnter = false,
                dropSlabOnEnter = true,
                threadBoost = false,
            )
        assertEquals(original, GameDietConfig.parse(original.serialize()))
    }

    @Test
    fun packageSet_sanitizesAndSorts() {
        val raw =
            """
            com.hottagames.nte.samsung
            com.miHoYo.GI.samsung # 原神
            invalid;rm -rf /
            badpkg
            com.sega.pjsekai
            """.trimIndent()

        val parsed = GameDietConfig.parsePackageSet(raw)
        assertEquals(
            setOf("com.hottagames.nte.samsung", "com.miHoYo.GI.samsung", "com.sega.pjsekai"),
            parsed,
        )
        assertEquals(
            "com.hottagames.nte.samsung\ncom.miHoYo.GI.samsung\ncom.sega.pjsekai\n",
            GameDietConfig.serializePackageSet(parsed),
        )
    }

    @Test
    fun parseSnapshotOutput_extractsLiveMetricsAndGameLists() {
        val sample =
            """
            MOD_INSTALLED=1
            MOD_DISABLED=0
            MOD_VERSION=v1.0.0
            DAEMON_UP=1
            ACTIVE_GAME=com.hottagames.nte.samsung
            MEM_MemAvailable=4821512
            MEM_Slab=830280
            GPU_CLK=1000000000
            GPU_TEMP=75200
            CPU_TEMP=71000
            CG_TOP_LAT=1
            CG_SYSBG_MAX=35.00
            CG_REST_CPUS=0-1
            VM_SWAPPINESS=15
            VM_STAT_INT=60
            IO_READAHEAD=128
            ===BEGIN_CONF===
            enabled=1
            sysbg_uclamp_max=35
            game_swappiness=15
            ===END_CONF===
            ===BEGIN_AUTO===
            com.hottagames.nte.samsung
            com.sega.pjsekai
            ===END_AUTO===
            ===BEGIN_INC===
            com.miHoYo.GI.samsung
            ===END_INC===
            ===BEGIN_EXC===
            ===END_EXC===
            ===BEGIN_LOG===
            [22:21:15] ENTER (com.hottagames.nte.samsung): cpu=1(sysbg=35) vm=1(swap=15)
            ===END_LOG===
            """.trimIndent()

        val snap = GameDietRepository.parseSnapshotOutput(sample)
        assertTrue(snap.hasRoot)
        assertTrue(snap.moduleInstalled)
        assertTrue(snap.daemonRunning)
        assertEquals("com.hottagames.nte.samsung", snap.activeGame)
        assertEquals(1_000_000_000L, snap.gpuClockHz)
        assertEquals(75200, snap.gpuTempMilliC)
        assertEquals("1", snap.liveTopAppLat)
        assertEquals("35.00", snap.liveSysbgMax)
        assertEquals(15, snap.liveSwappiness)
        assertEquals(2, snap.autoGames.size)
        assertEquals(1, snap.includeGames.size)
        assertTrue(snap.lastEventLog.contains("ENTER (com.hottagames.nte.samsung)"))
    }
}
