package com.josefo.rodincontrol.feature.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.domain.usecase.ApplyProfileUseCase
import com.josefo.rodincontrol.domain.usecase.DeleteProfileUseCase
import com.josefo.rodincontrol.domain.usecase.ExportProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ImportProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ResetBuiltInsUseCase
import com.josefo.rodincontrol.domain.usecase.SaveProfileUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ProfilesUiState(
    val loading: Boolean = true,
    val profiles: List<Profile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val applyingProfileId: String? = null,
    val deletingProfile: Profile? = null,
    val confirmResetBuiltIns: Boolean = false,
    val pendingRiskProfile: Profile? = null,
)

sealed interface ProfilesEvent {
    data class Applied(val profileName: String) : ProfilesEvent
    data class Error(val error: AppError) : ProfilesEvent
    data object BuiltInsReset : ProfilesEvent
    data class Imported(val count: Int) : ProfilesEvent
}

class ProfilesViewModel(
    private val observeProfiles: ObserveProfilesUseCase,
    private val observeSettings: ObserveSettingsUseCase,
    private val applyProfile: ApplyProfileUseCase,
    private val saveProfile: SaveProfileUseCase,
    private val deleteProfile: DeleteProfileUseCase,
    private val resetBuiltIns: ResetBuiltInsUseCase,
    private val exportProfiles: ExportProfilesUseCase,
    private val importProfiles: ImportProfilesUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfilesUiState())
    val uiState: StateFlow<ProfilesUiState> = _uiState.asStateFlow()

    private val _events = Channel<ProfilesEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var observeJob: Job? = null

    fun startObserving() {
        if (observeJob?.isActive == true) return
        observeJob = viewModelScope.launch {
            combine(observeProfiles(), observeSettings()) { profiles, settings ->
                profiles to settings
            }.collect { (profiles, settings) ->
                _uiState.update {
                    it.copy(loading = false, profiles = profiles, settings = settings)
                }
            }
        }
    }

    fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
    }

    fun onApplyClick(profile: Profile) {
        val state = _uiState.value
        if (state.applyingProfileId != null) return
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
        _uiState.update { it.copy(applyingProfileId = profile.id) }
        viewModelScope.launch {
            when (val result = applyProfile(profile)) {
                is AppResult.Success -> _events.send(ProfilesEvent.Applied(profile.name))
                is AppResult.Failure -> _events.send(ProfilesEvent.Error(result.error))
            }
            _uiState.update { it.copy(applyingProfileId = null) }
        }
    }

    fun duplicateProfile(profile: Profile, copySuffix: String) {
        val copy = profile.copy(
            id = UUID.randomUUID().toString(),
            name = "${profile.name} $copySuffix",
            isBuiltIn = false,
        )
        viewModelScope.launch {
            val result = saveProfile(copy)
            if (result is AppResult.Failure) {
                _events.send(ProfilesEvent.Error(result.error))
            }
        }
    }

    fun onDeleteClick(profile: Profile) {
        if (profile.isBuiltIn) return
        _uiState.update { it.copy(deletingProfile = profile) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(deletingProfile = null) }
    }

    fun confirmDelete() {
        val profile = _uiState.value.deletingProfile ?: return
        _uiState.update { it.copy(deletingProfile = null) }
        viewModelScope.launch {
            val result = deleteProfile(profile)
            if (result is AppResult.Failure) {
                _events.send(ProfilesEvent.Error(result.error))
            }
        }
    }

    fun onResetBuiltInsClick() {
        _uiState.update { it.copy(confirmResetBuiltIns = true) }
    }

    fun dismissResetBuiltInsDialog() {
        _uiState.update { it.copy(confirmResetBuiltIns = false) }
    }

    fun confirmResetBuiltIns() {
        _uiState.update { it.copy(confirmResetBuiltIns = false) }
        viewModelScope.launch {
            when (val result = resetBuiltIns()) {
                is AppResult.Success -> _events.send(ProfilesEvent.BuiltInsReset)
                is AppResult.Failure -> _events.send(ProfilesEvent.Error(result.error))
            }
        }
    }

    suspend fun buildExportJson(): String? = when (val result = exportProfiles()) {
        is AppResult.Success -> result.data
        is AppResult.Failure -> {
            _events.send(ProfilesEvent.Error(result.error))
            null
        }
    }

    fun importJson(json: String) {
        viewModelScope.launch {
            when (val result = importProfiles(json)) {
                is AppResult.Success -> _events.send(ProfilesEvent.Imported(result.data))
                is AppResult.Failure -> _events.send(ProfilesEvent.Error(result.error))
            }
        }
    }

    companion object {
        fun factory(
            observeProfiles: ObserveProfilesUseCase,
            observeSettings: ObserveSettingsUseCase,
            applyProfile: ApplyProfileUseCase,
            saveProfile: SaveProfileUseCase,
            deleteProfile: DeleteProfileUseCase,
            resetBuiltIns: ResetBuiltInsUseCase,
            exportProfiles: ExportProfilesUseCase,
            importProfiles: ImportProfilesUseCase,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ProfilesViewModel(
                    observeProfiles = observeProfiles,
                    observeSettings = observeSettings,
                    applyProfile = applyProfile,
                    saveProfile = saveProfile,
                    deleteProfile = deleteProfile,
                    resetBuiltIns = resetBuiltIns,
                    exportProfiles = exportProfiles,
                    importProfiles = importProfiles,
                )
            }
        }
    }
}
