package com.josefo.rodincontrol.feature.gpu

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.GpuOpp
import com.josefo.rodincontrol.domain.usecase.GetGpuOppsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreGpuStockUseCase
import com.josefo.rodincontrol.domain.usecase.SetGpuOppUseCase
import com.josefo.rodincontrol.domain.usecase.SetPowerHalBypassUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GpuUiState(
    val loading: Boolean = true,
    val snapshot: DeviceSnapshot? = null,
    val settings: AppSettings = AppSettings(),
    val opps: List<GpuOpp> = emptyList(),
    val selectedOppIndex: Int? = null,
    val initialized: Boolean = false,
    val oppsError: String? = null,
    val applying: Boolean = false,
    val restoringStock: Boolean = false,
    val powerHalBusy: Boolean = false,
    val pendingRiskConfirm: Boolean = false,
) {
    val selectedOpp: GpuOpp? get() = opps.firstOrNull { it.index == selectedOppIndex }
}

sealed interface GpuEvent {
    data object Applied : GpuEvent
    data object StockRestored : GpuEvent
    data class PowerHalBypassChanged(val enabled: Boolean) : GpuEvent
    data class Error(val error: AppError) : GpuEvent
}

class GpuViewModel(
    private val observeSnapshot: ObserveSnapshotUseCase,
    private val observeSettings: ObserveSettingsUseCase,
    private val getGpuOpps: GetGpuOppsUseCase,
    private val setGpuOpp: SetGpuOppUseCase,
    private val restoreGpuStock: RestoreGpuStockUseCase,
    private val setPowerHalBypass: SetPowerHalBypassUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(GpuUiState())
    val uiState: StateFlow<GpuUiState> = _uiState.asStateFlow()

    private val _events = Channel<GpuEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var oppsRequested = false

    private var observeJob: Job? = null

    fun startObserving() {
        if (observeJob?.isActive == true) return
        observeJob = viewModelScope.launch {
            combine(observeSnapshot(), observeSettings()) { snapshot, settings ->
                snapshot to settings
            }.collect { (snapshot, settings) ->
                _uiState.update { it.copy(loading = false, snapshot = snapshot, settings = settings) }
                if (snapshot.rootAvailable && snapshot.gpu.present && !oppsRequested) {
                    oppsRequested = true
                    loadOpps(snapshot)
                }
            }
        }
    }

    fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
    }

    private fun loadOpps(snapshot: DeviceSnapshot) {
        viewModelScope.launch {
            when (val result = getGpuOpps()) {
                is AppResult.Success -> {
                    val opps = result.data
                    val defaultOpp = snapshot.gpu.fixedOppIndex
                        ?: opps.firstOrNull { it.freqMhz == BuiltInIds.STOCK_GPU_MHZ }?.index
                        ?: BuiltInIds.STOCK_GPU_OPP
                    val selected = if (opps.any { it.index == defaultOpp }) {
                        defaultOpp
                    } else {
                        opps.minByOrNull { kotlin.math.abs(it.freqKHz - BuiltInIds.STOCK_GPU_MHZ * 1000) }?.index
                    }
                    _uiState.update {
                        it.copy(
                            opps = opps,
                            selectedOppIndex = selected,
                            initialized = true,
                            oppsError = null,
                        )
                    }
                }
                is AppResult.Failure -> {
                    oppsRequested = false
                    _uiState.update { it.copy(oppsError = result.error.code.name) }
                }
            }
        }
    }

    fun selectOpp(index: Int) {
        if (_uiState.value.applying || _uiState.value.restoringStock) return
        if (_uiState.value.opps.any { it.index == index }) {
            _uiState.update { it.copy(selectedOppIndex = index) }
        }
    }

    fun onApplyClick() {
        val state = _uiState.value
        if (state.applying || state.restoringStock || state.selectedOppIndex == null) return
        if (state.settings.confirmHighRisk) {
            _uiState.update { it.copy(pendingRiskConfirm = true) }
        } else {
            applyInternal()
        }
    }

    fun confirmRiskApply() {
        _uiState.update { it.copy(pendingRiskConfirm = false) }
        applyInternal()
    }

    fun dismissRiskDialog() {
        _uiState.update { it.copy(pendingRiskConfirm = false) }
    }

    private fun applyInternal() {
        val index = _uiState.value.selectedOppIndex ?: return
        _uiState.update { it.copy(applying = true) }
        viewModelScope.launch {
            when (val result = setGpuOpp(index)) {
                is AppResult.Success -> _events.send(GpuEvent.Applied)
                is AppResult.Failure -> _events.send(GpuEvent.Error(result.error))
            }
            _uiState.update { it.copy(applying = false) }
        }
    }

    fun onRestoreStockClick() {
        val state = _uiState.value
        if (state.applying || state.restoringStock || state.powerHalBusy) return
        _uiState.update { it.copy(restoringStock = true) }
        viewModelScope.launch {
            when (val result = restoreGpuStock()) {
                is AppResult.Success -> _events.send(GpuEvent.StockRestored)
                is AppResult.Failure -> _events.send(GpuEvent.Error(result.error))
            }
            _uiState.update { it.copy(restoringStock = false) }
        }
    }

    fun setPowerHalBypassEnabled(enabled: Boolean) {
        val state = _uiState.value
        if (state.powerHalBusy || state.applying || state.restoringStock) return
        _uiState.update { it.copy(powerHalBusy = true) }
        viewModelScope.launch {
            when (val result = setPowerHalBypass(enabled)) {
                is AppResult.Success -> _events.send(GpuEvent.PowerHalBypassChanged(enabled))
                is AppResult.Failure -> _events.send(GpuEvent.Error(result.error))
            }
            _uiState.update { it.copy(powerHalBusy = false) }
        }
    }

    companion object {
        fun factory(
            observeSnapshot: ObserveSnapshotUseCase,
            observeSettings: ObserveSettingsUseCase,
            getGpuOpps: GetGpuOppsUseCase,
            setGpuOpp: SetGpuOppUseCase,
            restoreGpuStock: RestoreGpuStockUseCase,
            setPowerHalBypass: SetPowerHalBypassUseCase,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                GpuViewModel(
                    observeSnapshot = observeSnapshot,
                    observeSettings = observeSettings,
                    getGpuOpps = getGpuOpps,
                    setGpuOpp = setGpuOpp,
                    restoreGpuStock = restoreGpuStock,
                    setPowerHalBypass = setPowerHalBypass,
                )
            }
        }
    }
}
