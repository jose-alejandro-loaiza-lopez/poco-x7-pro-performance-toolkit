package com.josefo.rodincontrol.domain

import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.ErrorCode
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.CpuManualConfig
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.GpuOpp
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.domain.profiles.DefaultProfiles
import com.josefo.rodincontrol.domain.repository.DeviceControlRepository
import com.josefo.rodincontrol.domain.repository.ProfileRepository
import com.josefo.rodincontrol.domain.repository.SettingsRepository
import com.josefo.rodincontrol.domain.repository.TelemetryRepository
import com.josefo.rodincontrol.domain.usecase.ApplyProfileUseCase
import com.josefo.rodincontrol.domain.usecase.SaveProfileUseCase
import com.josefo.rodincontrol.domain.usecase.SetRefreshRateUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApplyProfileUseCaseTest {

    private class FakeControlRepository(
        var result: AppResult<Unit> = AppResult.Success(Unit),
    ) : DeviceControlRepository {
        var lastProfile: Profile? = null
        var lastGuardEnabled: Boolean? = null
        var lastGuardLimit: Int? = null
        var lastPreferredRefreshRateHz: Int? = null
        var refreshRequested = false
        var refreshRateRequested: Int? = null

        override suspend fun applyProfile(
            profile: Profile,
            guardEnabled: Boolean,
            guardLimitC: Int,
            preferredRefreshRateHz: Int,
        ): AppResult<Unit> {
            lastProfile = profile
            lastGuardEnabled = guardEnabled
            lastGuardLimit = guardLimitC
            lastPreferredRefreshRateHz = preferredRefreshRateHz
            return result
        }

        override suspend fun applyCpuManual(
            config: CpuManualConfig,
            guardEnabled: Boolean,
            guardLimitC: Int,
            preferredRefreshRateHz: Int,
        ) = result
        override suspend fun setGpuOpp(oppIndex: Int, guardEnabled: Boolean, guardLimitC: Int) = result
        override suspend fun restoreGpuStock() = result
        override suspend fun restoreAllStock() = result
        override suspend fun setRefreshRate(hz: Int?): AppResult<Unit> {
            refreshRequested = true
            refreshRateRequested = hz
            return result
        }
        override suspend fun setThermalGuard(enabled: Boolean, limitC: Int) = result
        override suspend fun setPowerHalBypass(enabled: Boolean) = result
        override suspend fun setPowerHalCpuBypass(enabled: Boolean) = result
        override suspend fun stopChargeWatch() = result
        var ignoredBatteryPackage: String? = null
        override suspend fun ignoreBatteryOptimization(packageName: String): AppResult<Unit> {
            ignoredBatteryPackage = packageName
            return result
        }
        override suspend fun setHyperosGameTweak(enabled: Boolean) = result
    }

    private class FakeSettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        override fun observeSettings(): Flow<AppSettings> = state
        override suspend fun currentSettings(): AppSettings = state.value
        override suspend fun updateSettings(transform: (AppSettings) -> AppSettings): AppResult<AppSettings> {
            state.value = transform(state.value)
            return AppResult.Success(state.value)
        }
    }

    private fun unusedTelemetry(): TelemetryRepository = object : TelemetryRepository {
        override fun observeSnapshot(intervalMs: Long): Flow<DeviceSnapshot> = flowOf(DeviceSnapshot())
        override suspend fun fetchSnapshot(): AppResult<DeviceSnapshot> = AppResult.Success(DeviceSnapshot())
        override suspend fun fetchGpuOpps(): AppResult<List<GpuOpp>> = AppResult.Success(emptyList())
    }

    private fun unusedProfiles(): ProfileRepository = object : ProfileRepository {
        override fun observeProfiles(): Flow<List<Profile>> = flowOf(emptyList())
        override suspend fun getProfile(id: String): Profile? = null
        override suspend fun saveProfile(profile: Profile) = AppResult.Success(Unit)
        override suspend fun deleteProfile(id: String) = AppResult.Success(Unit)
        override suspend fun resetBuiltIns() = AppResult.Success(Unit)
        override suspend fun exportJson(): AppResult<String> = AppResult.Success("{}")
        override suspend fun importJson(json: String): AppResult<Int> = AppResult.Success(0)
    }

    @Test
    fun `apply profile forwards thermal guard settings and stores active profile`() = runTest {
        val control = FakeControlRepository()
        val settings = FakeSettingsRepository(
            AppSettings(thermalGuardEnabled = true, thermalGuardLimitC = 68, preferredRefreshRateHz = 90),
        )
        val useCase = ApplyProfileUseCase(control, settings)
        val gaming = DefaultProfiles.builtIns().first { it.name == "Gaming" }

        val result = useCase(gaming)

        assertTrue(result is AppResult.Success)
        assertEquals(gaming.id, control.lastProfile?.id)
        assertEquals(true, control.lastGuardEnabled)
        assertEquals(68, control.lastGuardLimit)
        assertEquals(90, control.lastPreferredRefreshRateHz)
        val updated = settings.observeSettings().first()
        assertEquals(gaming.id, updated.lastAppliedProfileId)
        assertTrue((updated.lastAppliedAtEpochMs ?: 0L) > 0L)
    }

    @Test
    fun `invalid profile fails before touching root`() = runTest {
        val control = FakeControlRepository()
        val settings = FakeSettingsRepository()
        val useCase = ApplyProfileUseCase(control, settings)
        val invalid = DefaultProfiles.builtIns().first().copy(name = " ")

        val result = useCase(invalid)

        assertTrue(result is AppResult.Failure)
        assertEquals(ErrorCode.INVALID_PROFILE, (result as AppResult.Failure).error.code)
        assertNull(control.lastProfile)
        assertNull(settings.observeSettings().first().lastAppliedProfileId)
    }

    @Test
    fun `stock profile is read-only`() = runTest {
        var saved = false
        val repository = object : ProfileRepository {
            override fun observeProfiles(): Flow<List<Profile>> = flowOf(emptyList())
            override suspend fun getProfile(id: String): Profile? = null
            override suspend fun saveProfile(profile: Profile): AppResult<Unit> {
                saved = true
                return AppResult.Success(Unit)
            }
            override suspend fun deleteProfile(id: String) = AppResult.Success(Unit)
            override suspend fun resetBuiltIns() = AppResult.Success(Unit)
            override suspend fun exportJson(): AppResult<String> = AppResult.Success("{}")
            override suspend fun importJson(json: String): AppResult<Int> = AppResult.Success(0)
        }
        val stock = DefaultProfiles.builtIns()
            .first { it.id == com.josefo.rodincontrol.core.model.BuiltInIds.STOCK }
        val result = SaveProfileUseCase(repository)(stock.copy(name = "Modified"))
        assertTrue(result is AppResult.Failure)
        assertEquals(ErrorCode.INVALID_PROFILE, (result as AppResult.Failure).error.code)
        assertFalse(saved)
    }

    @Test
    fun `refresh rate accepts supported rates and rejects others`() = runTest {
        val control = FakeControlRepository()
        val useCase = SetRefreshRateUseCase(control)
        assertTrue(useCase(90) is AppResult.Success)
        assertEquals(90, control.refreshRateRequested)
        assertTrue(useCase(null) is AppResult.Success)
        assertNull(control.refreshRateRequested)

        control.refreshRequested = false
        val invalid = useCase(45)
        assertTrue(invalid is AppResult.Failure)
        assertEquals(ErrorCode.INVALID_FREQUENCY, (invalid as AppResult.Failure).error.code)
        assertFalse(control.refreshRequested)
    }

    @Test
    fun `stock and auto profiles restore preferred refresh rate from settings`() = runTest {
        val control = FakeControlRepository()
        val settings = FakeSettingsRepository(AppSettings(preferredRefreshRateHz = 90))
        val useCase = ApplyProfileUseCase(control, settings)
        val stock = DefaultProfiles.builtIns()
            .first { it.id == com.josefo.rodincontrol.core.model.BuiltInIds.STOCK }

        assertTrue(useCase(stock) is AppResult.Success)
        assertEquals(90, control.lastProfile?.forceRefreshRateHz)

        val gaming = DefaultProfiles.builtIns().first { it.name == "Gaming" }
        assertTrue(useCase(gaming) is AppResult.Success)
        assertEquals(120, control.lastProfile?.forceRefreshRateHz)

        assertTrue(useCase(stock) is AppResult.Success)
        assertEquals(90, control.lastProfile?.forceRefreshRateHz)
    }

    @Test
    fun `battery optimization ignore forwards package name through root control`() = runTest {
        val control = FakeControlRepository()
        val useCase = com.josefo.rodincontrol.domain.usecase.IgnoreBatteryOptimizationUseCase(control)

        val result = useCase("com.josefo.rodincontrol")

        assertTrue(result is AppResult.Success)
        assertEquals("com.josefo.rodincontrol", control.ignoredBatteryPackage)

        val invalid = useCase(" ")
        assertTrue(invalid is AppResult.Failure)
        assertEquals(ErrorCode.COMMAND_FAILED, (invalid as AppResult.Failure).error.code)
    }

    @Test
    fun `root failure does not mark profile as active`() = runTest {
        val control = FakeControlRepository(
            result = AppResult.Failure(AppError(ErrorCode.ROOT_DENIED, "denied")),
        )
        val settings = FakeSettingsRepository()
        val useCase = ApplyProfileUseCase(control, settings)

        val result = useCase(DefaultProfiles.builtIns().first())

        assertTrue(result is AppResult.Failure)
        assertNull(settings.observeSettings().first().lastAppliedProfileId)
    }
}
