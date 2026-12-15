package com.josefo.rodincontrol.feature.cpu

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import com.josefo.rodincontrol.core.designsystem.GradientCard
import com.josefo.rodincontrol.core.designsystem.InfoBanner
import com.josefo.rodincontrol.core.designsystem.LoadingState
import com.josefo.rodincontrol.core.designsystem.OnLifecycleStart
import com.josefo.rodincontrol.core.designsystem.PillSelector
import com.josefo.rodincontrol.core.designsystem.RodinButton
import com.josefo.rodincontrol.core.designsystem.RodinButtonStyle
import com.josefo.rodincontrol.core.designsystem.RodinPalette
import com.josefo.rodincontrol.core.designsystem.SectionHeader
import com.josefo.rodincontrol.core.designsystem.userMessage
import com.josefo.rodincontrol.core.model.CpuCluster
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.FreqRange
import com.josefo.rodincontrol.core.model.ThermalMode
import com.josefo.rodincontrol.domain.usecase.ApplyCpuManualUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreAllStockUseCase
import kotlin.math.abs
import kotlin.math.roundToInt
import com.josefo.rodincontrol.core.designsystem.R as DsR

@Composable
fun CpuRoute(
    observeSnapshot: ObserveSnapshotUseCase,
    observeSettings: ObserveSettingsUseCase,
    applyCpuManual: ApplyCpuManualUseCase,
    restoreAllStock: RestoreAllStockUseCase,
    modifier: Modifier = Modifier,
) {
    val viewModel: CpuViewModel = viewModel(
        factory = CpuViewModel.factory(
            observeSnapshot = observeSnapshot,
            observeSettings = observeSettings,
            applyCpuManual = applyCpuManual,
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
                CpuEvent.Applied -> context.getString(R.string.cpu_applied)
                CpuEvent.StockRestored -> context.getString(R.string.cpu_stock_restored)
                is CpuEvent.Error -> context.getString(R.string.cpu_error, event.error.userMessage(context))
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    val snapshot = state.snapshot
    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.loading -> LoadingState(text = stringResource(R.string.cpu_loading))
            snapshot == null || !snapshot.rootAvailable -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                CpuHeader()
                Spacer(Modifier.height(16.dp))
                InfoBanner(
                    text = stringResource(R.string.cpu_no_root),
                    color = RodinPalette.Error,
                    icon = Icons.Rounded.Warning,
                )
            }
            else -> CpuContent(
                state = state,
                snapshot = snapshot,
                onGovernorChange = viewModel::setGovernor,
                onRangeChange = viewModel::setRange,
                onThermalModeChange = viewModel::setThermalMode,
                onReleaseQosChange = viewModel::setReleaseCpuLimits,
                onWatchChange = viewModel::setChargerWatch,
                onPowerHalCpuBypassChange = viewModel::setBypassPowerHalCpuLimit,
                onApply = viewModel::onApplyClick,
                onRestore = viewModel::onRestoreStockClick,
            )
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

    if (state.pendingRiskConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.cpu_risk_title),
            message = stringResource(R.string.cpu_risk_message),
            confirmText = stringResource(DsR.string.action_apply),
            dismissText = stringResource(DsR.string.action_cancel),
            onConfirm = viewModel::confirmRiskApply,
            onDismiss = viewModel::dismissRiskDialog,
            destructive = true,
        )
    }
}

