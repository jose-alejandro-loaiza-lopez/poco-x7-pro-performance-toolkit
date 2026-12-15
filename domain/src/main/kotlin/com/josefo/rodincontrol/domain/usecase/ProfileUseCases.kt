package com.josefo.rodincontrol.domain.usecase

import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.ErrorCode
import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.domain.profiles.ProfileValidator
import com.josefo.rodincontrol.domain.repository.ProfileRepository
import kotlinx.coroutines.flow.Flow

class ObserveProfilesUseCase(private val repository: ProfileRepository) {
    operator fun invoke(): Flow<List<Profile>> = repository.observeProfiles()
}

class GetProfileUseCase(private val repository: ProfileRepository) {
    suspend operator fun invoke(id: String): Profile? = repository.getProfile(id)
}

class SaveProfileUseCase(private val repository: ProfileRepository) {
    suspend operator fun invoke(profile: Profile): AppResult<Unit> {
        if (profile.id == BuiltInIds.STOCK) {
            return AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "STOCK_PROFILE_READ_ONLY"))
        }
        val normalized = ProfileValidator.normalize(profile)
        val issues = ProfileValidator.validate(normalized)
        if (issues.isNotEmpty()) {
            return AppResult.Failure(
                AppError(ErrorCode.INVALID_PROFILE, issues.joinToString(",") { it.name }),
            )
        }
        if (normalized.id.isBlank()) {
            return AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "EMPTY_ID"))
        }
        return repository.saveProfile(normalized)
    }
}

class DeleteProfileUseCase(private val repository: ProfileRepository) {
    suspend operator fun invoke(profile: Profile): AppResult<Unit> {
        if (profile.isBuiltIn || profile.id == BuiltInIds.STOCK) {
            return AppResult.Failure(AppError(ErrorCode.INVALID_PROFILE, "BUILT_IN_PROFILE"))
        }
        return repository.deleteProfile(profile.id)
    }
}

class ResetBuiltInsUseCase(private val repository: ProfileRepository) {
    suspend operator fun invoke(): AppResult<Unit> = repository.resetBuiltIns()
}

class ExportProfilesUseCase(private val repository: ProfileRepository) {
    suspend operator fun invoke(): AppResult<String> = repository.exportJson()
}

class ImportProfilesUseCase(private val repository: ProfileRepository) {
    suspend operator fun invoke(json: String): AppResult<Int> = repository.importJson(json)
}
