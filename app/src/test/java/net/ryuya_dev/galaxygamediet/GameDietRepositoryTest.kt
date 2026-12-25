package net.ryuya_dev.galaxygamediet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameDietRepositoryTest {
    private val noRoot = GameDietRepository.DeviceSnapshot.noRoot()
    private val missing = noRoot.copy(hasRoot = true)
    private val installed = missing.copy(moduleInstalled = true, moduleVersionCode = 107)

    @Test
    fun parseSnapshotOutput_readsPendingModuleAndDaemonState() {
        val snapshot = GameDietRepository.parseSnapshotOutput(
            """
            MOD_INSTALLED=1
            MOD_VERSION=v1.0.8
            MOD_VERSION_CODE=108
            MOD_PENDING=1
            DAEMON_UP=1
            """.trimIndent(),
        )

        assertEquals("v1.0.8", snapshot.moduleVersion)
        assertEquals(108, snapshot.moduleVersionCode)
        assertTrue(snapshot.pendingReboot)
        assertTrue(snapshot.daemonRunning)
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot, 108))
    }

    @Test
    fun parseSnapshotOutput_handlesLegacyAndInvalidFields() {
        for (raw in listOf("MOD_INSTALLED=1", "MOD_VERSION_CODE=invalid\nMOD_PENDING=0")) {
            val snapshot = GameDietRepository.parseSnapshotOutput(raw)
            assertEquals(0, snapshot.moduleVersionCode)
            assertFalse(snapshot.pendingReboot)
        }
    }

    @Test
    fun noRoot_doesNothing() {
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(noRoot, 108))
    }

    @Test
    fun missingModule_offersInstall() {
        assertEquals(BundledModuleAction.INSTALL, determineBundledModuleAction(missing, 108))
    }

    @Test
    fun disabledModule_doesNotUpdate() {
        val disabled = installed.copy(moduleDisabled = true)
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(disabled, 108))
    }

    @Test
    fun olderModule_updatesEvenWhenPending() {
        assertEquals(BundledModuleAction.UPDATE, determineBundledModuleAction(installed, 108))
        val pending = installed.copy(pendingReboot = true)
        assertEquals(BundledModuleAction.UPDATE, determineBundledModuleAction(pending, 108))
    }

    @Test
    fun currentOrNewerModule_doesNotUpdate() {
        for (versionCode in listOf(108, 109)) {
            val snapshot = installed.copy(moduleVersionCode = versionCode, daemonRunning = true)
            assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot, 108))
        }
    }

    @Test
    fun stoppedDaemon_canRestartCurrentEnabledModuleOnly() {
        val stopped = installed.copy(moduleVersionCode = 112)
        for (pending in listOf(true, false)) {
            val snapshot = stopped.copy(pendingReboot = pending)
            assertEquals(BundledModuleAction.RESTART, determineBundledModuleAction(snapshot, 112))
        }
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(stopped.copy(moduleDisabled = true), 112))
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(stopped.copy(moduleVersionCode = 113), 112))
    }

    @Test
    fun parseSnapshotOutput_distinguishesMissingSensorsAndActualZero() {
        val missing = GameDietRepository.parseSnapshotOutput("GPU_CLK=\nGPU_TEMP=invalid\nRESTORE_PENDING=1")
        assertNull(missing.gpuClockHz)
        assertNull(missing.gpuTempMilliC)
        assertNull(missing.cpuTempMilliC)
        assertTrue(missing.restorePending)
        val measured = GameDietRepository.parseSnapshotOutput("GPU_CLK=0\nGPU_TEMP=0\nCPU_TEMP=-1500")
        assertEquals(0L, measured.gpuClockHz)
        assertEquals(0, measured.gpuTempMilliC)
        assertEquals(-1500, measured.cpuTempMilliC)
    }

    @Test
    fun snapshotScript_onlyUsesKnownSensorPaths() {
        val zone = "/sys/class/thermal/thermal_zone20"
        val script = GameDietRepository().snapshotScript(listOf(zone, "$zone;invalid", "$zone/other"))
        assertTrue(script.contains("cached='$zone'"))
        assertFalse(script.contains(";invalid"))
        assertFalse(script.contains("/other"))
    }

    @Test
    fun gameEditor_includesNewGamesAndHonorsPreviousExclusions() {
        val snapshot = installed.copy(autoGames = setOf("old.game"), excludeGames = setOf("old.game"))
        val editor = GameEditor.create(
            snapshot,
            listOf(InstalledAppEntry("new.game", "新規", true), InstalledAppEntry("old.game", "既存", true)),
        )
        assertEquals(setOf("old.game", "new.game"), editor.autoSet)
        assertEquals(setOf("new.game"), editor.selected)
        assertEquals(snapshot.excludeGames, editor.autoSet - editor.selected)
    }
}
