package com.josefo.rodincontrol.feature.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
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
import com.josefo.rodincontrol.core.designsystem.StatusPill
import com.josefo.rodincontrol.core.designsystem.userMessage
import com.josefo.rodincontrol.core.model.AppSettings
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.core.model.ServiceState
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.RestoreAllStockUseCase
import com.josefo.rodincontrol.domain.usecase.SetHyperosGameTweakUseCase
import com.josefo.rodincontrol.domain.usecase.SetPowerHalBypassUseCase
import com.josefo.rodincontrol.domain.usecase.SetPowerHalCpuBypassUseCase
import com.josefo.rodincontrol.domain.usecase.SetRefreshRateUseCase
import com.josefo.rodincontrol.domain.usecase.StopChargeWatchUseCase
import com.josefo.rodincontrol.domain.usecase.UpdateGuardSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.UpdateSettingsUseCase
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import com.josefo.rodincontrol.core.designsystem.R as DsR

@Composable
fun SettingsRoute(
    observeSnapshot: ObserveSnapshotUseCase,
    observeSettings: ObserveSettingsUseCase,
    updateSettings: UpdateSettingsUseCase,
    updateGuardSettings: UpdateGuardSettingsUseCase,
    setRefreshRate: SetRefreshRateUseCase,
    setPowerHalBypass: SetPowerHalBypassUseCase,
    setPowerHalCpuBypass: SetPowerHalCpuBypassUseCase,
    stopChargeWatch: StopChargeWatchUseCase,
    setHyperosGameTweak: SetHyperosGameTweakUseCase,
    restoreAllStock: RestoreAllStockUseCase,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            observeSnapshot = observeSnapshot,
            observeSettings = observeSettings,
            updateSettings = updateSettings,
            updateGuardSettings = updateGuardSettings,
            setRefreshRate = setRefreshRate,
            setPowerHalBypass = setPowerHalBypass,
            setPowerHalCpuBypass = setPowerHalCpuBypass,
            stopChargeWatch = stopChargeWatch,
            setHyperosGameTweak = setHyperosGameTweak,
            restoreAllStock = restoreAllStock,
        ),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val hyperOsDevice = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo("com.miui.powerkeeper", 0)
            true
        }.getOrDefault(false)
    }
    var confirmHyperos by remember { mutableStateOf(false) }
    OnLifecycleStart(onStart = viewModel::startObserving, onStop = viewModel::stopObserving)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            if (event is SettingsEvent.LanguageChanged) {
                context.findActivity()?.recreate()
                return@collect
            }
            val message = when (event) {
                is SettingsEvent.Error -> context.getString(
                    R.string.settings_error,
                    event.error.userMessage(context),
                )
                is SettingsEvent.RefreshRateChanged -> event.hz?.let { hz ->
                    context.getString(R.string.settings_refresh_enabled_msg, hz)
                } ?: context.getString(R.string.settings_refresh_disabled_msg)
                SettingsEvent.PowerHalBypassed -> context.getString(R.string.settings_powerhal_bypassed_msg)
                SettingsEvent.PowerHalRestored -> context.getString(R.string.settings_powerhal_restored_msg)
                SettingsEvent.PowerHalCpuBypassed -> context.getString(R.string.settings_powerhal_cpu_bypassed_msg)
                SettingsEvent.PowerHalCpuRestored -> context.getString(R.string.settings_powerhal_cpu_restored_msg)
                SettingsEvent.GuardUpdated -> context.getString(R.string.settings_guard_updated)
                SettingsEvent.WatchStopped -> context.getString(R.string.settings_watch_stopped_msg)
                SettingsEvent.HyperosTweakApplied -> context.getString(R.string.settings_hyperos_applied_msg)
                SettingsEvent.HyperosTweakRestored -> context.getString(R.string.settings_hyperos_restored_msg)
                SettingsEvent.StockRestored -> context.getString(R.string.settings_stock_restored)
                SettingsEvent.LanguageChanged -> return@collect
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.loading -> LoadingState(text = stringResource(R.string.settings_loading))
            else -> {
                val snapshot = state.snapshot
                val rootOk = snapshot?.rootAvailable == true
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.settings_back),
                                    tint = RodinPalette.OnSurface,
                                )
                            }
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_title),
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    text = stringResource(R.string.settings_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = RodinPalette.OnSurfaceMuted,
                                )
                            }
                        }
                    }
                    if (!rootOk) {
                        item {
                            InfoBanner(
                                text = stringResource(R.string.settings_root_needed),
                                color = RodinPalette.Error,
                                icon = Icons.Rounded.Restore,
                            )
                        }
                    }
                    item {
                        RefreshRateCard(
                            state = state,
                            enabled = rootOk && !state.refreshBusy,
                            onSelect = viewModel::setRefreshRateHz,
                        )
                    }
                    item {
                        PowerHalCard(
                            state = state,
                            enabled = rootOk && !state.powerHalBusy &&
                                state.snapshot?.gpu?.powerHalLimitEnabled != null,
                            onToggle = viewModel::setPowerHalBypassEnabled,
                        )
                    }
                    item {
                        PowerHalCpuCard(
                            state = state,
                            enabled = rootOk && !state.powerHalCpuBusy,
                            onToggle = viewModel::setPowerHalCpuBypassEnabled,
                        )
                    }
                    item {
                        ThermalGuardCard(
                            state = state,
                            enabled = rootOk,
                            onDraftChange = viewModel::setGuardDraft,
                            onCommit = viewModel::commitGuardLimit,
                            onToggle = viewModel::setGuardEnabled,
                        )
                    }
                    item {
                        ChargeWatchCard(
                            state = state,
                            rootOk = rootOk,
                            onStop = viewModel::stopWatch,
                        )
                    }
                    if (hyperOsDevice) {
                        item {
                            HyperosGameCard(
                                state = state,
                                rootOk = rootOk,
                                onApply = {
                                    if (state.hyperosAction == null) confirmHyperos = true
                                },
                                onRestore = viewModel::restoreHyperosTweak,
                            )
                        }
                    }
                    item {
                        GeneralCard(
                            state = state,
                            onConfirmHighRiskChange = viewModel::setConfirmHighRisk,
                            onIntervalChange = viewModel::setTelemetryInterval,
                            onLanguageChange = viewModel::setLanguage,
                        )
                    }
                    item {
                        DeviceCard(
                            state = state,
                            onRestore = viewModel::onRestoreStockClick,
                            onOpenRepository = {
                                runCatching { uriHandler.openUri(REPOSITORY_URL) }
                            },
                        )
                    }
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

    if (state.confirmRestoreStock) {
        ConfirmDialog(
            title = stringResource(R.string.settings_restore_title),
            message = stringResource(R.string.settings_restore_message),
            confirmText = stringResource(R.string.settings_restore_confirm),
            dismissText = stringResource(DsR.string.action_cancel),
            onConfirm = viewModel::confirmRestoreStock,
            onDismiss = viewModel::dismissRestoreDialog,
        )
    }
    if (confirmHyperos) {
        ConfirmDialog(
            title = stringResource(R.string.settings_hyperos_confirm_title),
            message = stringResource(R.string.settings_hyperos_confirm_message),
            confirmText = stringResource(R.string.settings_hyperos_confirm_apply),
            dismissText = stringResource(DsR.string.action_cancel),
            onConfirm = {
                confirmHyperos = false
                viewModel.applyHyperosTweak()
            },
            onDismiss = { confirmHyperos = false },
            destructive = true,
        )
    }
}

