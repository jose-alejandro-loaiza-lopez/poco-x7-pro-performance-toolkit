package com.josefo.rodincontrol.feature.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.josefo.rodincontrol.core.designsystem.ConfirmDialog
import com.josefo.rodincontrol.core.designsystem.FreqBar
import com.josefo.rodincontrol.core.designsystem.GradientCard
import com.josefo.rodincontrol.core.designsystem.InfoBanner
import com.josefo.rodincontrol.core.designsystem.LoadingState
import com.josefo.rodincontrol.core.designsystem.MetricTile
import com.josefo.rodincontrol.core.designsystem.OnLifecycleStart
import com.josefo.rodincontrol.core.designsystem.RodinButton
import com.josefo.rodincontrol.core.designsystem.RodinButtonStyle
import com.josefo.rodincontrol.core.designsystem.RodinPalette
import com.josefo.rodincontrol.core.designsystem.SectionHeader
import com.josefo.rodincontrol.core.designsystem.StatusPill
import com.josefo.rodincontrol.core.designsystem.userMessage
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.CpuCluster
import com.josefo.rodincontrol.core.model.CpuPolicyState
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.GpuState
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.ServiceState
import com.josefo.rodincontrol.core.model.ThermalReport
import com.josefo.rodincontrol.domain.usecase.ApplyProfileUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreAllStockUseCase
import java.text.DateFormat
import java.util.Date
import com.josefo.rodincontrol.core.designsystem.R as DsR

@Composable
fun DashboardRoute(
    observeSnapshot: ObserveSnapshotUseCase,
    observeProfiles: ObserveProfilesUseCase,
    observeSettings: ObserveSettingsUseCase,
    applyProfile: ApplyProfileUseCase,
    restoreAllStock: RestoreAllStockUseCase,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: DashboardViewModel = viewModel(
        factory = DashboardViewModel.factory(
            observeSnapshot = observeSnapshot,
            observeProfiles = observeProfiles,
            observeSettings = observeSettings,
            applyProfile = applyProfile,
            restoreAllStock = restoreAllStock,
        ),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    OnLifecycleStart(onStart = viewModel::startObserving, onStop = viewModel::stopObserving)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val message = when (event) {
                is DashboardEvent.ProfileApplied ->
                    context.getString(R.string.dashboard_profile_applied, event.profileName)
                is DashboardEvent.Error ->
                    context.getString(R.string.dashboard_error, event.error.userMessage(context))
                DashboardEvent.StockRestored ->
                    context.getString(R.string.dashboard_stock_restored)
                DashboardEvent.WatchTriggered ->
                    context.getString(R.string.dashboard_watch_triggered)
                DashboardEvent.GuardTriggered ->
                    context.getString(R.string.dashboard_guard_triggered)
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.loading -> LoadingState(text = stringResource(R.string.dashboard_loading))
            else -> {
                val snapshot = state.snapshot
                if (snapshot == null || !snapshot.rootAvailable) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                    ) {
                        DashboardHeader(rootOk = false, onOpenSettings = onOpenSettings)
                        Spacer(Modifier.height(16.dp))
                        RootRequiredCard()
                    }
                } else {
                    DashboardContent(
                        snapshot = snapshot,
                        state = state,
                        onProfileClick = viewModel::onProfileClick,
                        onRestoreStockClick = viewModel::onRestoreStockClick,
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(12.dp),
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = RodinPalette.SurfaceHighest,
                contentColor = RodinPalette.OnSurface,
                shape = RoundedCornerShape(16.dp),
            )
        }
    }

    state.pendingRiskProfile?.let { profile ->
        ConfirmDialog(
            title = stringResource(R.string.dashboard_confirm_title),
            message = stringResource(R.string.dashboard_confirm_message, profile.name),
            confirmText = stringResource(DsR.string.action_apply),
            dismissText = stringResource(DsR.string.action_cancel),
            onConfirm = viewModel::confirmRiskApply,
            onDismiss = viewModel::dismissRiskDialog,
            destructive = true,
        )
    }
    if (state.confirmRestoreStock) {
        ConfirmDialog(
            title = stringResource(R.string.dashboard_restore_title),
            message = stringResource(R.string.dashboard_restore_message),
            confirmText = stringResource(R.string.dashboard_restore_confirm),
            dismissText = stringResource(DsR.string.action_cancel),
            onConfirm = viewModel::confirmRestoreStock,
            onDismiss = viewModel::dismissRestoreDialog,
        )
    }
}

