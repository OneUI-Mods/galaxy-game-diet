package net.ryuya_dev.galaxygamediet

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ModuleScriptsTest {
    private val moduleDir = listOf(File("../module"), File("module"))
        .first { it.resolve("daemon.sh").isFile }

    @Test
    fun moduleScripts_haveValidShellSyntax() {
        for (name in listOf("daemon.sh", "apply.sh", "uninstall.sh", "service.sh", "action.sh", "customize.sh")) {
            runChecked("/bin/sh", "-n", moduleDir.resolve(name).absolutePath)
        }
    }

    @Test
    fun daemonScript_exitsAndCleansFilesOnSigtermAndSigint() {
        for (signal in listOf("TERM", "INT")) {
            withDaemon { process, pidFile, stampFile ->
                signalAndCheckExit(process, signal, 0)
                assertFalse("SIG$signal 後も PID ファイルが残っています", pidFile.exists())
                assertFalse("SIG$signal 後もスタンプが残っています", stampFile.exists())
            }
        }
    }

    @Test
    fun daemonScript_preservesFilesOwnedByNewDaemon() {
        withDaemon { process, pidFile, stampFile ->
            val newPid = (process.pid() + 1).toString()
            pidFile.writeText("$newPid\n")
            signalAndCheckExit(process, "TERM", 0)
            assertEquals(newPid, pidFile.readText().trim())
            assertTrue(stampFile.isFile)
        }
    }

    @Test
    fun applyScript_releasesLockAndExits143OnSigtermWithoutRunningTrailingCode() {
        // 短い待機を繰り返し、シグナルが届かなくても実際の設定変更には進ませない。
        val probe = $$"""
            apply_enter() {
                : > "$MODDIR/ready"
                n=0
                while [ "$n" -lt 10 ]; do
                    sleep 1
                    n=$((n + 1))
                done
                : > "$MODDIR/marker"
                return 0
        """.trimIndent()
        withScript("apply.sh", "enter", "manual", transform = { source ->
            val entry = "apply_enter() {"
            check(entry in source)
            source.replaceFirst(entry, probe)
        }) { dir, process ->
            val lock = dir.resolve(".apply.lock")
            awaitReady(process) { dir.resolve("ready").isFile && lock.isDirectory }
            signalAndCheckExit(process, "TERM", 143)
            assertFalse(lock.exists())
            assertFalse(dir.resolve("marker").exists())
        }
    }

    @Test
    fun uninstallScript_waitsAndFallsBackToSigkill() {
        // macOS に /proc はなく、Linux の sh では read -d を使えない場合があるため、処理順を検証する。
        val source = moduleDir.resolve("uninstall.sh").readText()
        val steps = $$"""
            PID_FILE="$CONF_DIR/daemon.pid"
            STAMP_FILE="$CONF_DIR/.daemon_cache_stamp"
            ''|0*|1|*[!0-9]*
            /proc/$1/cmdline
            read -r -d '' cmd
            read -r -d '' script
            sh|*/sh
            $MODDIR/daemon.sh
            /data/adb/modules/galaxy_game_diet/daemon.sh
            /data/adb/modules_update/galaxy_game_diet/daemon.sh
            read -r pid < "$PID_FILE"
            if is_daemon_pid "$pid"
            kill "$pid"
            while [ "$i" -lt 20 ] && is_daemon_pid "$pid"
            sleep 0.1 2>/dev/null || sleep 1
            if is_daemon_pid "$pid"
            kill -9 "$pid"
            while [ "$i" -lt 5 ] && is_daemon_pid "$pid"
            sleep 0.1 2>/dev/null || sleep 1
            rm -f "$PID_FILE" "$STAMP_FILE"
            sh "$MODDIR/apply.sh" exit uninstall
        """.trimIndent()
        var offset = 0
        for (step in steps.lines()) {
            val index = source.indexOf(step, offset)
            assertTrue("uninstall.sh で「$step」が見つからないか、実行順が違います", index >= 0)
            offset = index + step.length
        }
    }

    private fun withDaemon(verify: (Process, File, File) -> Unit) {
        withScript("daemon.sh", transform = { it.replace(Regex("""\bsleep \d+"""), "sleep 1") }) { dir, process ->
            val pidFile = dir.resolve("daemon.pid")
            val stampFile = dir.resolve(".daemon_cache_stamp")
            awaitReady(process) { pidFile.isFile && stampFile.isFile }
            assertEquals(process.pid().toString(), pidFile.readText().trim())
            verify(process, pidFile, stampFile)
        }
    }

    private fun withScript(
        name: String,
        vararg args: String,
        transform: (String) -> String,
        verify: (File, Process) -> Unit,
    ) {
        val dir = Files.createTempDirectory("galaxy-game-diet-").toFile()
        try {
            val source = moduleDir.resolve(name).readText()
            val config = "CONF_DIR=\"/data/adb/galaxy_game_diet\""
            check(config in source)
            val script = dir.resolve(name)
            script.writeText(transform(source.replace(config, "CONF_DIR=\"\$MODDIR\"")))
            withProcess("/bin/sh", script.absolutePath, *args) { verify(dir, it) }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun awaitReady(process: Process, ready: () -> Boolean) {
        repeat(200) {
            if (ready()) return
            assertFalse("準備完了前に終了しました", process.waitFor(25, TimeUnit.MILLISECONDS))
        }
        fail("スクリプトの準備がタイムアウトしました")
    }

    private fun signalAndCheckExit(process: Process, signal: String, expected: Int) {
        runChecked("/bin/kill", "-$signal", process.pid().toString())
        assertTrue("SIG$signal 後に終了しませんでした", process.waitFor(5, TimeUnit.SECONDS))
        assertEquals("SIG$signal", expected, process.exitValue())
    }

    private fun runChecked(vararg command: String) {
        withProcess(*command) { process ->
            val description = command.joinToString(" ")
            assertTrue(description, process.waitFor(5, TimeUnit.SECONDS))
            assertEquals(description, 0, process.exitValue())
        }
    }

    private fun withProcess(vararg command: String, verify: (Process) -> Unit) {
        val process = ProcessBuilder(*command).inheritIO().start()
        try {
            verify(process)
        } finally {
            if (process.isAlive) {
                try {
                    val pkill = ProcessBuilder("pkill", "-KILL", "-P", process.pid().toString()).start()
                    if (!pkill.waitFor(1, TimeUnit.SECONDS)) pkill.destroyForcibly()
                } catch (_: IOException) {
                    // pkill が使えない環境では親プロセスだけを終了する。
                } finally {
                    process.destroyForcibly()
                    process.waitFor(5, TimeUnit.SECONDS)
                }
            }
        }
    }
}
