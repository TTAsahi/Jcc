package com.example.phoneagent.ui.nav

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.phoneagent.ui.screens.home.HomeScreen
import com.example.phoneagent.ui.screens.settings.SettingsScreen
import com.example.phoneagent.ui.screens.settings.SettingsViewModel

object Routes {
    const val HOME = "home"
    const val SETTINGS = "settings"
}

@Composable
fun AppNav(settingsViewModel: SettingsViewModel) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                vm = settingsViewModel,
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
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
