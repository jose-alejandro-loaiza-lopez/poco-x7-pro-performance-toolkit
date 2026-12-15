package com.josefo.rodincontrol.domain.usecase

import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.ErrorCode
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.CpuManualConfig
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.domain.profiles.ProfileIssue
import com.josefo.rodincontrol.domain.profiles.ProfileValidator
import com.josefo.rodincontrol.domain.repository.DeviceControlRepository
import com.josefo.rodincontrol.domain.repository.SettingsRepository

class ApplyProfileUseCase(
    private val controlRepository: DeviceControlRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(profile: Profile): AppResult<Unit> {
        val normalized = ProfileValidator.normalize(profile)
        val issues = ProfileValidator.validate(normalized)
        if (issues.isNotEmpty()) {
            return AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, issues.joinToString(",") { it.name }))
        }
        val settings = settingsRepository.currentSettings()
        val result = controlRepository.applyProfile(
            profile = normalized,
            guardEnabled = settings.thermalGuardEnabled,
            guardLimitC = settings.thermalGuardLimitC,
        )
        if (result is AppResult.Success) {
            markApplied(profile.id)
        }
        return result
    }

    private suspend fun markApplied(profileId: String) {
        settingsRepository.updateSettings {
            it.copy(lastAppliedProfileId = profileId, lastAppliedAtEpochMs = System.currentTimeMillis())
        }
    }
}

class ApplyCpuManualUseCase(
    private val controlRepository: DeviceControlRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(config: CpuManualConfig): AppResult<Unit> {
        val settings = settingsRepository.currentSettings()
        val result = controlRepository.applyCpuManual(
            config = config,
            guardEnabled = settings.thermalGuardEnabled,
            guardLimitC = settings.thermalGuardLimitC,
        )
        if (result is AppResult.Success) {
            settingsRepository.updateSettings {
                it.copy(lastAppliedProfileId = null, lastAppliedAtEpochMs = System.currentTimeMillis())
            }
        }
        return result
    }
}

class SetGpuOppUseCase(
    private val controlRepository: DeviceControlRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(oppIndex: Int): AppResult<Unit> {
        if (oppIndex !in 0..BuiltInIds.MAX_OPP_INDEX) {
            return AppResult.Failure(AppError(ErrorCode.INVALID_OPP, oppIndex.toString()))
        }
        val settings = settingsRepository.currentSettings()
        val result = controlRepository.setGpuOpp(
            oppIndex = oppIndex,
            guardEnabled = settings.thermalGuardEnabled,
            guardLimitC = settings.thermalGuardLimitC,
        )
        if (result is AppResult.Success) {
            settingsRepository.updateSettings {
                it.copy(lastAppliedProfileId = null, lastAppliedAtEpochMs = System.currentTimeMillis())
            }
        }
        return result
    }
}

class RestoreGpuStockUseCase(
    private val controlRepository: DeviceControlRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(): AppResult<Unit> {
        val result = controlRepository.restoreGpuStock()
        if (result is AppResult.Success) {
            settingsRepository.updateSettings {
                it.copy(lastAppliedProfileId = null, lastAppliedAtEpochMs = System.currentTimeMillis())
            }
        }
        return result
    }
}

class RestoreAllStockUseCase(
    private val controlRepository: DeviceControlRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(): AppResult<Unit> {
        val result = controlRepository.restoreAllStock()
        if (result is AppResult.Success) {
            settingsRepository.updateSettings {
                it.copy(lastAppliedProfileId = BuiltInIds.STOCK, lastAppliedAtEpochMs = System.currentTimeMillis())
            }
        }
        return result
    }
}

class SetForce120UseCase(
    private val controlRepository: DeviceControlRepository,
) {
    suspend operator fun invoke(enabled: Boolean): AppResult<Unit> =
        controlRepository.setForce120(enabled)
}

class UpdateGuardSettingsUseCase(
    private val settingsRepository: SettingsRepository,
    private val controlRepository: DeviceControlRepository,
) {
    suspend operator fun invoke(enabled: Boolean, limitC: Int): AppResult<Unit> {
        val clamped = limitC.coerceIn(AppSettings.MIN_GUARD_LIMIT_C, AppSettings.MAX_GUARD_LIMIT_C)
        settingsRepository.updateSettings {
            it.copy(thermalGuardEnabled = enabled, thermalGuardLimitC = clamped)
        }
        return controlRepository.setThermalGuard(enabled, clamped)
    }
}

class SetPowerHalBypassUseCase(
    private val controlRepository: DeviceControlRepository,
) {
    /** true = evade the POWERHAL GPU ceiling (all apps/games); false = restore factory limiter. */
    suspend operator fun invoke(enabled: Boolean): AppResult<Unit> =
        controlRepository.setPowerHalBypass(enabled)
}

class StopChargeWatchUseCase(private val controlRepository: DeviceControlRepository) {
    suspend operator fun invoke(): AppResult<Unit> = controlRepository.stopChargeWatch()
}
