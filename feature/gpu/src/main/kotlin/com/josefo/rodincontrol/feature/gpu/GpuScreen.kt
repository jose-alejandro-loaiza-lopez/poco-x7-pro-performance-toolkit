package com.josefo.rodincontrol.feature.gpu

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import com.josefo.rodincontrol.core.model.DeviceSnapshot
import com.josefo.rodincontrol.core.model.GpuOpp
import com.josefo.rodincontrol.domain.usecase.GetGpuOppsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreGpuStockUseCase
import com.josefo.rodincontrol.domain.usecase.SetGpuOppUseCase
import com.josefo.rodincontrol.domain.usecase.SetPowerHalBypassUseCase
import com.josefo.rodincontrol.core.designsystem.R as DsR

@Composable
fun GpuRoute(
    observeSnapshot: ObserveSnapshotUseCase,
    observeSettings: ObserveSettingsUseCase,
    getGpuOpps: GetGpuOppsUseCase,
    setGpuOpp: SetGpuOppUseCase,
    restoreGpuStock: RestoreGpuStockUseCase,
    setPowerHalBypass: SetPowerHalBypassUseCase,
    modifier: Modifier = Modifier,
) {
    val viewModel: GpuViewModel = viewModel(
        factory = GpuViewModel.factory(
            observeSnapshot = observeSnapshot,
            observeSettings = observeSettings,
            getGpuOpps = getGpuOpps,
            setGpuOpp = setGpuOpp,
            restoreGpuStock = restoreGpuStock,
            setPowerHalBypass = setPowerHalBypass,
        ),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    OnLifecycleStart(onStart = viewModel::startObserving, onStop = viewModel::stopObserving)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val message = when (event) {
                GpuEvent.Applied -> context.getString(R.string.gpu_applied)
                GpuEvent.StockRestored -> context.getString(R.string.gpu_stock_restored)
                is GpuEvent.PowerHalBypassChanged -> context.getString(
                    if (event.enabled) R.string.gpu_powerhal_bypassed_msg else R.string.gpu_powerhal_restored_msg,
                )
                is GpuEvent.Error -> context.getString(R.string.gpu_error, event.error.userMessage(context))
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    val snapshot = state.snapshot
    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.loading -> LoadingState(text = stringResource(R.string.gpu_loading))
            snapshot == null || !snapshot.rootAvailable -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                GpuHeader()
                Spacer(Modifier.height(16.dp))
                InfoBanner(
                    text = stringResource(R.string.gpu_no_root),
                    color = RodinPalette.Error,
                    icon = Icons.Rounded.Warning,
                )
            }
            else -> GpuContent(
                state = state,
                snapshot = snapshot,
                onSelectOpp = viewModel::selectOpp,
                onApply = viewModel::onApplyClick,
                onRestore = viewModel::onRestoreStockClick,
                onPowerHalBypassChange = viewModel::setPowerHalBypassEnabled,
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
            title = stringResource(R.string.gpu_risk_title),
            message = stringResource(R.string.gpu_risk_message),
            confirmText = stringResource(DsR.string.action_apply),
            dismissText = stringResource(DsR.string.action_cancel),
            onConfirm = viewModel::confirmRiskApply,
            onDismiss = viewModel::dismissRiskDialog,
            destructive = true,
        )
    }
}

