package com.josefo.rodincontrol.domain.usecase

import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.GpuOpp
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.domain.repository.DeviceControlRepository
import com.josefo.rodincontrol.domain.repository.SettingsRepository
import com.josefo.rodincontrol.domain.repository.TelemetryRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

class ObserveSnapshotUseCase(
    private val telemetryRepository: TelemetryRepository,
    private val settingsRepository: SettingsRepository,
    private val syncChargeWatch: SyncChargeWatchUseCase,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(): Flow<DeviceSnapshot> =
        settingsRepository.observeSettings()
            .map { it.telemetryIntervalMs }
            .distinctUntilChanged()
            .flatMapLatest { intervalMs -> telemetryRepository.observeSnapshot(intervalMs) }
            .onEach { snapshot -> syncChargeWatch(snapshot) }
}

/**
 * The charge watchdog restores stock runtime values in the root engine and
 * records `watch.last`. Mirror each new trigger in app settings so the active
 * profile becomes Stock in the dashboard and other screens, even if the app
 * was in the background or closed when the watchdog fired.
 */
class SyncChargeWatchUseCase(
    private val settingsRepository: SettingsRepository,
    private val controlRepository: DeviceControlRepository,
) {
    suspend operator fun invoke(snapshot: DeviceSnapshot): Boolean {
        val triggeredAt = snapshot.watch.lastTriggeredAtEpochMs ?: return false
        val current = settingsRepository.currentSettings()
        if (current.lastWatchTriggeredAtEpochMs == triggeredAt) return false
        var stockApplied = false
        var preferredRefreshHz = RefreshRates.OFF
        val result = settingsRepository.updateSettings { settings ->
            if (settings.lastWatchTriggeredAtEpochMs == triggeredAt) {
                settings
            } else {
                val appliedAt = settings.lastAppliedAtEpochMs
                // watch.last has 1-second resolution. If the watchdog fired in
                // the same second a profile was applied (e.g. applying a
                // profile while already charging), Stock is the final state.
                stockApplied = appliedAt == null || triggeredAt + WATCH_SECOND_MS >= appliedAt
                if (stockApplied) {
                    preferredRefreshHz = settings.preferredRefreshRateHz
                        .takeIf { RefreshRates.isValid(it) }
                        ?: RefreshRates.OFF
                    settings.copy(
                        lastAppliedProfileId = BuiltInIds.STOCK,
                        lastAppliedAtEpochMs = triggeredAt,
                        lastWatchTriggeredAtEpochMs = triggeredAt,
                    )
                } else {
                    settings.copy(lastWatchTriggeredAtEpochMs = triggeredAt)
                }
            }
        }
        if (result is AppResult.Success && stockApplied) {
            // The engine also restores this preference on watchdog stock, but
            // reapplying it here covers watchdogs started by an older script.
            controlRepository.setRefreshRate(preferredRefreshHz.takeIf { it != RefreshRates.OFF })
        }
        return result is AppResult.Success && stockApplied
    }

    private companion object {
        const val WATCH_SECOND_MS = 999L
    }
}

class FetchSnapshotUseCase(private val telemetryRepository: TelemetryRepository) {
    suspend operator fun invoke(): AppResult<DeviceSnapshot> = telemetryRepository.fetchSnapshot()
}

class GetGpuOppsUseCase(private val telemetryRepository: TelemetryRepository) {
    suspend operator fun invoke(): AppResult<List<GpuOpp>> = telemetryRepository.fetchGpuOpps()
}
