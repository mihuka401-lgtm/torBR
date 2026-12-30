package com.example

import android.app.Application
import com.example.data.local.OnionPulseDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.repository.OnionRepository
import com.example.tor.TorControlClient
import com.example.tor.TorManager

class AppContainer(application: Application) {
    val database: OnionPulseDatabase = OnionPulseDatabase.getInstance(application)
    val settingsDataStore: SettingsDataStore = SettingsDataStore(application)
    val repository: OnionRepository = OnionRepository(
        bridgeDao = database.bridgeDao(),
        logDao = database.bridgeLogDao(),
        bookmarkDao = database.bookmarkDao(),
        settingsDataStore = settingsDataStore
    )
    val torControlClient: TorControlClient = TorControlClient()
    val torManager: TorManager = TorManager(
        context = application,
        repository = repository,
        controlClient = torControlClient
    )
}

class OnionPulseApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
