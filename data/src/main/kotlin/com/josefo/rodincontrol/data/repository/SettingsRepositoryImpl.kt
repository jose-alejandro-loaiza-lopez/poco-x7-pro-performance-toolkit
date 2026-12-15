package com.josefo.rodincontrol.data.repository

import android.content.Context
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.DispatcherProvider
import com.josefo.rodincontrol.core.common.ErrorCode
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.BuiltInIds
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

    private val appContext = context.applicationContext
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
        val currentBootId = readBootId()
        val restored = runCatching {
            if (file.exists()) {
                json.decodeFromString<SettingsDto>(file.readText()).toDomain()
            } else {
                null
            }
        }.getOrNull()
        val bootChanged = restored != null && currentBootId != null &&
            restored.lastBootId != null && restored.lastBootId != currentBootId
        val normalized = when {
            restored == null -> AppSettings(lastBootId = currentBootId)
            bootChanged -> restored.copy(
                // Runtime CPU/GPU/thermal/refresh tweaks are gone after reboot.
                lastAppliedProfileId = BuiltInIds.STOCK,
                lastAppliedAtEpochMs = null,
                lastBootId = currentBootId,
            )
            currentBootId != null && restored.lastBootId != currentBootId -> {
                restored.copy(lastBootId = currentBootId)
            }
            else -> restored
        }
        _settings.value = normalized
        loaded = true
        if (normalized != restored) {
            persistLocked(normalized)
        } else {
            syncLanguagePref(normalized.language)
        }
    }

    private fun readBootId(): String? = runCatching {
        File("/proc/sys/kernel/random/boot_id").readText().trim().ifBlank { null }
    }.getOrNull()

    private fun persistLocked(settings: AppSettings): Boolean = runCatching {
        val payload = json.encodeToString(settings.toDto())
        val tmp = File(file.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(payload)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            file.writeText(payload)
            tmp.delete()
        }
        syncLanguagePref(settings.language)
        true
    }.getOrDefault(false)

    /**
     * Mirrors the chosen language into SharedPreferences so MainActivity can apply
     * the locale synchronously in attachBaseContext before the first composition.
     */
    private fun syncLanguagePref(language: String) {
        runCatching {
            appContext.getSharedPreferences(AppSettings.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(AppSettings.KEY_LANGUAGE, language)
                .commit()
        }
    }

    companion object {
        private const val FILE_NAME = "settings.json"
    }
}