@Composable
private fun HyperosGameCard(
    state: SettingsUiState,
    rootOk: Boolean,
    onApply: () -> Unit,
    onRestore: () -> Unit,
) {
    val busy = state.hyperosAction != null
    GradientCard(accent = RodinPalette.Secondary) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Speed,
                contentDescription = null,
                tint = RodinPalette.Secondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.settings_hyperos_title),
                style = MaterialTheme.typography.titleMedium,
                color = RodinPalette.OnSurface,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.settings_hyperos_desc),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(12.dp))
        RodinButton(
            text = stringResource(R.string.settings_hyperos_apply),
            onClick = onApply,
            modifier = Modifier.fillMaxWidth(),
            enabled = rootOk && !busy,
            loading = state.hyperosAction == true,
            icon = Icons.Rounded.Speed,
            style = RodinButtonStyle.SECONDARY,
        )
        Spacer(Modifier.height(10.dp))
        RodinButton(
            text = stringResource(R.string.settings_hyperos_restore),
            onClick = onRestore,
            modifier = Modifier.fillMaxWidth(),
            enabled = rootOk && !busy,
            loading = state.hyperosAction == false,
            icon = Icons.Rounded.Restore,
            style = RodinButtonStyle.SECONDARY,
        )
    }
}

@Composable
private fun RefreshRateCard(
    state: SettingsUiState,
    enabled: Boolean,
    onSelect: (Int?) -> Unit,
) {
    val refresh = state.snapshot?.refreshRate
    val active = refresh?.active == true
    val selected = state.settings.preferredRefreshRateHz
        .takeIf { RefreshRates.isValid(it) }
        ?: RefreshRates.OFF
    GradientCard(accent = RodinPalette.Primary) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.settings_refresh_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            StatusPill(
                text = if (active) {
                    stringResource(
                        R.string.settings_refresh_active,
                        refresh?.targetHz?.toString()
                            ?: refresh?.currentHz?.let { formatHz(it) }
                            ?: "—",
                    )
                } else {
                    stringResource(R.string.settings_refresh_inactive)
                },
                color = if (active) RodinPalette.Primary else RodinPalette.OnSurfaceMuted,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.settings_refresh_desc),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(12.dp))
        val autoLabel = stringResource(R.string.settings_refresh_auto)
        PillSelector(
            options = RefreshRates.ALL,
            selected = selected,
            onSelect = { hz -> onSelect(hz.takeIf { it != RefreshRates.OFF }) },
            label = { hz -> if (hz == RefreshRates.OFF) autoLabel else hz.toString() },
            enabled = enabled && !state.refreshBusy,
        )
        refresh?.currentHz?.let { hz ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_refresh_panel, formatHz(hz)),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        }
    }
}

