package com.josefo.rodincontrol.feature.cpu

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.CpuCluster
import com.josefo.rodincontrol.core.model.CpuManualConfig
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.FreqRange
import com.josefo.rodincontrol.core.model.ServiceState
import com.josefo.rodincontrol.core.model.ThermalMode
import com.josefo.rodincontrol.domain.usecase.ApplyCpuManualUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreAllStockUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

data class CpuEditorState(
    val governor: String = "",
    val little: FreqRange = FreqRange.AUTO,
    val medium: FreqRange = FreqRange.AUTO,
    val big: FreqRange = FreqRange.AUTO,
    val thermalMode: ThermalMode = ThermalMode.RUNNING,
    val releaseCpuLimits: Boolean = false,
    val chargerWatch: Boolean = true,
    val bypassPowerHalCpuLimit: Boolean = false,
) {
    fun rangeOf(cluster: CpuCluster): FreqRange = when (cluster) {
        CpuCluster.LITTLE -> little
        CpuCluster.MEDIUM -> medium
        CpuCluster.BIG -> big
    }

    fun withRange(cluster: CpuCluster, range: FreqRange): CpuEditorState = when (cluster) {
        CpuCluster.LITTLE -> copy(little = range)
        CpuCluster.MEDIUM -> copy(medium = range)
        CpuCluster.BIG -> copy(big = range)
    }
}

data class CpuUiState(
    val loading: Boolean = true,
    val snapshot: DeviceSnapshot? = null,
    val settings: AppSettings = AppSettings(),
    val editor: CpuEditorState = CpuEditorState(),
    val initialized: Boolean = false,
    val applying: Boolean = false,
    val restoringStock: Boolean = false,
    val pendingRiskConfirm: Boolean = false,
)

sealed interface CpuEvent {
    data object Applied : CpuEvent
    data object StockRestored : CpuEvent
    data class Error(val error: AppError) : CpuEvent
}

