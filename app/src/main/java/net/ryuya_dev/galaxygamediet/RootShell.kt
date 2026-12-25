package net.ryuya_dev.galaxygamediet

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Root シェル（su）を安全かつタイムアウト付きで実行するユーティリティ。
 */
object RootShell {

    /** 既定のコマンド実行タイムアウト（ミリ秒）。 */
    const val DEFAULT_TIMEOUT_MS: Long = 15_000L

    /**
     * コマンド実行結果を表す不変モデル。
     */
    data class Result(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val timedOut: Boolean,
    ) {
        /** 正常終了したかどうかを返す。 */
        val isSuccess: Boolean
            get() = !timedOut && exitCode == 0

        /** エラー表示用の簡潔なメッセージを返す。 */
        fun errorSummary(): String =
            when {
                timedOut -> "timeout"
                stderr.isNotBlank() -> stderr.trim()
                stdout.isNotBlank() -> stdout.trim()
                else -> "exit=$exitCode"
            }
    }

    /** 指定した期限内に標準出力と標準エラーの読み取りまで完了させる。 */
    fun run(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Result =
        try {
            collect(ProcessBuilder("su", "-c", command).start(), timeoutMs)
        } catch (error: IOException) {
            Result(-1, "", error.message ?: "io error", false)
        }

    internal fun collect(process: Process, timeoutMs: Long): Result {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val stdout = StreamReader(process.inputStream, "stdout")
        val stderr = StreamReader(process.errorStream, "stderr")
        val readers = listOf(stdout, stderr)
        var timedOut = false
        var interrupted = false
        var failure: String? = null
        try {
            readers.forEach { it.start() }
            process.outputStream.close()
            if (process.waitFor(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                for (reader in readers) {
                    val remaining = deadline - System.nanoTime()
                    if (remaining > 0) TimeUnit.NANOSECONDS.timedJoin(reader, remaining)
                    if (reader.isAlive) timedOut = true
                }
            } else {
                timedOut = true
            }
        } catch (_: InterruptedException) {
            interrupted = true
        } catch (error: IOException) {
            failure = error.message ?: "io error"
        } finally {
            if (process.isAlive) process.destroyForcibly()
            for (stream in listOf(process.outputStream, process.inputStream, process.errorStream)) {
                try {
                    stream.close()
                } catch (error: IOException) {
                    failure = error.message ?: "io error"
                }
            }
            for (reader in readers) {
                if (reader.isAlive) {
                    reader.interrupt()
                    try {
                        reader.join(500)
                    } catch (_: InterruptedException) {
                        interrupted = true
                    }
                }
            }
            if (interrupted) Thread.currentThread().interrupt()
        }
        if (interrupted) return Result(-1, "", "interrupted", false)
        if (readers.any { it.isAlive || !it.complete } || failure != null || timedOut) {
            return Result(-1, "", failure ?: "incomplete output", timedOut)
        }
        return Result(process.exitValue(), stdout.text(), stderr.text(), false)
    }

    private class StreamReader(private val input: InputStream, name: String) : Thread("RootShell-$name") {
        private val buffer = ByteArrayOutputStream()
        var complete = false
            private set

        init {
            isDaemon = true
        }

        override fun run() {
            try {
                input.copyTo(buffer)
                complete = true
            } catch (_: IOException) {
                // 読み取り失敗や期限超過時の切断では、途中までの出力を成功扱いしない。
            }
        }

        fun text(): String = buffer.toString(StandardCharsets.UTF_8)
    }
}