@Composable
private fun CpuHeader() {
    Column {
        Text(
            text = stringResource(R.string.cpu_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.cpu_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
    }
}

@Composable
private fun CpuContent(
    state: CpuUiState,
    snapshot: DeviceSnapshot,
    onGovernorChange: (String) -> Unit,
    onRangeChange: (CpuCluster, FreqRange) -> Unit,
    onThermalModeChange: (ThermalMode) -> Unit,
    onReleaseQosChange: (Boolean) -> Unit,
    onWatchChange: (Boolean) -> Unit,
    onPowerHalCpuBypassChange: (Boolean) -> Unit,
    onApply: () -> Unit,
    onRestore: () -> Unit,
) {
    val busy = state.applying || state.restoringStock
    val editor = state.editor
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { CpuHeader() }
        if (!snapshot.supportedDevice) {
            item {
                InfoBanner(
                    text = stringResource(
                        DsR.string.error_device_unsupported,
                    ),
                    color = RodinPalette.Warning,
                    icon = Icons.Rounded.Warning,
                )
            }
        }
        item { CurrentStateCard(snapshot) }
        item {
            GovernorCard(
                governors = snapshot.availableGovernors,
                selected = editor.governor,
                enabled = !busy,
                onSelect = onGovernorChange,
            )
        }
        item {
            ClustersCard(
                snapshot = snapshot,
                editor = editor,
                enabled = !busy && state.initialized,
                onRangeChange = onRangeChange,
            )
        }
        item {
            OptionsCard(
                editor = editor,
                enabled = !busy,
                onThermalModeChange = onThermalModeChange,
                onReleaseQosChange = onReleaseQosChange,
                onWatchChange = onWatchChange,
                onPowerHalCpuBypassChange = onPowerHalCpuBypassChange,
            )
        }
        item {
            Column {
                RodinButton(
                    text = stringResource(R.string.cpu_apply),
                    onClick = onApply,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && state.initialized && editor.governor.isNotBlank(),
                    loading = state.applying,
                )
                Spacer(Modifier.height(10.dp))
                RodinButton(
                    text = stringResource(R.string.cpu_restore_stock),
                    onClick = onRestore,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    loading = state.restoringStock,
                    icon = Icons.Rounded.Restore,
                    style = RodinButtonStyle.SECONDARY,
                )
            }
        }
    }
}

@Composable
private fun CurrentStateCard(snapshot: DeviceSnapshot) {
    GradientCard(accent = RodinPalette.Primary) {
        SectionHeader(stringResource(R.string.cpu_current_title))
        Spacer(Modifier.height(10.dp))
        snapshot.cpuPolicies.sortedBy { it.policyId }.forEachIndexed { index, policy ->
            if (index > 0) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.45f))
                Spacer(Modifier.height(8.dp))
            }
            val color = RodinPalette.clusterColor(policy.policyId)
            val cluster = policy.cluster
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(color),
                )
                Spacer(Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = clusterTitle(cluster),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = policy.governor,
                        style = MaterialTheme.typography.bodySmall,
                        color = RodinPalette.OnSurfaceMuted,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(
                            R.string.cpu_current_line,
                            policy.currentKHz / 1000,
                            policy.maxKHz / 1000,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = color,
                    )
                    policy.loadPercent?.let { load ->
                        Text(
                            text = "${load}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = RodinPalette.OnSurfaceMuted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GovernorCard(
    governors: List<String>,
    selected: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    GradientCard {
        SectionHeader(stringResource(R.string.cpu_governor_title))
        Spacer(Modifier.height(10.dp))
        if (governors.isEmpty()) {
            Text(
                text = stringResource(R.string.cpu_governor_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                governors.chunked(3).forEach { rowGovernors ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowGovernors.forEach { governor ->
                            OptionChip(
                                text = governor,
                                selected = selected == governor,
                                enabled = enabled,
                                onClick = { onSelect(governor) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - rowGovernors.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClustersCard(
    snapshot: DeviceSnapshot,
    editor: CpuEditorState,
    enabled: Boolean,
    onRangeChange: (CpuCluster, FreqRange) -> Unit,
) {
    GradientCard {
        SectionHeader(stringResource(R.string.cpu_clusters_title))
        Spacer(Modifier.height(10.dp))
        CpuCluster.entries.forEachIndexed { index, cluster ->
            if (index > 0) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.45f))
                Spacer(Modifier.height(14.dp))
            }
            val color = RodinPalette.clusterColor(cluster.policyId)
            val freqs = snapshot.availableFreqs[cluster].orEmpty()
            val range = editor.rangeOf(cluster)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = clusterTitle(cluster), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = clusterCores(cluster),
                        style = MaterialTheme.typography.bodySmall,
                        color = RodinPalette.OnSurfaceMuted,
                    )
                }
                Text(
                    text = "${range.minKHz / 1000} – ${range.maxKHz / 1000} MHz",
                    style = MaterialTheme.typography.labelLarge,
                    color = color,
                )
            }
            Spacer(Modifier.height(6.dp))
            if (freqs.size >= 2) {
                val startIndex = nearestIndex(freqs, range.minKHz).coerceIn(0, freqs.lastIndex)
                val endIndex = nearestIndex(freqs, range.maxKHz).coerceIn(0, freqs.lastIndex)
                val lo = minOf(startIndex, endIndex)
                val hi = maxOf(startIndex, endIndex)
                RangeSlider(
                    value = lo.toFloat()..hi.toFloat(),
                    onValueChange = { values ->
                        val a = values.start.roundToInt().coerceIn(0, freqs.lastIndex)
                        val b = values.endInclusive.roundToInt().coerceIn(0, freqs.lastIndex)
                        val newLo = minOf(a, b)
                        val newHi = maxOf(a, b)
                        onRangeChange(cluster, FreqRange(freqs[newLo], freqs[newHi]))
                    },
                    valueRange = 0f..freqs.lastIndex.toFloat(),
                    steps = (freqs.size - 2).coerceAtLeast(0),
                    enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = color,
                        activeTrackColor = color,
                        inactiveTrackColor = RodinPalette.Outline,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.cpu_range_min, freqs[lo] / 1000),
                        style = MaterialTheme.typography.bodySmall,
                        color = RodinPalette.OnSurfaceMuted,
                    )
                    Text(
                        text = stringResource(R.string.cpu_range_max, freqs[hi] / 1000),
                        style = MaterialTheme.typography.bodySmall,
                        color = RodinPalette.OnSurfaceMuted,
                    )
                }
            } else if (freqs.size == 1) {
                Text(
                    text = stringResource(R.string.cpu_current_line, freqs[0] / 1000, freqs[0] / 1000),
                    style = MaterialTheme.typography.bodySmall,
                    color = RodinPalette.OnSurfaceMuted,
                )
            } else {
                Text(
                    text = stringResource(R.string.cpu_range_no_freqs),
                    style = MaterialTheme.typography.bodySmall,
                    color = RodinPalette.OnSurfaceMuted,
                )
            }
        }
    }
}

@Composable
private fun OptionsCard(
    editor: CpuEditorState,
    enabled: Boolean,
    onThermalModeChange: (ThermalMode) -> Unit,
    onReleaseQosChange: (Boolean) -> Unit,
    onWatchChange: (Boolean) -> Unit,
    onPowerHalCpuBypassChange: (Boolean) -> Unit,
) {
    GradientCard {
        SectionHeader(stringResource(R.string.cpu_options_title))
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.cpu_thermal_title),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(8.dp))
        val runningLabel = stringResource(DsR.string.shared_thermal_running)
        val stoppedLabel = stringResource(DsR.string.shared_thermal_stopped)
        PillSelector(
            options = listOf(ThermalMode.RUNNING, ThermalMode.STOPPED),
            selected = editor.thermalMode,
            onSelect = onThermalModeChange,
            label = { if (it == ThermalMode.RUNNING) runningLabel else stoppedLabel },
            enabled = enabled,
        )
        Spacer(Modifier.height(10.dp))
        val stopped = editor.thermalMode == ThermalMode.STOPPED
        InfoBanner(
            text = stringResource(
                if (stopped) R.string.cpu_thermal_stopped_info else R.string.cpu_thermal_running_info,
            ),
            color = if (stopped) RodinPalette.Warning else RodinPalette.Primary,
            icon = if (stopped) Icons.Rounded.Warning else Icons.Rounded.Info,
        )
        Spacer(Modifier.height(12.dp))
        SwitchRow(
            title = stringResource(R.string.cpu_release_qos_title),
            description = stringResource(R.string.cpu_release_qos_desc),
            checked = editor.releaseCpuLimits,
            enabled = enabled,
            onCheckedChange = onReleaseQosChange,
        )
        Spacer(Modifier.height(10.dp))
        SwitchRow(
            title = stringResource(R.string.cpu_powerhal_title),
            description = stringResource(R.string.cpu_powerhal_desc),
            checked = editor.bypassPowerHalCpuLimit,
            enabled = enabled,
            onCheckedChange = onPowerHalCpuBypassChange,
        )
        Spacer(Modifier.height(10.dp))
        SwitchRow(
            title = stringResource(R.string.cpu_watch_title),
            description = stringResource(R.string.cpu_watch_desc),
            checked = editor.chargerWatch,
            enabled = enabled,
            onCheckedChange = onWatchChange,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = RodinPalette.OnPrimary,
                checkedTrackColor = RodinPalette.Primary,
                uncheckedThumbColor = RodinPalette.OnSurfaceMuted,
                uncheckedTrackColor = RodinPalette.SurfaceHighest,
                uncheckedBorderColor = RodinPalette.Outline,
            ),
        )
    }
}

