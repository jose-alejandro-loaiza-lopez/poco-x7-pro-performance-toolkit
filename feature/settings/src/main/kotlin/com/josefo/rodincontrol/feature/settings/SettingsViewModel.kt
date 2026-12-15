package com.josefo.rodincontrol.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreAllStockUseCase
import com.josefo.rodincontrol.domain.usecase.SetForce120UseCase
import com.josefo.rodincontrol.domain.usecase.SetPowerHalBypassUseCase
import com.josefo.rodincontrol.domain.usecase.StopChargeWatchUseCase
import com.josefo.rodincontrol.domain.usecase.UpdateGuardSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.UpdateSettingsUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val loading: Boolean = true,
    val snapshot: DeviceSnapshot? = null,
    val settings: AppSettings = AppSettings(),
    val guardLimitDraft: Int? = null,
    val force120Busy: Boolean = false,
    val powerHalBusy: Boolean = false,
    val guardBusy: Boolean = false,
    val watchBusy: Boolean = false,
    val confirmRestoreStock: Boolean = false,
    val restoringStock: Boolean = false,
)

sealed interface SettingsEvent {
    data class Error(val error: AppError) : SettingsEvent
    data object Force120Enabled : SettingsEvent
    data object Force120Disabled : SettingsEvent
    data object PowerHalBypassed : SettingsEvent
    data object PowerHalRestored : SettingsEvent
    data object GuardUpdated : SettingsEvent
    data object WatchStopped : SettingsEvent
    data object StockRestored : SettingsEvent
}

