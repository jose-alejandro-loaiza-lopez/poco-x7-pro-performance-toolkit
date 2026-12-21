package com.josefo.rodincontrol.app

import android.content.Context
import com.josefo.rodincontrol.core.common.DefaultDispatcherProvider
import com.josefo.rodincontrol.data.repository.DeviceControlRepositoryImpl
import com.josefo.rodincontrol.data.repository.ProfileRepositoryImpl
import com.josefo.rodincontrol.data.repository.SettingsRepositoryImpl
import com.josefo.rodincontrol.data.repository.TelemetryRepositoryImpl
import com.josefo.rodincontrol.data.root.LibSuRootShell
import com.josefo.rodincontrol.data.root.RootShell
import com.josefo.rodincontrol.data.root.ScriptManager
import com.josefo.rodincontrol.domain.repository.DeviceControlRepository
import com.josefo.rodincontrol.domain.repository.ProfileRepository
import com.josefo.rodincontrol.domain.repository.SettingsRepository
import com.josefo.rodincontrol.domain.repository.TelemetryRepository
import com.josefo.rodincontrol.domain.usecase.ApplyCpuManualUseCase
import com.josefo.rodincontrol.domain.usecase.ApplyProfileUseCase
import com.josefo.rodincontrol.domain.usecase.DeleteProfileUseCase
import com.josefo.rodincontrol.domain.usecase.ExportProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.FetchSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.GetGpuOppsUseCase
import com.josefo.rodincontrol.domain.usecase.GetProfileUseCase
import com.josefo.rodincontrol.domain.usecase.IgnoreBatteryOptimizationUseCase
import com.josefo.rodincontrol.domain.usecase.ImportProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.ResetBuiltInsUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreAllStockUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreGpuStockUseCase
import com.josefo.rodincontrol.domain.usecase.SaveProfileUseCase
import com.josefo.rodincontrol.domain.usecase.SetHyperosGameTweakUseCase
import com.josefo.rodincontrol.domain.usecase.SetGpuOppUseCase
import com.josefo.rodincontrol.domain.usecase.SetPowerHalBypassUseCase
import com.josefo.rodincontrol.domain.usecase.SetPowerHalCpuBypassUseCase
import com.josefo.rodincontrol.domain.usecase.SetRefreshRateUseCase
import com.josefo.rodincontrol.domain.usecase.StopChargeWatchUseCase
import com.josefo.rodincontrol.domain.usecase.SyncChargeWatchUseCase
import com.josefo.rodincontrol.domain.usecase.UpdateGuardSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.UpdateSettingsUseCase

/**
 * Manual dependency injection composition root. Keeps features decoupled from
 * Android/root infrastructure and makes every layer replaceable for tests.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val dispatchers = DefaultDispatcherProvider()

    private val scriptManager = ScriptManager(appContext, dispatchers)
    private val rootShell: RootShell = LibSuRootShell(appContext, scriptManager, dispatchers)

    private val telemetryRepository: TelemetryRepository = TelemetryRepositoryImpl(rootShell, dispatchers)
    private val profileRepository: ProfileRepository = ProfileRepositoryImpl(appContext, dispatchers)
    private val settingsRepository: SettingsRepository = SettingsRepositoryImpl(appContext, dispatchers)
    private val controlRepository: DeviceControlRepository = DeviceControlRepositoryImpl(rootShell, dispatchers)

    val syncChargeWatch = SyncChargeWatchUseCase(settingsRepository, controlRepository)
    val observeSnapshot = ObserveSnapshotUseCase(telemetryRepository, settingsRepository, syncChargeWatch)
    val observeProfiles = ObserveProfilesUseCase(profileRepository)
    val observeSettings = ObserveSettingsUseCase(settingsRepository)
    val fetchSnapshot = FetchSnapshotUseCase(telemetryRepository)
    val getGpuOpps = GetGpuOppsUseCase(telemetryRepository)

    val applyProfile = ApplyProfileUseCase(controlRepository, settingsRepository)
    val applyCpuManual = ApplyCpuManualUseCase(controlRepository, settingsRepository)
    val setGpuOpp = SetGpuOppUseCase(controlRepository, settingsRepository)
    val restoreGpuStock = RestoreGpuStockUseCase(controlRepository, settingsRepository)
    val restoreAllStock = RestoreAllStockUseCase(controlRepository, settingsRepository)
    val setRefreshRate = SetRefreshRateUseCase(controlRepository)
    val updateGuardSettings = UpdateGuardSettingsUseCase(settingsRepository, controlRepository)
    val setPowerHalBypass = SetPowerHalBypassUseCase(controlRepository)
    val setPowerHalCpuBypass = SetPowerHalCpuBypassUseCase(controlRepository)
    val stopChargeWatch = StopChargeWatchUseCase(controlRepository)
    val ignoreBatteryOptimization = IgnoreBatteryOptimizationUseCase(controlRepository)
    val setHyperosGameTweak = SetHyperosGameTweakUseCase(controlRepository)
    val updateSettings = UpdateSettingsUseCase(settingsRepository)

    val getProfile = GetProfileUseCase(profileRepository)
    val saveProfile = SaveProfileUseCase(profileRepository)
    val deleteProfile = DeleteProfileUseCase(profileRepository)
    val resetBuiltIns = ResetBuiltInsUseCase(profileRepository)
    val exportProfiles = ExportProfilesUseCase(profileRepository)
    val importProfiles = ImportProfilesUseCase(profileRepository)
}
