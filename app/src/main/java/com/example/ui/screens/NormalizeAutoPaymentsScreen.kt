package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import com.example.domain.MoneyUtils
import com.example.domain.NormalizeAutoResult
import com.example.ui.LabViewModel
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NormalizeAutoPaymentsScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val preview by viewModel.normalizeAutoPreview.collectAsStateWithLifecycle()
    val isNormalizing by viewModel.isNormalizingAuto.collectAsStateWithLifecycle()

    var showConfirmDialog by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<NormalizeAutoResult?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshNormalizeAutoPreview()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.normalize_auto_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("normalize_auto_back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refreshNormalizeAutoPreview() },
                        enabled = !isNormalizing,
                        modifier = Modifier.testTag("normalize_auto_refresh")
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = str(R.string.scan_again))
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
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoFixHigh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = str(R.string.normalize_auto_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = str(R.string.normalize_auto_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        lastResult?.let { res ->
                            val pendingText = MoneyUtils.formatPendingOrOverpaid(res.updatedTotalPendingPaise, compact = false)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MedicoEmerald.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("normalize_auto_done_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        tint = MedicoEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = str(R.string.normalize_auto_done_fmt, res.fixedCount, res.removedCount, pendingText),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        if (!errorMessage.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = errorMessage!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        val current = preview
                        if (current == null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(str(R.string.loading), style = MaterialTheme.typography.bodySmall)
                            }
                        } else {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            Text(
                                text = str(R.string.normalize_auto_fix_count_fmt, current.autoPaymentsToFixCount),
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = JetBrainsMono,
                                modifier = Modifier.testTag("normalize_fix_count_text")
                            )
                            Text(
                                text = str(R.string.normalize_auto_orphan_count_fmt, current.orphanAutoToRemoveCount),
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = JetBrainsMono,
                                modifier = Modifier.testTag("normalize_orphan_count_text")
                            )
                            Text(
                                text = str(R.string.normalize_auto_rev_count_fmt, current.oldAutoReversalsToRemoveCount),
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = JetBrainsMono,
                                modifier = Modifier.testTag("normalize_rev_count_text")
                            )
                            Text(
                                text = str(
                                    R.string.normalize_auto_pending_before_after_fmt,
                                    MoneyUtils.formatPendingOrOverpaid(current.totalPendingBeforePaise, compact = false),
                                    MoneyUtils.formatPendingOrOverpaid(current.totalPendingAfterPaise, compact = false)
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("normalize_pending_diff_text")
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        errorMessage = null
                                        viewModel.refreshNormalizeAutoPreview()
                                    },
                                    enabled = !isNormalizing,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("normalize_auto_rescan_btn")
                                ) {
                                    Text(str(R.string.scan_again), maxLines = 1)
                                }
                                Button(
                                    onClick = { showConfirmDialog = true },
                                    enabled = current.hasAnyActionable && !isNormalizing,
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .heightIn(min = 48.dp)
                                        .testTag("normalize_auto_run_btn")
                                ) {
                                    if (isNormalizing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    } else {
                                        Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(str(R.string.normalize_auto_now), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            val current = preview
            if (current != null) {
                if (!current.hasAnyActionable && current.lockedSkipped.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Outlined.CheckCircle,
                            title = str(R.string.normalize_auto_title),
                            subtitle = str(R.string.normalize_auto_clean)
                        )
                    }
                }

                if (current.doctorDeltas.isNotEmpty()) {
                    item {
                        Text(
                            text = "${str(R.string.normalize_auto_doctor_deltas_title)} (${current.doctorDeltas.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(current.doctorDeltas, key = { "delta_${it.doctor.id}" }) { d ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("normalize_doctor_delta_${d.doctor.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(d.doctor.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    if (d.doctor.clinic.isNotBlank()) {
                                        Text(
                                            text = d.doctor.clinic,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "${MoneyUtils.formatPendingOrOverpaid(d.pendingBeforePaise, compact = true)} -> ${MoneyUtils.formatPendingOrOverpaid(d.pendingAfterPaise, compact = true)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        color = if (d.pendingAfterPaise > 0L) MedicoAmberTertiary else MedicoEmerald
                                    )
                                }
                            }
                        }
                    }
                }

                if (current.lockedSkipped.isNotEmpty()) {
                    item {
                        Text(
                            text = "${str(R.string.normalize_auto_locked_title)} (${current.lockedSkipped.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    items(current.lockedSkipped, key = { "${it.monthKey}_${it.description}" }) { skipped ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Lock,
                                    contentDescription = str(R.string.month_locked_skipped),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(skipped.description, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "${skipped.monthKey} • ${str(R.string.month_locked_skipped)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val currentPreview = preview
    if (showConfirmDialog && currentPreview != null) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text(str(R.string.normalize_auto_confirm_title)) },
            text = {
                Text(
                    str(
                        R.string.normalize_auto_confirm_msg_fmt,
                        currentPreview.autoPaymentsToFixCount,
                        currentPreview.orphanAutoToRemoveCount,
                        currentPreview.oldAutoReversalsToRemoveCount,
                        MoneyUtils.formatPendingOrOverpaid(currentPreview.totalPendingBeforePaise, compact = false),
                        MoneyUtils.formatPendingOrOverpaid(currentPreview.totalPendingAfterPaise, compact = false)
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDialog = false
                        errorMessage = null
                        viewModel.runNormalizeAutoPayments(
                            onDone = { res -> lastResult = res },
                            onError = { err -> errorMessage = err }
                        )
                    },
                    modifier = Modifier.testTag("normalize_auto_confirm_btn")
                ) {
                    Text(str(R.string.normalize_auto_now))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDialog = false }) {
                    Text(str(R.string.cancel))
                }
            }
        )
    }
}