@Composable
private fun PowerHalCard(
    state: SettingsUiState,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val limiterEnabled = state.snapshot?.gpu?.powerHalLimitEnabled
    val bypassed = limiterEnabled == false
    GradientCard(accent = RodinPalette.Warning) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.settings_powerhal_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            StatusPill(
                text = when (limiterEnabled) {
                    false -> stringResource(R.string.settings_powerhal_bypassed)
                    true -> stringResource(R.string.settings_powerhal_enabled)
                    null -> "—"
                },
                color = if (bypassed) RodinPalette.Warning else RodinPalette.OnSurfaceMuted,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.settings_powerhal_desc),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        if (bypassed) {
            Spacer(Modifier.height(10.dp))
            InfoBanner(
                text = stringResource(R.string.settings_powerhal_bypassed_info),
                color = RodinPalette.Warning,
            )
        }
        Spacer(Modifier.height(10.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_powerhal_toggle),
            checked = bypassed,
            enabled = enabled,
            onCheckedChange = onToggle,
        )
    }
}

@Composable
private fun PowerHalCpuCard(
    state: SettingsUiState,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val bypassed = state.snapshot?.powerHalCpuBypassActive == true
    GradientCard(accent = RodinPalette.Warning) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.settings_powerhal_cpu_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            StatusPill(
                text = stringResource(
                    if (bypassed) R.string.settings_powerhal_bypassed else R.string.settings_powerhal_enabled,
                ),
                color = if (bypassed) RodinPalette.Warning else RodinPalette.OnSurfaceMuted,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.settings_powerhal_cpu_desc),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        if (bypassed) {
            Spacer(Modifier.height(10.dp))
            InfoBanner(
                text = stringResource(R.string.settings_powerhal_cpu_bypassed_info),
                color = RodinPalette.Warning,
            )
        }
        Spacer(Modifier.height(10.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_powerhal_cpu_toggle),
            checked = bypassed,
            enabled = enabled,
            onCheckedChange = onToggle,
        )
    }
}

