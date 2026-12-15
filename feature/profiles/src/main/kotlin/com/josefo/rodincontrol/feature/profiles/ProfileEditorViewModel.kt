package com.josefo.rodincontrol.feature.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.CpuCluster
import com.josefo.rodincontrol.core.model.CpuProfileConfig
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.FreqRange
import com.josefo.rodincontrol.core.model.GpuMode
import com.josefo.rodincontrol.core.model.GpuOpp
import com.josefo.rodincontrol.core.model.GpuProfileConfig
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.core.model.ThermalMode
import com.josefo.rodincontrol.domain.usecase.GetGpuOppsUseCase
import com.josefo.rodincontrol.domain.usecase.GetProfileUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.SaveProfileUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.abs

data class ProfileEditorUiState(
    val loading: Boolean = true,
    val snapshot: DeviceSnapshot? = null,
    val opps: List<GpuOpp> = emptyList(),
    val editingId: String? = null,
    val isBuiltIn: Boolean = false,
    val isReadOnly: Boolean = false,
    val name: String = "",
    val description: String = "",
    val governor: String = "",
    val little: FreqRange = FreqRange.AUTO,
    val medium: FreqRange = FreqRange.AUTO,
    val big: FreqRange = FreqRange.AUTO,
    val thermalMode: ThermalMode = ThermalMode.RUNNING,
    val releaseCpuLimits: Boolean = false,
    val gpuMode: GpuMode = GpuMode.STOCK,
    val gpuOppIndex: Int? = null,
    val gpuOppMhz: Int? = null,
    val chargerWatch: Boolean = true,
    val refreshRateHz: Int = RefreshRates.OFF,
    val bypassPowerHalGpuLimit: Boolean = false,
    val bypassPowerHalCpuLimit: Boolean = false,
    val initialized: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val nameError: Boolean = false,
) {
    fun rangeOf(cluster: CpuCluster): FreqRange = when (cluster) {
        CpuCluster.LITTLE -> little
        CpuCluster.MEDIUM -> medium
        CpuCluster.BIG -> big
    }

    val isHighRisk: Boolean
        get() = gpuMode == GpuMode.FIXED || thermalMode == ThermalMode.STOPPED
}

sealed interface ProfileEditorEvent {
    data class Error(val error: AppError) : ProfileEditorEvent
}

