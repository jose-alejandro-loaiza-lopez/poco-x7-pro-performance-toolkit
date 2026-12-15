package com.josefo.rodincontrol.data.root

import android.content.Context
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.DispatcherProvider
import com.josefo.rodincontrol.core.common.ErrorCode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Installs the embedded POSIX shell engine into /data/local/tmp/rodin-control
 * using root. Nothing is written to /system, /vendor or boot partitions.
 */
class ScriptManager(
    private val context: Context,
    private val dispatchers: DispatcherProvider,
) {
    private val mutex = Mutex()

    @Volatile
    private var installed = false

    var scriptPath: String = "$STATE_DIR/rodin.sh"
        private set

    suspend fun ensureInstalled(): AppResult<Unit> = mutex.withLock {
        if (installed) return@withLock AppResult.Success(Unit)
        val result = withContext(dispatchers.io) { install() }
        if (result is AppResult.Success) installed = true
        result
    }

    private fun install(): AppResult<Unit> {
        val script = try {
            context.assets.open(SCRIPT_ASSET).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            return AppResult.Failure(AppError(ErrorCode.SCRIPT_INSTALL_FAILED, e.message))
        }
        return try {
            val command = "mkdir -p '$STATE_DIR' && cat > '$scriptPath' && chmod 755 '$scriptPath'"
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            process.outputStream.use { it.write(script.toByteArray(Charsets.UTF_8)) }
            val finished = process.waitFor(INSTALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return AppResult.Failure(AppError(ErrorCode.TIMEOUT, "Installing root script timed out"))
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            if (process.exitValue() == 0) {
                AppResult.Success(Unit)
            } else {
                val code = if (output.contains("Permission denied", ignoreCase = true)) {
                    ErrorCode.ROOT_DENIED
                } else {
                    ErrorCode.SCRIPT_INSTALL_FAILED
                }
                AppResult.Failure(AppError(code, output.ifBlank { "exit=${process.exitValue()}" }))
            }
        } catch (e: Exception) {
            AppResult.Failure(AppError(ErrorCode.ROOT_UNAVAILABLE, e.message))
        }
    }

    companion object {
        const val STATE_DIR = "/data/local/tmp/rodin-control"
        private const val SCRIPT_ASSET = "rodin.sh"
        private const val INSTALL_TIMEOUT_SECONDS = 15L
    }
}
