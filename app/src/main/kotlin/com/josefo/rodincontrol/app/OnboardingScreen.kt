package com.josefo.rodincontrol.app

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.josefo.rodincontrol.R
import com.josefo.rodincontrol.core.common.AppResult
import com.josefo.rodincontrol.core.designsystem.ConfirmDialog
import com.josefo.rodincontrol.core.designsystem.GradientCard
import com.josefo.rodincontrol.core.designsystem.InfoBanner
import com.josefo.rodincontrol.core.designsystem.LoadingState
import com.josefo.rodincontrol.core.designsystem.RodinButton
import com.josefo.rodincontrol.core.designsystem.RodinButtonStyle
import com.josefo.rodincontrol.core.designsystem.RodinPalette
import com.josefo.rodincontrol.core.designsystem.StatusPill
import com.josefo.rodincontrol.core.designsystem.userMessage
import com.josefo.rodincontrol.core.model.AppSettings
import kotlinx.coroutines.launch

@Composable
fun RodinRoot(container: AppContainer) {
    val context = LocalContext.current
    val settingsFlow = remember(container) { container.observeSettings() }
    val settings by settingsFlow.collectAsStateWithLifecycle(initialValue = null)
    val loaded = settings
    when {
        loaded == null -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                LoadingState(text = stringResource(R.string.onboarding_loading))
            }
        }
        !loaded.onboardingCompleted -> {
            OnboardingScreen(
                packageName = context.packageName,
                onDisableBatteryOptimization = {
                    container.ignoreBatteryOptimization(context.packageName)
                },
                onApplyHyperosGameTweak = {
                    container.setHyperosGameTweak(true)
                },
                onComplete = {
                    container.updateSettings { it.copy(onboardingCompleted = true) }
                },
            )
        }
        else -> RodinNavHost(container)
    }
}

