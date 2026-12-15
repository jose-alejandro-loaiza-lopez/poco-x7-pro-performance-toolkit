package com.josefo.rodincontrol.domain.profiles

import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.CpuProfileConfig
import com.josefo.rodincontrol.core.model.FreqRange
import com.josefo.rodincontrol.core.model.GpuMode
import com.josefo.rodincontrol.core.model.GpuProfileConfig
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.core.model.ThermalMode

/**
 * Localized texts for the built-in profiles, provided by the data layer so the
 * domain stays free of Android resources.
 */
data class BuiltInTexts(
    val stockName: String = "Stock",
    val stockDescription: String = "Factory behaviour: stock governor, hardware limits and mi_thermald running.",
    val ecoName: String = "Eco",
    val ecoDescription: String = "Caps 1.0 / 1.4 / 1.4 GHz with mi_thermald running to reduce heat and battery drain.",
    val performanceName: String = "Performance",
    val performanceDescription: String = "schedutil at hardware maximums, MTK QoS released, POWERHAL CPU limit evaded and charge watchdog enabled.",
    val gamingName: String = "Gaming",
    val gamingDescription: String = "Maximum CPU, GPU fixed at 1040 MHz (OPP 10), POWERHAL GPU/CPU limits evaded, 120 Hz forced and charge watchdog enabled.",
)

object DefaultProfiles {
    fun builtIns(texts: BuiltInTexts = BuiltInTexts()): List<Profile> = listOf(
        Profile(
            id = BuiltInIds.STOCK,
            name = texts.stockName,
            description = texts.stockDescription,
            isBuiltIn = true,
            cpu = CpuProfileConfig(
                governor = "sugov_ext",
                little = FreqRange.AUTO,
                medium = FreqRange.AUTO,
                big = FreqRange.AUTO,
                thermalMode = ThermalMode.RUNNING,
                releaseCpuLimits = false,
            ),
            gpu = GpuProfileConfig(mode = GpuMode.STOCK),
            chargerWatch = false,
            forceRefreshRateHz = RefreshRates.OFF,
        ),
        Profile(
            id = BuiltInIds.ECO,
            name = texts.ecoName,
            description = texts.ecoDescription,
            isBuiltIn = true,
            cpu = CpuProfileConfig(
                governor = "sugov_ext",
                little = FreqRange(minKHz = 0, maxKHz = 1_000_000),
                medium = FreqRange(minKHz = 0, maxKHz = 1_400_000),
                big = FreqRange(minKHz = 0, maxKHz = 1_400_000),
                thermalMode = ThermalMode.RUNNING,
                releaseCpuLimits = false,
            ),
            gpu = GpuProfileConfig(mode = GpuMode.STOCK),
            chargerWatch = false,
            forceRefreshRateHz = RefreshRates.OFF,
        ),
        Profile(
            id = BuiltInIds.PERFORMANCE,
            name = texts.performanceName,
            description = texts.performanceDescription,
            isBuiltIn = true,
            cpu = CpuProfileConfig(
                governor = "schedutil",
                little = FreqRange.AUTO,
                medium = FreqRange.AUTO,
                big = FreqRange.AUTO,
                thermalMode = ThermalMode.STOPPED,
                releaseCpuLimits = true,
            ),
            gpu = GpuProfileConfig(mode = GpuMode.STOCK),
            chargerWatch = true,
            forceRefreshRateHz = RefreshRates.OFF,
            bypassPowerHalCpuLimit = true,
        ),
        Profile(
            id = BuiltInIds.GAMING,
            name = texts.gamingName,
            description = texts.gamingDescription,
            isBuiltIn = true,
            cpu = CpuProfileConfig(
                governor = "schedutil",
                little = FreqRange.AUTO,
                medium = FreqRange.AUTO,
                big = FreqRange.AUTO,
                thermalMode = ThermalMode.STOPPED,
                releaseCpuLimits = true,
            ),
            gpu = GpuProfileConfig(mode = GpuMode.FIXED, oppIndex = 10, freqMhz = 1040),
            chargerWatch = true,
            forceRefreshRateHz = 120,
            bypassPowerHalGpuLimit = true,
            bypassPowerHalCpuLimit = true,
        ),
    )
}
