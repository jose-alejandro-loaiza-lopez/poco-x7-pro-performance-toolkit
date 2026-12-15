package com.josefo.rodincontrol.feature.profiles

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.josefo.rodincontrol.core.designsystem.ConfirmDialog
import com.josefo.rodincontrol.core.designsystem.GradientCard
import com.josefo.rodincontrol.core.designsystem.LoadingState
import com.josefo.rodincontrol.core.designsystem.OnLifecycleStart
import com.josefo.rodincontrol.core.designsystem.RodinButton
import com.josefo.rodincontrol.core.designsystem.RodinPalette
import com.josefo.rodincontrol.core.designsystem.StatusPill
import com.josefo.rodincontrol.core.designsystem.userMessage
import com.josefo.rodincontrol.core.model.BuiltInIds
import com.josefo.rodincontrol.core.model.GpuMode
import com.josefo.rodincontrol.core.model.Profile
import com.josefo.rodincontrol.core.model.RefreshRates
import com.josefo.rodincontrol.core.model.ThermalMode
import com.josefo.rodincontrol.domain.usecase.ApplyProfileUseCase
import com.josefo.rodincontrol.domain.usecase.DeleteProfileUseCase
import com.josefo.rodincontrol.domain.usecase.ExportProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ImportProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveProfilesUseCase
import com.josefo.rodincontrol.domain.usecase.ObserveSettingsUseCase
import com.josefo.rodincontrol.domain.usecase.ResetBuiltInsUseCase
import com.josefo.rodincontrol.domain.usecase.SaveProfileUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.josefo.rodincontrol.core.designsystem.R as DsR

