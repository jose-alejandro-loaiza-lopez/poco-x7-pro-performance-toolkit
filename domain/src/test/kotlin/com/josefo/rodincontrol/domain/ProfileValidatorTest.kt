package com.josefo.rodincontrol.domain

import com.josefo.rodincontrol.core.model.CpuProfileConfig
import com.josefo.rodincontrol.core.model.FreqRange
import com.josefo.rodincontrol.core.model.GpuMode
import com.josefo.rodincontrol.core.model.GpuProfileConfig
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.ThermalMode
import com.josefo.rodincontrol.domain.profiles.DefaultProfiles
import com.josefo.rodincontrol.domain.profiles.ProfileIssue
import com.josefo.rodincontrol.domain.profiles.ProfileValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileValidatorTest {

    private fun profile(
        name: String = "Test",
        governor: String = "schedutil",
        range: FreqRange = FreqRange(500_000, 1_500_000),
        thermal: ThermalMode = ThermalMode.RUNNING,
        gpu: GpuProfileConfig = GpuProfileConfig(GpuMode.STOCK),
    ) = Profile(
        id = "id",
        name = name,
        cpu = CpuProfileConfig(
            governor = governor,
            little = range,
            medium = range,
            big = range,
            thermalMode = thermal,
        ),
        gpu = gpu,
    )

    @Test
    fun `built-in profiles are valid`() {
        DefaultProfiles.builtIns().forEach { builtIn ->
            assertTrue("${builtIn.id} should be valid", ProfileValidator.isValid(builtIn))
        }
    }

    @Test
    fun `gaming profile is high risk and pins GPU`() {
        val gaming = DefaultProfiles.builtIns().first { it.id == com.josefo.rodincontrol.core.model.BuiltInIds.GAMING }
        assertTrue(gaming.isHighRisk)
        assertEquals(GpuMode.FIXED, gaming.gpu.mode)
        assertEquals(10, gaming.gpu.oppIndex)
        assertEquals(ThermalMode.STOPPED, gaming.cpu.thermalMode)
        assertTrue(gaming.chargerWatch)
        assertEquals(120, gaming.forceRefreshRateHz)
        assertFalse(gaming.bypassPowerHalGpuLimit)
        assertFalse(gaming.bypassPowerHalCpuLimit)

        val performance = DefaultProfiles.builtIns()
            .first { it.id == com.josefo.rodincontrol.core.model.BuiltInIds.PERFORMANCE }
        assertFalse(performance.bypassPowerHalGpuLimit)
        assertFalse(performance.bypassPowerHalCpuLimit)
    }

    @Test
    fun `invalid refresh rate is rejected`() {
        val invalid = profile().copy(forceRefreshRateHz = 45)
        assertTrue(ProfileValidator.validate(invalid).contains(ProfileIssue.INVALID_REFRESH_RATE))

        val removed30 = profile().copy(forceRefreshRateHz = 30)
        assertTrue(ProfileValidator.validate(removed30).contains(ProfileIssue.INVALID_REFRESH_RATE))

        assertTrue(ProfileValidator.isValid(profile().copy(forceRefreshRateHz = 90)))
        assertTrue(ProfileValidator.isValid(profile().copy(forceRefreshRateHz = 0)))
    }

    @Test
    fun `empty name and governor are rejected`() {
        val issues = ProfileValidator.validate(profile(name = " ", governor = " "))
        assertTrue(issues.contains(ProfileIssue.EMPTY_NAME))
        assertTrue(issues.contains(ProfileIssue.EMPTY_GOVERNOR))
    }

    @Test
    fun `min greater than max is rejected unless max is auto`() {
        val invalid = profile(range = FreqRange(minKHz = 2_000_000, maxKHz = 1_000_000))
        assertTrue(ProfileValidator.validate(invalid).contains(ProfileIssue.INVALID_RANGE))

        val autoMax = profile(range = FreqRange(minKHz = 1_000_000, maxKHz = 0))
        assertTrue(ProfileValidator.isValid(autoMax))
    }

    @Test
    fun `fixed GPU requires stopped thermald and valid OPP`() {
        val fixedWithThermal = profile(
            thermal = ThermalMode.RUNNING,
            gpu = GpuProfileConfig(GpuMode.FIXED, oppIndex = 10, freqMhz = 1040),
        )
        assertTrue(ProfileValidator.validate(fixedWithThermal).contains(ProfileIssue.GPU_FIXED_REQUIRES_THERMAL_STOPPED))

        val normalized = ProfileValidator.normalize(fixedWithThermal)
        assertEquals(ThermalMode.STOPPED, normalized.cpu.thermalMode)
        assertTrue(ProfileValidator.isValid(normalized))

        val badOpp = profile(
            thermal = ThermalMode.STOPPED,
            gpu = GpuProfileConfig(GpuMode.FIXED, oppIndex = 41, freqMhz = 2000),
        )
        assertTrue(ProfileValidator.validate(badOpp).contains(ProfileIssue.OPP_OUT_OF_RANGE))
    }

    @Test
    fun `stock GPU clears stale OPP data when normalized`() {
        val stale = profile(gpu = GpuProfileConfig(GpuMode.STOCK, oppIndex = 10, freqMhz = 1040))
        val normalized = ProfileValidator.normalize(stale)
        assertFalse(normalized.gpu.oppIndex != null)
        assertFalse(normalized.gpu.freqMhz != null)
    }
}