@Composable
private fun DashboardContent(
    snapshot: DeviceSnapshot,
    state: DashboardUiState,
    onProfileClick: (Profile) -> Unit,
    onRestoreStockClick: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            DashboardHeader(rootOk = true, onOpenSettings = onOpenSettings)
        }
        if (!snapshot.supportedDevice) {
            item {
                InfoBanner(
                    text = stringResource(
                        R.string.dashboard_unsupported_message,
                        snapshot.deviceCodename.ifBlank { "?" },
                    ),
                    color = RodinPalette.Warning,
                    icon = Icons.Rounded.Warning,
                )
            }
        }
        item {
            ActiveProfileCard(
                state = state,
                onProfileClick = onProfileClick,
                onRestoreStockClick = onRestoreStockClick,
            )
        }
        val coreTemp = snapshot.thermal.coreMaxC
        val limit = state.settings.thermalGuardLimitC
        if (state.settings.thermalGuardEnabled && coreTemp != null && coreTemp >= limit - 5) {
            item {
                InfoBanner(
                    text = stringResource(R.string.dashboard_guard_banner, coreTemp, limit),
                    color = if (coreTemp >= limit) RodinPalette.Error else RodinPalette.Warning,
                    icon = Icons.Rounded.Warning,
                )
            }
        }
        item { CpuCard(snapshot.cpuPolicies) }
        item { GpuCard(snapshot.gpu) }
        item { TemperatureSection(snapshot.thermal, limit) }
        item { SystemCard(snapshot, state.settings) }
        item {
            Text(
                text = stringResource(R.string.dashboard_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun DashboardHeader(rootOk: Boolean, onOpenSettings: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.dashboard_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.dashboard_device_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = RodinPalette.OnSurfaceMuted,
                )
                Spacer(Modifier.width(8.dp))
                StatusPill(
                    text = stringResource(
                        if (rootOk) R.string.dashboard_root_ok else R.string.dashboard_root_missing,
                    ),
                    color = if (rootOk) RodinPalette.Success else RodinPalette.Error,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.dashboard_runtime_info),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        }
        IconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = stringResource(R.string.dashboard_open_settings),
                tint = RodinPalette.OnSurface,
            )
        }
    }
}

@Composable
private fun RootRequiredCard() {
    GradientCard(accent = RodinPalette.Error) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = RodinPalette.Error,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.dashboard_root_title),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.dashboard_root_message),
            style = MaterialTheme.typography.bodyMedium,
            color = RodinPalette.OnSurfaceMuted,
        )
    }
}

