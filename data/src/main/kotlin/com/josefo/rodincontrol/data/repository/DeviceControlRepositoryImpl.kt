package com.josefo.rodincontrol.data.repository

import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.common.DispatcherProvider
import com.josefo.rodincontrol.core.model.CpuManualConfig
import com.josefo.rodincontrol.core.model.CpuProfileConfig
import com.josefo.rodincontrol.core.model.GpuMode
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.ThermalMode
import com.josefo.rodincontrol.data.root.RootShell
import com.josefo.rodincontrol.domain.repository.DeviceControlRepository
import kotlinx.coroutines.withContext

class DeviceControlRepositoryImpl(
    private val rootShell: RootShell,
    private val dispatchers: DispatcherProvider,
) : DeviceControlRepository {

    override suspend fun applyProfile(
        profile: Profile,
        guardEnabled: Boolean,
        guardLimitC: Int,
        preferredRefreshRateHz: Int,
    ): AppResult<Unit> {
        val cpu = profile.cpu
        val gpuMode = if (profile.gpu.mode == GpuMode.FIXED) "opp" else "stock"
        val oppIndex = profile.gpu.oppIndex ?: -1
        return run(
            "profile-apply",
            cpu.governor,
            cpu.little.minKHz.toString(),
            cpu.little.maxKHz.toString(),
            cpu.medium.minKHz.toString(),
            cpu.medium.maxKHz.toString(),
            cpu.big.minKHz.toString(),
            cpu.big.maxKHz.toString(),
            gpuMode,
            oppIndex.toString(),
            thermalArg(cpu.thermalMode),
            flag(cpu.releaseCpuLimits),
            flag(profile.chargerWatch),
            profile.forceRefreshRateHz.toString(),
            flag(guardEnabled),
            guardLimitC.coerceIn(55, 90).toString(),
            flag(profile.bypassPowerHalGpuLimit),
            flag(profile.bypassPowerHalCpuLimit),
            preferredRefreshRateHz.toString(),
        )
    }

    override suspend fun applyCpuManual(
        config: CpuManualConfig,
        guardEnabled: Boolean,
        guardLimitC: Int,
        preferredRefreshRateHz: Int,
    ): AppResult<Unit> = run(
        "cpu-manual",
        config.governor,
        config.little.minKHz.toString(),
        config.little.maxKHz.toString(),
        config.medium.minKHz.toString(),
        config.medium.maxKHz.toString(),
        config.big.minKHz.toString(),
        config.big.maxKHz.toString(),
        thermalArg(config.thermalMode),
        flag(config.releaseCpuLimits),
        flag(config.chargerWatch),
        flag(guardEnabled),
        guardLimitC.coerceIn(55, 90).toString(),
        flag(config.bypassPowerHalCpuLimit),
        preferredRefreshRateHz.toString(),
    )

    override suspend fun setGpuOpp(
        oppIndex: Int,
        guardEnabled: Boolean,
        guardLimitC: Int,
    ): AppResult<Unit> = run(
        "gpu-opp",
        oppIndex.toString(),
        flag(guardEnabled),
        guardLimitC.coerceIn(55, 90).toString(),
    )

    override suspend fun restoreGpuStock(): AppResult<Unit> = run("gpu-stock")

    override suspend fun restoreAllStock(): AppResult<Unit> = run("restore-all")

    override suspend fun setRefreshRate(hz: Int?): AppResult<Unit> =
        run("refresh-rate", hz?.toString() ?: "off")

    override suspend fun setThermalGuard(enabled: Boolean, limitC: Int): AppResult<Unit> = run(
        "guard-set",
        if (enabled) "on" else "off",
        limitC.coerceIn(55, 90).toString(),
    )

    override suspend fun setPowerHalBypass(enabled: Boolean): AppResult<Unit> =
        run("powerhal-bypass", if (enabled) "1" else "0")

    override suspend fun setPowerHalCpuBypass(enabled: Boolean): AppResult<Unit> =
        run("powerhal-cpu-bypass", if (enabled) "1" else "0")

    override suspend fun stopChargeWatch(): AppResult<Unit> = run("watch-stop")

    override suspend fun ignoreBatteryOptimization(packageName: String): AppResult<Unit> =
        run("battery-optimization-ignore", packageName)

    override suspend fun setHyperosGameTweak(enabled: Boolean): AppResult<Unit> =
        run("hyperos-game-tweak", if (enabled) "1" else "0")

    private suspend fun run(vararg args: String): AppResult<Unit> = withContext(dispatchers.io) {
        when (val result = rootShell.exec(*args)) {
            is AppResult.Failure -> result
            is AppResult.Success -> {
                val errorLine = result.data.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("error=") }
                if (errorLine != null) {
                    val detail = errorLine.removePrefix("error=")
                    AppResult.Failure(
                        com.josefo.rodincontrol.core.common.AppError(
                            code = when (detail) {
                                "invalid_governor" -> com.josefo.rodincontrol.core.common.ErrorCode.INVALID_GOVERNOR
                                "invalid_opp_index", "gpu_table_missing", "gpu_not_writable" ->
                                    com.josefo.rodincontrol.core.common.ErrorCode.INVALID_OPP
                                "powerhal_unavailable", "powerhal_cpu_unavailable" ->
                                    com.josefo.rodincontrol.core.common.ErrorCode.DEVICE_UNSUPPORTED
                                else -> com.josefo.rodincontrol.core.common.ErrorCode.COMMAND_FAILED
                            },
                            detail = detail,
                        ),
                    )
                } else {
                    AppResult.Success(Unit)
                }
            }
        }
    }

    private fun thermalArg(mode: ThermalMode): String =
        if (mode == ThermalMode.STOPPED) "stopped" else "running"

    private fun flag(value: Boolean): String = if (value) "1" else "0"
}