class SettingsViewModel(
    private val observeSnapshot: ObserveSnapshotUseCase,
    private val observeSettings: ObserveSettingsUseCase,
    private val updateSettings: UpdateSettingsUseCase,
    private val updateGuardSettings: UpdateGuardSettingsUseCase,
    private val setForce120: SetForce120UseCase,
    private val setPowerHalBypass: SetPowerHalBypassUseCase,
    private val stopChargeWatch: StopChargeWatchUseCase,
    private val restoreAllStock: RestoreAllStockUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _events = Channel<SettingsEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var observeJob: Job? = null

    fun startObserving() {
        if (observeJob?.isActive == true) return
        observeJob = viewModelScope.launch {
            combine(observeSnapshot(), observeSettings()) { snapshot, settings ->
                snapshot to settings
            }.collect { (snapshot, settings) ->
                _uiState.update { it.copy(loading = false, snapshot = snapshot, settings = settings) }
            }
        }
    }

    fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
    }

    fun setGuardDraft(limitC: Int) {
        _uiState.update {
            it.copy(
                guardLimitDraft = limitC.coerceIn(
                    AppSettings.MIN_GUARD_LIMIT_C,
                    AppSettings.MAX_GUARD_LIMIT_C,
                ),
            )
        }
    }

    fun commitGuardLimit() {
        val state = _uiState.value
        val limit = state.guardLimitDraft ?: return
        launchGuardUpdate(state.settings.thermalGuardEnabled, limit) {
            _uiState.update { it.copy(guardLimitDraft = null) }
        }
    }

    fun setGuardEnabled(enabled: Boolean) {
        val state = _uiState.value
        val limit = state.guardLimitDraft ?: state.settings.thermalGuardLimitC
        launchGuardUpdate(enabled, limit) {
            _uiState.update { it.copy(guardLimitDraft = null) }
        }
    }

    private fun launchGuardUpdate(enabled: Boolean, limitC: Int, onDone: () -> Unit) {
        if (_uiState.value.guardBusy) return
        _uiState.update { it.copy(guardBusy = true) }
        viewModelScope.launch {
            when (val result = updateGuardSettings(enabled, limitC)) {
                is AppResult.Success -> _events.send(SettingsEvent.GuardUpdated)
                is AppResult.Failure -> _events.send(SettingsEvent.Error(result.error))
            }
            _uiState.update { it.copy(guardBusy = false) }
            onDone()
        }
    }

    fun setForce120Enabled(enabled: Boolean) {
        if (_uiState.value.force120Busy) return
        _uiState.update { it.copy(force120Busy = true) }
        viewModelScope.launch {
            when (val result = setForce120(enabled)) {
                is AppResult.Success -> _events.send(
                    if (enabled) SettingsEvent.Force120Enabled else SettingsEvent.Force120Disabled,
                )
                is AppResult.Failure -> _events.send(SettingsEvent.Error(result.error))
            }
            _uiState.update { it.copy(force120Busy = false) }
        }
    }

    fun setPowerHalBypassEnabled(enabled: Boolean) {
        if (_uiState.value.powerHalBusy) return
        _uiState.update { it.copy(powerHalBusy = true) }
        viewModelScope.launch {
            when (val result = setPowerHalBypass(enabled)) {
                is AppResult.Success -> _events.send(
                    if (enabled) SettingsEvent.PowerHalBypassed else SettingsEvent.PowerHalRestored,
                )
                is AppResult.Failure -> _events.send(SettingsEvent.Error(result.error))
            }
            _uiState.update { it.copy(powerHalBusy = false) }
        }
    }

    fun stopWatch() {
        if (_uiState.value.watchBusy) return
        _uiState.update { it.copy(watchBusy = true) }
        viewModelScope.launch {
            when (val result = stopChargeWatch()) {
                is AppResult.Success -> _events.send(SettingsEvent.WatchStopped)
                is AppResult.Failure -> _events.send(SettingsEvent.Error(result.error))
            }
            _uiState.update { it.copy(watchBusy = false) }
        }
    }

    fun setConfirmHighRisk(enabled: Boolean) {
        viewModelScope.launch {
            val result = updateSettings { it.copy(confirmHighRisk = enabled) }
            if (result is AppResult.Failure) {
                _events.send(SettingsEvent.Error(result.error))
            }
        }
    }

    fun setTelemetryInterval(intervalMs: Long) {
        viewModelScope.launch {
            val result = updateSettings { it.copy(telemetryIntervalMs = intervalMs) }
            if (result is AppResult.Failure) {
                _events.send(SettingsEvent.Error(result.error))
            }
        }
    }

    fun onRestoreStockClick() {
        _uiState.update { it.copy(confirmRestoreStock = true) }
    }

    fun dismissRestoreDialog() {
        _uiState.update { it.copy(confirmRestoreStock = false) }
    }

    fun confirmRestoreStock() {
        if (_uiState.value.restoringStock) return
        _uiState.update { it.copy(confirmRestoreStock = false, restoringStock = true) }
        viewModelScope.launch {
            when (val result = restoreAllStock()) {
                is AppResult.Success -> _events.send(SettingsEvent.StockRestored)
                is AppResult.Failure -> _events.send(SettingsEvent.Error(result.error))
            }
            _uiState.update { it.copy(restoringStock = false) }
        }
    }

    companion object {
        fun factory(
            observeSnapshot: ObserveSnapshotUseCase,
            observeSettings: ObserveSettingsUseCase,
            updateSettings: UpdateSettingsUseCase,
            updateGuardSettings: UpdateGuardSettingsUseCase,
            setForce120: SetForce120UseCase,
            setPowerHalBypass: SetPowerHalBypassUseCase,
            stopChargeWatch: StopChargeWatchUseCase,
            restoreAllStock: RestoreAllStockUseCase,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    observeSnapshot = observeSnapshot,
                    observeSettings = observeSettings,
                    updateSettings = updateSettings,
                    updateGuardSettings = updateGuardSettings,
                    setForce120 = setForce120,
                    setPowerHalBypass = setPowerHalBypass,
                    stopChargeWatch = stopChargeWatch,
                    restoreAllStock = restoreAllStock,
                )
            }
        }
    }
}
