package com.josefo.rodincontrol.data.parser

import com.josefo.rodincontrol.core.model.BatteryInfo
import com.josefo.rodincontrol.core.model.CpuPolicyState
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.GpuState
import com.josefo.rodincontrol.core.model.RefreshRateInfo
import com.josefo.rodincontrol.core.model.ServiceState
import com.josefo.rodincontrol.core.model.ThermalGuardInfo
import com.josefo.rodincontrol.core.model.ThermalReport
import com.josefo.rodincontrol.core.model.WatchdogInfo

/**
 * Parses the key=value snapshot stream emitted by rodin.sh and derives CPU load
 * percentages from cumulative /proc/stat ticks between consecutive snapshots.
 */
class SnapshotParser {
    private val previousStats = mutableMapOf<Int, CpuTicks>()

    data class CpuTicks(val total: Long, val idle: Long)

    fun parse(output: String): DeviceSnapshot {
        val kv = parseKeyValues(output)
        if (kv["ok"] != "1") {
            return DeviceSnapshot(
                timestampMs = System.currentTimeMillis(),
                rootAvailable = false,
                deviceCodename = kv["device"].orEmpty(),
                error = kv["error"] ?: "snapshot_failed",
            )
        }

        val policies = listOf(0, 4, 7).map { policyId ->
            val prefix = "cpu.$policyId"
            val total = kv["$prefix.stat_total"]?.toLongOrNull() ?: 0L
            val idle = kv["$prefix.stat_idle"]?.toLongOrNull() ?: 0L
            val load = computeLoad(policyId, total, idle)
            CpuPolicyState(
                policyId = policyId,
                currentKHz = kv["$prefix.cur"]?.toIntOrNull() ?: 0,
                minKHz = kv["$prefix.min"]?.toIntOrNull() ?: 0,
                maxKHz = kv["$prefix.max"]?.toIntOrNull() ?: 0,
                hwMinKHz = kv["$prefix.hwmin"]?.toIntOrNull() ?: 0,
                hwMaxKHz = kv["$prefix.hwmax"]?.toIntOrNull() ?: 0,
                governor = kv["$prefix.gov"].orEmpty().ifBlank { "unknown" },
                availableGovernors = kv["govs"].orEmpty().split(',').filter { it.isNotBlank() },
                availableFreqsKHz = kv["$prefix.freqs"].orEmpty()
                    .split(',')
                    .mapNotNull { it.trim().toIntOrNull() }
                    .filter { it > 0 }
                    .sorted(),
                loadPercent = load,
            )
        }

        val fixParts = kv["gpu.fix"].orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }
        val fixStart = fixParts.getOrNull(0) ?: -1
        val fixEnd = fixParts.getOrNull(1) ?: -1
        val fixedOpp = fixStart.takeIf { it in 0..40 }

        val gpu = GpuState(
            present = kv["gpu.present"] == "1",
            fixedOppIndex = fixedOpp,
            fixedStart = fixStart,
            fixedEnd = fixEnd,
            realFreqKHz = kv["gpu.real"]?.toIntOrNull() ?: 0,
            devfreqCurrentKHz = kv["gpu.cur"]?.toIntOrNull() ?: 0,
            minFreqKHz = kv["gpu.min"]?.toIntOrNull() ?: 0,
            maxFreqKHz = kv["gpu.max"]?.toIntOrNull() ?: 0,
            governor = kv["gpu.gov"].orEmpty().ifBlank { "unknown" },
            utilizationPercent = kv["gpu.util"]?.toIntOrNull()?.coerceIn(0, 100) ?: 0,
            ceilingOppIndex = kv["gpu.ceiling"]?.toIntOrNull() ?: -1,
            coolingState = kv["gpu.cool"]?.toIntOrNull() ?: -1,
            gedFreqKHz = kv["gpu.ged"]?.toIntOrNull() ?: 0,
            powerHalLimitEnabled = when (kv["gpu.powerhal"]) {
                "1" -> true
                "0" -> false
                else -> null
            },
        )

        val codename = kv["device"].orEmpty()
        val supported = codename.equals("rodin", ignoreCase = true) ||
            (codename.isBlank() && gpu.present)

        return DeviceSnapshot(
            timestampMs = System.currentTimeMillis(),
            rootAvailable = true,
            deviceCodename = codename,
            supportedDevice = supported,
            miThermald = ServiceState.parse(kv["mi_thermald"]),
            cpuPolicies = policies,
            gpu = gpu,
            thermal = ThermalReport(
                gpuC = kv["temp.gpu"]?.toIntOrNull()?.takeIf { it >= 0 },
                bigC = kv["temp.big"]?.toIntOrNull()?.takeIf { it >= 0 },
                mediumC = kv["temp.medium"]?.toIntOrNull()?.takeIf { it >= 0 },
                littleC = kv["temp.little"]?.toIntOrNull()?.takeIf { it >= 0 },
                socC = kv["temp.soc"]?.toIntOrNull()?.takeIf { it >= 0 },
                batteryC = kv["temp.battery"]?.toIntOrNull()?.takeIf { it >= 0 },
                coreMaxC = kv["temp.core"]?.toIntOrNull()?.takeIf { it >= 0 },
            ),
            battery = BatteryInfo(
                status = kv["batt.status"].orEmpty().replace('_', ' '),
                capacityPercent = kv["batt.cap"]?.toIntOrNull()?.takeIf { it in 0..100 },
                chargerConnected = kv["batt.charger"] == "1",
            ),
            watch = WatchdogInfo(
                active = kv["watch.active"] == "1",
                lastTriggeredAtEpochMs = kv["watch.last"]?.toLongOrNull()?.takeIf { it > 0 }?.times(1000L),
            ),
            guard = ThermalGuardInfo(
                active = kv["guard.active"] == "1",
                limitC = kv["guard.limit"]?.toIntOrNull() ?: 72,
                lastTriggeredAtEpochMs = kv["guard.last"]?.toLongOrNull()?.takeIf { it > 0 }?.times(1000L),
            ),
            refreshRate = RefreshRateInfo(
                active = (kv["refresh.active"] ?: kv["f120.active"]) == "1",
                currentHz = (kv["refresh.hz"] ?: kv["f120.hz"])?.toFloatOrNull(),
                targetHz = kv["refresh.target"]?.toIntOrNull(),
            ),
            powerHalCpuBypassActive = kv["cpu.powerhal_bypass"] == "1",
        )
    }

    private fun computeLoad(policyId: Int, total: Long, idle: Long): Int? {
        val previous = previousStats[policyId]
        previousStats[policyId] = CpuTicks(total, idle)
        if (previous == null || total <= previous.total) return null
        val deltaTotal = total - previous.total
        val deltaIdle = (idle - previous.idle).coerceIn(0L, deltaTotal)
        return (((deltaTotal - deltaIdle) * 100L) / deltaTotal).toInt().coerceIn(0, 100)
    }

    companion object {
        fun parseKeyValues(output: String): Map<String, String> = buildMap {
            output.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                val index = line.indexOf('=')
                if (index > 0) {
                    put(line.substring(0, index), line.substring(index + 1).trim())
                }
            }
        }
    }
}
