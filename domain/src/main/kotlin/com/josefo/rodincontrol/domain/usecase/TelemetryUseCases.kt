package com.josefo.rodincontrol.domain.usecase

import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.GpuOpp
import com.josefo.rodincontrol.domain.repository.SettingsRepository
import com.josefo.rodincontrol.domain.repository.TelemetryRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

class ObserveSnapshotUseCase(
    private val telemetryRepository: TelemetryRepository,
    private val settingsRepository: SettingsRepository,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(): Flow<DeviceSnapshot> =
        settingsRepository.observeSettings()
            .map { it.telemetryIntervalMs }
            .distinctUntilChanged()
            .flatMapLatest { intervalMs -> telemetryRepository.observeSnapshot(intervalMs) }
}

class FetchSnapshotUseCase(private val telemetryRepository: TelemetryRepository) {
    suspend operator fun invoke(): AppResult<DeviceSnapshot> = telemetryRepository.fetchSnapshot()
}

class GetGpuOppsUseCase(private val telemetryRepository: TelemetryRepository) {
    suspend operator fun invoke(): AppResult<List<GpuOpp>> = telemetryRepository.fetchGpuOpps()
}
