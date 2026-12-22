package com.example.phoneagent.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.phoneagent.ui.screens.health.CaptureViewModel
import com.example.phoneagent.ui.screens.health.HealthScreen
import com.example.phoneagent.ui.screens.health.PermissionActions
import com.example.phoneagent.ui.screens.home.HomeScreen
import com.example.phoneagent.ui.screens.settings.SettingsScreen
import com.example.phoneagent.ui.screens.settings.SettingsViewModel

object Routes {
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val HEALTH = "health"
}

@Composable
fun AppNav(
    settingsViewModel: SettingsViewModel,
    captureViewModel: CaptureViewModel,
    actions: PermissionActions,
) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            val permissions by captureViewModel.permissions.collectAsStateWithLifecycle()
            HomeScreen(
                vm = settingsViewModel,
                permissions = permissions,
                onOpenHealth = { nav.navigate(Routes.HEALTH) },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.HEALTH) {
            val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
            HealthScreen(
                vm = captureViewModel,
                actions = actions,
                backend = settings?.captureBackend,
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                vm = settingsViewModel,
                onBack = { nav.popBackStack() },
            )
        }
    }
}
