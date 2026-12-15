package com.josefo.rodincontrol.data.repository

import android.content.Context
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.DispatcherProvider
import com.josefo.rodincontrol.core.common.ErrorCode
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.data.mapper.SettingsDto
import com.josefo.rodincontrol.data.mapper.toDomain
import com.josefo.rodincontrol.data.mapper.toDto
import com.josefo.rodincontrol.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class SettingsRepositoryImpl(
    context: Context,
    private val dispatchers: DispatcherProvider,
) : SettingsRepository {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val file = File(context.filesDir, FILE_NAME)
    private val mutex = Mutex()
    private val _settings = MutableStateFlow(AppSettings())
    private var loaded = false

    override fun observeSettings(): Flow<AppSettings> = flow {
        ensureLoaded()
        emitAll(_settings)
    }

    override suspend fun currentSettings(): AppSettings {
        ensureLoaded()
        return _settings.value
    }

    override suspend fun updateSettings(
        transform: (AppSettings) -> AppSettings,
    ): AppResult<AppSettings> = withContext(dispatchers.io) {
        mutex.withLock {
            ensureLoadedLocked()
            val updated = transform(_settings.value)
            val persisted = persistLocked(updated)
            _settings.value = updated
            if (persisted) {
                AppResult.Success(updated)
            } else {
                AppResult.Failure(AppError(ErrorCode.STORAGE_ERROR, "No se pudo escribir $FILE_NAME"))
            }
        }
    }

    private suspend fun ensureLoaded() = withContext(dispatchers.io) {
        mutex.withLock { ensureLoadedLocked() }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        val restored = runCatching {
            if (file.exists()) {
                json.decodeFromString<SettingsDto>(file.readText()).toDomain()
            } else {
                null
            }
        }.getOrNull()
        _settings.value = restored ?: AppSettings()
        loaded = true
        if (restored == null) persistLocked(_settings.value)
    }

    private fun persistLocked(settings: AppSettings): Boolean = runCatching {
        val payload = json.encodeToString(settings.toDto())
        val tmp = File(file.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(payload)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            file.writeText(payload)
            tmp.delete()
        }
        true
    }.getOrDefault(false)

    companion object {
        private const val FILE_NAME = "settings.json"
    }
}