@Composable
fun ProfilesRoute(
    observeProfiles: ObserveProfilesUseCase,
    observeSettings: ObserveSettingsUseCase,
    applyProfile: ApplyProfileUseCase,
    saveProfile: SaveProfileUseCase,
    deleteProfile: DeleteProfileUseCase,
    resetBuiltIns: ResetBuiltInsUseCase,
    exportProfiles: ExportProfilesUseCase,
    importProfiles: ImportProfilesUseCase,
    onEditProfile: (String) -> Unit,
    onNewProfile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: ProfilesViewModel = viewModel(
        factory = ProfilesViewModel.factory(
            observeProfiles = observeProfiles,
            observeSettings = observeSettings,
            applyProfile = applyProfile,
            saveProfile = saveProfile,
            deleteProfile = deleteProfile,
            resetBuiltIns = resetBuiltIns,
            exportProfiles = exportProfiles,
            importProfiles = importProfiles,
        ),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExportText by remember { mutableStateOf<String?>(null) }
    OnLifecycleStart(onStart = viewModel::startObserving, onStop = viewModel::stopObserving)

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val text = pendingExportText
        pendingExportText = null
        if (uri != null && text != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            output.write(text.toByteArray(Charsets.UTF_8))
                        } ?: error("No output stream")
                    }.isSuccess
                }
                snackbarHostState.showSnackbar(
                    context.getString(
                        if (ok) R.string.profiles_exported else R.string.profiles_export_failed,
                    ),
                )
            }
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                            readBoundedText(it, MAX_PROFILE_IMPORT_CHARS)
                        }
                    }.getOrNull()
                }
                if (text.isNullOrBlank()) {
                    snackbarHostState.showSnackbar(context.getString(R.string.profiles_import_failed))
                } else {
                    viewModel.importJson(text)
                }
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val message = when (event) {
                is ProfilesEvent.Applied -> context.getString(R.string.profiles_applied, event.profileName)
                is ProfilesEvent.Error -> context.getString(
                    R.string.profiles_error,
                    event.error.userMessage(context),
                )
                ProfilesEvent.BuiltInsReset -> context.getString(R.string.profiles_builtins_reset)
                is ProfilesEvent.Imported -> context.getString(R.string.profiles_imported, event.count)
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (state.loading) {
            LoadingState(text = stringResource(R.string.profiles_loading))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    ProfilesHeader(
                        onExport = {
                            scope.launch {
                                val text = viewModel.buildExportJson()
                                if (text != null) {
                                    pendingExportText = text
                                    createDocumentLauncher.launch(context.getString(R.string.profiles_export_filename))
                                }
                            }
                        },
                        onImport = {
                            openDocumentLauncher.launch(arrayOf("application/json", "text/*"))
                        },
                        onResetBuiltIns = viewModel::onResetBuiltInsClick,
                    )
                }
                items(state.profiles, key = { it.id }) { profile ->
                    ProfileCard(
                        profile = profile,
                        active = state.settings.lastAppliedProfileId == profile.id,
                        applying = state.applyingProfileId == profile.id,
                        applyEnabled = state.applyingProfileId == null,
                        onApply = { viewModel.onApplyClick(profile) },
                        onEdit = { onEditProfile(profile.id) },
                        onDuplicate = {
                            viewModel.duplicateProfile(
                                profile = profile,
                                copySuffix = context.getString(R.string.profiles_copy_suffix),
                            )
                        },
                        onDelete = { viewModel.onDeleteClick(profile) },
                    )
                }
            }
        }
        FloatingActionButton(
            onClick = onNewProfile,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp),
            containerColor = RodinPalette.Primary,
            contentColor = RodinPalette.OnPrimary,
            shape = RoundedCornerShape(20.dp),
        ) {
            Icon(imageVector = Icons.Rounded.Add, contentDescription = stringResource(R.string.profiles_add))
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 12.dp, end = 12.dp, bottom = 84.dp),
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
            title = stringResource(DsR.string.shared_risk_title),
            message = stringResource(DsR.string.shared_risk_message),
            confirmText = stringResource(DsR.string.action_apply),
            dismissText = stringResource(DsR.string.action_cancel),
            onConfirm = viewModel::confirmRiskApply,
            onDismiss = viewModel::dismissRiskDialog,
            destructive = true,
        )
    }
    state.deletingProfile?.let { profile ->
        ConfirmDialog(
            title = stringResource(R.string.profiles_delete_title),
            message = stringResource(R.string.profiles_delete_message, profile.name),
            confirmText = stringResource(DsR.string.action_delete),
            dismissText = stringResource(DsR.string.action_cancel),
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::dismissDeleteDialog,
            destructive = true,
        )
    }
    if (state.confirmResetBuiltIns) {
        ConfirmDialog(
            title = stringResource(R.string.profiles_reset_title),
            message = stringResource(R.string.profiles_reset_message),
            confirmText = stringResource(R.string.profiles_reset_confirm),
            dismissText = stringResource(DsR.string.action_cancel),
            onConfirm = viewModel::confirmResetBuiltIns,
            onDismiss = viewModel::dismissResetBuiltInsDialog,
        )
    }
}