class ProfileEditorViewModel(
    private val profileId: String?,
    private val observeSnapshot: ObserveSnapshotUseCase,
    private val getGpuOpps: GetGpuOppsUseCase,
    private val getProfile: GetProfileUseCase,
    private val saveProfile: SaveProfileUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileEditorUiState())
    val uiState: StateFlow<ProfileEditorUiState> = _uiState.asStateFlow()

    private val _events = Channel<ProfileEditorEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var oppsRequested = false
    private var initializing = false

    private var observeJob: Job? = null

    fun startObserving() {
        if (observeJob?.isActive == true) return
        observeJob = viewModelScope.launch {
            observeSnapshot().collect { snapshot ->
                _uiState.update { it.copy(snapshot = snapshot) }
                val ready = snapshot.rootAvailable &&
                    snapshot.cpuPolicies.any { it.availableFreqsKHz.isNotEmpty() }
                if (!initializing && !_uiState.value.initialized) {
                    if (ready) {
                        initializing = true
                        initialize(snapshot)
                    } else {
                        _uiState.update { it.copy(loading = false) }
                    }
                }
            }
        }
    }

    fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
        if (!_uiState.value.initialized) {
            initializing = false
            oppsRequested = false
        }
    }

    private suspend fun initialize(snapshot: DeviceSnapshot) {
        val opps = if (snapshot.gpu.present && !oppsRequested) {
            oppsRequested = true
            when (val result = getGpuOpps()) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> emptyList()
            }
        } else {
            emptyList()
        }
        val existing = profileId?.let { getProfile(it) }

        val availableGovs = snapshot.availableGovernors
        val defaultGov = when {
            existing != null && existing.cpu.governor.isNotBlank() -> existing.cpu.governor
            availableGovs.contains("schedutil") -> "schedutil"
            availableGovs.isNotEmpty() -> availableGovs.first()
            else -> snapshot.cpuPolicies.firstOrNull()?.governor ?: "sugov_ext"
        }

        fun resolveRange(range: FreqRange, cluster: CpuCluster): FreqRange {
            val freqs = snapshot.availableFreqs[cluster].orEmpty()
            val policy = snapshot.policy(cluster)
            if (freqs.isEmpty()) {
                return range
            }
            val minValue = if (range.minKHz > 0) range.minKHz else policy?.hwMinKHz ?: freqs.first()
            val maxValue = if (range.maxKHz > 0) range.maxKHz else policy?.hwMaxKHz ?: freqs.last()
            val min = freqs.minByOrNull { abs(it - minValue) } ?: freqs.first()
            val max = freqs.minByOrNull { abs(it - maxValue) } ?: freqs.last()
            return FreqRange(minOf(min, max), maxOf(min, max))
        }

        val defaultOppIndex = existing?.gpu?.oppIndex?.takeIf { idx -> opps.any { it.index == idx } }
            ?: opps.firstOrNull { it.freqMhz == 1040 }?.index
            ?: opps.firstOrNull { it.freqMhz == 754 }?.index
            ?: opps.firstOrNull()?.index
        val defaultOppMhz = opps.firstOrNull { it.index == defaultOppIndex }?.freqMhz
            ?: existing?.gpu?.freqMhz

        val built = existing?.cpu
        val gpuMode = existing?.gpu?.mode ?: GpuMode.STOCK
        val thermal = if (gpuMode == GpuMode.FIXED) {
            ThermalMode.STOPPED
        } else {
            built?.thermalMode ?: ThermalMode.RUNNING
        }

        _uiState.update {
            it.copy(
                loading = false,
                opps = opps,
                editingId = existing?.id,
                isBuiltIn = existing?.isBuiltIn ?: false,
                isReadOnly = existing?.id == BuiltInIds.STOCK,
                name = existing?.name.orEmpty(),
                description = existing?.description.orEmpty(),
                governor = defaultGov,
                little = resolveRange(built?.little ?: FreqRange.AUTO, CpuCluster.LITTLE),
                medium = resolveRange(built?.medium ?: FreqRange.AUTO, CpuCluster.MEDIUM),
                big = resolveRange(built?.big ?: FreqRange.AUTO, CpuCluster.BIG),
                thermalMode = thermal,
                releaseCpuLimits = built?.releaseCpuLimits ?: (thermal == ThermalMode.STOPPED),
                gpuMode = gpuMode,
                gpuOppIndex = defaultOppIndex,
                gpuOppMhz = defaultOppMhz,
                chargerWatch = existing?.chargerWatch ?: true,
                refreshRateHz = existing?.forceRefreshRateHz ?: RefreshRates.OFF,
                bypassPowerHalGpuLimit = existing?.bypassPowerHalGpuLimit ?: false,
                bypassPowerHalCpuLimit = existing?.bypassPowerHalCpuLimit ?: false,
                initialized = true,
            )
        }
    }

    fun setName(value: String) {
        _uiState.update { it.copy(name = value, nameError = false) }
    }

    fun setDescription(value: String) {
        _uiState.update { it.copy(description = value) }
    }

    fun setGovernor(value: String) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(governor = value) }
    }

    fun setRange(cluster: CpuCluster, range: FreqRange) {
        if (_uiState.value.saving) return
        _uiState.update {
            when (cluster) {
                CpuCluster.LITTLE -> it.copy(little = range)
                CpuCluster.MEDIUM -> it.copy(medium = range)
                CpuCluster.BIG -> it.copy(big = range)
            }
        }
    }

    fun setThermalMode(mode: ThermalMode) {
        val state = _uiState.value
        if (state.saving || state.gpuMode == GpuMode.FIXED) return
        _uiState.update { it.copy(thermalMode = mode) }
    }

    fun setReleaseCpuLimits(enabled: Boolean) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(releaseCpuLimits = enabled) }
    }

    fun setGpuMode(mode: GpuMode) {
        if (_uiState.value.saving) return
        _uiState.update {
            when (mode) {
                GpuMode.FIXED -> it.copy(gpuMode = GpuMode.FIXED, thermalMode = ThermalMode.STOPPED)
                GpuMode.STOCK -> it.copy(gpuMode = GpuMode.STOCK)
            }
        }
    }

    fun setGpuOpp(index: Int) {
        if (_uiState.value.saving) return
        val opp = _uiState.value.opps.firstOrNull { it.index == index } ?: return
        _uiState.update { it.copy(gpuOppIndex = opp.index, gpuOppMhz = opp.freqMhz) }
    }

    fun setChargerWatch(enabled: Boolean) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(chargerWatch = enabled) }
    }

    fun setRefreshRateHz(hz: Int) {
        val state = _uiState.value
        if (state.saving || !RefreshRates.isValid(hz)) return
        _uiState.update { it.copy(refreshRateHz = hz) }
    }

    fun setBypassPowerHalGpuLimit(enabled: Boolean) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(bypassPowerHalGpuLimit = enabled) }
    }

    fun setBypassPowerHalCpuLimit(enabled: Boolean) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(bypassPowerHalCpuLimit = enabled) }
    }

    fun save() {
        val state = _uiState.value
        if (state.saving || !state.initialized || state.isReadOnly) return
        if (state.name.isBlank()) {
            _uiState.update { it.copy(nameError = true) }
            return
        }
        val gpuFixed = state.gpuMode == GpuMode.FIXED
        val profile = Profile(
            id = state.editingId ?: UUID.randomUUID().toString(),
            name = state.name.trim(),
            description = state.description.trim(),
            isBuiltIn = state.isBuiltIn,
            cpu = CpuProfileConfig(
                governor = state.governor.trim(),
                little = state.little,
                medium = state.medium,
                big = state.big,
                thermalMode = if (gpuFixed) ThermalMode.STOPPED else state.thermalMode,
                releaseCpuLimits = state.releaseCpuLimits,
            ),
            gpu = GpuProfileConfig(
                mode = state.gpuMode,
                oppIndex = if (gpuFixed) state.gpuOppIndex else null,
                freqMhz = if (gpuFixed) state.gpuOppMhz else null,
            ),
            chargerWatch = state.chargerWatch,
            forceRefreshRateHz = state.refreshRateHz,
            bypassPowerHalGpuLimit = state.bypassPowerHalGpuLimit,
            bypassPowerHalCpuLimit = state.bypassPowerHalCpuLimit,
        )
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            when (val result = saveProfile(profile)) {
                is AppResult.Success -> _uiState.update { it.copy(saving = false, saved = true) }
                is AppResult.Failure -> {
                    _uiState.update { it.copy(saving = false) }
                    _events.send(ProfileEditorEvent.Error(result.error))
                }
            }
        }
    }

    companion object {
        fun factory(
            profileId: String?,
            observeSnapshot: ObserveSnapshotUseCase,
            getGpuOpps: GetGpuOppsUseCase,
            getProfile: GetProfileUseCase,
            saveProfile: SaveProfileUseCase,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ProfileEditorViewModel(
                    profileId = profileId,
                    observeSnapshot = observeSnapshot,
                    getGpuOpps = getGpuOpps,
                    getProfile = getProfile,
                    saveProfile = saveProfile,
                )
            }
        }
    }
}
