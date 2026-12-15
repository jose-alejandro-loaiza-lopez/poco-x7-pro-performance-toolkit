package com.josefo.rodincontrol.core.model

data class AppSettings(
    val thermalGuardEnabled: Boolean = true,
    val thermalGuardLimitC: Int = DEFAULT_GUARD_LIMIT_C,
    val confirmHighRisk: Boolean = true,
    val telemetryIntervalMs: Long = DEFAULT_TELEMETRY_INTERVAL_MS,
    val lastAppliedProfileId: String? = null,
    val lastAppliedAtEpochMs: Long? = null,
    /** Kernel boot id when lastAppliedProfileId was recorded (to detect reboots). */
    val lastBootId: String? = null,
) {
    companion object {
        const val DEFAULT_GUARD_LIMIT_C = 72
        const val MIN_GUARD_LIMIT_C = 55
        const val MAX_GUARD_LIMIT_C = 90
        const val DEFAULT_TELEMETRY_INTERVAL_MS = 1000L
        val TELEMETRY_INTERVAL_OPTIONS = listOf(1000L, 2000L, 3000L)
    }
}