@Composable
private fun ActiveProfileCard(
    state: DashboardUiState,
    onProfileClick: (Profile) -> Unit,
    onRestoreStockClick: () -> Unit,
) {
    GradientCard(accent = RodinPalette.Primary) {
        Text(
            text = stringResource(R.string.dashboard_active_profile),
            style = MaterialTheme.typography.labelMedium,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(4.dp))
        val activeName = state.activeProfile?.name
            ?: state.settings.lastAppliedProfileId
            ?: if (state.settings.lastAppliedAtEpochMs != null) {
                stringResource(R.string.dashboard_profile_manual)
            } else {
                stringResource(R.string.dashboard_profile_none)
            }
        Text(
            text = activeName,
            style = MaterialTheme.typography.titleLarge,
            color = RodinPalette.OnSurface,
        )
        if (state.profiles.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.dashboard_profiles_label),
                style = MaterialTheme.typography.labelMedium,
                color = RodinPalette.OnSurfaceMuted,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Stock is already represented by the Restore stock button below.
                state.profiles.filter { it.id != BuiltInIds.STOCK }.forEach { profile ->
                    ProfileChip(
                        profile = profile,
                        active = state.settings.lastAppliedProfileId == profile.id,
                        loading = state.applyingProfileId == profile.id,
                        enabled = state.applyingProfileId == null && !state.restoringStock,
                        onClick = { onProfileClick(profile) },
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        RodinButton(
            text = stringResource(R.string.dashboard_restore_stock),
            onClick = onRestoreStockClick,
            modifier = Modifier.fillMaxWidth(),
            enabled = state.applyingProfileId == null,
            loading = state.restoringStock,
            icon = Icons.Rounded.Restore,
            style = RodinButtonStyle.SECONDARY,
        )
    }
}

@Composable
private fun ProfileChip(
    profile: Profile,
    active: Boolean,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    val borderColor = when {
        active -> RodinPalette.Primary.copy(alpha = 0.8f)
        profile.isHighRisk -> RodinPalette.Warning.copy(alpha = 0.5f)
        else -> RodinPalette.Outline
    }
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (active) RodinPalette.Primary.copy(alpha = 0.18f) else RodinPalette.SurfaceHigh)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = RodinPalette.Primary,
            )
        } else {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            active -> RodinPalette.Primary
                            profile.isHighRisk -> RodinPalette.Warning
                            else -> RodinPalette.OnSurfaceMuted
                        },
                    ),
            )
        }
        Spacer(Modifier.width(7.dp))
        Text(
            text = profile.name,
            style = MaterialTheme.typography.labelLarge,
            color = if (active) RodinPalette.Primary else RodinPalette.OnSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun CpuCard(policies: List<CpuPolicyState>) {
    GradientCard(accent = RodinPalette.Primary) {
        SectionHeader(stringResource(R.string.dashboard_cpu_title))
        Spacer(Modifier.height(12.dp))
        policies.sortedBy { it.policyId }.forEachIndexed { index, policy ->
            if (index > 0) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.5f))
                Spacer(Modifier.height(14.dp))
            }
            val color = RodinPalette.clusterColor(policy.policyId)
            val cluster = policy.cluster
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = clusterName(cluster),
                        style = MaterialTheme.typography.titleSmall,
                        color = RodinPalette.OnSurface,
                    )
                    Text(
                        text = clusterCores(cluster),
                        style = MaterialTheme.typography.bodySmall,
                        color = RodinPalette.OnSurfaceMuted,
                    )
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = (policy.currentKHz / 1000).toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = color,
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "MHz",
                        style = MaterialTheme.typography.labelSmall,
                        color = color.copy(alpha = 0.8f),
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            FreqBar(progress = policy.currentFraction, color = color)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.dashboard_gov, policy.governor),
                    style = MaterialTheme.typography.bodySmall,
                    color = RodinPalette.OnSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                val load = policy.loadPercent?.let {
                    stringResource(R.string.dashboard_load, it)
                } ?: stringResource(R.string.dashboard_load_unknown)
                Text(
                    text = "${stringResource(R.string.dashboard_cap, policy.maxKHz / 1000)} · $load",
                    style = MaterialTheme.typography.bodySmall,
                    color = RodinPalette.OnSurfaceMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun clusterName(cluster: CpuCluster?): String = when (cluster) {
    CpuCluster.LITTLE -> stringResource(R.string.cluster_little)
    CpuCluster.MEDIUM -> stringResource(R.string.cluster_medium)
    CpuCluster.BIG -> stringResource(R.string.cluster_big)
    null -> "CPU"
}

@Composable
private fun clusterCores(cluster: CpuCluster?): String = when (cluster) {
    CpuCluster.LITTLE -> stringResource(R.string.cluster_cores_little)
    CpuCluster.MEDIUM -> stringResource(R.string.cluster_cores_medium)
    CpuCluster.BIG -> stringResource(R.string.cluster_cores_big)
    null -> ""
}

@Composable
private fun GpuCard(gpu: GpuState) {
    GradientCard(accent = RodinPalette.Gpu) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.dashboard_gpu_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            StatusPill(
                text = gpu.fixedOppIndex?.let { stringResource(R.string.dashboard_gpu_fixed, it) }
                    ?: stringResource(R.string.dashboard_gpu_stock),
                color = if (gpu.isFixed) RodinPalette.Gpu else RodinPalette.OnSurfaceMuted,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (!gpu.present) {
            Text(
                text = stringResource(R.string.dashboard_gpu_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = RodinPalette.OnSurfaceMuted,
            )
            return@GradientCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricTile(
                label = stringResource(R.string.dashboard_gpu_freq),
                value = (gpu.currentFreqKHz / 1000).toString(),
                unit = "MHz",
                color = RodinPalette.Gpu,
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = stringResource(R.string.dashboard_gpu_util),
                value = gpu.utilizationPercent.toString(),
                unit = "%",
                color = if (gpu.utilizationPercent >= 85) RodinPalette.Secondary else RodinPalette.Primary,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        FreqBar(progress = gpu.utilizationPercent / 100f, color = RodinPalette.Gpu)
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.dashboard_gpu_ceiling, gpu.ceilingOppIndex),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (gpu.governor.equals("dummy", ignoreCase = true)) {
                    stringResource(R.string.dashboard_gpu_devfreq_dummy)
                } else {
                    stringResource(R.string.dashboard_gpu_devfreq, gpu.governor)
                },
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
            Text(
                text = stringResource(R.string.dashboard_gpu_cooling, gpu.coolingState),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        }
        if (gpu.ceilingMismatch) {
            Spacer(Modifier.height(10.dp))
            InfoBanner(
                text = stringResource(R.string.dashboard_gpu_ceiling_mismatch),
                color = RodinPalette.Error,
                icon = Icons.Rounded.Warning,
            )
        }
    }
}

@Composable
private fun TemperatureSection(thermal: ThermalReport, limitC: Int) {
    Column {
        SectionHeader(stringResource(R.string.dashboard_temps_title))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TempTile(stringResource(R.string.temp_gpu), thermal.gpuC, limitC, Modifier.weight(1f))
            TempTile(stringResource(R.string.temp_big), thermal.bigC, limitC, Modifier.weight(1f))
            TempTile(stringResource(R.string.temp_soc), thermal.socC, limitC, Modifier.weight(1f))
            TempTile(stringResource(R.string.temp_battery), thermal.batteryC, limitC, Modifier.weight(1f))
        }
    }
}

@Composable
private fun TempTile(label: String, value: Int?, limitC: Int, modifier: Modifier = Modifier) {
    val color = RodinPalette.temperatureColor(value, limitC)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = RodinPalette.SurfaceHigh.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = RodinPalette.OnSurfaceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value?.toString() ?: "—",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    text = "°C",
                    style = MaterialTheme.typography.labelSmall,
                    color = color.copy(alpha = 0.8f),
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun SystemCard(snapshot: DeviceSnapshot, settings: AppSettings) {
    GradientCard(accent = RodinPalette.Tertiary) {
        SectionHeader(stringResource(R.string.dashboard_system_title))
        Spacer(Modifier.height(10.dp))

        val thermaldColor = when (snapshot.miThermald) {
            ServiceState.RUNNING -> RodinPalette.Success
            ServiceState.STOPPED -> RodinPalette.Warning
            ServiceState.UNKNOWN -> RodinPalette.OnSurfaceMuted
        }
        val thermaldText = when (snapshot.miThermald) {
            ServiceState.RUNNING -> stringResource(R.string.state_running)
            ServiceState.STOPPED -> stringResource(R.string.state_stopped)
            ServiceState.UNKNOWN -> stringResource(R.string.state_unknown)
        }
        StatusRow(stringResource(R.string.system_mithermald)) {
            StatusPill(text = thermaldText, color = thermaldColor)
        }
        SystemDivider()

        val batteryStatus = when (snapshot.battery.status.trim().lowercase()) {
            "charging" -> stringResource(R.string.dashboard_batt_charging)
            "discharging" -> stringResource(R.string.dashboard_batt_discharging)
            "full" -> stringResource(R.string.dashboard_batt_full)
            "not charging" -> stringResource(R.string.dashboard_batt_not_charging)
            else -> snapshot.battery.status.ifBlank { "—" }
        }
        val batteryText = buildString {
            snapshot.battery.capacityPercent?.let { append("$it% · ") }
            append(batteryStatus)
        }
        StatusRow(stringResource(R.string.system_battery)) {
            Text(
                text = batteryText,
                style = MaterialTheme.typography.bodyMedium,
                color = RodinPalette.OnSurface,
                maxLines = 1,
            )
        }
        SystemDivider()

        StatusRow(stringResource(R.string.system_charger)) {
            StatusPill(
                text = stringResource(
                    if (snapshot.battery.chargerConnected) R.string.charger_connected
                    else R.string.charger_disconnected,
                ),
                color = if (snapshot.battery.chargerConnected) RodinPalette.Success
                else RodinPalette.OnSurfaceMuted,
            )
        }
        SystemDivider()

        StatusRow(stringResource(R.string.system_watch)) {
            StatusPill(
                text = stringResource(
                    if (snapshot.watch.active) R.string.watch_active else R.string.watch_inactive,
                ),
                color = if (snapshot.watch.active) RodinPalette.Secondary else RodinPalette.OnSurfaceMuted,
            )
        }
        snapshot.watch.lastTriggeredAtEpochMs?.let { timestamp ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.dashboard_watch_ever_triggered, formatDateTime(timestamp)),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        }
        if (snapshot.watch.active && snapshot.battery.chargerConnected) {
            Spacer(Modifier.height(10.dp))
            InfoBanner(
                text = stringResource(R.string.dashboard_watch_hint),
                color = RodinPalette.Secondary,
                icon = Icons.Rounded.Warning,
            )
        }
        SystemDivider()

        StatusRow(stringResource(R.string.system_guard)) {
            StatusPill(
                text = if (snapshot.guard.active) {
                    stringResource(R.string.guard_active, snapshot.guard.limitC)
                } else {
                    stringResource(R.string.guard_inactive)
                },
                color = if (snapshot.guard.active) RodinPalette.Tertiary else RodinPalette.OnSurfaceMuted,
            )
        }
        snapshot.guard.lastTriggeredAtEpochMs?.let { timestamp ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.dashboard_guard_ever_triggered, formatDateTime(timestamp)),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        }
        SystemDivider()

        StatusRow(stringResource(R.string.system_refresh)) {
            val refresh = snapshot.refreshRate
            StatusPill(
                text = if (refresh.active) {
                    val target = refresh.targetHz ?: refresh.currentHz?.toInt()
                    stringResource(
                        R.string.refresh_active,
                        target?.toString() ?: refresh.currentHz?.let { formatHz(it) } ?: "—",
                    )
                } else {
                    stringResource(R.string.refresh_inactive)
                },
                color = if (refresh.active) RodinPalette.Primary else RodinPalette.OnSurfaceMuted,
            )
        }
        SystemDivider()
        val powerHalEnabled = snapshot.gpu.powerHalLimitEnabled
        StatusRow(stringResource(R.string.dashboard_powerhal_label)) {
            StatusPill(
                text = when (powerHalEnabled) {
                    false -> stringResource(R.string.dashboard_powerhal_bypassed)
                    true -> stringResource(R.string.dashboard_powerhal_enabled)
                    null -> stringResource(R.string.dashboard_powerhal_unknown)
                },
                color = if (powerHalEnabled == false) RodinPalette.Warning else RodinPalette.OnSurfaceMuted,
            )
        }
        SystemDivider()
        val powerHalCpuBypassed = snapshot.powerHalCpuBypassActive
        StatusRow(stringResource(R.string.dashboard_powerhal_cpu_label)) {
            StatusPill(
                text = stringResource(
                    if (powerHalCpuBypassed) R.string.dashboard_powerhal_bypassed
                    else R.string.dashboard_powerhal_enabled,
                ),
                color = if (powerHalCpuBypassed) RodinPalette.Warning else RodinPalette.OnSurfaceMuted,
            )
        }
    }
}

@Composable
private fun StatusRow(label: String, value: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.width(10.dp))
        value()
    }
}

@Composable
private fun SystemDivider() {
    HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.45f))
}

private fun formatDateTime(epochMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(epochMs))

private fun formatHz(hz: Float): String =
    if (hz % 1f == 0f) hz.toInt().toString() else String.format("%.1f", hz)
