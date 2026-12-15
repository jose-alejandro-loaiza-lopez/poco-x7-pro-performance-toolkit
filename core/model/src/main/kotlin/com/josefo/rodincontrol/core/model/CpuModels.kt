package com.josefo.rodincontrol.core.model

/**
 * CPU clusters exposed by the MT6899 cpufreq policies on POCO X7 Pro (rodin).
 */
enum class CpuCluster(val policyId: Int, val cores: String) {
    LITTLE(policyId = 0, cores = "0-3"),
    MEDIUM(policyId = 4, cores = "4-6"),
    BIG(policyId = 7, cores = "7");

    companion object {
        fun fromPolicyId(policyId: Int): CpuCluster? = entries.firstOrNull { it.policyId == policyId }
    }
}

data class CpuPolicyState(
    val policyId: Int,
    val currentKHz: Int = 0,
    val minKHz: Int = 0,
    val maxKHz: Int = 0,
    val hwMinKHz: Int = 0,
    val hwMaxKHz: Int = 0,
    val governor: String = "",
    val availableGovernors: List<String> = emptyList(),
    val availableFreqsKHz: List<Int> = emptyList(),
    val loadPercent: Int? = null,
) {
    val cluster: CpuCluster? get() = CpuCluster.fromPolicyId(policyId)

    /** Ratio between current frequency and the effective max cap, clamped to 0..1. */
    val currentFraction: Float
        get() = if (maxKHz > 0) (currentKHz.toFloat() / maxKHz.toFloat()).coerceIn(0f, 1f) else 0f
}
