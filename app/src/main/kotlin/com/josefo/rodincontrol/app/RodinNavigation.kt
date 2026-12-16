package com.josefo.rodincontrol.app

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.josefo.rodincontrol.R
import com.josefo.rodincontrol.core.designsystem.RodinPalette
import com.josefo.rodincontrol.feature.cpu.CpuRoute
import com.josefo.rodincontrol.feature.dashboard.DashboardRoute
import com.josefo.rodincontrol.feature.gpu.GpuRoute
import com.josefo.rodincontrol.feature.profiles.ProfileEditorRoute
import com.josefo.rodincontrol.feature.profiles.ProfilesRoute
import com.josefo.rodincontrol.feature.settings.SettingsRoute

object Routes {
    const val DASHBOARD = "dashboard"
    const val CPU = "cpu"
    const val GPU = "gpu"
    const val PROFILES = "profiles"
    const val SETTINGS = "settings"
    const val PROFILE_EDITOR = "profiles/editor?profileId={profileId}"

    fun profileEditor(profileId: String? = null): String =
        if (profileId == null) "profiles/editor" else "profiles/editor?profileId=$profileId"
}

private data class BottomDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
)

private val bottomDestinations = listOf(
    BottomDestination(Routes.DASHBOARD, R.string.nav_dashboard, Icons.Rounded.Home),
    BottomDestination(Routes.CPU, R.string.nav_cpu, Icons.Rounded.Memory),
    BottomDestination(Routes.GPU, R.string.nav_gpu, Icons.Rounded.Speed),
    BottomDestination(Routes.PROFILES, R.string.nav_profiles, Icons.Rounded.Tune),
)

@Composable
fun RodinNavHost(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = bottomDestinations.any { it.route == currentRoute }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                RodinBottomBar(
                    currentRoute = currentRoute,
                    onNavigate = { route ->
                        navController.navigate(route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.DASHBOARD,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(Routes.DASHBOARD) {
                DashboardRoute(
                    observeSnapshot = container.observeSnapshot,
                    observeProfiles = container.observeProfiles,
                    observeSettings = container.observeSettings,
                    applyProfile = container.applyProfile,
                    restoreAllStock = container.restoreAllStock,
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.CPU) {
                CpuRoute(
                    observeSnapshot = container.observeSnapshot,
                    observeSettings = container.observeSettings,
                    applyCpuManual = container.applyCpuManual,
                    restoreAllStock = container.restoreAllStock,
                )
            }
            composable(Routes.GPU) {
                GpuRoute(
                    observeSnapshot = container.observeSnapshot,
                    observeSettings = container.observeSettings,
                    getGpuOpps = container.getGpuOpps,
                    setGpuOpp = container.setGpuOpp,
                    restoreGpuStock = container.restoreGpuStock,
                    setPowerHalBypass = container.setPowerHalBypass,
                )
            }
            composable(Routes.PROFILES) {
                ProfilesRoute(
                    observeProfiles = container.observeProfiles,
                    observeSettings = container.observeSettings,
                    applyProfile = container.applyProfile,
                    saveProfile = container.saveProfile,
                    deleteProfile = container.deleteProfile,
                    resetBuiltIns = container.resetBuiltIns,
                    exportProfiles = container.exportProfiles,
                    importProfiles = container.importProfiles,
                    onEditProfile = { id -> navController.navigate(Routes.profileEditor(id)) },
                    onNewProfile = { navController.navigate(Routes.profileEditor()) },
                )
            }
            composable(
                route = Routes.PROFILE_EDITOR,
                arguments = listOf(
                    navArgument("profileId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val profileId = entry.arguments?.getString("profileId")
                ProfileEditorRoute(
                    profileId = profileId,
                    observeSnapshot = container.observeSnapshot,
                    getGpuOpps = container.getGpuOpps,
                    getProfile = container.getProfile,
                    saveProfile = container.saveProfile,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsRoute(
                    observeSnapshot = container.observeSnapshot,
                    observeSettings = container.observeSettings,
                    updateSettings = container.updateSettings,
                    updateGuardSettings = container.updateGuardSettings,
                    setRefreshRate = container.setRefreshRate,
                    setPowerHalBypass = container.setPowerHalBypass,
                    setPowerHalCpuBypass = container.setPowerHalCpuBypass,
                    stopChargeWatch = container.stopChargeWatch,
                    setHyperosGameTweak = container.setHyperosGameTweak,
                    restoreAllStock = container.restoreAllStock,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

@Composable
private fun RodinBottomBar(
    currentRoute: String?,
    onNavigate: (String) -> Unit,
) {
    Column {
        HorizontalDivider(color = RodinPalette.Outline.copy(alpha = 0.5f))
        NavigationBar(
            containerColor = RodinPalette.Surface,
            tonalElevation = 0.dp,
        ) {
            bottomDestinations.forEach { destination ->
                val selected = currentRoute == destination.route
                NavigationBarItem(
                    selected = selected,
                    onClick = { if (!selected) onNavigate(destination.route) },
                    icon = { Icon(imageVector = destination.icon, contentDescription = null) },
                    label = { Text(text = stringResource(destination.labelRes)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = RodinPalette.OnPrimary,
                        selectedTextColor = RodinPalette.Primary,
                        indicatorColor = RodinPalette.Primary,
                        unselectedIconColor = RodinPalette.OnSurfaceMuted,
                        unselectedTextColor = RodinPalette.OnSurfaceMuted,
                    ),
                )
            }
        }
    }
}
