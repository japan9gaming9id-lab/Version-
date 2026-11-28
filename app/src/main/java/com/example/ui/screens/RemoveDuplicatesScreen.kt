package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.LabViewModel
import com.example.ui.theme.str

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoveDuplicatesScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val preview by viewModel.duplicateScanPreview.collectAsStateWithLifecycle()
    val isCleaning by viewModel.isCleaningDuplicates.collectAsStateWithLifecycle()
    var showConfirm by remember { mutableStateOf(false) }
    var lastResultMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.scanDuplicates()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.remove_duplicates_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("remove_duplicates_back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.scanDuplicates() }, enabled = !isCleaning) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Rescan")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val extraDocs = preview?.extraDoctorCount ?: 0
                val extraTests = preview?.extraTestCount ?: 0
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (preview == null) {
                                "Scanning database…"
                            } else {
                                "$extraDocs duplicate doctors, $extraTests duplicate tests"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("duplicates_summary_text")
                        )
                        Text(
                            text = "Doctors match by Name + Clinic/Address (case-insensitive). Tests match by Name + Department. All entries, payments, special rates, and locked-month snapshots remain intact.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!lastResultMessage.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = lastResultMessage!!,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.scanDuplicates() },
                                enabled = !isCleaning,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = "Rescan")
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Scan Again")
                            }
                            Button(
                                onClick = { showConfirm = true },
                                enabled = !isCleaning && (preview?.hasDuplicates == true),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("merge_remove_duplicates_btn")
                            ) {
                                if (isCleaning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Outlined.CleaningServices, contentDescription = "Merge Duplicates")
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Merge & Remove")
                            }
                        }
                    }
                }
            }

            val current = preview
            if (current != null && current.doctorGroups.isNotEmpty()) {
                item {
                    Text(
                        text = "Duplicate Doctors (${current.extraDoctorCount} extra)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(current.doctorGroups, key = { "doc_${it.key}" }) { group ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(group.displayName, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Clinic/Address: ${group.clinic.ifBlank { "(none)" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${group.duplicates.size + 1} copies -> keep 1, merge ${group.duplicates.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (current != null && current.testGroups.isNotEmpty()) {
                item {
                    Text(
                        text = "Duplicate Tests (${current.extraTestCount} extra)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(current.testGroups, key = { "test_${it.key}" }) { group ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(group.displayName, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Department: ${group.department.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${group.duplicates.size + 1} copies -> keep 1, merge ${group.duplicates.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showConfirm) {
        val extraDocs = preview?.extraDoctorCount ?: 0
        val extraTests = preview?.extraTestCount ?: 0
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Remove Duplicates?") },
            text = {
                Text(
                    "This will automatically save a Safety Backup first, then merge $extraDocs duplicate doctors and $extraTests duplicate tests in one transaction. All entries, payments, special rates, and pending balances will be preserved."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirm = false
                        viewModel.removeDuplicates(
                            onDone = { res ->
                                lastResultMessage = "${res.mergedDoctorsCount} doctors, ${res.mergedTestsCount} tests merged"
                            }
                        )
                    },
                    modifier = Modifier.testTag("confirm_merge_duplicates_btn")
                ) {
                    Text(str(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text(str(R.string.cancel))
                }
            }
        )
    }
}
