package com.example

import android.app.Application
import com.example.core.crypto.DeviceIdentity
import com.example.core.network.NsdDiscoveryManager
import com.example.core.network.TransferEngine
import com.example.data.AlterSendDatabase
import com.example.data.AlterSendRepository
import com.example.data.PreferencesRepository

class AlterSendApp : Application() {
    lateinit var database: AlterSendDatabase
        private set
    lateinit var repository: AlterSendRepository
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var nsdManager: NsdDiscoveryManager
        private set
    lateinit var transferEngine: TransferEngine
        private set

    override fun onCreate() {
        super.onCreate()
        database = AlterSendDatabase.get(this)
        repository = AlterSendRepository(
            historyDao = database.transferHistoryDao(),
            trustedDao = database.trustedDeviceDao(),
        )
        preferencesRepository = PreferencesRepository(this)
        val fingerprint = DeviceIdentity.getOrCreateFingerprint()
        nsdManager = NsdDiscoveryManager(this, fingerprint)
        transferEngine = TransferEngine(
            context = this,
            repository = repository,
            preferencesRepository = preferencesRepository,
            nsdManager = nsdManager,
        )
    }
}
