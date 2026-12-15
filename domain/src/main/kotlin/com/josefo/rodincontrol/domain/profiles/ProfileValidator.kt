package com.josefo.rodincontrol.domain.profiles

import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.FreqRange
import com.josefo.rodincontrol.core.model.GpuMode
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.core.model.ThermalMode

enum class ProfileIssue {
    EMPTY_NAME,
    EMPTY_GOVERNOR,
    INVALID_RANGE,
    INVALID_REFRESH_RATE,
    MISSING_GPU_OPP,
    OPP_OUT_OF_RANGE,
    GPU_FIXED_REQUIRES_THERMAL_STOPPED,
}

/**
 * Pure validation rules shared by the editor and by JSON import.
 */
object ProfileValidator {
    fun validate(profile: Profile): List<ProfileIssue> = buildList {
        if (profile.name.isBlank()) add(ProfileIssue.EMPTY_NAME)
        if (profile.cpu.governor.isBlank()) add(ProfileIssue.EMPTY_GOVERNOR)
        listOf(profile.cpu.little, profile.cpu.medium, profile.cpu.big).forEach { range ->
            if (!isRangeValid(range)) add(ProfileIssue.INVALID_RANGE)
        }
        if (!RefreshRates.isValid(profile.forceRefreshRateHz)) {
            add(ProfileIssue.INVALID_REFRESH_RATE)
        }
        if (profile.gpu.mode == GpuMode.FIXED) {
            val opp = profile.gpu.oppIndex
            if (opp == null) {
                add(ProfileIssue.MISSING_GPU_OPP)
            } else if (opp !in 0..BuiltInIds.MAX_OPP_INDEX) {
                add(ProfileIssue.OPP_OUT_OF_RANGE)
            }
            if (profile.cpu.thermalMode != ThermalMode.STOPPED) {
                add(ProfileIssue.GPU_FIXED_REQUIRES_THERMAL_STOPPED)
            }
        }
    }.distinct()

    fun isValid(profile: Profile): Boolean = validate(profile).isEmpty()

    /**
     * Applies safety invariants that must always hold for a profile that will be
     * written to the kernel: GPU fixed OPPs require mi_thermald stopped, and stock
     * GPU profiles never carry stale OPP data.
     */
    fun normalize(profile: Profile): Profile {
        val gpu = when (profile.gpu.mode) {
            GpuMode.FIXED -> profile.gpu
            GpuMode.STOCK -> profile.gpu.copy(oppIndex = null, freqMhz = null)
        }
        val cpu = if (gpu.mode == GpuMode.FIXED) {
            profile.cpu.copy(thermalMode = ThermalMode.STOPPED)
        } else {
            profile.cpu
        }
        return profile.copy(cpu = cpu, gpu = gpu)
    }

    private fun isRangeValid(range: FreqRange): Boolean {
        if (range.minKHz < 0 || range.maxKHz < 0) return false
        if (range.maxKHz > 0 && range.minKHz > range.maxKHz) return false
        return true
    }
}
