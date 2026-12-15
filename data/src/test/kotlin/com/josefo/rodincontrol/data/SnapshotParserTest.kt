package com.josefo.rodincontrol.data

import com.josefo.rodincontrol.core.model.ServiceState
import com.josefo.rodincontrol.data.mapper.ProfileDto
import com.josefo.rodincontrol.data.mapper.ProfilesFileDto
import com.josefo.rodincontrol.data.mapper.toDomain
import com.josefo.rodincontrol.data.mapper.toDto
import com.josefo.rodincontrol.data.parser.SnapshotParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotParserTest {

    private fun sampleSnapshot(
        stat0Total: Long = 1000,
        stat0Idle: Long = 700,
        fix: String = "10,10",
        ceiling: String = "10",
        watchLast: String = "1765000000",
        gpuCurKHz: String = "1040000",
    ): String = """
        ok=1
        root=0
        device=rodin
        sdk=36
        mi_thermald=stopped
        govs=sugov_ext,schedutil,performance
        cpu.0.cur=1200000
        cpu.0.min=500000
        cpu.0.max=2000000
        cpu.0.hwmin=500000
        cpu.0.hwmax=2000000
        cpu.0.gov=schedutil
        cpu.0.freqs=500000,1000000,1500000,2000000
        cpu.4.cur=2000000
        cpu.4.min=700000
        cpu.4.max=3000000
        cpu.4.hwmin=700000
        cpu.4.hwmax=3000000
        cpu.4.gov=schedutil
        cpu.4.freqs=700000,1400000,2400000,3000000
        cpu.7.cur=3000000
        cpu.7.min=800000
        cpu.7.max=3250000
        cpu.7.hwmin=800000
        cpu.7.hwmax=3250000
        cpu.7.gov=schedutil
        cpu.7.freqs=800000,1600000,2500000,3250000
        cpu.0.stat_total=$stat0Total
        cpu.0.stat_idle=$stat0Idle
        cpu.4.stat_total=2000
        cpu.4.stat_idle=1500
        cpu.7.stat_total=2000
        cpu.7.stat_idle=1900
        gpu.present=1
        gpu.fix=$fix
        gpu.ceiling=$ceiling
        gpu.powerhal=1
        cpu.powerhal_bypass=1
        gpu.cool=0
        gpu.max=1040000
        gpu.min=390000
        gpu.cur=$gpuCurKHz
        gpu.gov=dummy
        gpu.ged=1040000
        gpu.real=1040000
        gpu.util=87
        batt.status=Not_charging
        batt.cap=64
        batt.charger=0
        watch.active=1
        watch.last=$watchLast
        guard.active=1
        guard.limit=70
        guard.last=
        refresh.active=1
        refresh.hz=90.00
        refresh.target=90
        temp.gpu=67
        temp.big=81
        temp.medium=-1
        temp.little=54
        temp.soc=72
        temp.battery=39
        temp.core=81
    """.trimIndent()

    @Test
    fun `parses snapshot fields and units`() {
        val parser = SnapshotParser()
        val snapshot = parser.parse(sampleSnapshot())

        assertTrue(snapshot.rootAvailable)
        assertEquals("rodin", snapshot.deviceCodename)
        assertTrue(snapshot.supportedDevice)
        assertEquals(ServiceState.STOPPED, snapshot.miThermald)
        assertEquals(3, snapshot.cpuPolicies.size)

        val little = snapshot.cpuPolicies.first { it.policyId == 0 }
        assertEquals(1_200_000, little.currentKHz)
        assertEquals("schedutil", little.governor)
        assertEquals(listOf(500_000, 1_000_000, 1_500_000, 2_000_000), little.availableFreqsKHz)
        assertEquals(listOf("sugov_ext", "schedutil", "performance"), snapshot.availableGovernors)

        assertEquals(10, snapshot.gpu.fixedOppIndex)
        assertTrue(snapshot.gpu.isFixed)
        assertFalse(snapshot.gpu.ceilingMismatch)
        assertEquals(1040, snapshot.gpu.currentFreqKHz / 1000)
        assertEquals(87, snapshot.gpu.utilizationPercent)
        assertEquals(1040, snapshot.gpu.gedFreqKHz / 1000)
        assertEquals(true, snapshot.gpu.powerHalLimitEnabled)
        assertTrue(snapshot.powerHalCpuBypassActive)
        assertTrue(snapshot.refreshRate.active)
        assertEquals(90, snapshot.refreshRate.targetHz)
        assertEquals(90f, snapshot.refreshRate.currentHz ?: 0f, 0.01f)

        assertEquals("Not charging", snapshot.battery.status)
        assertEquals(64, snapshot.battery.capacityPercent)
        assertFalse(snapshot.battery.chargerConnected)
        assertEquals(1_765_000_000_000L, snapshot.watch.lastTriggeredAtEpochMs)
        assertNull(snapshot.guard.lastTriggeredAtEpochMs)
        assertEquals(70, snapshot.guard.limitC)
        assertEquals(67, snapshot.thermal.gpuC)
        assertEquals(81, snapshot.thermal.bigC)
        assertNull(snapshot.thermal.mediumC)
        assertEquals(81, snapshot.thermal.coreMaxC)
    }

    @Test
    fun `detects ceiling mismatch and stock GPU`() {
        val parser = SnapshotParser()
        val mismatch = parser.parse(sampleSnapshot(fix = "0,0", ceiling = "21"))
        assertTrue(mismatch.gpu.ceilingMismatch)
        assertEquals(0, mismatch.gpu.fixedOppIndex)

        val stock = parser.parse(sampleSnapshot(fix = "-1,-1", ceiling = "-1"))
        assertFalse(stock.gpu.isFixed)
        assertFalse(stock.gpu.ceilingMismatch)

        val bypassed = parser.parse(sampleSnapshot().replace("gpu.powerhal=1", "gpu.powerhal=0"))
        assertEquals(false, bypassed.gpu.powerHalLimitEnabled)

        val legacy = parser.parse(
            sampleSnapshot()
                .replace("refresh.active=1", "f120.active=1")
                .replace("refresh.hz=90.00", "f120.hz=120.00")
                .replace("refresh.target=90", ""),
        )
        assertTrue(legacy.refreshRate.active)
        assertEquals(120f, legacy.refreshRate.currentHz ?: 0f, 0.01f)
        assertNull(legacy.refreshRate.targetHz)
    }

    @Test
    fun `computes cluster load from cumulative stat ticks`() {
        val parser = SnapshotParser()
        val first = parser.parse(sampleSnapshot(stat0Total = 1000, stat0Idle = 700))
        assertNull(first.cpuPolicies.first { it.policyId == 0 }.loadPercent)

        val second = parser.parse(sampleSnapshot(stat0Total = 1200, stat0Idle = 760))
        assertEquals(70, second.cpuPolicies.first { it.policyId == 0 }.loadPercent)
    }

    @Test
    fun `failed snapshot reports root unavailable`() {
        val snapshot = SnapshotParser().parse("ok=0\nerror=not_root\n")
        assertFalse(snapshot.rootAvailable)
        assertEquals("not_root", snapshot.error)
    }

    @Test
    fun `profile dto roundtrip keeps values`() {
        val dto = ProfileDto(
            id = "x",
            name = "Custom",
            description = "desc",
            builtIn = false,
            cpu = com.josefo.rodincontrol.data.mapper.CpuProfileDto(
                governor = "schedutil",
                minLittleKHz = 500_000,
                maxLittleKHz = 1_500_000,
                minMediumKHz = 700_000,
                maxMediumKHz = 2_400_000,
                minBigKHz = 800_000,
                maxBigKHz = 3_250_000,
                thermalMode = "stopped",
                releaseCpuLimits = true,
            ),
            gpu = com.josefo.rodincontrol.data.mapper.GpuProfileDto(
                mode = "fixed",
                oppIndex = 10,
                freqMhz = 1040,
            ),
            chargerWatch = true,
            force120 = true,
            bypassPowerHalGpuLimit = true,
            bypassPowerHalCpuLimit = true,
            forceRefreshRateHz = 120,
        )
        val domain = dto.toDomain()
        assertEquals(dto, domain.toDto())
        assertEquals(com.josefo.rodincontrol.core.model.ThermalMode.STOPPED, domain.cpu.thermalMode)
        assertEquals(com.josefo.rodincontrol.core.model.GpuMode.FIXED, domain.gpu.mode)
        assertTrue(domain.bypassPowerHalCpuLimit)
        assertEquals(120, domain.forceRefreshRateHz)
        assertEquals(1, ProfilesFileDto(profiles = listOf(dto)).profiles.size)
    }

    @Test
    fun `legacy force120 dto maps to 120 hz`() {
        val dto = ProfileDto(
            id = "legacy",
            name = "Legacy",
            cpu = com.josefo.rodincontrol.data.mapper.CpuProfileDto(governor = "sugov_ext"),
            force120 = true,
        )
        val domain = dto.toDomain()
        assertEquals(120, domain.forceRefreshRateHz)
        assertEquals(120, domain.toDto().forceRefreshRateHz)
    }
}
