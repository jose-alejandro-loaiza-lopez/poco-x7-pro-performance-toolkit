package com.josefo.rodincontrol.feature.profiles

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
import com.josefo.rodincontrol.core.model.FreqRange
import com.josefo.rodincontrol.core.model.GpuMode
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.core.model.ThermalMode
import com.josefo.rodincontrol.domain.usecase.GetGpuOppsUseCase
import com.josefo.rodincontrol.domain.usecase.GetProfileUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSnapshotUseCase
import com.josefo.rodincontrol.domain.usecase.SaveProfileUseCase
import kotlin.math.abs
import kotlin.math.roundToInt
import com.josefo.rodincontrol.core.designsystem.R as DsR

@Composable
fun ProfileEditorRoute(
    profileId: String?,
    observeSnapshot: ObserveSnapshotUseCase,
    getGpuOpps: GetGpuOppsUseCase,
    getProfile: GetProfileUseCase,
    saveProfile: SaveProfileUseCase,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: ProfileEditorViewModel = viewModel(
        key = "profile-editor-${profileId ?: "new"}",
        factory = ProfileEditorViewModel.factory(
            profileId = profileId,
            observeSnapshot = observeSnapshot,
            getGpuOpps = getGpuOpps,
            getProfile = getProfile,
            saveProfile = saveProfile,
        ),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    OnLifecycleStart(onStart = viewModel::startObserving, onStop = viewModel::stopObserving)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ProfileEditorEvent.Error -> snackbarHostState.showSnackbar(
                    context.getString(R.string.editor_error, event.error.userMessage(context)),
                )
            }
        }
    }
    LaunchedEffect(state.saved) {
        if (state.saved) onBack()
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.loading -> LoadingState(text = stringResource(R.string.editor_loading))
            else -> {
                val snapshot = state.snapshot
                if (snapshot == null || !snapshot.rootAvailable) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                    ) {
                        EditorHeader(title = stringResource(R.string.editor_title_edit), onBack = onBack)
                        Spacer(Modifier.height(16.dp))
                        InfoBanner(
                            text = stringResource(R.string.editor_root_required),
                            color = RodinPalette.Error,
                            icon = Icons.Rounded.Warning,
                        )
                    }
                } else if (!state.initialized) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                    ) {
                        EditorHeader(title = stringResource(R.string.editor_title_edit), onBack = onBack)
                        Spacer(Modifier.height(16.dp))
                        InfoBanner(
                            text = stringResource(R.string.editor_no_freqs),
                            color = RodinPalette.Error,
                            icon = Icons.Rounded.Warning,
                        )
                    }
                } else {
                    EditorContent(
                        state = state,
                        governors = snapshot.availableGovernors,
                        availableFreqs = snapshot.availableFreqs,
                        supportedDevice = snapshot.supportedDevice,
                        onBack = onBack,
                        onNameChange = viewModel::setName,
                        onDescriptionChange = viewModel::setDescription,
                        onGovernorChange = viewModel::setGovernor,
                        onRangeChange = viewModel::setRange,
                        onThermalModeChange = viewModel::setThermalMode,
                        onReleaseQosChange = viewModel::setReleaseCpuLimits,
                        onGpuModeChange = viewModel::setGpuMode,
                        onGpuOppChange = viewModel::setGpuOpp,
                        onWatchChange = viewModel::setChargerWatch,
                        onRefreshRateChange = viewModel::setRefreshRateHz,
                        onPowerHalGpuBypassChange = viewModel::setBypassPowerHalGpuLimit,
                        onPowerHalCpuBypassChange = viewModel::setBypassPowerHalCpuLimit,
                        onSave = viewModel::save,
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
}

@Composable
private fun EditorHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.editor_back),
                tint = RodinPalette.OnSurface,
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = RodinPalette.OnSurface,
        )
    }
}

