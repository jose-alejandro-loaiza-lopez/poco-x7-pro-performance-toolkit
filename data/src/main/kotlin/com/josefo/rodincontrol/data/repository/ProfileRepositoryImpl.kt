package com.josefo.rodincontrol.data.repository

import android.content.Context
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.DispatcherProvider
import com.josefo.rodincontrol.core.common.ErrorCode
import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.data.R
import com.josefo.rodincontrol.data.mapper.PROFILES_SCHEMA_VERSION
import com.josefo.rodincontrol.data.mapper.ProfileDto
import com.josefo.rodincontrol.data.mapper.ProfilesFileDto
import com.josefo.rodincontrol.data.mapper.toDomain
import com.josefo.rodincontrol.data.mapper.toDto
import com.josefo.rodincontrol.domain.profiles.BuiltInTexts
import com.josefo.rodincontrol.domain.profiles.DefaultProfiles
import com.josefo.rodincontrol.domain.profiles.ProfileValidator
import com.josefo.rodincontrol.domain.repository.ProfileRepository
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

class ProfileRepositoryImpl(
    private val context: Context,
    private val dispatchers: DispatcherProvider,
) : ProfileRepository {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val file = File(context.filesDir, FILE_NAME)
    private val mutex = Mutex()
    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    private var loaded = false

    override fun observeProfiles(): Flow<List<Profile>> = flow {
        ensureLoaded()
        emitAll(_profiles)
    }

    override suspend fun getProfile(id: String): Profile? = withContext(dispatchers.io) {
        ensureLoaded()
        _profiles.value.firstOrNull { it.id == id }
    }

    override suspend fun saveProfile(profile: Profile): AppResult<Unit> = withContext(dispatchers.io) {
        if (profile.id == BuiltInIds.STOCK) {
            return@withContext AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "STOCK_PROFILE_READ_ONLY"))
        }
        mutex.withLock {
            ensureLoadedLocked()
            val current = _profiles.value.toMutableList()
            val index = current.indexOfFirst { it.id == profile.id }
            val finalProfile = if (index >= 0) {
                profile.copy(isBuiltIn = current[index].isBuiltIn || profile.isBuiltIn)
            } else {
                profile.copy(isBuiltIn = profile.isBuiltIn && builtIns().any { it.id == profile.id })
            }
            if (index >= 0) current[index] = finalProfile else current.add(finalProfile)
            if (persistLocked(current)) {
                _profiles.value = current
                AppResult.Success(Unit)
            } else {
                AppResult.Failure(AppError(ErrorCode.STORAGE_ERROR, "No se pudo escribir $FILE_NAME"))
            }
        }
    }

    override suspend fun deleteProfile(id: String): AppResult<Unit> = withContext(dispatchers.io) {
        mutex.withLock {
            ensureLoadedLocked()
            val current = _profiles.value
            val target = current.firstOrNull { it.id == id }
                ?: return@withLock AppResult.Success(Unit)
            if (target.isBuiltIn) {
                return@withLock AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "BUILT_IN_PROFILE"))
            }
            val updated = current.filterNot { it.id == id }
            if (persistLocked(updated)) {
                _profiles.value = updated
                AppResult.Success(Unit)
            } else {
                AppResult.Failure(AppError(ErrorCode.STORAGE_ERROR, "No se pudo escribir $FILE_NAME"))
            }
        }
    }

    override suspend fun resetBuiltIns(): AppResult<Unit> = withContext(dispatchers.io) {
        mutex.withLock {
            ensureLoadedLocked()
            val custom = _profiles.value.filterNot { it.isBuiltIn }
            val updated = builtIns() + custom
            if (persistLocked(updated)) {
                _profiles.value = updated
                AppResult.Success(Unit)
            } else {
                AppResult.Failure(AppError(ErrorCode.STORAGE_ERROR, "No se pudo escribir $FILE_NAME"))
            }
        }
    }

    override suspend fun exportJson(): AppResult<String> = withContext(dispatchers.io) {
        ensureLoaded()
        runCatching {
            json.encodeToString(ProfilesFileDto(profiles = _profiles.value.map { it.toDto() }))
        }.fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { AppResult.Failure(AppError(ErrorCode.STORAGE_ERROR, it.message)) },
        )
    }

    override suspend fun importJson(jsonText: String): AppResult<Int> = withContext(dispatchers.io) {
        if (jsonText.length > MAX_IMPORT_CHARS) {
            return@withContext AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "IMPORT_TOO_LARGE"))
        }
        val parsed = runCatching {
            json.decodeFromString<ProfilesFileDto>(jsonText)
        }.getOrElse {
            return@withContext AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "INVALID_JSON"))
        }
        if (parsed.profiles.isEmpty()) {
            return@withContext AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "EMPTY_PROFILES"))
        }
        if (parsed.profiles.size > MAX_IMPORT_PROFILES) {
            return@withContext AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "TOO_MANY_PROFILES"))
        }
        val imported = mutableListOf<Profile>()
        val ids = mutableSetOf<String>()
        val sourceProfiles = if (parsed.version < PROFILES_SCHEMA_VERSION) {
            migrateLegacyProfiles(parsed.profiles, parsed.version)
        } else {
            parsed.profiles
        }
        val importDefaults = builtIns()
        sourceProfiles.forEachIndexed { index, dto: ProfileDto ->
            if (dto.id.isBlank()) {
                return@withContext AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "EMPTY_ID_AT_$index"))
            }
            if (!ids.add(dto.id)) {
                return@withContext AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "DUPLICATE_ID_${dto.id}"))
            }
            val normalized = ProfileValidator.normalize(dto.toDomain())
            val issues = ProfileValidator.validate(normalized)
            if (issues.isNotEmpty()) {
                return@withContext AppResult.Failure(
                    AppError(ErrorCode.INVALID_PROFILE, "${dto.id}:${issues.joinToString(",") { it.name }}"),
                )
            }
            imported += refreshLegacyBuiltInTexts(normalized, importDefaults, parsed.version)
        }
        mutex.withLock {
            ensureLoadedLocked()
            val defaults = builtIns()
            val stockDefault = defaults.first { it.id == BuiltInIds.STOCK }
            val merged = buildList {
                // Stock is immutable: imports cannot replace its factory definition.
                imported.forEach { profile ->
                    add(if (profile.id == BuiltInIds.STOCK) stockDefault else profile)
                }
                defaults.forEach { builtIn ->
                    if (none { it.id == builtIn.id }) add(builtIn)
                }
            }
            if (persistLocked(merged)) {
                _profiles.value = merged
                AppResult.Success(imported.size)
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
        val defaults = builtIns()
        var migrated = false
        val loadedProfiles = runCatching {
            if (!file.exists()) {
                null
            } else {
                val dto = json.decodeFromString<ProfilesFileDto>(file.readText())
                val legacyVersion = dto.version
                val sourceProfiles = if (legacyVersion < PROFILES_SCHEMA_VERSION) {
                    migrated = true
                    migrateLegacyProfiles(dto.profiles, legacyVersion)
                } else {
                    dto.profiles
                }
                val candidates = sourceProfiles.map { dto ->
                    val normalized = ProfileValidator.normalize(dto.toDomain())
                    if (!RefreshRates.isValid(normalized.forceRefreshRateHz)) {
                        migrated = true
                        normalized.copy(forceRefreshRateHz = RefreshRates.OFF)
                    } else {
                        normalized
                    }
                }
                val seen = mutableSetOf<String>()
                val valid = candidates.filter { profile ->
                    profile.id.isNotBlank() && seen.add(profile.id) &&
                        profile.name.isNotBlank() && profile.cpu.governor.isNotBlank()
                }
                if (valid.isEmpty()) {
                    null
                } else {
                    val stockDefault = defaults.first { it.id == BuiltInIds.STOCK }
                    val withStock = valid.map { profile ->
                        if (profile.id == BuiltInIds.STOCK && profile != stockDefault) {
                            migrated = true
                            stockDefault
                        } else {
                            refreshLegacyBuiltInTexts(profile, defaults, legacyVersion)
                        }
                    }
                    withStock + defaults.filter { def -> withStock.none { it.id == def.id } }
                }
            }
        }.getOrNull()

        if (loadedProfiles != null) {
            _profiles.value = loadedProfiles
            if (migrated) persistLocked(loadedProfiles)
        } else {
            _profiles.value = defaults
            persistLocked(defaults)
        }
        loaded = true
    }

    /**
     * Schema migrations:
     *  - v1/v2 -> v3: legacy force120 flag becomes forceRefreshRateHz = 120.
     *  - v3 -> v4: built-in Performance/Gaming reset the POWERHAL GPU/CPU
     *    bypasses to off (they are opt-in only; custom profiles are untouched).
     */
    private fun migrateLegacyProfiles(profiles: List<ProfileDto>, version: Int): List<ProfileDto> =
        profiles.map { dto ->
            var out = dto
            if (version < 3 && out.forceRefreshRateHz == 0 && out.force120) {
                out = out.copy(forceRefreshRateHz = 120)
            }
            if (version < 4 && out.builtIn &&
                (out.id == BuiltInIds.PERFORMANCE || out.id == BuiltInIds.GAMING)
            ) {
                out = out.copy(
                    bypassPowerHalGpuLimit = false,
                    bypassPowerHalCpuLimit = false,
                )
            }
            out
        }

    private fun refreshLegacyBuiltInTexts(
        profile: Profile,
        defaults: List<Profile>,
        version: Int,
    ): Profile {
        if (version >= 4 || !profile.isBuiltIn) return profile
        if (profile.id != BuiltInIds.PERFORMANCE && profile.id != BuiltInIds.GAMING) return profile
        val default = defaults.firstOrNull { it.id == profile.id } ?: return profile
        return profile.copy(name = default.name, description = default.description)
    }

    private fun persistLocked(profiles: List<Profile>): Boolean = runCatching {
        val payload = json.encodeToString(ProfilesFileDto(profiles = profiles.map { it.toDto() }))
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(payload)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            file.writeText(payload)
            tmp.delete()
        }
        true
    }.getOrDefault(false)

    private fun builtIns(): List<Profile> = DefaultProfiles.builtIns(
        BuiltInTexts(
            stockName = context.getString(R.string.builtin_stock_name),
            stockDescription = context.getString(R.string.builtin_stock_desc),
            ecoName = context.getString(R.string.builtin_eco_name),
            ecoDescription = context.getString(R.string.builtin_eco_desc),
            performanceName = context.getString(R.string.builtin_performance_name),
            performanceDescription = context.getString(R.string.builtin_performance_desc),
            gamingName = context.getString(R.string.builtin_gaming_name),
            gamingDescription = context.getString(R.string.builtin_gaming_desc),
        ),
    )

    companion object {
        private const val FILE_NAME = "profiles.json"
        private const val MAX_IMPORT_CHARS = 256 * 1024
        private const val MAX_IMPORT_PROFILES = 200
    }
}
