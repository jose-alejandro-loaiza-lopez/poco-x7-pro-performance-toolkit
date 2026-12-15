package com.josefo.rodincontrol.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.domain.usecase.ApplyProfileUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreAllStockUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardUiState(
    val loading: Boolean = true,
    val snapshot: DeviceSnapshot? = null,
    val profiles: List<Profile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val applyingProfileId: String? = null,
    val restoringStock: Boolean = false,
    val pendingRiskProfile: Profile? = null,
    val confirmRestoreStock: Boolean = false,
) {
    val activeProfile: Profile?
        get() = profiles.firstOrNull { it.id == settings.lastAppliedProfileId }
}

sealed interface DashboardEvent {
    data class ProfileApplied(val profileName: String) : DashboardEvent
    data class Error(val error: AppError) : DashboardEvent
    data object StockRestored : DashboardEvent
    data object WatchTriggered : DashboardEvent
    data object GuardTriggered : DashboardEvent
}

class DashboardViewModel(
    private val observeSnapshot: ObserveSnapshotUseCase,
    private val observeProfiles: ObserveProfilesUseCase,
    private val observeSettings: ObserveSettingsUseCase,
    private val applyProfile: ApplyProfileUseCase,
    private val restoreAllStock: RestoreAllStockUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private val _events = Channel<DashboardEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var lastWatchTrigger: Long? = null
    private var lastGuardTrigger: Long? = null
    private var triggerBaselineSet = false

    private var observeJob: Job? = null

    fun startObserving() {
        if (observeJob?.isActive == true) return
        observeJob = viewModelScope.launch {
            combine(
                observeSnapshot().onEach { snapshot -> detectTriggers(snapshot) },
                observeProfiles(),
                observeSettings(),
            ) { snapshot, profiles, settings ->
                Triple(snapshot, profiles, settings)
            }.collect { (snapshot, profiles, settings) ->
                _uiState.update {
                    it.copy(
                        loading = false,
                        snapshot = snapshot,
                        profiles = profiles,
                        settings = settings,
                    )
                }
            }
        }
    }

    fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
    }

    private suspend fun detectTriggers(snapshot: DeviceSnapshot) {
        val watch = snapshot.watch.lastTriggeredAtEpochMs
        val guard = snapshot.guard.lastTriggeredAtEpochMs
        if (!triggerBaselineSet) {
            lastWatchTrigger = watch
            lastGuardTrigger = guard
            triggerBaselineSet = true
            return
        }
        if (watch != null && watch != lastWatchTrigger) {
            lastWatchTrigger = watch
            _events.send(DashboardEvent.WatchTriggered)
        }
        if (guard != null && guard != lastGuardTrigger) {
            lastGuardTrigger = guard
            _events.send(DashboardEvent.GuardTriggered)
        }
    }

    fun onProfileClick(profile: Profile) {
        val state = _uiState.value
        if (state.applyingProfileId != null || state.restoringStock) return
        if (state.settings.confirmHighRisk && profile.isHighRisk) {
            _uiState.update { it.copy(pendingRiskProfile = profile) }
        } else {
            apply(profile)
        }
    }

    fun confirmRiskApply() {
        val profile = _uiState.value.pendingRiskProfile ?: return
        _uiState.update { it.copy(pendingRiskProfile = null) }
        apply(profile)
    }

    fun dismissRiskDialog() {
        _uiState.update { it.copy(pendingRiskProfile = null) }
    }

    private fun apply(profile: Profile) {
        if (_uiState.value.applyingProfileId != null) return
        _uiState.update { it.copy(applyingProfileId = profile.id) }
        viewModelScope.launch {
            when (val result = applyProfile(profile)) {
                is AppResult.Success -> _events.send(DashboardEvent.ProfileApplied(profile.name))
                is AppResult.Failure -> _events.send(DashboardEvent.Error(result.error))
            }
            _uiState.update { it.copy(applyingProfileId = null) }
        }
    }

    fun onRestoreStockClick() {
        if (_uiState.value.restoringStock || _uiState.value.applyingProfileId != null) return
        _uiState.update { it.copy(confirmRestoreStock = true) }
    }

    fun dismissRestoreDialog() {
        _uiState.update { it.copy(confirmRestoreStock = false) }
    }

    fun confirmRestoreStock() {
        _uiState.update { it.copy(confirmRestoreStock = false, restoringStock = true) }
        viewModelScope.launch {
            when (val result = restoreAllStock()) {
                is AppResult.Success -> _events.send(DashboardEvent.StockRestored)
                is AppResult.Failure -> _events.send(DashboardEvent.Error(result.error))
            }
            _uiState.update { it.copy(restoringStock = false) }
        }
    }

    companion object {
        fun factory(
            observeSnapshot: ObserveSnapshotUseCase,
            observeProfiles: ObserveProfilesUseCase,
            observeSettings: ObserveSettingsUseCase,
            applyProfile: ApplyProfileUseCase,
            restoreAllStock: RestoreAllStockUseCase,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DashboardViewModel(
                    observeSnapshot = observeSnapshot,
                    observeProfiles = observeProfiles,
                    observeSettings = observeSettings,
                    applyProfile = applyProfile,
                    restoreAllStock = restoreAllStock,
                )
            }
        }
    }
}