@Composable
private fun EditorContent(
    state: ProfileEditorUiState,
    governors: List<String>,
    availableFreqs: Map<CpuCluster, List<Int>>,
    supportedDevice: Boolean,
    onBack: () -> Unit,
    onNameChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onGovernorChange: (String) -> Unit,
    onRangeChange: (CpuCluster, FreqRange) -> Unit,
    onThermalModeChange: (ThermalMode) -> Unit,
    onReleaseQosChange: (Boolean) -> Unit,
    onGpuModeChange: (GpuMode) -> Unit,
    onGpuOppChange: (Int) -> Unit,
    onWatchChange: (Boolean) -> Unit,
    onRefreshRateChange: (Int) -> Unit,
    onPowerHalGpuBypassChange: (Boolean) -> Unit,
    onPowerHalCpuBypassChange: (Boolean) -> Unit,
    onSave: () -> Unit,
) {
    val busy = state.saving
    val title = stringResource(
        if (state.editingId == null) R.string.editor_title_new else R.string.editor_title_edit,
    )
    val governorOptions = remember(governors, state.governor) {
        when {
            state.governor.isBlank() -> governors
            governors.contains(state.governor) -> governors
            else -> listOf(state.governor) + governors
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { EditorHeader(title = title, onBack = onBack) }
        if (!supportedDevice) {
            item {
                InfoBanner(
                    text = stringResource(R.string.editor_unsupported),
                    color = RodinPalette.Warning,
                    icon = Icons.Rounded.Warning,
                )
            }
        }
        if (state.isBuiltIn) {
            item {
                InfoBanner(
                    text = stringResource(R.string.editor_builtin_note),
                    color = RodinPalette.Primary,
                    icon = Icons.Rounded.Info,
                )
            }
        }
        item {
            GradientCard {
                SectionHeader(stringResource(R.string.editor_basic_title))
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    singleLine = true,
                    isError = state.nameError,
                    label = { Text(stringResource(R.string.editor_name)) },
                    supportingText = if (state.nameError) {
                        { Text(stringResource(R.string.editor_name_required)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(16.dp),
                    colors = editorFieldColors(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.description,
                    onValueChange = onDescriptionChange,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    minLines = 2,
                    maxLines = 4,
                    label = { Text(stringResource(R.string.editor_description)) },
                    shape = RoundedCornerShape(16.dp),
                    colors = editorFieldColors(),
                )
            }
        }
        item {
            GradientCard(accent = RodinPalette.Primary) {
                SectionHeader(stringResource(R.string.editor_cpu_title))
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.editor_governor),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(8.dp))
                if (governorOptions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        governorOptions.chunked(3).forEach { rowGovernors ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowGovernors.forEach { governor ->
                                    EditorOptionChip(
                                        text = governor,
                                        selected = state.governor == governor,
                                        enabled = !busy,
                                        onClick = { onGovernorChange(governor) },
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
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.45f))
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.editor_clusters),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(8.dp))
                CpuCluster.entries.forEachIndexed { index, cluster ->
                    if (index > 0) {
                        Spacer(Modifier.height(12.dp))
                    }
                    val color = RodinPalette.clusterColor(cluster.policyId)
                    val freqs = availableFreqs[cluster].orEmpty()
                    val range = state.rangeOf(cluster)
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
                            enabled = !busy,
                            colors = SliderDefaults.colors(
                                thumbColor = color,
                                activeTrackColor = color,
                                inactiveTrackColor = RodinPalette.Outline,
                                activeTickColor = Color.Transparent,
                                inactiveTickColor = Color.Transparent,
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.45f))
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.editor_thermal_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(8.dp))
                val gpuFixed = state.gpuMode == GpuMode.FIXED
                val thermalRunningLabel = stringResource(DsR.string.shared_thermal_running)
                val thermalStoppedLabel = stringResource(DsR.string.shared_thermal_stopped)
                PillSelector(
                    options = listOf(ThermalMode.RUNNING, ThermalMode.STOPPED),
                    selected = if (gpuFixed) ThermalMode.STOPPED else state.thermalMode,
                    onSelect = onThermalModeChange,
                    label = { if (it == ThermalMode.RUNNING) thermalRunningLabel else thermalStoppedLabel },
                    enabled = !busy && !gpuFixed,
                )
                if (gpuFixed) {
                    Spacer(Modifier.height(8.dp))
                    InfoBanner(
                        text = stringResource(R.string.editor_thermal_forced),
                        color = RodinPalette.Warning,
                        icon = Icons.Rounded.Warning,
                    )
                }
                Spacer(Modifier.height(12.dp))
                EditorSwitchRow(
                    title = stringResource(R.string.editor_release_title),
                    description = stringResource(R.string.editor_release_desc),
                    checked = state.releaseCpuLimits,
                    enabled = !busy,
                    onCheckedChange = onReleaseQosChange,
                )
            }
        }
        item {
            GradientCard(accent = RodinPalette.Gpu) {
                SectionHeader(stringResource(R.string.editor_gpu_title))
                Spacer(Modifier.height(10.dp))
                val gpuStockLabel = stringResource(R.string.editor_gpu_stock)
                val gpuFixedLabel = stringResource(R.string.editor_gpu_fixed)
                PillSelector(
                    options = listOf(GpuMode.STOCK, GpuMode.FIXED),
                    selected = state.gpuMode,
                    onSelect = onGpuModeChange,
                    label = { if (it == GpuMode.STOCK) gpuStockLabel else gpuFixedLabel },
                    enabled = !busy,
                )
                if (state.gpuMode == GpuMode.FIXED) {
                    Spacer(Modifier.height(12.dp))
                    if (state.opps.isEmpty()) {
                        InfoBanner(
                            text = stringResource(R.string.editor_gpu_none),
                            color = RodinPalette.Warning,
                            icon = Icons.Rounded.Warning,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.editor_gpu_target),
                            style = MaterialTheme.typography.labelMedium,
                            color = RodinPalette.OnSurfaceMuted,
                        )
                        Spacer(Modifier.height(6.dp))
                        OppDropdown(
                            state = state,
                            enabled = !busy,
                            onSelect = onGpuOppChange,
                        )
                    }
                }
            }
        }
        item {
            GradientCard(accent = RodinPalette.Tertiary) {
                SectionHeader(stringResource(R.string.editor_extras_title))
                Spacer(Modifier.height(10.dp))
                EditorSwitchRow(
                    title = stringResource(R.string.editor_powerhal_cpu_title),
                    description = stringResource(R.string.editor_powerhal_cpu_desc),
                    checked = state.bypassPowerHalCpuLimit,
                    enabled = !busy,
                    onCheckedChange = onPowerHalCpuBypassChange,
                )
                Spacer(Modifier.height(10.dp))
                EditorSwitchRow(
                    title = stringResource(R.string.editor_powerhal_title),
                    description = stringResource(R.string.editor_powerhal_desc),
                    checked = state.bypassPowerHalGpuLimit,
                    enabled = !busy,
                    onCheckedChange = onPowerHalGpuBypassChange,
                )
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.45f))
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.editor_refresh_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.editor_refresh_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = RodinPalette.OnSurfaceMuted,
                )
                Spacer(Modifier.height(8.dp))
                val refreshOffLabel = stringResource(R.string.editor_refresh_off)
                PillSelector(
                    options = RefreshRates.ALL,
                    selected = state.refreshRateHz,
                    onSelect = onRefreshRateChange,
                    label = { hz -> if (hz == RefreshRates.OFF) refreshOffLabel else hz.toString() },
                    enabled = !busy,
                )
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.45f))
                Spacer(Modifier.height(14.dp))
                EditorSwitchRow(
                    title = stringResource(R.string.editor_watch_title),
                    description = stringResource(R.string.editor_watch_desc),
                    checked = state.chargerWatch,
                    enabled = !busy,
                    onCheckedChange = onWatchChange,
                )
            }
        }
        if (state.isHighRisk) {
            item {
                InfoBanner(
                    text = stringResource(R.string.editor_risk_note),
                    color = RodinPalette.Warning,
                    icon = Icons.Rounded.Warning,
                )
            }
        }
        item {
            Column {
                RodinButton(
                    text = stringResource(R.string.editor_save),
                    onClick = onSave,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    loading = state.saving,
                )
                Spacer(Modifier.height(10.dp))
                RodinButton(
                    text = stringResource(R.string.editor_cancel),
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    style = RodinButtonStyle.SECONDARY,
                )
            }
        }
    }
}

