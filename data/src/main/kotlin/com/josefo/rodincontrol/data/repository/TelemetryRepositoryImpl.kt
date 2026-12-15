package com.josefo.rodincontrol.data.repository

import android.os.SystemClock
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.DispatcherProvider
import com.josefo.rodincontrol.core.common.ErrorCode
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.GpuOpp
import com.josefo.rodincontrol.data.parser.SnapshotParser
import com.josefo.rodincontrol.data.root.RootShell
import com.josefo.rodincontrol.domain.repository.TelemetryRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class TelemetryRepositoryImpl(
    private val rootShell: RootShell,
    private val dispatchers: DispatcherProvider,
) : TelemetryRepository {

    private val parser = SnapshotParser()
    private val mutex = Mutex()

    override fun observeSnapshot(intervalMs: Long): Flow<DeviceSnapshot> = flow {
        val interval = intervalMs.coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS)
        while (currentCoroutineContext().isActive) {
            val startedAt = SystemClock.elapsedRealtime()
            val snapshot = fetchInternal()
            emit(snapshot)
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val minDelay = if (snapshot.rootAvailable) 150L else 3000L
            delay((interval - elapsed).coerceAtLeast(minDelay))
        }
    }.flowOn(dispatchers.io)

    override suspend fun fetchSnapshot(): AppResult<DeviceSnapshot> = withContext(dispatchers.io) {
        val snapshot = fetchInternal()
        if (snapshot.rootAvailable) {
            AppResult.Success(snapshot)
        } else {
            AppResult.Failure(AppError(ErrorCode.ROOT_DENIED, snapshot.error))
        }
    }

    override suspend fun fetchGpuOpps(): AppResult<List<GpuOpp>> = withContext(dispatchers.io) {
        when (val result = rootShell.exec("opps")) {
            is AppResult.Failure -> result
            is AppResult.Success -> {
                val opps = result.data.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("opp=") }
                    .mapNotNull { line ->
                        val parts = line.removePrefix("opp=").split(':')
                        val index = parts.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
                        val freq = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                        GpuOpp(index = index, freqKHz = freq)
                    }
                    .sortedBy { it.index }
                    .toList()
                if (opps.isEmpty()) {
                    AppResult.Failure(AppError(ErrorCode.DEVICE_UNSUPPORTED, "empty_opp_table"))
                } else {
                    AppResult.Success(opps)
                }
            }
        }
    }

    private suspend fun fetchInternal(): DeviceSnapshot = mutex.withLock {
        when (val result = rootShell.exec("snapshot")) {
            is AppResult.Failure -> DeviceSnapshot.rootUnavailable(
                error = listOfNotNull(result.error.code.name, result.error.detail).joinToString(": "),
            )
            is AppResult.Success -> parser.parse(result.data)
        }
    }

    companion object {
        private const val MIN_INTERVAL_MS = 500L
        private const val MAX_INTERVAL_MS = 5000L
    }
}