@Composable
private fun ProfilesHeader(
    onExport: () -> Unit,
    onImport: () -> Unit,
    onResetBuiltIns: () -> Unit,
) {
    Column {
        Text(
            text = stringResource(R.string.profiles_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.profiles_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = RodinPalette.OnSurfaceMuted,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeaderAction(icon = Icons.Rounded.FileDownload, description = stringResource(R.string.profiles_export), onClick = onExport)
            HeaderAction(icon = Icons.Rounded.FileUpload, description = stringResource(R.string.profiles_import), onClick = onImport)
            HeaderAction(icon = Icons.Rounded.Restore, description = stringResource(R.string.profiles_reset), onClick = onResetBuiltIns)
        }
    }
}

@Composable
private fun HeaderAction(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = RodinPalette.OnSurfaceMuted,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileCard(
    profile: Profile,
    active: Boolean,
    applying: Boolean,
    applyEnabled: Boolean,
    onApply: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    GradientCard(accent = if (active) RodinPalette.Primary else null) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = RodinPalette.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (profile.description.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = profile.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = RodinPalette.OnSurfaceMuted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (active) {
                Spacer(Modifier.width(8.dp))
                StatusPill(text = stringResource(R.string.profiles_active), color = RodinPalette.Primary)
            }
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StatusPill(text = profile.cpu.governor, color = RodinPalette.Primary)
            val gpuFreqMhz = profile.gpu.freqMhz
            val gpuLabel = if (profile.gpu.mode == GpuMode.FIXED && gpuFreqMhz != null) {
                stringResource(R.string.profiles_summary_gpu_opp, gpuFreqMhz)
            } else {
                stringResource(R.string.profiles_summary_gpu_stock)
            }
            StatusPill(text = gpuLabel, color = RodinPalette.Gpu)
            val thermalRunning = profile.cpu.thermalMode == ThermalMode.RUNNING
            StatusPill(
                text = stringResource(
                    if (thermalRunning) R.string.profiles_summary_thermal_on
                    else R.string.profiles_summary_thermal_off,
                ),
                color = if (thermalRunning) RodinPalette.Success else RodinPalette.Warning,
            )
            if (profile.chargerWatch) {
                StatusPill(text = stringResource(R.string.profiles_badge_watch), color = RodinPalette.Secondary)
            }
            if (RefreshRates.isValid(profile.forceRefreshRateHz) && profile.forceRefreshRateHz != RefreshRates.OFF) {
                StatusPill(
                    text = stringResource(R.string.profiles_badge_hz, profile.forceRefreshRateHz),
                    color = RodinPalette.Tertiary,
                )
            }
            if (profile.bypassPowerHalGpuLimit) {
                StatusPill(text = stringResource(R.string.profiles_badge_powerhal_gpu), color = RodinPalette.Warning)
            }
            if (profile.bypassPowerHalCpuLimit) {
                StatusPill(text = stringResource(R.string.profiles_badge_powerhal_cpu), color = RodinPalette.Warning)
            }
            if (profile.isBuiltIn) {
                StatusPill(text = stringResource(DsR.string.common_built_in), color = RodinPalette.OnSurfaceMuted)
            }
            if (profile.isHighRisk) {
                StatusPill(text = stringResource(DsR.string.common_high_risk), color = RodinPalette.Warning)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            RodinButton(
                text = stringResource(R.string.profiles_apply),
                onClick = onApply,
                modifier = Modifier.weight(1f),
                enabled = applyEnabled,
                loading = applying,
            )
            if (profile.id != BuiltInIds.STOCK) {
                Spacer(Modifier.width(8.dp))
                CardIconButton(
                    icon = Icons.Rounded.Edit,
                    description = stringResource(R.string.profiles_edit),
                    onClick = onEdit,
                )
            }
            Spacer(Modifier.width(6.dp))
            CardIconButton(
                icon = Icons.Rounded.ContentCopy,
                description = stringResource(R.string.profiles_duplicate),
                onClick = onDuplicate,
            )
            if (!profile.isBuiltIn) {
                Spacer(Modifier.width(6.dp))
                CardIconButton(
                    icon = Icons.Rounded.Delete,
                    description = stringResource(R.string.profiles_delete),
                    onClick = onDelete,
                    tint = RodinPalette.Error,
                )
            }
        }
    }
}

@Composable
private fun CardIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    tint: Color = RodinPalette.OnSurfaceMuted,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(52.dp),
        shape = RoundedCornerShape(16.dp),
        color = RodinPalette.SurfaceHigh,
        border = BorderStroke(1.dp, RodinPalette.Outline),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = description, tint = tint)
        }
    }
}

private fun readBoundedText(reader: java.io.Reader, maxChars: Int): String? {
    val result = StringBuilder()
    val buffer = CharArray(8192)
    while (true) {
        val read = reader.read(buffer)
        if (read < 0) break
        if (result.length + read > maxChars) return null
        result.append(buffer, 0, read)
    }
    return result.toString()
}

private const val MAX_PROFILE_IMPORT_CHARS = 256 * 1024
