package com.josefo.rodincontrol.core.model

data class AppSettings(
    val thermalGuardEnabled: Boolean = true,
    val thermalGuardLimitC: Int = DEFAULT_GUARD_LIMIT_C,
    val confirmHighRisk: Boolean = true,
    val telemetryIntervalMs: Long = DEFAULT_TELEMETRY_INTERVAL_MS,
    val lastAppliedProfileId: String? = null,
    val lastAppliedAtEpochMs: Long? = null,
    /** Last charge-watchdog trigger already reconciled into the active profile. */
    val lastWatchTriggeredAtEpochMs: Long? = null,
    /** Kernel boot id when lastAppliedProfileId was recorded (to detect reboots). */
    val lastBootId: String? = null,
    /** User's default panel rate configured in Settings; profiles with Auto restore it. */
    val preferredRefreshRateHz: Int = RefreshRates.OFF,
    /** App language: "system", "en" or "es". */
    val language: String = LANGUAGE_SYSTEM,
    /** True after the first-run welcome and disclaimer have been accepted. */
    val onboardingCompleted: Boolean = false,
) {
    companion object {
        const val DEFAULT_GUARD_LIMIT_C = 72
        const val MIN_GUARD_LIMIT_C = 55
        const val MAX_GUARD_LIMIT_C = 90
        const val DEFAULT_TELEMETRY_INTERVAL_MS = 1000L
        val TELEMETRY_INTERVAL_OPTIONS = listOf(1000L, 2000L, 3000L)
        const val LANGUAGE_SYSTEM = "system"
        const val LANGUAGE_ENGLISH = "en"
        const val LANGUAGE_SPANISH = "es"
        val LANGUAGE_OPTIONS = listOf(LANGUAGE_SYSTEM, LANGUAGE_ENGLISH, LANGUAGE_SPANISH)
        const val PREFS_NAME = "rodin_control_prefs"
        const val KEY_LANGUAGE = "language"
    }
}
