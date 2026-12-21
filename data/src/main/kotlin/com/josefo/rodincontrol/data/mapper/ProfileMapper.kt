package com.josefo.rodincontrol.data.mapper

import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.CpuProfileConfig
import com.josefo.rodincontrol.core.model.FreqRange
import com.josefo.rodincontrol.core.model.GpuMode
import com.josefo.rodincontrol.core.model.GpuProfileConfig
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.core.model.ThermalMode
import kotlinx.serialization.Serializable

const val PROFILES_SCHEMA_VERSION = 4

@Serializable
data class ProfilesFileDto(
    val version: Int = PROFILES_SCHEMA_VERSION,
    val profiles: List<ProfileDto> = emptyList(),
)

@Serializable
data class ProfileDto(
    val id: String,
    val name: String,
    val description: String = "",
    val builtIn: Boolean = false,
    val cpu: CpuProfileDto,
    val gpu: GpuProfileDto = GpuProfileDto(),
    val chargerWatch: Boolean = false,
    /** Legacy schema v1/v2 flag, still read for backwards compatibility. */
    val force120: Boolean = false,
    val bypassPowerHalGpuLimit: Boolean = false,
    val bypassPowerHalCpuLimit: Boolean = false,
    val forceRefreshRateHz: Int = RefreshRates.OFF,
)

@Serializable
data class CpuProfileDto(
    val governor: String,
    val minLittleKHz: Int = 0,
    val maxLittleKHz: Int = 0,
    val minMediumKHz: Int = 0,
    val maxMediumKHz: Int = 0,
    val minBigKHz: Int = 0,
    val maxBigKHz: Int = 0,
    val thermalMode: String = "running",
    val releaseCpuLimits: Boolean = false,
)

@Serializable
data class GpuProfileDto(
    val mode: String = "stock",
    val oppIndex: Int? = null,
    val freqMhz: Int? = null,
)

@Serializable
data class SettingsDto(
    val thermalGuardEnabled: Boolean = true,
    val thermalGuardLimitC: Int = 72,
    val confirmHighRisk: Boolean = true,
    val telemetryIntervalMs: Long = 1000L,
    val lastAppliedProfileId: String? = null,
    val lastAppliedAtEpochMs: Long? = null,
    val lastWatchTriggeredAtEpochMs: Long? = null,
    val lastBootId: String? = null,
    val preferredRefreshRateHz: Int = RefreshRates.OFF,
    val language: String = AppSettings.LANGUAGE_SYSTEM,
    val onboardingCompleted: Boolean = false,
)

fun ProfileDto.toDomain(): Profile = Profile(
    id = id,
    name = name,
    description = description,
    isBuiltIn = builtIn,
    cpu = CpuProfileConfig(
        governor = cpu.governor,
        little = FreqRange(cpu.minLittleKHz, cpu.maxLittleKHz),
        medium = FreqRange(cpu.minMediumKHz, cpu.maxMediumKHz),
        big = FreqRange(cpu.minBigKHz, cpu.maxBigKHz),
        thermalMode = if (cpu.thermalMode.equals("stopped", ignoreCase = true)) {
            ThermalMode.STOPPED
        } else {
            ThermalMode.RUNNING
        },
        releaseCpuLimits = cpu.releaseCpuLimits,
    ),
    gpu = GpuProfileConfig(
        mode = if (gpu.mode.equals("fixed", ignoreCase = true)) GpuMode.FIXED else GpuMode.STOCK,
        oppIndex = gpu.oppIndex,
        freqMhz = gpu.freqMhz,
    ),
    chargerWatch = chargerWatch,
    forceRefreshRateHz = when {
        forceRefreshRateHz != 0 -> forceRefreshRateHz
        force120 -> 120
        else -> RefreshRates.OFF
    },
    bypassPowerHalGpuLimit = bypassPowerHalGpuLimit,
    bypassPowerHalCpuLimit = bypassPowerHalCpuLimit,
)

fun Profile.toDto(): ProfileDto = ProfileDto(
    id = id,
    name = name,
    description = description,
    builtIn = isBuiltIn,
    cpu = CpuProfileDto(
        governor = cpu.governor,
        minLittleKHz = cpu.little.minKHz,
        maxLittleKHz = cpu.little.maxKHz,
        minMediumKHz = cpu.medium.minKHz,
        maxMediumKHz = cpu.medium.maxKHz,
        minBigKHz = cpu.big.minKHz,
        maxBigKHz = cpu.big.maxKHz,
        thermalMode = if (cpu.thermalMode == ThermalMode.STOPPED) "stopped" else "running",
        releaseCpuLimits = cpu.releaseCpuLimits,
    ),
    gpu = GpuProfileDto(
        mode = if (gpu.mode == GpuMode.FIXED) "fixed" else "stock",
        oppIndex = gpu.oppIndex,
        freqMhz = gpu.freqMhz,
    ),
    chargerWatch = chargerWatch,
    force120 = forceRefreshRateHz == 120,
    bypassPowerHalGpuLimit = bypassPowerHalGpuLimit,
    bypassPowerHalCpuLimit = bypassPowerHalCpuLimit,
    forceRefreshRateHz = forceRefreshRateHz,
)

fun SettingsDto.toDomain(): AppSettings = AppSettings(
    thermalGuardEnabled = thermalGuardEnabled,
    thermalGuardLimitC = thermalGuardLimitC.coerceIn(
        AppSettings.MIN_GUARD_LIMIT_C,
        AppSettings.MAX_GUARD_LIMIT_C,
    ),
    confirmHighRisk = confirmHighRisk,
    telemetryIntervalMs = telemetryIntervalMs.takeIf { it in AppSettings.TELEMETRY_INTERVAL_OPTIONS }
        ?: AppSettings.DEFAULT_TELEMETRY_INTERVAL_MS,
    lastAppliedProfileId = lastAppliedProfileId,
    lastAppliedAtEpochMs = lastAppliedAtEpochMs,
    lastWatchTriggeredAtEpochMs = lastWatchTriggeredAtEpochMs,
    lastBootId = lastBootId,
    preferredRefreshRateHz = preferredRefreshRateHz.takeIf { RefreshRates.isValid(it) } ?: RefreshRates.OFF,
    language = language.takeIf { it in AppSettings.LANGUAGE_OPTIONS } ?: AppSettings.LANGUAGE_SYSTEM,
    onboardingCompleted = onboardingCompleted,
)

fun AppSettings.toDto(): SettingsDto = SettingsDto(
    thermalGuardEnabled = thermalGuardEnabled,
    thermalGuardLimitC = thermalGuardLimitC,
    confirmHighRisk = confirmHighRisk,
    telemetryIntervalMs = telemetryIntervalMs,
    lastAppliedProfileId = lastAppliedProfileId,
    lastAppliedAtEpochMs = lastAppliedAtEpochMs,
    lastWatchTriggeredAtEpochMs = lastWatchTriggeredAtEpochMs,
    lastBootId = lastBootId,
    preferredRefreshRateHz = preferredRefreshRateHz,
    language = language,
    onboardingCompleted = onboardingCompleted,
)
