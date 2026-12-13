package net.ryuya_dev.galaxygamediet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            val snapshot = installed.copy(moduleVersionCode = versionCode)
            assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot, 108))
        }
    }
}
