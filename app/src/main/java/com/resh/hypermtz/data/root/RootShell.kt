package com.resh.hypermtz.data.root

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
) {
    val isSuccess: Boolean get() = exitCode == 0
}

object RootShell {

    /**
     * Safely quotes a string for POSIX /bin/sh using single quotes.
     */
    fun shellQuote(value: String): String {
        return "'" + value.replace("'", "'\"'\"'") + "'"
    }

    suspend fun hasRoot(): Boolean = withContext(Dispatchers.IO) {
        val result = execBlocking("id -u", timeoutSec = 5)
        result.isSuccess && result.stdout.trim() == "0"
    }

    suspend fun exec(
        command: String,
        timeoutSec: Long = 30,
        onLine: ((String) -> Unit)? = null,
    ): ShellResult = withContext(Dispatchers.IO) {
        execBlocking(command, timeoutSec, onLine)
    }

    fun execBlocking(
        command: String,
        timeoutSec: Long = 30,
        onLine: ((String) -> Unit)? = null,
    ): ShellResult {
        return try {
            val process = ProcessBuilder("su", "-c", command).start()
            val stdoutBuilder = StringBuilder()
            val stderrBuilder = StringBuilder()

            val stdoutThread = Thread {
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val safeLine = line ?: continue
                        stdoutBuilder.appendLine(safeLine)
                        onLine?.invoke(safeLine)
                    }
                }
            }
            val stderrThread = Thread {
                BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val safeLine = line ?: continue
                        stderrBuilder.appendLine(safeLine)
                        onLine?.invoke("[err] $safeLine")
                    }
                }
            }

            stdoutThread.start()
            stderrThread.start()

            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                stdoutThread.join(1000)
                stderrThread.join(1000)
                return ShellResult(
                    exitCode = 124,
                    stdout = stdoutBuilder.toString().trimEnd(),
                    stderr = (stderrBuilder.toString() + "\nCommand timed out after ${timeoutSec}s").trim(),
                )
            }

            stdoutThread.join(2000)
            stderrThread.join(2000)

            ShellResult(
                exitCode = process.exitValue(),
                stdout = stdoutBuilder.toString().trimEnd(),
                stderr = stderrBuilder.toString().trimEnd(),
            )
        } catch (t: Throwable) {
            ShellResult(
                exitCode = -1,
                stdout = "",
                stderr = t.message ?: t::class.java.simpleName,
            )
        }
    }
}