@Composable
private fun OppDropdown(
    state: ProfileEditorUiState,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, RodinPalette.Gpu.copy(alpha = 0.55f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = RodinPalette.Gpu),
        ) {
            Text(
                text = if (state.gpuOppIndex != null && state.gpuOppMhz != null) {
                    stringResource(R.string.editor_opp_option, state.gpuOppIndex, state.gpuOppMhz)
                } else {
                    stringResource(R.string.editor_gpu_target)
                },
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Start,
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = RodinPalette.Gpu,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 320.dp),
            containerColor = RodinPalette.SurfaceHigh,
        ) {
            state.opps.forEach { opp ->
                val selected = opp.index == state.gpuOppIndex
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.editor_opp_option, opp.index, opp.freqMhz),
                            color = if (selected) RodinPalette.Gpu else RodinPalette.OnSurface,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        onSelect(opp.index)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun EditorSwitchRow(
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
private fun EditorOptionChip(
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
private fun editorFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = RodinPalette.Primary,
    unfocusedBorderColor = RodinPalette.Outline,
    cursorColor = RodinPalette.Primary,
    focusedLabelColor = RodinPalette.Primary,
    unfocusedLabelColor = RodinPalette.OnSurfaceMuted,
    focusedTextColor = RodinPalette.OnSurface,
    unfocusedTextColor = RodinPalette.OnSurface,
    focusedContainerColor = RodinPalette.SurfaceHigh.copy(alpha = 0.4f),
    unfocusedContainerColor = RodinPalette.SurfaceHigh.copy(alpha = 0.4f),
)

@Composable
private fun clusterTitle(cluster: CpuCluster): String = when (cluster) {
    CpuCluster.LITTLE -> stringResource(DsR.string.shared_cluster_little)
    CpuCluster.MEDIUM -> stringResource(DsR.string.shared_cluster_medium)
    CpuCluster.BIG -> stringResource(DsR.string.shared_cluster_big)
}

@Composable
private fun clusterCores(cluster: CpuCluster): String = when (cluster) {
    CpuCluster.LITTLE -> stringResource(DsR.string.shared_cluster_cores_little)
    CpuCluster.MEDIUM -> stringResource(DsR.string.shared_cluster_cores_medium)
    CpuCluster.BIG -> stringResource(DsR.string.shared_cluster_cores_big)
}

private fun nearestIndex(freqs: List<Int>, value: Int): Int {
    if (freqs.isEmpty()) return 0
    return freqs.indices.minByOrNull { abs(freqs[it] - value) } ?: 0
}
