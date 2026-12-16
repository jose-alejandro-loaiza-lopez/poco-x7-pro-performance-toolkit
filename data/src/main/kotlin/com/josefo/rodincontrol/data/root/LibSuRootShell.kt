package com.josefo.rodincontrol.data.root

import android.content.Context
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.DispatcherProvider
import com.josefo.rodincontrol.core.common.ErrorCode
import com.topjohnwu.superuser.NoShellException
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.AbstractList
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

interface RootShell {
    suspend fun exec(vararg args: String): AppResult<String>
}

/**
 * Runs the embedded engine through a persistent root shell managed by topjohnwu's LibSU.
 * Shell arguments are single-quoted, commands are allow-listed and every job has a timeout.
 */
class LibSuRootShell(
    context: Context,
    private val scriptManager: ScriptManager,
    private val dispatchers: DispatcherProvider,
    private val commandTimeoutSeconds: Long = DEFAULT_COMMAND_TIMEOUT_SECONDS,
) : RootShell {

    private val appContext = context.applicationContext
    private val commandLock = Mutex()
    private val shellLock = Mutex()
    private var shell: Shell? = null

    override suspend fun exec(vararg args: String): AppResult<String> {
        val commandName = args.firstOrNull()
        if (commandName == null || commandName !in ALLOWED_ENGINE_COMMANDS) {
            return AppResult.Failure(AppError(ErrorCode.COMMAND_FAILED, "command_not_allowed"))
        }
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
        return withContext(dispatchers.io) {
            commandLock.withLock { runCommand(command) }
        }
    }

    private suspend fun runCommand(command: String): AppResult<String> {
        val out = BoundedLineList()
        val err = BoundedLineList()
        return try {
            val current = currentShell()
            val future = current.newJob().add(command).to(out, err).enqueue()
            val result = try {
                future.get(commandTimeoutSeconds, TimeUnit.SECONDS)
            } catch (e: TimeoutException) {
                future.cancel(true)
                resetShell()
                return AppResult.Failure(AppError(ErrorCode.TIMEOUT, "Root command timed out"))
            } catch (e: InterruptedException) {
                future.cancel(true)
                Thread.currentThread().interrupt()
                return AppResult.Failure(AppError(ErrorCode.TIMEOUT, "Interrupted"))
            } catch (e: ExecutionException) {
                val cause = e.cause
                if (cause is NoShellException) throw cause
                throw cause ?: e
            }
            val output = (out + err).joinToString("\n").trimEnd().take(MAX_OUTPUT_CHARS)
            if (result.isSuccess) {
                AppResult.Success(output)
            } else {
                AppResult.Failure(mapError(output, result.code))
            }
        } catch (e: NoShellException) {
            resetShell()
            AppResult.Failure(AppError(rootErrorCode(e.message), e.message))
        } catch (e: RootShellDeniedException) {
            resetShell()
            AppResult.Failure(AppError(ErrorCode.ROOT_DENIED, e.message))
        } catch (e: Exception) {
            resetShell()
            AppResult.Failure(AppError(ErrorCode.ROOT_UNAVAILABLE, e.message))
        }
    }

    private suspend fun currentShell(): Shell = shellLock.withLock {
        val existing = shell
        if (existing != null && existing.isAlive) {
            if (existing.isRoot) return@withLock existing
            runCatching { existing.close() }
            shell = null
            throw RootShellDeniedException("Root shell is not running as root")
        }
        shell = null
        val created = Shell.Builder.create()
            .setContext(appContext)
            .setTimeout(SHELL_INIT_TIMEOUT_SECONDS)
            .setCommands("su")
            .build()
        if (!created.isRoot) {
            runCatching { created.close() }
            throw RootShellDeniedException("Root shell is not running as root")
        }
        shell = created
        created
    }

    private suspend fun resetShell() {
        shellLock.withLock {
            runCatching { shell?.close() }
            shell = null
        }
    }

    private fun rootErrorCode(message: String?): ErrorCode {
        val text = message.orEmpty()
        return if (text.contains("denied", ignoreCase = true) ||
            text.contains("not allowed", ignoreCase = true) ||
            text.contains("permission", ignoreCase = true)
        ) {
            ErrorCode.ROOT_DENIED
        } else {
            ErrorCode.ROOT_UNAVAILABLE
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

    private class RootShellDeniedException(message: String) : RuntimeException(message)

    companion object {
        private const val DEFAULT_COMMAND_TIMEOUT_SECONDS = 30L
        private const val SHELL_INIT_TIMEOUT_SECONDS = 30L
        internal const val MAX_OUTPUT_CHARS = 1_000_000
        internal const val MAX_OUTPUT_LINES = 4_000
    }
}

/**
 * LibSU collects every stdout/stderr line before returning a result. Bound what we
 * retain so a misbehaving or unexpected command cannot grow memory without limit.
 */
internal class BoundedLineList(
    private val maxChars: Int = LibSuRootShell.MAX_OUTPUT_CHARS,
    private val maxLines: Int = LibSuRootShell.MAX_OUTPUT_LINES,
) : AbstractList<String>() {
    private val lines = ArrayList<String>()
    private var chars = 0

    @Synchronized
    override fun add(element: String): Boolean {
        if (lines.size >= maxLines || element.length > maxChars - chars) return true
        lines.add(element)
        chars += element.length
        return true
    }

    @Synchronized
    override fun get(index: Int): String = lines[index]

    @get:Synchronized
    override val size: Int
        get() = lines.size
}

internal val ALLOWED_ENGINE_COMMANDS: Set<String> = setOf(
    "snapshot",
    "opps",
    "profile-apply",
    "cpu-manual",
    "gpu-opp",
    "gpu-stock",
    "restore-all",
    "refresh-rate",
    "guard-set",
    "powerhal-bypass",
    "powerhal-cpu-bypass",
    "watch-stop",
    "battery-optimization-ignore",
    "hyperos-game-tweak",
)

internal fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
