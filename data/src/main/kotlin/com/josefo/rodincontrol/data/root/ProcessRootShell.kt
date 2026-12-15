package com.josefo.rodincontrol.data.root

import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.DispatcherProvider
import com.josefo.rodincontrol.core.common.ErrorCode
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

interface RootShell {
    suspend fun exec(vararg args: String): AppResult<String>
}

/**
 * Runs the embedded engine via `su -c "sh rodin.sh ..."`.
 * Supports both KernelSU and Magisk (any su implementation present in PATH).
 */
class ProcessRootShell(
    private val scriptManager: ScriptManager,
    private val dispatchers: DispatcherProvider,
    private val timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
) : RootShell {

    override suspend fun exec(vararg args: String): AppResult<String> {
        val install = scriptManager.ensureInstalled()
        if (install is AppResult.Failure) return install

        val command = buildString {
            append("sh ")
            append(shellQuote(scriptManager.scriptPath))
            args.forEach { arg ->
                append(' ')
                append(shellQuote(arg))
            }
        }
        return withContext(dispatchers.io) { runCommand(command) }
    }

    private suspend fun runCommand(command: String): AppResult<String> = coroutineScope {
        val process = try {
            ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            return@coroutineScope AppResult.Failure(AppError(ErrorCode.ROOT_UNAVAILABLE, e.message))
        }
        val reader = async(dispatchers.io) {
            process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        val finished = try {
            process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            process.destroyForcibly()
            return@coroutineScope AppResult.Failure(AppError(ErrorCode.TIMEOUT, "Interrupted"))
        }
        if (!finished) {
            process.destroyForcibly()
            reader.cancel()
            return@coroutineScope AppResult.Failure(AppError(ErrorCode.TIMEOUT, "Root command timed out"))
        }
        val output = runCatching { reader.await() }.getOrDefault("")
        if (process.exitValue() == 0) {
            AppResult.Success(output)
        } else {
            AppResult.Failure(mapError(output, process.exitValue()))
        }
    }

    private fun mapError(output: String, exitCode: Int): AppError {
        val errorKey = output.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("error=") }
            ?.removePrefix("error=")
            ?.trim()
        val code = when (errorKey) {
            "not_root" -> ErrorCode.ROOT_DENIED
            "invalid_governor" -> ErrorCode.INVALID_GOVERNOR
            "invalid_opp_index", "gpu_table_missing", "gpu_not_writable" -> ErrorCode.INVALID_OPP
            "powerhal_unavailable", "powerhal_cpu_unavailable" -> ErrorCode.DEVICE_UNSUPPORTED
            "invalid_refresh_rate", "invalid_gpu_mode", "invalid_args", "unknown_command" -> ErrorCode.COMMAND_FAILED
            else -> when {
                output.contains("Permission denied", ignoreCase = true) ||
                    output.contains("not allowed", ignoreCase = true) -> ErrorCode.ROOT_DENIED
                else -> ErrorCode.COMMAND_FAILED
            }
        }
        return AppError(code, errorKey ?: output.trim().take(240).ifBlank { "exit=$exitCode" })
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    companion object {
        private const val DEFAULT_TIMEOUT_SECONDS = 30L
    }
}