@Composable
private fun ThermalGuardCard(
    state: SettingsUiState,
    enabled: Boolean,
    onDraftChange: (Int) -> Unit,
    onCommit: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val settings = state.settings
    val guard = state.snapshot?.guard
    val limit = state.guardLimitDraft ?: settings.thermalGuardLimitC
    GradientCard(accent = RodinPalette.Tertiary) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.settings_guard_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            StatusPill(
                text = if (settings.thermalGuardEnabled) {
                    stringResource(R.string.settings_guard_active, settings.thermalGuardLimitC)
                } else {
                    stringResource(R.string.settings_guard_inactive)
                },
                color = if (settings.thermalGuardEnabled) RodinPalette.Tertiary else RodinPalette.OnSurfaceMuted,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.settings_guard_desc),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(10.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_guard_toggle),
            checked = settings.thermalGuardEnabled,
            enabled = enabled && !state.guardBusy,
            onCheckedChange = onToggle,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.settings_guard_limit, limit),
            style = MaterialTheme.typography.titleSmall,
            color = RodinPalette.Tertiary,
        )
        Slider(
            value = limit.toFloat(),
            onValueChange = { onDraftChange(it.roundToInt()) },
            onValueChangeFinished = onCommit,
            valueRange = AppSettings.MIN_GUARD_LIMIT_C.toFloat()..AppSettings.MAX_GUARD_LIMIT_C.toFloat(),
            steps = AppSettings.MAX_GUARD_LIMIT_C - AppSettings.MIN_GUARD_LIMIT_C - 1,
            enabled = enabled && !state.guardBusy && settings.thermalGuardEnabled,
            colors = SliderDefaults.colors(
                thumbColor = RodinPalette.Tertiary,
                activeTrackColor = RodinPalette.Tertiary,
                inactiveTrackColor = RodinPalette.Outline,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        if (guard?.active == true) {
            Text(
                text = stringResource(R.string.settings_guard_active, guard.limitC),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        }
        guard?.lastTriggeredAtEpochMs?.let { timestamp ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.settings_guard_last_trigger, formatDateTime(timestamp)),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        }
    }
}

@Composable
private fun ChargeWatchCard(
    state: SettingsUiState,
    rootOk: Boolean,
    onStop: () -> Unit,
) {
    val snapshot = state.snapshot
    val watch = snapshot?.watch
    val active = watch?.active == true
    GradientCard(accent = RodinPalette.Secondary) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.settings_watch_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            StatusPill(
                text = stringResource(
                    if (active) R.string.settings_watch_active else R.string.settings_watch_inactive,
                ),
                color = if (active) RodinPalette.Secondary else RodinPalette.OnSurfaceMuted,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.settings_watch_desc),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(
                R.string.settings_watch_charger,
                stringResource(
                    if (snapshot?.battery?.chargerConnected == true) R.string.settings_watch_connected
                    else R.string.settings_watch_disconnected,
                ),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = RodinPalette.OnSurface,
        )
        watch?.lastTriggeredAtEpochMs?.let { timestamp ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.settings_watch_last_trigger, formatDateTime(timestamp)),
                style = MaterialTheme.typography.bodySmall,
                color = RodinPalette.OnSurfaceMuted,
            )
        }
        if (active) {
            Spacer(Modifier.height(12.dp))
            RodinButton(
                text = stringResource(R.string.settings_watch_stop),
                onClick = onStop,
                modifier = Modifier.fillMaxWidth(),
                enabled = rootOk && !state.watchBusy,
                loading = state.watchBusy,
                style = RodinButtonStyle.SECONDARY,
            )
        }
    }
}

