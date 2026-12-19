package com.nexus.villaineye

import android.app.Application
import com.nexus.villaineye.data.SettingsRepository

class NexusApplication : Application() {
    lateinit var settingsRepository: SettingsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
    }
}