@Composable
fun OnboardingScreen(
    packageName: String,
    onDisableBatteryOptimization: suspend () -> AppResult<Unit>,
    onApplyHyperosGameTweak: suspend () -> AppResult<Unit>,
    onComplete: suspend () -> AppResult<AppSettings>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val powerManager = remember(context) {
        context.getSystemService(PowerManager::class.java)
    }
    val hyperOsDevice = remember(context) { isHyperOsDevice(context) }
    var accepted by rememberSaveable { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var finishError by remember { mutableStateOf<String?>(null) }
    var batteryUnrestricted by remember {
        mutableStateOf(
            isBatteryFullyUnrestricted(context, powerManager, packageName, hyperOsDevice),
        )
    }
    var batteryBusy by remember { mutableStateOf(false) }
    var batteryError by remember { mutableStateOf<String?>(null) }
    var hyperosApplied by remember {
        mutableStateOf(isHyperosGameTweakApplied(context))
    }
    var hyperosBusy by remember { mutableStateOf(false) }
    var hyperosError by remember { mutableStateOf<String?>(null) }
    var showHyperosConfirm by remember { mutableStateOf(false) }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = RodinPalette.Primary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, RodinPalette.Primary.copy(alpha = 0.35f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = RodinPalette.Primary,
                            modifier = Modifier
                                .padding(14.dp)
                                .size(34.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.onboarding_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = RodinPalette.OnSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.onboarding_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = RodinPalette.OnSurfaceMuted,
                        )
                    }
                }
            }

            item {
                GradientCard(accent = RodinPalette.Warning) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = RodinPalette.Warning,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.onboarding_disclaimer_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = RodinPalette.OnSurface,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.onboarding_disclaimer_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = RodinPalette.OnSurface,
                    )
                }
            }

            item {
                GradientCard(accent = RodinPalette.Primary) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.onboarding_battery_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = RodinPalette.OnSurface,
                            modifier = Modifier.weight(1f),
                        )
                        StatusPill(
                            text = stringResource(
                                if (batteryUnrestricted) R.string.onboarding_battery_status_off
                                else R.string.onboarding_battery_status_on,
                            ),
                            color = if (batteryUnrestricted) RodinPalette.Success else RodinPalette.OnSurfaceMuted,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.onboarding_battery_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = RodinPalette.OnSurfaceMuted,
                    )
                    if (batteryUnrestricted) {
                        Spacer(Modifier.height(10.dp))
                        InfoBanner(
                            text = stringResource(R.string.onboarding_battery_unrestricted),
                            color = RodinPalette.Success,
                            icon = Icons.Rounded.CheckCircle,
                        )
                    } else {
                        batteryError?.let { message ->
                            Spacer(Modifier.height(10.dp))
                            InfoBanner(
                                text = stringResource(R.string.onboarding_battery_error, message),
                                color = RodinPalette.Error,
                                icon = Icons.Rounded.Warning,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        RodinButton(
                            text = stringResource(R.string.onboarding_battery_button),
                            onClick = {
                                if (!batteryBusy && !finishing) {
                                    batteryBusy = true
                                    batteryError = null
                                    scope.launch {
                                        when (val result = onDisableBatteryOptimization()) {
                                            is AppResult.Success -> batteryUnrestricted = true
                                            is AppResult.Failure -> {
                                                batteryError = result.error.userMessage(context)
                                            }
                                        }
                                        batteryBusy = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !finishing,
                            loading = batteryBusy,
                            icon = Icons.Rounded.BatterySaver,
                            style = RodinButtonStyle.SECONDARY,
                        )
                    }
                }
            }

            if (hyperOsDevice) {
                item {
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
                                text = stringResource(R.string.onboarding_hyperos_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = RodinPalette.OnSurface,
                                modifier = Modifier.weight(1f),
                            )
                            StatusPill(
                                text = stringResource(
                                    if (hyperosApplied) R.string.onboarding_hyperos_status_applied
                                    else R.string.onboarding_hyperos_status_recommended,
                                ),
                                color = if (hyperosApplied) RodinPalette.Success else RodinPalette.Warning,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.onboarding_hyperos_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = RodinPalette.OnSurfaceMuted,
                        )
                        if (hyperosApplied) {
                            Spacer(Modifier.height(10.dp))
                            InfoBanner(
                                text = stringResource(R.string.onboarding_hyperos_applied),
                                color = RodinPalette.Success,
                                icon = Icons.Rounded.CheckCircle,
                            )
                        } else {
                            hyperosError?.let { message ->
                                Spacer(Modifier.height(10.dp))
                                InfoBanner(
                                    text = stringResource(R.string.onboarding_hyperos_error, message),
                                    color = RodinPalette.Error,
                                    icon = Icons.Rounded.Warning,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            RodinButton(
                                text = stringResource(R.string.onboarding_hyperos_button),
                                onClick = {
                                    if (!hyperosBusy && !finishing) showHyperosConfirm = true
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !finishing,
                                loading = hyperosBusy,
                                icon = Icons.Rounded.Speed,
                                style = RodinButtonStyle.SECONDARY,
                            )
                        }
                    }
                }
            }

            item {
                GradientCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !finishing) { accepted = !accepted },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = accepted,
                            onCheckedChange = null,
                            enabled = !finishing,
                            colors = CheckboxDefaults.colors(
                                checkedColor = RodinPalette.Primary,
                                uncheckedColor = RodinPalette.OnSurfaceMuted,
                                checkmarkColor = RodinPalette.OnPrimary,
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.onboarding_accept_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = RodinPalette.OnSurface,
                        )
                    }
                    finishError?.let { message ->
                        Spacer(Modifier.height(8.dp))
                        InfoBanner(
                            text = stringResource(R.string.onboarding_complete_error, message),
                            color = RodinPalette.Error,
                            icon = Icons.Rounded.Warning,
                        )
                    }
                }
            }

            item {
                RodinButton(
                    text = stringResource(R.string.onboarding_continue),
                    onClick = {
                        if (accepted && !finishing) {
                            finishing = true
                            finishError = null
                            scope.launch {
                                when (val result = onComplete()) {
                                    is AppResult.Success -> Unit
                                    is AppResult.Failure -> {
                                        finishing = false
                                        finishError = result.error.userMessage(context)
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = accepted && !finishing,
                    loading = finishing,
                    style = RodinButtonStyle.PRIMARY,
                )
            }
        }
    }

    if (showHyperosConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.onboarding_hyperos_confirm_title),
            message = stringResource(R.string.onboarding_hyperos_confirm_message),
            confirmText = stringResource(R.string.onboarding_hyperos_confirm_apply),
            dismissText = stringResource(com.josefo.rodincontrol.core.designsystem.R.string.action_cancel),
            onConfirm = {
                showHyperosConfirm = false
                if (!hyperosBusy && !finishing) {
                    hyperosBusy = true
                    hyperosError = null
                    scope.launch {
                        when (val result = onApplyHyperosGameTweak()) {
                            is AppResult.Success -> hyperosApplied = true
                            is AppResult.Failure -> {
                                hyperosError = result.error.userMessage(context)
                            }
                        }
                        hyperosBusy = false
                    }
                }
            },
            onDismiss = { showHyperosConfirm = false },
            destructive = true,
        )
    }
}

private fun isHyperosGameTweakApplied(context: Context): Boolean = runCatching {
    Settings.Secure.getString(
        context.contentResolver,
        "privacy_status_com.miui.powerkeeper",
    ) == "0"
}.getOrDefault(false)

private fun isHyperOsDevice(context: Context): Boolean = runCatching {
    context.packageManager.getPackageInfo("com.miui.powerkeeper", 0)
    true
}.getOrDefault(false)

private fun isBatteryFullyUnrestricted(
    context: Context,
    powerManager: PowerManager?,
    packageName: String,
    hyperOsDevice: Boolean,
): Boolean {
    if (powerManager?.isIgnoringBatteryOptimizations(packageName) != true) return false
    if (!hyperOsDevice) return true
    return runCatching {
        val list = Settings.System.getString(context.contentResolver, "MILLET_NO_RESTRICT_APP")
        list?.split(',')?.any { it.trim() == packageName } == true
    }.getOrDefault(false)
}
