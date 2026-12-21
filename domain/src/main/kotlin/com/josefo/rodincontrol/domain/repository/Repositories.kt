package com.josefo.rodincontrol.domain.repository

import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.CpuManualConfig
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.GpuOpp
import com.josefo.rodincontrol.core.model.Profile
import kotlinx.coroutines.flow.Flow

interface TelemetryRepository {
    fun observeSnapshot(intervalMs: Long): Flow<DeviceSnapshot>
    suspend fun fetchSnapshot(): AppResult<DeviceSnapshot>
    suspend fun fetchGpuOpps(): AppResult<List<GpuOpp>>
}

interface DeviceControlRepository {
    suspend fun applyProfile(
        profile: Profile,
        guardEnabled: Boolean,
        guardLimitC: Int,
        preferredRefreshRateHz: Int,
    ): AppResult<Unit>

    suspend fun applyCpuManual(
        config: CpuManualConfig,
        guardEnabled: Boolean,
        guardLimitC: Int,
        preferredRefreshRateHz: Int,
    ): AppResult<Unit>

    suspend fun setGpuOpp(
        oppIndex: Int,
        guardEnabled: Boolean,
        guardLimitC: Int,
    ): AppResult<Unit>

    suspend fun restoreGpuStock(): AppResult<Unit>
    suspend fun restoreAllStock(): AppResult<Unit>
    suspend fun setRefreshRate(hz: Int?): AppResult<Unit>
    suspend fun setThermalGuard(enabled: Boolean, limitC: Int): AppResult<Unit>
    suspend fun setPowerHalBypass(enabled: Boolean): AppResult<Unit>
    suspend fun setPowerHalCpuBypass(enabled: Boolean): AppResult<Unit>
    suspend fun stopChargeWatch(): AppResult<Unit>
    suspend fun ignoreBatteryOptimization(packageName: String): AppResult<Unit>
    suspend fun setHyperosGameTweak(enabled: Boolean): AppResult<Unit>
}

interface ProfileRepository {
    fun observeProfiles(): Flow<List<Profile>>
    suspend fun getProfile(id: String): Profile?
    suspend fun saveProfile(profile: Profile): AppResult<Unit>
    suspend fun deleteProfile(id: String): AppResult<Unit>
    suspend fun resetBuiltIns(): AppResult<Unit>
    suspend fun exportJson(): AppResult<String>
    suspend fun importJson(json: String): AppResult<Int>
}

interface SettingsRepository {
    fun observeSettings(): Flow<AppSettings>
    suspend fun currentSettings(): AppSettings
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings): AppResult<AppSettings>
}