class CpuViewModel(
    private val observeSnapshot: ObserveSnapshotUseCase,
    private val observeSettings: ObserveSettingsUseCase,
    private val applyCpuManual: ApplyCpuManualUseCase,
    private val restoreAllStock: RestoreAllStockUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CpuUiState())
    val uiState: StateFlow<CpuUiState> = _uiState.asStateFlow()

    private val _events = Channel<CpuEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var observeJob: Job? = null
    private var refreshEditorOnNextSnapshot = true

    fun startObserving() {
        if (observeJob?.isActive == true) return
        // Re-entering the CPU tab must reflect changes applied from other tabs
        // (profiles, GPU, settings): rebuild the editor from the next snapshot.
        refreshEditorOnNextSnapshot = true
        observeJob = viewModelScope.launch {
            combine(observeSnapshot(), observeSettings()) { snapshot, settings ->
                snapshot to settings
            }.collect { (snapshot, settings) ->
                val ready = snapshot.rootAvailable &&
                    snapshot.cpuPolicies.any { it.availableFreqsKHz.isNotEmpty() }
                _uiState.update {
                    it.copy(loading = false, snapshot = snapshot, settings = settings)
                }
                if (ready && (!_uiState.value.initialized || refreshEditorOnNextSnapshot)) {
                    refreshEditorOnNextSnapshot = false
                    initializeEditor(snapshot)
                }
            }
        }
    }

    fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
    }

    private fun initializeEditor(snapshot: DeviceSnapshot) {
        val firstPolicy = snapshot.cpuPolicies.firstOrNull()
        val governor = firstPolicy?.governor
            ?.takeIf { it.isNotBlank() && it != "unknown" }
            ?: snapshot.availableGovernors.firstOrNull()
            ?: "schedutil"
        fun initialRange(cluster: CpuCluster): FreqRange {
            val policy = snapshot.policy(cluster) ?: return FreqRange.AUTO
            val freqs = snapshot.availableFreqs[cluster].orEmpty()
            if (freqs.isEmpty()) return FreqRange(policy.minKHz, policy.maxKHz)
            val min = nearestFreq(freqs, policy.minKHz.takeIf { it > 0 } ?: policy.hwMinKHz)
            val max = nearestFreq(freqs, policy.maxKHz.takeIf { it > 0 } ?: policy.hwMaxKHz)
            return FreqRange(minKHz = minOf(min, max), maxKHz = maxOf(min, max))
        }
        val thermal = if (snapshot.miThermald == ServiceState.STOPPED) {
            ThermalMode.STOPPED
        } else {
            ThermalMode.RUNNING
        }
        val editor = CpuEditorState(
            governor = governor,
            little = initialRange(CpuCluster.LITTLE),
            medium = initialRange(CpuCluster.MEDIUM),
            big = initialRange(CpuCluster.BIG),
            thermalMode = thermal,
            releaseCpuLimits = thermal == ThermalMode.STOPPED,
            chargerWatch = snapshot.watch.active,
            bypassPowerHalCpuLimit = snapshot.powerHalCpuBypassActive,
        )
        _uiState.update { it.copy(editor = editor, initialized = true) }
    }

    private fun nearestFreq(freqs: List<Int>, value: Int): Int =
        freqs.minByOrNull { abs(it - value) } ?: value

    fun setGovernor(governor: String) {
        updateEditor { it.copy(governor = governor) }
    }

    fun setRange(cluster: CpuCluster, range: FreqRange) {
        updateEditor { it.withRange(cluster, range) }
    }

    fun setThermalMode(mode: ThermalMode) {
        updateEditor {
            it.copy(
                thermalMode = mode,
                releaseCpuLimits = if (mode == ThermalMode.STOPPED) true else false,
            )
        }
    }

    fun setReleaseCpuLimits(enabled: Boolean) {
        updateEditor { it.copy(releaseCpuLimits = enabled) }
    }

    fun setChargerWatch(enabled: Boolean) {
        updateEditor { it.copy(chargerWatch = enabled) }
    }

    fun setBypassPowerHalCpuLimit(enabled: Boolean) {
        updateEditor { it.copy(bypassPowerHalCpuLimit = enabled) }
    }

    private fun updateEditor(transform: (CpuEditorState) -> CpuEditorState) {
        if (_uiState.value.applying || _uiState.value.restoringStock) return
        _uiState.update { it.copy(editor = transform(it.editor)) }
    }

    fun onApplyClick() {
        val state = _uiState.value
        if (state.applying || state.restoringStock) return
        if (state.editor.thermalMode == ThermalMode.STOPPED && state.settings.confirmHighRisk) {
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
        val editor = _uiState.value.editor
        val config = CpuManualConfig(
            governor = editor.governor,
            little = editor.little,
            medium = editor.medium,
            big = editor.big,
            thermalMode = editor.thermalMode,
            releaseCpuLimits = editor.releaseCpuLimits,
            chargerWatch = editor.chargerWatch,
            bypassPowerHalCpuLimit = editor.bypassPowerHalCpuLimit,
        )
        _uiState.update { it.copy(applying = true) }
        viewModelScope.launch {
            when (val result = applyCpuManual(config)) {
                is AppResult.Success -> _events.send(CpuEvent.Applied)
                is AppResult.Failure -> _events.send(CpuEvent.Error(result.error))
            }
            _uiState.update { it.copy(applying = false) }
        }
    }

    fun onRestoreStockClick() {
        val state = _uiState.value
        if (state.applying || state.restoringStock) return
        _uiState.update { it.copy(restoringStock = true) }
        viewModelScope.launch {
            when (val result = restoreAllStock()) {
                is AppResult.Success -> {
                    refreshEditorOnNextSnapshot = true
                    _events.send(CpuEvent.StockRestored)
                }
                is AppResult.Failure -> _events.send(CpuEvent.Error(result.error))
            }
            _uiState.update { it.copy(restoringStock = false) }
        }
    }

    companion object {
        fun factory(
            observeSnapshot: ObserveSnapshotUseCase,
            observeSettings: ObserveSettingsUseCase,
            applyCpuManual: ApplyCpuManualUseCase,
            restoreAllStock: RestoreAllStockUseCase,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                CpuViewModel(
                    observeSnapshot = observeSnapshot,
                    observeSettings = observeSettings,
                    applyCpuManual = applyCpuManual,
                    restoreAllStock = restoreAllStock,
                )
            }
        }
    }
}
