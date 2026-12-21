package com.josefo.rodincontrol.domain

import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.CpuManualConfig
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.core.model.WatchdogInfo
import com.josefo.rodincontrol.domain.repository.DeviceControlRepository
import com.josefo.rodincontrol.domain.repository.SettingsRepository
import com.josefo.rodincontrol.domain.usecase.SyncChargeWatchUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncChargeWatchUseCaseTest {

    private class FakeSettingsRepository(initial: AppSettings) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        var writes = 0

        override fun observeSettings(): Flow<AppSettings> = state
        override suspend fun currentSettings(): AppSettings = state.value
        override suspend fun updateSettings(transform: (AppSettings) -> AppSettings): AppResult<AppSettings> {
            writes += 1
            state.value = transform(state.value)
            return AppResult.Success(state.value)
        }
    }

    private class FakeControlRepository : DeviceControlRepository {
        val refreshRequests = mutableListOf<Int?>()

        override suspend fun applyProfile(
            profile: Profile,
            guardEnabled: Boolean,
            guardLimitC: Int,
            preferredRefreshRateHz: Int,
        ) = AppResult.Success(Unit)

        override suspend fun applyCpuManual(
            config: CpuManualConfig,
            guardEnabled: Boolean,
            guardLimitC: Int,
            preferredRefreshRateHz: Int,
        ) = AppResult.Success(Unit)

        override suspend fun setGpuOpp(oppIndex: Int, guardEnabled: Boolean, guardLimitC: Int) =
            AppResult.Success(Unit)

        override suspend fun restoreGpuStock() = AppResult.Success(Unit)
        override suspend fun restoreAllStock() = AppResult.Success(Unit)
        override suspend fun setRefreshRate(hz: Int?): AppResult<Unit> {
            refreshRequests += hz
            return AppResult.Success(Unit)
        }
        override suspend fun setThermalGuard(enabled: Boolean, limitC: Int) = AppResult.Success(Unit)
        override suspend fun setPowerHalBypass(enabled: Boolean) = AppResult.Success(Unit)
        override suspend fun setPowerHalCpuBypass(enabled: Boolean) = AppResult.Success(Unit)
        override suspend fun stopChargeWatch() = AppResult.Success(Unit)
        override suspend fun ignoreBatteryOptimization(packageName: String) = AppResult.Success(Unit)
        override suspend fun setHyperosGameTweak(enabled: Boolean) = AppResult.Success(Unit)
    }

    private fun snapshot(triggeredAtMs: Long?): DeviceSnapshot = DeviceSnapshot(
        rootAvailable = true,
        watch = WatchdogInfo(active = false, lastTriggeredAtEpochMs = triggeredAtMs),
    )

    @Test
    fun `new watchdog trigger switches active profile to Stock and restores preferred refresh rate`() = runTest {
        val settings = FakeSettingsRepository(
            AppSettings(
                lastAppliedProfileId = "builtin_gaming",
                lastAppliedAtEpochMs = 100_500L,
                preferredRefreshRateHz = 90,
            ),
        )
        val control = FakeControlRepository()
        val sync = SyncChargeWatchUseCase(settings, control)

        val changed = sync(snapshot(1_765_000_000_000L))

        assertTrue(changed)
        val updated = settings.observeSettings().first()
        assertEquals(BuiltInIds.STOCK, updated.lastAppliedProfileId)
        assertEquals(1_765_000_000_000L, updated.lastAppliedAtEpochMs)
        assertEquals(1_765_000_000_000L, updated.lastWatchTriggeredAtEpochMs)
        assertEquals(listOf<Int?>(90), control.refreshRequests)
    }

    @Test
    fun `auto preferred refresh rate is restored as off`() = runTest {
        val settings = FakeSettingsRepository(
            AppSettings(
                lastAppliedProfileId = "builtin_performance",
                lastAppliedAtEpochMs = 100_500L,
                preferredRefreshRateHz = RefreshRates.OFF,
            ),
        )
        val control = FakeControlRepository()
        val sync = SyncChargeWatchUseCase(settings, control)

        assertTrue(sync(snapshot(1_765_000_000_000L)))
        assertEquals(listOf<Int?>(null), control.refreshRequests)
    }

    @Test
    fun `same trigger is reconciled only once`() = runTest {
        val settings = FakeSettingsRepository(
            AppSettings(
                lastAppliedProfileId = "builtin_gaming",
                lastAppliedAtEpochMs = 100_500L,
                preferredRefreshRateHz = 120,
            ),
        )
        val control = FakeControlRepository()
        val sync = SyncChargeWatchUseCase(settings, control)

        assertTrue(sync(snapshot(1_765_000_000_000L)))
        val writesAfterFirst = settings.writes
        assertFalse(sync(snapshot(1_765_000_000_000L)))
        assertEquals(writesAfterFirst, settings.writes)
        assertEquals(listOf<Int?>(120), control.refreshRequests)
    }

    @Test
    fun `old watchdog trigger does not override a newer applied profile`() = runTest {
        val settings = FakeSettingsRepository(
            AppSettings(
                lastAppliedProfileId = "builtin_performance",
                lastAppliedAtEpochMs = 1_765_000_010_000L,
                preferredRefreshRateHz = 120,
            ),
        )
        val control = FakeControlRepository()
        val sync = SyncChargeWatchUseCase(settings, control)

        val changed = sync(snapshot(1_765_000_000_000L))

        assertFalse(changed)
        val updated = settings.observeSettings().first()
        assertEquals("builtin_performance", updated.lastAppliedProfileId)
        assertEquals(1_765_000_010_000L, updated.lastAppliedAtEpochMs)
        assertEquals(1_765_000_000_000L, updated.lastWatchTriggeredAtEpochMs)
        assertTrue(control.refreshRequests.isEmpty())
    }

    @Test
    fun `watchdog triggered in the same second as profile apply wins`() = runTest {
        val triggerSecond = 1_765_000_000_000L
        val settings = FakeSettingsRepository(
            AppSettings(
                lastAppliedProfileId = "builtin_gaming",
                lastAppliedAtEpochMs = triggerSecond + 400L,
                preferredRefreshRateHz = 120,
            ),
        )
        val control = FakeControlRepository()
        val sync = SyncChargeWatchUseCase(settings, control)

        val changed = sync(snapshot(triggerSecond))

        assertTrue(changed)
        val updated = settings.observeSettings().first()
        assertEquals(BuiltInIds.STOCK, updated.lastAppliedProfileId)
        assertEquals(triggerSecond, updated.lastAppliedAtEpochMs)
    }
}
