package com.example.worker

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.backup.CsvBackupManager
import com.example.data.datastore.SettingsDataStore
import com.example.data.local.AppDatabase
import com.example.data.repository.LabRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefsStore = SettingsDataStore(applicationContext)
        val prefs = prefsStore.getSnapshot()
        val db = AppDatabase.getInstance(applicationContext)
        val repo = LabRepository(db)
        val manager = CsvBackupManager(db, repo)

        return try {
            val csv = manager.exportToCsv()
            val statusMessage = writeBackupToFolderOrInternal(
                context = applicationContext,
                folderUriString = prefs.backupFolderUri,
                csvContent = csv
            )
            prefsStore.recordBackupResult(System.currentTimeMillis(), statusMessage)
            Result.success()
        } catch (e: Exception) {
            prefsStore.recordBackupResult(
                timestampMs = prefs.lastBackupEpochMs,
                status = "Failed: ${e.message ?: "Unknown error"}"
            )
            Result.retry()
        }
    }

    companion object {
        const val BACKUP_PREFIX = "medico_backup_"
        const val MAX_BACKUPS_TO_KEEP = 7

        fun writeSafetyBackupFile(context: Context, csvContent: String): File {
            val dir = File(context.filesDir, "backups").apply { mkdirs() }
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(dir, "safety_backup_$ts.csv")
            file.writeText(csvContent, Charsets.UTF_8)
            return file
        }

        fun writeBackupToFolderOrInternal(
            context: Context,
            folderUriString: String,
            csvContent: String
        ): String {
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "$BACKUP_PREFIX$ts.csv"

            if (folderUriString.isNotBlank()) {
                val treeUri = Uri.parse(folderUriString)
                val folder = DocumentFile.fromTreeUri(context, treeUri)
                if (folder != null && folder.exists() && folder.canWrite()) {
                    val created = folder.createFile("text/csv", fileName)
                        ?: throw IllegalStateException("Could not create backup file in selected folder.")
                    context.contentResolver.openOutputStream(created.uri)?.use { out ->
                        out.write(csvContent.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("Unable to open backup file output stream.")

                    // Retain only last 7 backup files in chosen SAF folder
                    val backups = folder.listFiles()
                        .filter { (it.name ?: "").startsWith(BACKUP_PREFIX) && (it.name ?: "").endsWith(".csv") }
                        .sortedByDescending { it.name ?: "" }
                    backups.drop(MAX_BACKUPS_TO_KEEP).forEach { old ->
                        runCatching { old.delete() }
                    }
                    return "Success ($fileName)"
                }
            }

            // Fallback to internal app backup folder if SAF folder not set or revoked
            val internalDir = File(context.filesDir, "backups").apply { mkdirs() }
            val file = File(internalDir, fileName)
            file.writeText(csvContent, Charsets.UTF_8)
            val internalBackups = internalDir.listFiles()
                ?.filter { it.name.startsWith(BACKUP_PREFIX) && it.name.endsWith(".csv") }
                ?.sortedByDescending { it.name }
                .orEmpty()
            internalBackups.drop(MAX_BACKUPS_TO_KEEP).forEach { it.delete() }
            return if (folderUriString.isBlank()) {
                "Internal backup saved ($fileName)"
            } else {
                "Folder unavailable; saved internally ($fileName)"
            }
        }
    }
}

object AutoBackupScheduler {
    private const val UNIQUE_WORK_NAME = "medico_daily_auto_backup"

    fun scheduleDaily(context: Context) {
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(24, TimeUnit.HOURS)
            .build()
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
