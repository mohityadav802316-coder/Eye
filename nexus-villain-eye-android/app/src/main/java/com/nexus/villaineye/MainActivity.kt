package com.nexus.villaineye

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.nexus.villaineye.ui.SettingsScreen
import com.nexus.villaineye.ui.theme.NexusTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val repository = (application as NexusApplication).settingsRepository

        setContent {
            NexusTheme {
                SettingsScreen(repository = repository)
            }
        }
    }
}
