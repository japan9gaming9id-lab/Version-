package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.backup.RestoreMergePreview
import com.example.backup.RestoreMode
import com.example.ui.LabViewModel
import com.example.ui.components.shareFileViaProvider
import com.example.ui.theme.str
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val isParsingCsv by viewModel.isParsingCsv.collectAsStateWithLifecycle()
    val isBackupRunning by viewModel.isBackupRunning.collectAsStateWithLifecycle()

    var pendingRestorePreview by remember { mutableStateOf<RestoreMergePreview?>(null) }
    var restoreError by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        uri?.let { viewModel.exportCsvToUri(it) }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let { viewModel.setBackupFolderUri(it) }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            viewModel.inspectCsvUri(
                uri = it,
                onParsed = { preview ->
                    restoreError = null
                    pendingRestorePreview = preview
                },
                onError = { err -> restoreError = err }
            )
        }
    }

    val lastBackupFormatted = remember(prefs.lastBackupEpochMs) {
        if (prefs.lastBackupEpochMs <= 0L) "Never"
        else SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(prefs.lastBackupEpochMs))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.backup_restore_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (isParsingCsv || isBackupRunning) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = if (isParsingCsv) "Validating CSV backup…" else "Running backup / restore…",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (!restoreError.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = restoreError!!,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Auto Backup Card
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Daily Auto-Backup (Keeps Last 7)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Folder: ${prefs.backupFolderLabel.ifBlank { "Not selected (using internal fallback)" }}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Last Backup: $lastBackupFormatted",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (prefs.lastBackupStatus.isNotBlank()) {
                            Text(
                                text = "Status: ${prefs.lastBackupStatus}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.markIgnoreNextLock()
                                    folderPickerLauncher.launch(null)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.FolderOpen, contentDescription = str(R.string.choose_backup_folder))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.choose_backup_folder))
                            }
                            Button(
                                onClick = { viewModel.backupNow() },
                                enabled = !isBackupRunning && !isParsingCsv,
                                modifier = Modifier.weight(1f)
                            ) {
                                if (isBackupRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Outlined.Backup, contentDescription = str(R.string.backup_warning_action))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.backup_warning_action))
                            }
                        }
                    }
                }
            }

            // Manual Export & Share
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Manual UTF-8 CSV Export", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Button(
                            onClick = {
                                val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                viewModel.markIgnoreNextLock()
                                exportLauncher.launch("medico_lab_backup_$ts.csv")
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.SaveAlt, contentDescription = str(R.string.export_csv_file))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(str(R.string.export_csv_file))
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.prepareCsvForShare { file ->
                                    viewModel.markIgnoreNextLock()
                                    shareFileViaProvider(context, file, "text/csv") { err ->
                                        viewModel.emitMessage(err)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = str(R.string.share_csv))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(str(R.string.share_csv))
                        }
                    }
                }
            }

            // Import / Restore
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Import & Restore CSV", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Validates CSV format, previews counts, saves an automatic Safety Backup first, and restores in one atomic transaction.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                viewModel.markIgnoreNextLock()
                                importLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "*/*"))
                            },
                            enabled = !isParsingCsv && !isBackupRunning,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isParsingCsv) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Parsing CSV…")
                            } else {
                                Icon(Icons.Outlined.FileUpload, contentDescription = str(R.string.import_csv))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(str(R.string.import_csv))
                            }
                        }
                    }
                }
            }
        }
    }

    pendingRestorePreview?.let { preview ->
        val counts = preview.counts
        val payload = preview.payload
        AlertDialog(
            onDismissRequest = { pendingRestorePreview = null },
            title = { Text("Backup Preview") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Validated CSV backup contents:", fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("• Doctors: ${preview.doctorsNew} new, ${preview.doctorsSkipped} skipped (already exist)")
                    Text("• Tests: ${preview.testsNew} new, ${preview.testsSkipped} skipped (already exist)")
                    Text("• Special Rates: ${counts.ratesCount}")
                    Text("• Patient Entries: ${counts.entriesCount}")
                    Text("• Payments: ${counts.paymentsCount}")
                    Text("• Locked Months: ${counts.lockedMonthsCount}")
                    Text("• Audit Logs: ${counts.auditLogsCount}")
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "A timestamped Safety Backup will be saved automatically before restoring.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        viewModel.executeRestore(
                            payload = payload,
                            mode = RestoreMode.MERGE_SKIP_DUPLICATES,
                            onDone = { pendingRestorePreview = null },
                            onError = { err ->
                                restoreError = err
                                pendingRestorePreview = null
                            }
                        )
                    }) { Text(str(R.string.merge_skip)) }

                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        onClick = {
                            viewModel.executeRestore(
                                payload = payload,
                                mode = RestoreMode.REPLACE_ALL,
                                onDone = { pendingRestorePreview = null },
                                onError = { err ->
                                    restoreError = err
                                    pendingRestorePreview = null
                                }
                            )
                        }
                    ) { Text(str(R.string.replace_all)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestorePreview = null }) { Text(str(R.string.cancel)) }
            }
        )
    }
}
