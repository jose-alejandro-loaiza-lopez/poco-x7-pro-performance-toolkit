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
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreAllStockUseCase
import com.josefo.rodincontrol.domain.usecase.SetHyperosGameTweakUseCase
import com.josefo.rodincontrol.domain.usecase.SetPowerHalBypassUseCase
import com.josefo.rodincontrol.domain.usecase.SetPowerHalCpuBypassUseCase
import com.josefo.rodincontrol.domain.usecase.SetRefreshRateUseCase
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
    val refreshBusy: Boolean = false,
    val powerHalBusy: Boolean = false,
    val powerHalCpuBusy: Boolean = false,
    val guardBusy: Boolean = false,
    val watchBusy: Boolean = false,
    /** null = idle, true = applying HyperOS tweak, false = restoring it. */
    val hyperosAction: Boolean? = null,
    val confirmRestoreStock: Boolean = false,
    val restoringStock: Boolean = false,
)

sealed interface SettingsEvent {
    data class Error(val error: AppError) : SettingsEvent
    data class RefreshRateChanged(val hz: Int?) : SettingsEvent
    data object PowerHalBypassed : SettingsEvent
    data object PowerHalRestored : SettingsEvent
    data object PowerHalCpuBypassed : SettingsEvent
    data object PowerHalCpuRestored : SettingsEvent
    data object GuardUpdated : SettingsEvent
    data object WatchStopped : SettingsEvent
    data object HyperosTweakApplied : SettingsEvent
    data object HyperosTweakRestored : SettingsEvent
    data object StockRestored : SettingsEvent
    data object LanguageChanged : SettingsEvent
}

class SettingsViewModel(
    private val observeSnapshot: ObserveSnapshotUseCase,
    private val observeSettings: ObserveSettingsUseCase,
    private val updateSettings: UpdateSettingsUseCase,
    private val updateGuardSettings: UpdateGuardSettingsUseCase,
    private val setRefreshRate: SetRefreshRateUseCase,
    private val setPowerHalBypass: SetPowerHalBypassUseCase,
    private val setPowerHalCpuBypass: SetPowerHalCpuBypassUseCase,
    private val stopChargeWatch: StopChargeWatchUseCase,
    private val setHyperosGameTweak: SetHyperosGameTweakUseCase,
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

    fun setRefreshRateHz(hz: Int?) {
        if (_uiState.value.refreshBusy) return
        _uiState.update { it.copy(refreshBusy = true) }
        viewModelScope.launch {
            val saved = updateSettings {
                it.copy(preferredRefreshRateHz = hz?.takeIf { rate -> rate != RefreshRates.OFF } ?: RefreshRates.OFF)
            }
            if (saved is AppResult.Failure) {
                _events.send(SettingsEvent.Error(saved.error))
                _uiState.update { it.copy(refreshBusy = false) }
                return@launch
            }
            when (val result = setRefreshRate(hz)) {
                is AppResult.Success -> _events.send(SettingsEvent.RefreshRateChanged(hz))
                is AppResult.Failure -> _events.send(SettingsEvent.Error(result.error))
            }
            _uiState.update { it.copy(refreshBusy = false) }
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

    fun setPowerHalCpuBypassEnabled(enabled: Boolean) {
        if (_uiState.value.powerHalCpuBusy) return
        _uiState.update { it.copy(powerHalCpuBusy = true) }
        viewModelScope.launch {
            when (val result = setPowerHalCpuBypass(enabled)) {
                is AppResult.Success -> _events.send(
                    if (enabled) SettingsEvent.PowerHalCpuBypassed else SettingsEvent.PowerHalCpuRestored,
                )
                is AppResult.Failure -> _events.send(SettingsEvent.Error(result.error))
            }
            _uiState.update { it.copy(powerHalCpuBusy = false) }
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

    fun applyHyperosTweak() = runHyperosAction(true)

    fun restoreHyperosTweak() = runHyperosAction(false)

    private fun runHyperosAction(apply: Boolean) {
        if (_uiState.value.hyperosAction != null) return
        _uiState.update { it.copy(hyperosAction = apply) }
        viewModelScope.launch {
            val result = setHyperosGameTweak(apply)
            when (result) {
                is AppResult.Success -> _events.send(
                    if (apply) SettingsEvent.HyperosTweakApplied else SettingsEvent.HyperosTweakRestored,
                )
                is AppResult.Failure -> _events.send(SettingsEvent.Error(result.error))
            }
            _uiState.update { it.copy(hyperosAction = null) }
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

    fun setLanguage(language: String) {
        if (language !in AppSettings.LANGUAGE_OPTIONS) return
        if (language == _uiState.value.settings.language) return
        viewModelScope.launch {
            when (val result = updateSettings { it.copy(language = language) }) {
                is AppResult.Success -> _events.send(SettingsEvent.LanguageChanged)
                is AppResult.Failure -> _events.send(SettingsEvent.Error(result.error))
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
            setRefreshRate: SetRefreshRateUseCase,
            setPowerHalBypass: SetPowerHalBypassUseCase,
            setPowerHalCpuBypass: SetPowerHalCpuBypassUseCase,
            stopChargeWatch: StopChargeWatchUseCase,
            setHyperosGameTweak: SetHyperosGameTweakUseCase,
            restoreAllStock: RestoreAllStockUseCase,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    observeSnapshot = observeSnapshot,
                    observeSettings = observeSettings,
                    updateSettings = updateSettings,
                    updateGuardSettings = updateGuardSettings,
                    setRefreshRate = setRefreshRate,
                    setPowerHalBypass = setPowerHalBypass,
                    setPowerHalCpuBypass = setPowerHalCpuBypass,
                    stopChargeWatch = stopChargeWatch,
                    setHyperosGameTweak = setHyperosGameTweak,
                    restoreAllStock = restoreAllStock,
                )
            }
        }
    }
}