@Composable
private fun GeneralCard(
    state: SettingsUiState,
    onConfirmHighRiskChange: (Boolean) -> Unit,
    onIntervalChange: (Long) -> Unit,
    onLanguageChange: (String) -> Unit,
) {
    val settings = state.settings
    GradientCard {
        SectionHeader(stringResource(R.string.settings_general_title))
        Spacer(Modifier.height(10.dp))
        SettingsSwitchRow(
            title = stringResource(R.string.settings_confirm_risk_title),
            description = stringResource(R.string.settings_confirm_risk_desc),
            checked = settings.confirmHighRisk,
            enabled = true,
            onCheckedChange = onConfirmHighRiskChange,
        )
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.45f))
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.settings_interval_title),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.settings_interval_desc),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(8.dp))
        val interval1 = stringResource(R.string.settings_interval_1s)
        val interval2 = stringResource(R.string.settings_interval_2s)
        val interval3 = stringResource(R.string.settings_interval_3s)
        PillSelector(
            options = AppSettings.TELEMETRY_INTERVAL_OPTIONS,
            selected = settings.telemetryIntervalMs,
            onSelect = onIntervalChange,
            label = { ms ->
                when (ms) {
                    1000L -> interval1
                    2000L -> interval2
                    else -> interval3
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.45f))
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.settings_language_title),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.settings_language_desc),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(8.dp))
        val langSystem = stringResource(R.string.settings_language_system)
        val langEnglish = stringResource(R.string.settings_language_english)
        val langSpanish = stringResource(R.string.settings_language_spanish)
        PillSelector(
            options = AppSettings.LANGUAGE_OPTIONS,
            selected = settings.language,
            onSelect = onLanguageChange,
            label = { lang ->
                when (lang) {
                    AppSettings.LANGUAGE_ENGLISH -> langEnglish
                    AppSettings.LANGUAGE_SPANISH -> langSpanish
                    else -> langSystem
                }
            },
        )
    }
}

@Composable
private fun DeviceCard(
    state: SettingsUiState,
    onRestore: () -> Unit,
    onOpenRepository: () -> Unit,
) {
    val snapshot = state.snapshot
    val rootOk = snapshot?.rootAvailable == true
    val thermald = when (snapshot?.miThermald) {
        ServiceState.RUNNING -> stringResource(DsR.string.shared_state_running)
        ServiceState.STOPPED -> stringResource(DsR.string.shared_state_stopped)
        else -> stringResource(DsR.string.shared_state_unknown)
    }
    GradientCard {
        SectionHeader(stringResource(R.string.settings_device_title))
        Spacer(Modifier.height(10.dp))
        InfoRow(
            label = stringResource(R.string.settings_device_root),
            value = stringResource(
                if (rootOk) R.string.settings_device_root_ok else R.string.settings_device_root_no,
            ),
        )
        InfoRow(
            label = stringResource(R.string.settings_device_codename),
            value = snapshot?.deviceCodename?.ifBlank { "—" } ?: "—",
        )
        InfoRow(
            label = stringResource(R.string.settings_device_supported),
            value = stringResource(
                if (snapshot?.supportedDevice == true) R.string.settings_yes else R.string.settings_no,
            ),
        )
        InfoRow(
            label = stringResource(R.string.settings_device_mithermald),
            value = thermald,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.settings_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(14.dp))
        RodinButton(
            text = stringResource(R.string.settings_repo_button),
            onClick = onOpenRepository,
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.OpenInNew,
            style = RodinButtonStyle.SECONDARY,
        )
        Spacer(Modifier.height(10.dp))
        RodinButton(
            text = stringResource(R.string.settings_restore_stock),
            onClick = onRestore,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.restoringStock,
            loading = state.restoringStock,
            icon = Icons.Rounded.Restore,
            style = RodinButtonStyle.DANGER,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = RodinPalette.OnSurface,
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            if (description != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = RodinPalette.OnSurfaceMuted,
                )
            }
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

private fun formatDateTime(epochMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(epochMs))

private fun formatHz(hz: Float): String =
    if (hz % 1f == 0f) hz.toInt().toString() else String.format("%.1f", hz)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val REPOSITORY_URL = "https://github.com/jose-alejandro-loaiza-lopez/poco-x7-pro-performance-toolkit"
