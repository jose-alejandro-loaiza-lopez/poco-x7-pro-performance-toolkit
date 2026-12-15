package com.josefo.rodincontrol.core.model

enum class ServiceState {
    RUNNING,
    STOPPED,
    UNKNOWN;

    companion object {
        fun parse(raw: String?): ServiceState = when (raw?.trim()?.lowercase()) {
            "running" -> RUNNING
            "stopped" -> STOPPED
            else -> UNKNOWN
        }
    }
}

data class ThermalReport(
    val gpuC: Int? = null,
    val bigC: Int? = null,
    val mediumC: Int? = null,
    val littleC: Int? = null,
    val socC: Int? = null,
    val batteryC: Int? = null,
    val coreMaxC: Int? = null,
)

data class BatteryInfo(
    val status: String = "",
    val capacityPercent: Int? = null,
    val chargerConnected: Boolean = false,
)

data class WatchdogInfo(
    val active: Boolean = false,
    val lastTriggeredAtEpochMs: Long? = null,
)

data class ThermalGuardInfo(
    val active: Boolean = false,
    val limitC: Int = 72,
    val lastTriggeredAtEpochMs: Long? = null,
)

data class RefreshRateInfo(
    val active: Boolean = false,
    val currentHz: Float? = null,
    val targetHz: Int? = null,
)

data class DeviceSnapshot(
    val timestampMs: Long = 0L,
    val rootAvailable: Boolean = false,
    val deviceCodename: String = "",
    val supportedDevice: Boolean = false,
    val miThermald: ServiceState = ServiceState.UNKNOWN,
    val cpuPolicies: List<CpuPolicyState> = emptyList(),
    val gpu: GpuState = GpuState(),
    val thermal: ThermalReport = ThermalReport(),
    val battery: BatteryInfo = BatteryInfo(),
    val watch: WatchdogInfo = WatchdogInfo(),
    val guard: ThermalGuardInfo = ThermalGuardInfo(),
    val refreshRate: RefreshRateInfo = RefreshRateInfo(),
    val powerHalCpuBypassActive: Boolean = false,
    val error: String? = null,
) {
    fun policy(cluster: CpuCluster): CpuPolicyState? =
        cpuPolicies.firstOrNull { it.policyId == cluster.policyId }

    val availableGovernors: List<String>
        get() = cpuPolicies.firstOrNull()?.availableGovernors.orEmpty()

    val availableFreqs: Map<CpuCluster, List<Int>>
        get() = CpuCluster.entries.associateWith { cluster ->
            policy(cluster)?.availableFreqsKHz.orEmpty().sorted()
        }

    companion object {
        fun rootUnavailable(error: String? = null, timestampMs: Long = System.currentTimeMillis()) =
            DeviceSnapshot(timestampMs = timestampMs, rootAvailable = false, error = error)
    }
}
