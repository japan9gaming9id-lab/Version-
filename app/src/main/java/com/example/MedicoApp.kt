package com.example

import android.app.Application
import com.example.backup.CsvBackupManager
import com.example.data.datastore.SettingsDataStore
import com.example.data.local.AppDatabase
import com.example.data.repository.LabRepository
import com.example.worker.AutoBackupScheduler

class MedicoApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(this) }
    val repository: LabRepository by lazy { LabRepository(database) }
    val csvBackupManager: CsvBackupManager by lazy { CsvBackupManager(database, repository) }

    override fun onCreate() {
        super.onCreate()
        AutoBackupScheduler.scheduleDaily(this)
    }
}
