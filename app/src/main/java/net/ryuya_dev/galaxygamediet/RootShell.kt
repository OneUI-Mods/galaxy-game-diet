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

    /**
     * Root 権限が付与されているかを確認する。
     */
    fun hasRoot(): Boolean {
        val result = run("id -u", 5_000L)
        return result.isSuccess && result.stdout.trim() == "0"
    }

    /**
     * 指定タイムアウトで su コマンドを実行する。
     */
    fun run(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Result {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su", "-c", command).start()
            val outBuf = ByteArrayOutputStream()
            val errBuf = ByteArrayOutputStream()

            val outThread = Thread({ drainStream(process.inputStream, outBuf) }, "RootShell-stdout")
            val errThread = Thread({ drainStream(process.errorStream, errBuf) }, "RootShell-stderr")
            outThread.start()
            errThread.start()

            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                outThread.join(1_000L)
                errThread.join(1_000L)
                Result(
                    exitCode = -1,
                    stdout = outBuf.toString(StandardCharsets.UTF_8),
                    stderr = errBuf.toString(StandardCharsets.UTF_8),
                    timedOut = true,
                )
            } else {
                outThread.join(2_000L)
                errThread.join(2_000L)
                Result(
                    exitCode = process.exitValue(),
                    stdout = outBuf.toString(StandardCharsets.UTF_8),
                    stderr = errBuf.toString(StandardCharsets.UTF_8),
                    timedOut = false,
                )
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            process?.destroyForcibly()
            Result(exitCode = -1, stdout = "", stderr = "interrupted", timedOut = false)
        } catch (e: IOException) {
            Result(exitCode = -1, stdout = "", stderr = e.message ?: "io error", timedOut = false)
        }
    }

    private fun drainStream(input: InputStream, out: ByteArrayOutputStream) {
        val buffer = ByteArray(4096)
        try {
            input.use { stream ->
                while (true) {
                    val count = stream.read(buffer)
                    if (count == -1) break
                    out.write(buffer, 0, count)
                }
            }
        } catch (_: IOException) {
            // プロセス強制終了時のクローズ例外は無視する
        }
    }
}
