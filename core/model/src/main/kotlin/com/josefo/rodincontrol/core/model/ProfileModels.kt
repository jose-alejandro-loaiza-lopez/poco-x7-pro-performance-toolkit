package com.josefo.rodincontrol.core.model

/**
 * Frequency range in kHz. A value of 0 means "automatic" (hardware min / hardware max).
 * Built-in profiles use 0 so they adapt to the real limits exposed by the kernel.
 */
data class FreqRange(
    val minKHz: Int = 0,
    val maxKHz: Int = 0,
) {
    val isAuto: Boolean get() = minKHz == 0 && maxKHz == 0

    companion object {
        val AUTO = FreqRange(0, 0)
    }
}

enum class ThermalMode {
    /** mi_thermald keeps running (factory thermal behaviour, GPU limited to 754 MHz). */
    RUNNING,

    /** mi_thermald is stopped so fixed GPU OPPs and CPU caps are not overwritten. */
    STOPPED,
}

enum class GpuMode { STOCK, FIXED }

data class CpuProfileConfig(
    val governor: String,
    val little: FreqRange = FreqRange.AUTO,
    val medium: FreqRange = FreqRange.AUTO,
    val big: FreqRange = FreqRange.AUTO,
    val thermalMode: ThermalMode = ThermalMode.RUNNING,
    val releaseCpuLimits: Boolean = false,
)

data class GpuProfileConfig(
    val mode: GpuMode = GpuMode.STOCK,
    val oppIndex: Int? = null,
    val freqMhz: Int? = null,
)

data class Profile(
    val id: String,
    val name: String,
    val description: String = "",
    val isBuiltIn: Boolean = false,
    val cpu: CpuProfileConfig,
    val gpu: GpuProfileConfig = GpuProfileConfig(),
    val chargerWatch: Boolean = false,
    val force120: Boolean = false,
    /**
     * Disables the MediaTek POWERHAL GPU ceiling (limiter id 12) for every app/game
     * via `switch 12 0 1` on /proc/gpufreqv2/limit_table. Kernel/HAL thermal
     * limiters remain active. Restored automatically by stock profiles/restore.
     */
    val bypassPowerHalGpuLimit: Boolean = false,
) {
    val isHighRisk: Boolean
        get() = gpu.mode == GpuMode.FIXED || cpu.thermalMode == ThermalMode.STOPPED
}

data class CpuManualConfig(
    val governor: String,
    val little: FreqRange,
    val medium: FreqRange,
    val big: FreqRange,
    val thermalMode: ThermalMode,
    val releaseCpuLimits: Boolean,
    val chargerWatch: Boolean,
)
