package com.josefo.rodincontrol.core.model

data class GpuOpp(
    val index: Int,
    val freqKHz: Int,
) {
    val freqMhz: Int get() = freqKHz / 1000
}

data class GpuState(
    val present: Boolean = false,
    val fixedOppIndex: Int? = null,
    val fixedStart: Int = -1,
    val fixedEnd: Int = -1,
    val realFreqKHz: Int = 0,
    val devfreqCurrentKHz: Int = 0,
    val minFreqKHz: Int = 0,
    val maxFreqKHz: Int = 0,
    val governor: String = "",
    val utilizationPercent: Int = 0,
    val ceilingOppIndex: Int = -1,
    val coolingState: Int = 0,
    val gedFreqKHz: Int = 0,
) {
    val isFixed: Boolean get() = fixedOppIndex != null

    /** Effective clock: prefer GED/real OPP clock, fall back to devfreq. */
    val currentFreqKHz: Int get() = if (realFreqKHz > 0) realFreqKHz else devfreqCurrentKHz

    /** True when a fixed OPP is requested but the thermal HAL reports a different PPM ceiling. */
    val ceilingMismatch: Boolean
        get() = fixedOppIndex != null && ceilingOppIndex != fixedOppIndex
}
