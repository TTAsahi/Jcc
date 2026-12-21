package com.example.phoneagent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.phoneagent.ui.nav.AppNav
import com.example.phoneagent.ui.screens.settings.SettingsViewModel
import com.example.phoneagent.ui.theme.PhoneAgentTheme

class MainActivity : ComponentActivity() {

    private val settingsViewModel: SettingsViewModel by viewModels {
        SettingsViewModel.factory((application as App).container.settingsRepository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PhoneAgentTheme {
                AppNav(settingsViewModel)
            }
        }
    }
}