@Composable
private fun OptionChip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) RodinPalette.Primary.copy(alpha = 0.18f) else RodinPalette.SurfaceHigh)
            .border(
                width = 1.dp,
                color = if (selected) RodinPalette.Primary.copy(alpha = 0.75f) else RodinPalette.Outline,
                shape = shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                !enabled -> RodinPalette.OnSurfaceMuted.copy(alpha = 0.5f)
                selected -> RodinPalette.Primary
                else -> RodinPalette.OnSurfaceMuted
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun clusterTitle(cluster: CpuCluster?): String = when (cluster) {
    CpuCluster.LITTLE -> stringResource(DsR.string.shared_cluster_little)
    CpuCluster.MEDIUM -> stringResource(DsR.string.shared_cluster_medium)
    CpuCluster.BIG -> stringResource(DsR.string.shared_cluster_big)
    null -> "CPU"
}

@Composable
private fun clusterCores(cluster: CpuCluster?): String = when (cluster) {
    CpuCluster.LITTLE -> stringResource(DsR.string.shared_cluster_cores_little)
    CpuCluster.MEDIUM -> stringResource(DsR.string.shared_cluster_cores_medium)
    CpuCluster.BIG -> stringResource(DsR.string.shared_cluster_cores_big)
    null -> ""
}

private fun nearestIndex(freqs: List<Int>, value: Int): Int {
    if (freqs.isEmpty()) return 0
    return freqs.indices.minByOrNull { abs(freqs[it] - value) } ?: 0
}
