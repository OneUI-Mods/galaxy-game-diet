package net.ryuya_dev.galaxygamediet

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootShellTest {
    @Test
    fun collect_readsBothStreamsBeforeReturning() {
        val process = ProcessBuilder("/bin/sh", "-c", "printf '出力'; printf '警告' >&2").start()
        val result = RootShell.collect(process, 5_000)
        assertTrue(result.isSuccess)
        assertEquals("出力", result.stdout)
        assertEquals("警告", result.stderr)
    }

    @Test
    fun collect_preservesNonZeroExit() {
        val process = ProcessBuilder("/bin/sh", "-c", "printf '失敗' >&2; exit 7").start()
        val result = RootShell.collect(process, 5_000)
        assertFalse(result.isSuccess)
        assertEquals(7, result.exitCode)
        assertEquals("失敗", result.errorSummary())
    }

    @Test
    fun collect_doesNotAcceptPartialOutput() {
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("読取失敗")
        }
        val result = RootShell.collect(FinishedProcess(broken), 1_000)
        assertFalse(result.isSuccess)
        assertFalse(result.timedOut)
    }

    @Test
    fun collect_closesBlockedReaderEvenAfterSuccessfulProcessExit() {
        val closed = CountDownLatch(1)
        val blocked = object : InputStream() {
            override fun read(): Int {
                try {
                    closed.await()
                } catch (_: InterruptedException) {
                    throw IOException("読み取りを中断")
                }
                return -1
            }

            override fun close() = closed.countDown()
        }
        val result = RootShell.collect(FinishedProcess(blocked), 100)
        assertFalse(result.isSuccess)
        assertTrue(result.timedOut)
        assertTrue(closed.await(1, TimeUnit.SECONDS))
    }

    @Test
    fun collect_terminatesOverdueProcess() {
        val process = ProcessBuilder("/bin/sh", "-c", "exec sleep 30").start()
        val result = RootShell.collect(process, 100)
        assertTrue(result.timedOut)
        assertFalse(result.isSuccess)
        assertTrue(process.waitFor(2, TimeUnit.SECONDS))
    }

    /** プロセスだけが先に正常終了した状態を再現する。 */
    private class FinishedProcess(private val output: InputStream) : Process() {
        override fun getInputStream() = output
        override fun getErrorStream() = ByteArrayInputStream(byteArrayOf())
        override fun getOutputStream() = ByteArrayOutputStream()
        override fun waitFor() = 0
        override fun exitValue() = 0
        override fun destroy() = Unit
    }
}