@Composable
private fun GpuHeader() {
    Column {
        Text(
            text = stringResource(R.string.gpu_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.gpu_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
    }
}

@Composable
private fun GpuContent(
    state: GpuUiState,
    snapshot: DeviceSnapshot,
    onSelectOpp: (Int) -> Unit,
    onApply: () -> Unit,
    onRestore: () -> Unit,
    onPowerHalBypassChange: (Boolean) -> Unit,
) {
    val busy = state.applying || state.restoringStock || state.powerHalBusy
    val gpu = snapshot.gpu
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { GpuHeader() }
        if (!gpu.present) {
            item {
                InfoBanner(
                    text = stringResource(R.string.gpu_unavailable),
                    color = RodinPalette.Error,
                    icon = Icons.Rounded.Warning,
                )
            }
            return@LazyColumn
        }
        item {
            GradientCard(accent = RodinPalette.Gpu) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.gpu_status_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    StatusPill(
                        text = gpu.fixedOppIndex?.let { stringResource(R.string.gpu_fixed, it) }
                            ?: stringResource(R.string.gpu_stock),
                        color = if (gpu.isFixed) RodinPalette.Gpu else RodinPalette.OnSurfaceMuted,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile(
                        label = stringResource(R.string.gpu_freq),
                        value = (gpu.currentFreqKHz / 1000).toString(),
                        unit = "MHz",
                        color = RodinPalette.Gpu,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = stringResource(R.string.gpu_util),
                        value = gpu.utilizationPercent.toString(),
                        unit = "%",
                        color = if (gpu.utilizationPercent >= 85) RodinPalette.Secondary else RodinPalette.Primary,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = stringResource(R.string.gpu_temp),
                        value = snapshot.thermal.gpuC?.toString() ?: "—",
                        unit = if (snapshot.thermal.gpuC != null) "°C" else null,
                        color = RodinPalette.temperatureColor(
                            snapshot.thermal.gpuC,
                            state.settings.thermalGuardLimitC,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                FreqBar(progress = gpu.utilizationPercent / 100f, color = RodinPalette.Gpu)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.gpu_ceiling, gpu.ceilingOppIndex),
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
                            stringResource(R.string.gpu_devfreq_dummy)
                        } else {
                            stringResource(R.string.gpu_devfreq, gpu.governor)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = RodinPalette.OnSurfaceMuted,
                    )
                    Text(
                        text = stringResource(R.string.gpu_cooling, gpu.coolingState),
                        style = MaterialTheme.typography.bodySmall,
                        color = RodinPalette.OnSurfaceMuted,
                    )
                }
                if (gpu.ceilingMismatch) {
                    Spacer(Modifier.height(10.dp))
                    val powerHalClamping = gpu.powerHalLimitEnabled == true
                    InfoBanner(
                        text = stringResource(
                            if (powerHalClamping) R.string.gpu_ceiling_powerhal_hint
                            else R.string.gpu_ceiling_mismatch,
                            gpu.ceilingOppIndex,
                        ),
                        color = RodinPalette.Error,
                        icon = Icons.Rounded.Warning,
                    )
                }
            }
        }
        if (state.oppsError != null) {
            item {
                InfoBanner(
                    text = stringResource(R.string.gpu_no_opps),
                    color = RodinPalette.Error,
                    icon = Icons.Rounded.Warning,
                )
            }
        }
        if (state.opps.isNotEmpty()) {
            item {
                GradientCard(accent = RodinPalette.Primary) {
                    SectionHeader(stringResource(R.string.gpu_selection_title))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = state.selectedOpp?.let {
                            stringResource(R.string.gpu_selected_value, it.index, it.freqMhz)
                        } ?: stringResource(R.string.gpu_selection_none),
                        style = MaterialTheme.typography.titleLarge,
                        color = RodinPalette.Primary,
                    )
                    Spacer(Modifier.height(10.dp))
                    InfoBanner(
                        text = stringResource(R.string.gpu_info),
                        color = RodinPalette.Primary,
                        icon = Icons.Rounded.Info,
                    )
                    Spacer(Modifier.height(12.dp))
                    GpuSwitchRow(
                        title = stringResource(R.string.gpu_powerhal_title),
                        description = stringResource(R.string.gpu_powerhal_desc),
                        checked = gpu.powerHalLimitEnabled == false,
                        enabled = !busy && gpu.powerHalLimitEnabled != null,
                        onCheckedChange = onPowerHalBypassChange,
                    )
                    Spacer(Modifier.height(14.dp))
                    RodinButton(
                        text = state.selectedOpp?.let {
                            stringResource(R.string.gpu_apply, it.freqMhz)
                        } ?: stringResource(R.string.gpu_apply_generic),
                        onClick = onApply,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && state.initialized && state.selectedOppIndex != null,
                        loading = state.applying,
                    )
                    Spacer(Modifier.height(10.dp))
                    RodinButton(
                        text = stringResource(R.string.gpu_restore),
                        onClick = onRestore,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        loading = state.restoringStock,
                        icon = Icons.Rounded.Restore,
                        style = RodinButtonStyle.SECONDARY,
                    )
                }
            }
            item {
                SectionHeader(
                    title = stringResource(R.string.gpu_opps_title),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(state.opps, key = { it.index }) { opp ->
                OppRow(
                    opp = opp,
                    selected = state.selectedOppIndex == opp.index,
                    enabled = !busy,
                    onClick = { onSelectOpp(opp.index) },
                )
            }
        }
    }
}

@Composable
private fun GpuSwitchRow(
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
private fun OppRow(
    opp: GpuOpp,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val accent = RodinPalette.Gpu
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = if (selected) accent.copy(alpha = 0.14f) else RodinPalette.SurfaceHigh.copy(alpha = 0.55f),
        border = BorderStroke(
            1.dp,
            if (selected) accent.copy(alpha = 0.7f) else RodinPalette.Outline.copy(alpha = 0.55f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.gpu_opp_index, opp.index),
                style = MaterialTheme.typography.labelMedium,
                color = RodinPalette.OnSurfaceMuted,
                modifier = Modifier.width(64.dp),
            )
            Text(
                text = stringResource(R.string.gpu_opp_mhz, opp.freqMhz),
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) accent else RodinPalette.OnSurface,
                modifier = Modifier.weight(1f),
            )
            when (opp.freqMhz) {
                1300 -> StatusPill(
                    text = stringResource(R.string.gpu_tag_max),
                    color = RodinPalette.Secondary,
                )
                1040 -> StatusPill(
                    text = stringResource(R.string.gpu_tag_balance),
                    color = RodinPalette.Success,
                )
                754 -> StatusPill(
                    text = stringResource(R.string.gpu_tag_stock),
                    color = RodinPalette.OnSurfaceMuted,
                )
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
