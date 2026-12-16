package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Merge
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionSource
import com.example.data.model.Gender
import com.example.domain.AfterMergePreview
import com.example.domain.CommissionEngine
import com.example.ui.components.CommissionUnitToggle
import com.example.ui.components.ManualCommissionBadge
import com.example.domain.DoctorMatchResult
import com.example.domain.ExistingMatchClassification
import com.example.domain.MatchedTestLine
import com.example.domain.MergedPatientEntry
import com.example.domain.MoneyUtils
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergeAction
import com.example.domain.TestMatchResult
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import com.example.scan.GeminiAvailableModelsState
import com.example.scan.GeminiRawReplyInfo
import com.example.scan.GeminiRegisterScanner
import com.example.scan.PageReadStatus
import com.example.scan.RegisterImageUtils
import com.example.scan.RegisterPagePhoto
import com.example.scan.ThumbnailLoadResult
import com.example.ui.components.DepartmentBadge
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

@Composable
fun ScanPageSectionCard(
    title: String,
    pageType: RegisterPageType,
    pages: List<RegisterPagePhoto>,
    isOfflineMode: Boolean,
    isReading: Boolean,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onRotate90: (String) -> Unit,
    onCropPhoto: (RegisterPagePhoto) -> Unit,
    onAdjustColumns: (RegisterPagePhoto?) -> Unit,
    onToggleSplitPage: (String) -> Unit,
    onEnableSplitAndRetry: (String) -> Unit,
    onViewRawReply: (GeminiRawReplyInfo) -> Unit,
    onRemovePage: (String) -> Unit,
    onRetryPage: (String) -> Unit,
    onLoadAvailableModels: () -> Unit,
    onCopiedDetails: () -> Unit,
    tagPrefix: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$title (${pages.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onCameraClick,
                        enabled = !isReading,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("${tagPrefix}_camera_btn")
                    ) {
                        Icon(
                            Icons.Outlined.CameraAlt,
                            contentDescription = str(R.string.scan_camera),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(str(R.string.scan_camera))
                    }
                    OutlinedButton(
                        onClick = onGalleryClick,
                        enabled = !isReading,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("${tagPrefix}_gallery_btn")
                    ) {
                        Icon(
                            Icons.Outlined.PhotoLibrary,
                            contentDescription = str(R.string.scan_gallery),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(str(R.string.scan_gallery))
                    }
                }
            }

            if (isOfflineMode) {
                OutlinedButton(
                    onClick = { onAdjustColumns(pages.firstOrNull()) },
                    enabled = !isReading,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .testTag("${tagPrefix}_adjust_columns_btn")
                ) {
                    Icon(Icons.Outlined.ViewColumn, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.scan_adjust_columns), style = MaterialTheme.typography.labelLarge)
                }
            }

            if (pages.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(pages, key = { it.id }) { photo ->
                        RegisterPhotoThumbnailCard(
                            photo = photo,
                            pageType = pageType,
                            isOfflineMode = isOfflineMode,
                            isReading = isReading,
                            onRotate90 = { onRotate90(photo.id) },
                            onCropPhoto = { onCropPhoto(photo) },
                            onAdjustColumns = { onAdjustColumns(photo) },
                            onToggleSplitPage = { onToggleSplitPage(photo.id) },
                            onEnableSplitAndRetry = { onEnableSplitAndRetry(photo.id) },
                            onViewRawReply = onViewRawReply,
                            onRemove = { onRemovePage(photo.id) },
                            onRetry = { onRetryPage(photo.id) },
                            onLoadAvailableModels = onLoadAvailableModels,
                            onCopiedDetails = onCopiedDetails
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RegisterPhotoThumbnailCard(
    photo: RegisterPagePhoto,
    pageType: RegisterPageType,
    isOfflineMode: Boolean,
    isReading: Boolean,
    onRotate90: () -> Unit,
    onCropPhoto: () -> Unit,
    onAdjustColumns: () -> Unit,
    onToggleSplitPage: () -> Unit,
    onEnableSplitAndRetry: () -> Unit,
    onViewRawReply: (GeminiRawReplyInfo) -> Unit,
    onRemove: () -> Unit,
    onRetry: () -> Unit,
    onLoadAvailableModels: () -> Unit,
    onCopiedDetails: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var thumbRetryNonce by remember(photo.id) { mutableIntStateOf(0) }
    var thumbBitmap by remember(photo.id, photo.uriString, photo.rotationDegrees, photo.cropRect, thumbRetryNonce) {
        mutableStateOf<Bitmap?>(null)
    }
    var thumbError by remember(photo.id, photo.uriString, photo.rotationDegrees, photo.cropRect, thumbRetryNonce) {
        mutableStateOf<ThumbnailLoadResult.Error?>(null)
    }
    var isLoadingThumb by remember(photo.id, photo.uriString, photo.rotationDegrees, photo.cropRect, thumbRetryNonce) {
        mutableStateOf(true)
    }

    LaunchedEffect(photo.id, photo.uriString, photo.rotationDegrees, photo.cropRect, thumbRetryNonce) {
        isLoadingThumb = true
        thumbError = null
        when (
            val result = GeminiRegisterScanner.loadThumbnailBitmap(
                context = context,
                uri = Uri.parse(photo.uriString),
                extraRotationDegrees = photo.rotationDegrees,
                maxSidePx = 300,
                cropRect = photo.cropRect
            )
        ) {
            is ThumbnailLoadResult.Success -> {
                thumbBitmap = result.bitmap
                thumbError = null
            }
            is ThumbnailLoadResult.Error -> {
                thumbBitmap = null
                thumbError = result
            }
        }
        isLoadingThumb = false
    }

    DisposableEffect(photo.id, thumbBitmap) {
        val toDispose = thumbBitmap
        onDispose {
            if (toDispose != null && !toDispose.isRecycled) {
                toDispose.recycle()
            }
        }
    }

    val activeThumbError = thumbError
    val localizedThumbErrorTitle = when (activeThumbError?.userMessage) {
        RegisterImageUtils.MSG_FILE_NOT_FOUND -> str(R.string.scan_err_file_not_found)
        RegisterImageUtils.MSG_FORMAT_NOT_SUPPORTED -> str(R.string.scan_err_format_unsupported)
        RegisterImageUtils.MSG_IMAGE_TOO_LARGE -> str(R.string.scan_err_image_too_large)
        RegisterImageUtils.MSG_PERMISSION_DENIED -> str(R.string.scan_err_permission_denied)
        else -> activeThumbError?.userMessage.orEmpty()
    }
    val hasAnyError = activeThumbError != null || photo.status == PageReadStatus.ERROR

    val borderColor = when {
        hasAnyError -> MaterialTheme.colorScheme.error
        photo.status == PageReadStatus.DONE -> MedicoEmerald
        photo.status == PageReadStatus.READING -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .width(196.dp)
            .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(118.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "${pageType.name} page",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (isLoadingThumb) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Column(
                        modifier = Modifier.padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Outlined.ErrorOutline,
                            contentDescription = localizedThumbErrorTitle.ifBlank { "Error" },
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(24.dp)
                        )
                        if (localizedThumbErrorTitle.isNotBlank()) {
                            Text(
                                text = localizedThumbErrorTitle,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (photo.status == PageReadStatus.READING) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.5.dp
                        )
                    }
                } else if (photo.status == PageReadStatus.DONE && activeThumbError == null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MedicoEmerald,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.CheckCircle,
                                contentDescription = "Done",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "${photo.extractedRows.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                } else if (photo.status == PageReadStatus.ERROR) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                    ) {
                        Icon(
                            Icons.Outlined.ErrorOutline,
                            contentDescription = "Error",
                            tint = MaterialTheme.colorScheme.onError,
                            modifier = Modifier
                                .padding(3.dp)
                                .size(14.dp)
                        )
                    }
                }
            }

            if (!isOfflineMode) {
                // Split page toggle (Online Gemini mode only)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !isReading) { onToggleSplitPage() }
                        .padding(horizontal = 2.dp)
                        .testTag("scan_split_page_toggle_${photo.id}")
                ) {
                    Checkbox(
                        checked = photo.splitPage,
                        onCheckedChange = { onToggleSplitPage() },
                        enabled = !isReading,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = str(R.string.scan_split_page),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val errDetail = photo.errorDetail
            if (activeThumbError != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = localizedThumbErrorTitle.ifBlank { activeThumbError.userMessage },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = activeThumbError.technicalReason,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(
                            onClick = {
                                val text = "${activeThumbError.userMessage}\n${activeThumbError.technicalReason}"
                                clipboard.setText(AnnotatedString(text))
                                onCopiedDetails()
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 32.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(str(R.string.scan_copy_details), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            } else if (errDetail != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_thumb_error_box_${photo.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(7.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = errDetail.summary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (errDetail.httpStatus != null || errDetail.errorStatus.isNotBlank()) {
                            Text(
                                text = listOfNotNull(
                                    errDetail.httpStatus?.let { "HTTP $it" },
                                    errDetail.errorStatus.takeIf { it.isNotBlank() }
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMono,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (errDetail.modelUsed.isNotBlank()) {
                            Text(
                                text = str(R.string.scan_model_used_fmt, errDetail.modelUsed),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMono,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (errDetail.imageSizeKb > 0) {
                            Text(
                                text = str(R.string.scan_image_size_fmt, errDetail.imageSizeKb),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMono,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (!errDetail.retryDelay.isNullOrBlank()) {
                            Text(
                                text = "retryDelay: ${errDetail.retryDelay}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMono,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (errDetail.errorMessage.isNotBlank()) {
                            Text(
                                text = errDetail.errorMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(errDetail.toCopyableText()))
                                onCopiedDetails()
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier
                                .heightIn(min = 32.dp)
                                .testTag("scan_copy_details_btn_${photo.id}")
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(str(R.string.scan_copy_details), style = MaterialTheme.typography.labelSmall)
                        }
                        val errRaw = errDetail.rawReplyInfo
                        if (errRaw != null) {
                            OutlinedButton(
                                onClick = { onViewRawReply(errRaw) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 34.dp)
                                    .testTag("scan_view_raw_reply_btn_${photo.id}")
                            ) {
                                Text(
                                    text = str(R.string.scan_view_raw_reply),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (errDetail.isTruncatedError && !photo.splitPage && !isReading) {
                            OutlinedButton(
                                onClick = onEnableSplitAndRetry,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 34.dp)
                                    .testTag("scan_offer_split_btn_${photo.id}")
                            ) {
                                Text(
                                    text = str(R.string.scan_split_page),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (errDetail.isModelNotFoundError) {
                            OutlinedButton(
                                onClick = onLoadAvailableModels,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 34.dp)
                            ) {
                                Text(
                                    text = str(R.string.gemini_load_models),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            } else if (!photo.errorMessage.isNullOrBlank()) {
                Text(
                    text = photo.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (photo.status == PageReadStatus.DONE) {
                val rowCount = photo.extractedRows.size
                val isZero = rowCount == 0
                val rawInfo = photo.rawReplyInfo
                val isTruncated = rawInfo?.wasTruncated == true
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isZero || isTruncated || photo.needsRetakeOrColumnHint) {
                        MedicoAmberTertiary.copy(alpha = 0.16f)
                    } else {
                        MedicoEmerald.copy(alpha = 0.14f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_thumb_result_box_${photo.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val resultLine = when {
                            rowCount == 0 -> str(R.string.scan_read_ok_zero_rows)
                            photo.duplicatesJoinedCount > 0 -> str(
                                R.string.scan_read_ok_joined_fmt,
                                photo.rawReadCount.coerceAtLeast(rowCount),
                                photo.duplicatesJoinedCount
                            )
                            rowCount == 1 -> str(R.string.scan_read_ok_one_row)
                            else -> str(R.string.scan_read_ok_rows_fmt, rowCount)
                        }
                        Text(
                            text = resultLine,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isZero) MaterialTheme.colorScheme.error else MedicoEmerald,
                            modifier = Modifier.testTag("scan_thumb_result_text_${photo.id}")
                        )
                        if (photo.isOfflineRead && photo.isLowConfidence) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MedicoAmberTertiary.copy(alpha = 0.25f)
                            ) {
                                Text(
                                    text = str(R.string.scan_low_confidence),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MedicoAmberTertiary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (photo.needsRetakeOrColumnHint) {
                            Text(
                                text = str(R.string.scan_retake_or_columns_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (!isReading) {
                                OutlinedButton(
                                    onClick = onAdjustColumns,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 34.dp)
                                ) {
                                    Text(
                                        text = str(R.string.scan_adjust_columns),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (isTruncated) {
                            Text(
                                text = str(R.string.scan_reply_cut_off),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (!photo.isOfflineRead && isTruncated && !photo.splitPage && !isReading) {
                            OutlinedButton(
                                onClick = onEnableSplitAndRetry,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 34.dp)
                                    .testTag("scan_offer_split_btn_${photo.id}")
                            ) {
                                Text(
                                    text = str(R.string.scan_split_page),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            }
                        }
                        if (rawInfo != null && (photo.isOfflineRead || isZero)) {
                            OutlinedButton(
                                onClick = { onViewRawReply(rawInfo) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 34.dp)
                                    .testTag("scan_view_raw_reply_btn_${photo.id}")
                            ) {
                                Text(
                                    text = if (photo.isOfflineRead) {
                                        str(R.string.scan_view_raw_text)
                                    } else {
                                        str(R.string.scan_view_raw_reply)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (!photo.isOfflineRead && isZero && !isTruncated && !photo.splitPage && !isReading) {
                            OutlinedButton(
                                onClick = onEnableSplitAndRetry,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 34.dp)
                            ) {
                                Text(
                                    text = str(R.string.scan_split_page),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onRotate90,
                    enabled = !isReading,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.RotateRight,
                        contentDescription = str(R.string.scan_rotate_90),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onCropPhoto,
                    enabled = !isReading,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("scan_crop_photo_${photo.id}")
                ) {
                    Icon(
                        Icons.Outlined.Crop,
                        contentDescription = str(R.string.scan_crop_photo),
                        tint = if (photo.cropRect != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onRemove,
                    enabled = !isReading,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = str(R.string.scan_remove_photo),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (hasAnyError && !isReading) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (activeThumbError != null) {
                                thumbRetryNonce += 1
                            }
                            if (photo.status == PageReadStatus.ERROR) {
                                onRetry()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 36.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = str(R.string.scan_try_again),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                    TextButton(
                        onClick = onRemove,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 34.dp)
                    ) {
                        Text(
                            text = str(R.string.scan_remove_photo),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RawGeminiReplyDialog(
    rawReplyInfo: GeminiRawReplyInfo,
    onCopiedDetails: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val scrollState = rememberScrollState()
    val isOfflineOcr = rawReplyInfo.modelUsed.contains("Offline", ignoreCase = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isOfflineOcr) str(R.string.scan_raw_ocr_title) else str(R.string.scan_raw_reply_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (rawReplyInfo.modelUsed.isNotBlank()) {
                    Text(
                        text = str(R.string.scan_model_used_fmt, rawReplyInfo.modelUsed),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMono
                    )
                }
                if (rawReplyInfo.maxOutputTokensUsed > 0) {
                    Text(
                        text = "maxOutputTokens: ${rawReplyInfo.maxOutputTokensUsed}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMono
                    )
                }
                if (rawReplyInfo.finishReason.isNotBlank()) {
                    Text(
                        text = "finishReason: ${rawReplyInfo.finishReason}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMono,
                        color = if (rawReplyInfo.wasTruncated) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
                if (rawReplyInfo.blockReason.isNotBlank()) {
                    Text(
                        text = "blockReason: ${rawReplyInfo.blockReason}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMono,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                val tokenSummary = listOfNotNull(
                    rawReplyInfo.promptTokenCount?.let { "prompt=$it" },
                    rawReplyInfo.candidatesTokenCount?.let { "output=$it" },
                    rawReplyInfo.thoughtsTokenCount?.let { "thoughts=$it" },
                    rawReplyInfo.totalTokenCount?.let { "total=$it" }
                ).joinToString(" • ")
                if (tokenSummary.isNotBlank()) {
                    Text(
                        text = "Tokens: $tokenSummary",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
                SelectionContainer {
                    Text(
                        text = rawReplyInfo.rawText.ifBlank { "(Empty raw text)" },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMono
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(rawReplyInfo.toCopyableText()))
                    onCopiedDetails()
                }
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(str(R.string.scan_copy_details))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.close)) }
        }
    )
}

@Composable
fun AvailableGeminiModelsDialog(
    state: GeminiAvailableModelsState,
    currentModel: String,
    onSelectModel: (String) -> Unit,
    onCopiedDetails: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    when (state) {
        GeminiAvailableModelsState.Idle -> Unit
        GeminiAvailableModelsState.Loading -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(str(R.string.gemini_available_models_title)) },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Text(str(R.string.gemini_loading_models))
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
                }
            )
        }
        is GeminiAvailableModelsState.Error -> {
            val detail = state.errorDetail
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(str(R.string.gemini_available_models_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = detail.summary,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (detail.httpStatus != null || detail.errorStatus.isNotBlank()) {
                            Text(
                                text = listOfNotNull(
                                    detail.httpStatus?.let { "HTTP $it" },
                                    detail.errorStatus.takeIf { it.isNotBlank() }
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = JetBrainsMono
                            )
                        }
                        if (detail.errorMessage.isNotBlank()) {
                            Text(
                                text = detail.errorMessage,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(detail.toCopyableText()))
                                onCopiedDetails()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(str(R.string.scan_copy_details))
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text(str(R.string.close)) }
                }
            )
        }
        is GeminiAvailableModelsState.Loaded -> {
            val models = state.models
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(str(R.string.gemini_available_models_title)) },
                text = {
                    if (models.isEmpty()) {
                        Text(str(R.string.gemini_no_models_found))
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(models, key = { it.id }) { option ->
                                val isCurrent = option.id.equals(currentModel.trim(), ignoreCase = true)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    onClick = { onSelectModel(option.id) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("gemini_model_option_${option.id}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = option.id,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isCurrent) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                        if (option.displayName.isNotBlank() &&
                                            !option.displayName.equals(option.id, ignoreCase = true)
                                        ) {
                                            Text(
                                                text = option.displayName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text(str(R.string.close)) }
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun ScanPatientReviewCard(
    index: Int,
    entry: MergedPatientEntry,
    totalRowCount: Int,
    previewResult: CommissionEngine.EntryCommissionResult,
    afterMergePreview: AfterMergePreview? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongPressRow: () -> Unit = {},
    onToggleRowSelected: () -> Unit = {},
    onNameChange: (String) -> Unit,
    onAgeChange: (String) -> Unit,
    onMobileChange: (String) -> Unit,
    onGenderChange: (Gender?) -> Unit,
    onSelectCandidateDoctor: (DoctorEntity) -> Unit,
    onOpenDoctorPicker: () -> Unit,
    onSetBulkCommissionForDoctor: (DoctorEntity) -> Unit,
    onSelectTargetEntry: (String) -> Unit,
    onSelectMergeAction: (ScanMergeAction?) -> Unit,
    onSelectCandidateTest: (String, TestCatalogEntity) -> Unit,
    onPickTestForLine: (String) -> Unit,
    onTestPriceChange: (String, Long) -> Unit,
    onManualCommissionChange: (String, CommissionRateType, Long, String, Boolean) -> Unit,
    onResetCommissionToAuto: (String) -> Unit,
    onRemoveTestLine: (String) -> Unit,
    onMoveTestClick: (String) -> Unit = {},
    onAddTestClick: () -> Unit,
    onSplitClick: () -> Unit,
    onDifferentPersonClick: () -> Unit = {},
    onMergeClick: () -> Unit,
    onRemoveRowClick: () -> Unit,
    onReceivedTotalChange: (String) -> Unit = {},
    onAllocationModeChange: (com.example.domain.PriceAllocationMode) -> Unit = {},
    onResetToListPrices: () -> Unit = {},
    onRestoreRemovedTest: (String) -> Unit = {}
) {
    var showRestoreRemovedDialog by remember(entry.id) { mutableStateOf(false) }
    val hasIssue = entry.hasProblem
    val classification = entry.existingMatch.classification
    val selectedCandidate = entry.existingMatch.selectedCandidate
    val isRowMerged = entry.isCrossPageMerged || entry.isMergeAction || entry.canSplit
    val cardBorderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        hasIssue -> MaterialTheme.colorScheme.error
        isRowMerged -> MedicoEmerald
        entry.sameNameCheck || entry.needsCheck || classification == ExistingMatchClassification.TRUE_DUPLICATE -> MedicoAmberTertiary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val leftAccentColor = when {
        isRowMerged -> MedicoEmerald
        entry.sameNameCheck || entry.needsCheck -> MedicoAmberTertiary
        else -> null
    }
    val lineResultById = remember(previewResult) {
        previewResult.lineResults.associateBy { it.tempLineId }
    }
    val matchedDoctor = (entry.doctorMatch as? DoctorMatchResult.Matched)?.doctor
    val isSelfDoctor = entry.doctorMatch is DoctorMatchResult.Self

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = when {
            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            entry.isSkippedAction -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.surface
        },
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(if (isSelected) 2.dp else 1.dp, cardBorderColor, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .drawBehind {
                if (leftAccentColor != null) {
                    drawRect(
                        color = leftAccentColor,
                        topLeft = Offset.Zero,
                        size = Size(width = 5.dp.toPx(), height = size.height)
                    )
                }
            }
            .combinedClickable(
                onClick = { if (isSelectionMode) onToggleRowSelected() },
                onLongClick = onLongPressRow
            )
            .testTag("scan_review_card_${entry.id}")
    ) {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Card Header: Checkbox (selection mode), Row #, status badges, Split, Merge, Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isSelectionMode) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onToggleRowSelected() },
                            modifier = Modifier
                                .size(24.dp)
                                .testTag("scan_row_select_checkbox_${entry.id}")
                        )
                    }
                    Text(
                        text = "#${index + 1}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        fontFamily = JetBrainsMono
                    )
                    if (hasIssue) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("scan_red_check_badge_${entry.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.ErrorOutline,
                                    contentDescription = str(R.string.scan_check_badge),
                                    tint = MaterialTheme.colorScheme.onError,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = str(R.string.scan_check_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onError
                                )
                            }
                        }
                    }
                    if (entry.sameNameCheck) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MedicoAmberTertiary.copy(alpha = 0.22f),
                            modifier = Modifier.testTag("scan_same_name_check_badge_${entry.id}")
                        ) {
                            Text(
                                text = str(R.string.scan_same_name_check),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MedicoAmberTertiary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (entry.isCrossPageMerged || entry.canSplit) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MedicoEmerald.copy(alpha = 0.16f),
                            modifier = Modifier.testTag("scan_cross_merged_badge_${entry.id}")
                        ) {
                            Text(
                                text = if (entry.isCrossPageMerged) {
                                    str(R.string.scan_badge_merged_usg_path)
                                } else {
                                    str(R.string.scan_badge_merged)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MedicoEmerald,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    when {
                        entry.isMergeAction && selectedCandidate != null -> {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MedicoEmerald.copy(alpha = 0.16f),
                                modifier = Modifier.testTag("scan_match_badge_${entry.id}")
                            ) {
                                Text(
                                    text = str(R.string.scan_badge_will_merge_serial_fmt, selectedCandidate.serialNo),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MedicoEmerald,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        classification == ExistingMatchClassification.TRUE_DUPLICATE &&
                            entry.mergeAction != ScanMergeAction.SAVE_AS_NEW -> {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MedicoAmberTertiary.copy(alpha = 0.2f),
                                modifier = Modifier.testTag("scan_match_badge_${entry.id}")
                            ) {
                                Text(
                                    text = str(R.string.scan_badge_already_entered),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MedicoAmberTertiary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        classification == ExistingMatchClassification.UNSURE && !hasIssue -> {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("scan_match_badge_${entry.id}")
                            ) {
                                Text(
                                    text = str(R.string.scan_check_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onError,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        entry.mergeAction == ScanMergeAction.SAVE_AS_NEW -> {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.testTag("scan_match_badge_${entry.id}")
                            ) {
                                Text(
                                    text = str(R.string.scan_action_save_new),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        entry.isSkippedAction -> {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.testTag("scan_match_badge_${entry.id}")
                            ) {
                                Text(
                                    text = str(R.string.scan_badge_skipped),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    if (entry.needsCheck && !hasIssue && classification != ExistingMatchClassification.UNSURE) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MedicoAmberTertiary.copy(alpha = 0.2f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.WarningAmber,
                                    contentDescription = str(R.string.scan_check_badge),
                                    tint = MedicoAmberTertiary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = str(R.string.scan_check_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MedicoAmberTertiary
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (entry.canSplit) {
                        TextButton(
                            onClick = onSplitClick,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("scan_split_btn_${entry.id}")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.CallSplit,
                                contentDescription = str(R.string.scan_split_row),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(str(R.string.scan_split_row), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (totalRowCount > 1) {
                        TextButton(
                            onClick = onMergeClick,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("scan_merge_btn_${entry.id}")
                        ) {
                            Icon(
                                Icons.Outlined.Merge,
                                contentDescription = str(R.string.scan_merge_row),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(str(R.string.scan_merge_row), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    IconButton(
                        onClick = onRemoveRowClick,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("scan_delete_row_btn_${entry.id}")
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = str(R.string.delete_action),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Merge reason line + Split/Save as new/Skip/Different person actions for cross-page merged rows
            if (isRowMerged || !entry.mergeReason.isNullOrBlank()) {
                val reasonToShow = entry.mergeReason
                    ?: entry.existingMatch.selectedCandidate?.matchReason
                if (!reasonToShow.isNullOrBlank()) {
                    Text(
                        text = reasonToShow,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MedicoEmerald,
                        modifier = Modifier.testTag("scan_merge_reason_${entry.id}")
                    )
                }
                if (entry.canSplit && !entry.existingMatch.isMatched) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = entry.mergeAction == ScanMergeAction.SAVE_AS_NEW,
                            onClick = { onSelectMergeAction(ScanMergeAction.SAVE_AS_NEW) },
                            label = { Text(str(R.string.scan_action_save_new)) },
                            modifier = Modifier.testTag("scan_action_save_new_${entry.id}")
                        )
                        FilterChip(
                            selected = entry.mergeAction == ScanMergeAction.SKIP,
                            onClick = { onSelectMergeAction(ScanMergeAction.SKIP) },
                            label = { Text(str(R.string.scan_action_skip)) },
                            modifier = Modifier.testTag("scan_action_skip_${entry.id}")
                        )
                        OutlinedButton(
                            onClick = onDifferentPersonClick,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("scan_diff_person_btn_${entry.id}")
                        ) {
                            Text(str(R.string.scan_different_person), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Repeated tests removed note (never hidden silently)
            if (entry.removedDuplicateTestNames.isNotEmpty()) {
                val droppedCsv = entry.removedDuplicateTestNames.joinToString(", ")
                Text(
                    text = if (entry.removedDuplicateTestNames.size == 1) {
                        str(R.string.scan_repeated_test_removed_one_fmt, droppedCsv)
                    } else {
                        str(R.string.scan_repeated_tests_removed_many_fmt, entry.removedDuplicateTestNames.size, droppedCsv)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MedicoAmberTertiary,
                    modifier = Modifier.testTag("scan_removed_dup_tests_${entry.id}")
                )
            }

            // User-removed tests note ("1 test removed: CBC") + Undo + Restore dialog
            if (entry.removedTests.isNotEmpty()) {
                val removedNames = entry.removedTestDisplayNames
                val removedCsv = removedNames.joinToString(", ")
                val noteText = if (removedNames.size == 1) {
                    str(R.string.scan_preview_test_removed_one_fmt, removedCsv)
                } else {
                    str(R.string.scan_preview_tests_removed_many_fmt, removedNames.size, removedCsv)
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = noteText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MedicoAmberTertiary,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .testTag("scan_removed_tests_note_${entry.id}")
                    )
                    TextButton(
                        onClick = { onRestoreRemovedTest(entry.removedTests.last().removedId) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("scan_removed_tests_undo_${entry.id}")
                    ) {
                        Text(str(R.string.undo_action), fontWeight = FontWeight.Bold)
                    }
                    TextButton(
                        onClick = { showRestoreRemovedDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("scan_restore_removed_btn_${entry.id}")
                    ) {
                        Text(str(R.string.scan_restore_removed_tests_btn))
                    }
                }
            }

            // Preview-added tests note ("1 test added: CBC")
            if (entry.addedPreviewTestNames.isNotEmpty()) {
                val addedNames = entry.addedPreviewTestNames
                val addedCsv = addedNames.joinToString(", ")
                Text(
                    text = if (addedNames.size == 1) {
                        str(R.string.scan_preview_test_added_one_fmt, addedCsv)
                    } else {
                        str(R.string.scan_preview_tests_added_many_fmt, addedNames.size, addedCsv)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MedicoEmerald,
                    modifier = Modifier.testTag("scan_added_tests_note_${entry.id}")
                )
            }

            // Existing Entry Match Card + Target Chips + Merge/Save as new/Skip actions + Preview
            if (entry.existingMatch.isMatched) {
                val cardBg = when {
                    selectedCandidate?.isMonthLocked == true -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    classification == ExistingMatchClassification.MERGE_CANDIDATE -> MedicoEmerald.copy(alpha = 0.10f)
                    classification == ExistingMatchClassification.UNSURE || selectedCandidate == null -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                    else -> MedicoAmberTertiary.copy(alpha = 0.12f)
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cardBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_existing_match_card_${entry.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (entry.existingMatch.candidates.size > 1) {
                            Text(
                                text = str(R.string.scan_pick_existing_target),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                entry.existingMatch.candidates.forEach { cand ->
                                    val testsText = cand.existingTestNames.joinToString(", ").ifBlank { "-" }
                                    FilterChip(
                                        selected = cand.entryId == selectedCandidate?.entryId,
                                        onClick = { onSelectTargetEntry(cand.entryId) },
                                        label = {
                                            Text(
                                                text = "#${cand.serialNo} • $testsText • ${MoneyUtils.formatPaise(cand.existingTotalPaise)}",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag("scan_target_chip_${entry.id}_${cand.serialNo}")
                                    )
                                }
                            }
                        }

                        if (selectedCandidate == null) {
                            Text(
                                text = str(R.string.scan_pick_target_hint),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            val existingTestsDesc = selectedCandidate.existingTestNames.joinToString(", ").ifBlank { "-" }
                            Text(
                                text = str(
                                    R.string.scan_existing_card_fmt,
                                    selectedCandidate.serialNo,
                                    existingTestsDesc,
                                    MoneyUtils.formatPaise(selectedCandidate.existingTotalPaise),
                                    MoneyUtils.formatPaise(selectedCandidate.existingCommissionPaise)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            if (!selectedCandidate.unsureReason.isNullOrBlank()) {
                                Text(
                                    text = "${selectedCandidate.unsureReason} — ${str(R.string.scan_unsure_resolve_hint)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            if (selectedCandidate.isMonthLocked) {
                                Text(
                                    text = str(R.string.scan_month_locked_merge_msg),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.testTag("scan_locked_merge_msg_${entry.id}")
                                )
                            }

                            if (selectedCandidate.duplicateLineIds.isNotEmpty() && entry.isMergeAction) {
                                val repeatedNames = entry.tests
                                    .filter { it.lineId in selectedCandidate.duplicateLineIds }
                                    .joinToString(", ") { it.matchedTest?.name ?: it.rawTestName }
                                if (repeatedNames.isNotBlank()) {
                                    Text(
                                        text = str(R.string.scan_will_skip_repeated_fmt, repeatedNames),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MedicoAmberTertiary,
                                        modifier = Modifier.testTag("scan_will_skip_repeated_${entry.id}")
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = entry.isMergeAction,
                                enabled = selectedCandidate != null &&
                                    !selectedCandidate.isMonthLocked &&
                                    selectedCandidate.newLineIds.isNotEmpty(),
                                onClick = { onSelectMergeAction(ScanMergeAction.MERGE) },
                                label = { Text(str(R.string.scan_action_merge_existing)) },
                                modifier = Modifier.testTag("scan_action_merge_${entry.id}")
                            )
                            FilterChip(
                                selected = entry.mergeAction == ScanMergeAction.SAVE_AS_NEW,
                                onClick = { onSelectMergeAction(ScanMergeAction.SAVE_AS_NEW) },
                                label = { Text(str(R.string.scan_action_save_new)) },
                                modifier = Modifier.testTag("scan_action_save_new_${entry.id}")
                            )
                            FilterChip(
                                selected = entry.mergeAction == ScanMergeAction.SKIP,
                                onClick = { onSelectMergeAction(ScanMergeAction.SKIP) },
                                label = { Text(str(R.string.scan_action_skip)) },
                                modifier = Modifier.testTag("scan_action_skip_${entry.id}")
                            )
                            if (selectedCandidate != null) {
                                OutlinedButton(
                                    onClick = onDifferentPersonClick,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .heightIn(min = 40.dp)
                                        .testTag("scan_diff_person_btn_${entry.id}")
                                ) {
                                    Text(str(R.string.scan_different_person), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        if (afterMergePreview != null && selectedCandidate != null && !selectedCandidate.isMonthLocked) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = str(
                                        R.string.scan_after_merge_fmt,
                                        afterMergePreview.totalTestCount,
                                        MoneyUtils.formatPaise(afterMergePreview.totalAmountPaise),
                                        MoneyUtils.formatPaise(afterMergePreview.totalCommissionPaise)
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = MedicoEmerald,
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                        .testTag("scan_after_merge_preview_${entry.id}")
                                )
                            }
                        }
                    }
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = entry.mergeAction == ScanMergeAction.SAVE_AS_NEW,
                        onClick = {
                            val next = if (entry.mergeAction == ScanMergeAction.SAVE_AS_NEW && !entry.needsCheck) {
                                null
                            } else {
                                ScanMergeAction.SAVE_AS_NEW
                            }
                            onSelectMergeAction(next)
                        },
                        label = { Text(str(R.string.scan_action_save_new)) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("scan_action_save_new_${entry.id}")
                    )
                    FilterChip(
                        selected = entry.mergeAction == ScanMergeAction.SKIP,
                        onClick = {
                            val next = if (entry.mergeAction == ScanMergeAction.SKIP) {
                                null
                            } else {
                                ScanMergeAction.SKIP
                            }
                            onSelectMergeAction(next)
                        },
                        label = { Text(str(R.string.scan_action_skip)) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("scan_action_skip_${entry.id}")
                    )
                }
            }

            if (!entry.checkReason.isNullOrBlank()) {
                Text(
                    text = entry.checkReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (entry.unresolvedCrossPageCheck) MaterialTheme.colorScheme.error else MedicoAmberTertiary
                )
            }
            if (entry.patientName.isBlank()) {
                Text(
                    text = str(R.string.scan_empty_name_reason),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (entry.tests.isEmpty()) {
                Text(
                    text = str(R.string.scan_no_tests_reason),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // Patient Name + Age Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = entry.patientName,
                    onValueChange = onNameChange,
                    label = { Text(str(R.string.patient_name)) },
                    isError = entry.patientName.isBlank(),
                    singleLine = true,
                    modifier = Modifier.weight(2.2f)
                )
                OutlinedTextField(
                    value = entry.age,
                    onValueChange = onAgeChange,
                    label = { Text(str(R.string.patient_age)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // Optional Patient Mobile
            OutlinedTextField(
                value = entry.patientMobile,
                onValueChange = onMobileChange,
                label = { Text(str(R.string.patient_mobile)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scan_mobile_input_${entry.id}")
            )

            // Optional Gender pills (default empty / null)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${str(R.string.patient_gender)}:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                listOf(
                    Gender.MALE to str(R.string.gender_male),
                    Gender.FEMALE to str(R.string.gender_female),
                    Gender.OTHER to str(R.string.gender_other)
                ).forEach { (g, label) ->
                    FilterChip(
                        selected = entry.gender == g,
                        onClick = { onGenderChange(if (entry.gender == g) null else g) },
                        label = { Text(label) }
                    )
                }
            }

            // Referring Doctor section
            DoctorResolutionBlock(
                doctorMatch = entry.doctorMatch,
                rawDoctorName = entry.rawDoctorName,
                onSelectCandidate = onSelectCandidateDoctor,
                onOpenDoctorPicker = onOpenDoctorPicker
            )

            if (matchedDoctor != null) {
                OutlinedButton(
                    onClick = { onSetBulkCommissionForDoctor(matchedDoctor) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_bulk_doctor_comm_btn_${entry.id}")
                ) {
                    Text(str(R.string.scan_set_doctor_comm_btn))
                }
            }

            HorizontalDivider()

            // Tests list
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${str(R.string.tests_performed)} (${entry.tests.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = onAddTestClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(str(R.string.add_test).removePrefix("+ "))
                }
            }

            if (entry.tests.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = str(R.string.scan_empty_row_remove_prompt),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error
                    )
                    OutlinedButton(
                        onClick = onRemoveRowClick,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("scan_empty_remove_btn_${entry.id}")
                    ) {
                        Text(str(R.string.scan_remove_row), color = MaterialTheme.colorScheme.error)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val showSourcePageBadge = entry.canSplit || entry.isCrossPageMerged
                    val duplicateLineIds = entry.existingMatch.duplicateLineIds
                    entry.tests.forEach { line ->
                        ScannedTestLineEditor(
                            line = line,
                            linePreview = lineResultById[line.lineId],
                            isSelfDoctor = isSelfDoctor,
                            showSourcePageBadge = showSourcePageBadge,
                            isAlreadyEntered = line.lineId in duplicateLineIds,
                            canMoveTest = totalRowCount > 1,
                            onSelectCandidateTest = { picked -> onSelectCandidateTest(line.lineId, picked) },
                            onPickTest = { onPickTestForLine(line.lineId) },
                            onPriceChange = { newPaise -> onTestPriceChange(line.lineId, newPaise) },
                            onManualCommissionChange = { mType, mVal, rawTxt, hasErr ->
                                onManualCommissionChange(line.lineId, mType, mVal, rawTxt, hasErr)
                            },
                            onResetCommissionToAuto = { onResetCommissionToAuto(line.lineId) },
                            onMoveTest = { onMoveTestClick(line.lineId) },
                            onRemove = { onRemoveTestLine(line.lineId) }
                        )
                    }
                }
            }

            if (entry.linesEffectiveForSave.isNotEmpty() && !entry.isSkippedAction) {
                val rowAllocResult = remember(
                    entry.linesEffectiveForSave,
                    entry.receivedTotalText,
                    entry.receivedTotalPaise,
                    entry.allocationMode,
                    entry.lockedLineIds
                ) {
                    entry.allocationResult()
                }
                com.example.ui.components.PriceAllocationPanel(
                    previewLines = entry.linesEffectiveForSave.map { l ->
                        com.example.ui.components.PricePreviewLine(
                            lineId = l.lineId,
                            testName = l.matchedTest?.name ?: l.rawTestName,
                            listPricePaise = l.listPricePaise.coerceAtLeast(0L),
                            adjustedPricePaise = l.entryPricePaise.coerceAtLeast(0L),
                            isLocked = l.isPriceLocked || l.lineId in rowAllocResult.lockedLineIds
                        )
                    },
                    allocationResult = rowAllocResult,
                    receivedTotalText = entry.receivedTotalText,
                    allocationMode = entry.allocationMode,
                    totalCommissionPaise = previewResult.totalCommissionPaise,
                    resplitNote = entry.resplitNote,
                    testTagPrefix = "scan_alloc_${entry.id}",
                    onReceivedTotalTextChange = onReceivedTotalChange,
                    onAllocationModeChange = onAllocationModeChange,
                    onResetToListPrices = onResetToListPrices
                )
            }

            // Live Total & Commission footer
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${str(R.string.total_billed)}: ${MoneyUtils.formatPaise(previewResult.finalCollectedPaise)}",
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${str(R.string.total_commission)}: ${MoneyUtils.formatPaise(previewResult.totalCommissionPaise)}",
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        color = MedicoEmerald
                    )
                }
            }
        }
    }

    if (showRestoreRemovedDialog && entry.removedTests.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showRestoreRemovedDialog = false },
            title = { Text(str(R.string.scan_restore_removed_tests_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    entry.removedTests.forEach { rem ->
                        val tName = (rem.line.matchedTest?.name ?: rem.line.rawTestName).ifBlank { "Test" }
                        val deptTag = if (rem.line.pageType == RegisterPageType.USG) {
                            str(R.string.scan_source_page_usg)
                        } else {
                            str(R.string.scan_source_page_path)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "$deptTag • $tName",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = MoneyUtils.formatPaise(rem.line.entryPricePaise),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMono,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        onRestoreRemovedTest(rem.removedId)
                                        if (entry.removedTests.size <= 1) {
                                            showRestoreRemovedDialog = false
                                        }
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("scan_restore_removed_item_${rem.removedId}")
                                ) {
                                    Text(str(R.string.scan_restore_action), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showRestoreRemovedDialog = false }) {
                    Text(str(R.string.close))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoctorResolutionBlock(
    doctorMatch: DoctorMatchResult,
    rawDoctorName: String,
    onSelectCandidate: (DoctorEntity) -> Unit,
    onOpenDoctorPicker: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val statusLabel: String
        val isError: Boolean
        val isWarning: Boolean
        when (doctorMatch) {
            is DoctorMatchResult.Matched -> {
                val clinicSuffix = if (doctorMatch.doctor.clinic.isNotBlank()) " (${doctorMatch.doctor.clinic})" else ""
                statusLabel = "${doctorMatch.doctor.name}$clinicSuffix"
                isError = false
                isWarning = false
            }
            DoctorMatchResult.Self -> {
                statusLabel = str(R.string.self_no_doctor)
                isError = false
                isWarning = false
            }
            is DoctorMatchResult.ChooseDoctor -> {
                statusLabel = "${str(R.string.scan_choose_doctor)}: ${doctorMatch.rawName}"
                isError = false
                isWarning = true
            }
            is DoctorMatchResult.NotMatched -> {
                val rawInfo = if (doctorMatch.rawName.isNotBlank()) " (${doctorMatch.rawName})" else ""
                statusLabel = "${str(R.string.scan_not_matched)}$rawInfo"
                isError = true
                isWarning = false
            }
        }

        val containerColor = when {
            isError -> MaterialTheme.colorScheme.errorContainer
            isWarning -> MedicoAmberTertiary.copy(alpha = 0.16f)
            else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        }
        val textColor = when {
            isError -> MaterialTheme.colorScheme.error
            isWarning -> MedicoAmberTertiary
            else -> MaterialTheme.colorScheme.onSecondaryContainer
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = containerColor,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenDoctorPicker)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str(R.string.referring_doctor),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor
                    )
                    if (rawDoctorName.isNotBlank() && doctorMatch is DoctorMatchResult.Matched &&
                        !doctorMatch.doctor.name.equals(rawDoctorName.trim(), ignoreCase = true)
                    ) {
                        Text(
                            text = rawDoctorName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = str(R.string.edit_action),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (doctorMatch is DoctorMatchResult.ChooseDoctor) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                doctorMatch.candidates.forEach { candidate ->
                    val label = if (candidate.clinic.isNotBlank()) {
                        "${candidate.name} (${candidate.clinic})"
                    } else {
                        candidate.name
                    }
                    FilterChip(
                        selected = false,
                        onClick = { onSelectCandidate(candidate) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScannedTestLineEditor(
    line: MatchedTestLine,
    linePreview: CommissionEngine.TestLineCommissionResult?,
    isSelfDoctor: Boolean,
    showSourcePageBadge: Boolean = false,
    isAlreadyEntered: Boolean = false,
    canMoveTest: Boolean = false,
    onSelectCandidateTest: (TestCatalogEntity) -> Unit,
    onPickTest: () -> Unit,
    onPriceChange: (Long) -> Unit,
    onManualCommissionChange: (CommissionRateType, Long, String, Boolean) -> Unit,
    onResetCommissionToAuto: () -> Unit,
    onMoveTest: () -> Unit = {},
    onRemove: () -> Unit
) {
    var priceText by remember(line.lineId, line.matchedTest?.id) {
        mutableStateOf(MoneyUtils.paiseToEditableRupees(line.entryPricePaise))
    }
    LaunchedEffect(line.entryPricePaise) {
        val currentParsed = MoneyUtils.parseRupeesToPaise(priceText)
        if (currentParsed != line.entryPricePaise) {
            priceText = MoneyUtils.paiseToEditableRupees(line.entryPricePaise)
        }
    }
    var selectedUnit by remember(line.lineId) {
        mutableStateOf(
            if (line.manualCommissionType == CommissionRateType.PERCENT) CommissionRateType.PERCENT
            else CommissionRateType.FIXED
        )
    }
    LaunchedEffect(line.manualCommissionType) {
        if (line.manualCommissionType != CommissionRateType.NONE) {
            selectedUnit = line.manualCommissionType
        }
    }

    val matchedTest = line.matchedTest
    val chooseTestCandidates = (line.matchResult as? TestMatchResult.ChooseTest)?.candidates.orEmpty()
    val autoHintPaise = linePreview?.autoCommissionPaise ?: 0L
    val isManualActive = !isSelfDoctor && linePreview?.commissionSource == CommissionSource.MANUAL
    val errExceeds = str(R.string.commission_exceeds_price_error)
    val errNegative = str(R.string.commission_negative_error)
    val errInvalid = str(R.string.commission_invalid_error)
    val commErrorText: String? = when {
        isSelfDoctor || matchedTest == null -> null
        line.manualCommissionInputText.isBlank() && !line.hasCommissionInputError -> null
        else -> {
            val parsed = CommissionEngine.parseManualRateInput(line.manualCommissionInputText, selectedUnit)
            if (parsed == null) {
                errInvalid
            } else {
                when (CommissionEngine.validateLineManualCommission(line.entryPricePaise, selectedUnit, parsed)) {
                    CommissionEngine.LineCommissionValidation.Valid -> null
                    CommissionEngine.LineCommissionValidation.Negative -> errNegative
                    is CommissionEngine.LineCommissionValidation.ExceedsPrice -> errExceeds
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = when {
                    matchedTest == null && chooseTestCandidates.isNotEmpty() -> MedicoAmberTertiary.copy(alpha = 0.16f)
                    matchedTest == null -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                },
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onPickTest),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (matchedTest != null) {
                    FlowRow(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DepartmentBadge(department = matchedTest.department)
                        if (showSourcePageBadge) {
                            SourcePageOriginBadge(pageType = line.pageType, lineId = line.lineId)
                        }
                        Text(
                            text = matchedTest.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        if (line.isAddedInPreview) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MedicoEmerald.copy(alpha = 0.16f),
                                modifier = Modifier.testTag("scan_test_added_tag_${line.lineId}")
                            ) {
                                Text(
                                    text = str(R.string.scan_preview_added_tag),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MedicoEmerald,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (isManualActive) {
                            ManualCommissionBadge()
                        }
                        if (line.isPriceLocked) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = str(R.string.price_locked_tag),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (isAlreadyEntered) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MedicoAmberTertiary.copy(alpha = 0.2f),
                                modifier = Modifier.testTag("scan_test_already_entered_${line.lineId}")
                            ) {
                                Text(
                                    text = str(R.string.scan_badge_already_entered),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MedicoAmberTertiary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    if (line.listPricePaise != line.entryPricePaise) {
                        Text(
                            text = "List ${MoneyUtils.formatPaise(line.listPricePaise)} -> ${MoneyUtils.formatPaise(line.entryPricePaise)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMono,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (!line.rawTestName.equals(matchedTest.name, ignoreCase = true)) {
                        Text(
                            text = line.rawTestName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else if (chooseTestCandidates.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (showSourcePageBadge) {
                            SourcePageOriginBadge(pageType = line.pageType, lineId = line.lineId)
                        }
                        Text(
                            text = "${str(R.string.scan_choose_test)}: ${line.rawTestName}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MedicoAmberTertiary
                        )
                    }
                    Text(
                        text = str(R.string.pick_test),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (showSourcePageBadge) {
                            SourcePageOriginBadge(pageType = line.pageType, lineId = line.lineId)
                        }
                        Text(
                            text = "${str(R.string.scan_not_matched)}: ${line.rawTestName}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        text = str(R.string.pick_test),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = str(R.string.delete_action),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (matchedTest == null && chooseTestCandidates.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                chooseTestCandidates.forEach { candidate ->
                    FilterChip(
                        selected = false,
                        onClick = { onSelectCandidateTest(candidate) },
                        label = { Text(candidate.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        }

        if (matchedTest != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { raw ->
                        priceText = raw
                        val parsed = MoneyUtils.parseRupeesToPaise(raw) ?: 0L
                        onPriceChange(parsed)
                    },
                    label = { Text(str(R.string.price_rs)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("scan_line_price_${line.lineId}")
                )
                OutlinedTextField(
                    value = if (isSelfDoctor) "" else line.manualCommissionInputText,
                    onValueChange = { raw ->
                        if (raw.isBlank()) {
                            onManualCommissionChange(CommissionRateType.NONE, 0L, "", false)
                        } else {
                            val parsed = CommissionEngine.parseManualRateInput(raw, selectedUnit)
                            if (parsed == null) {
                                onManualCommissionChange(selectedUnit, 0L, raw, true)
                            } else {
                                val valid = CommissionEngine.validateLineManualCommission(
                                    pricePaise = line.entryPricePaise,
                                    manualType = selectedUnit,
                                    manualValue = parsed
                                ) == CommissionEngine.LineCommissionValidation.Valid
                                onManualCommissionChange(selectedUnit, parsed, raw, !valid)
                            }
                        }
                    },
                    enabled = !isSelfDoctor,
                    isError = commErrorText != null,
                    label = {
                        Text(
                            if (selectedUnit == CommissionRateType.PERCENT) "${str(R.string.commission_label)} (%)"
                            else "${str(R.string.commission_label)} (₹)"
                        )
                    },
                    placeholder = {
                        Text(
                            text = if (isSelfDoctor) {
                                "₹0"
                            } else {
                                str(R.string.auto_commission_hint_fmt, MoneyUtils.formatPaise(autoHintPaise))
                            },
                            maxLines = 1
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1.1f)
                        .testTag("scan_line_comm_${line.lineId}")
                )
                CommissionUnitToggle(
                    selectedType = selectedUnit,
                    enabled = !isSelfDoctor,
                    onSelectType = { newUnit ->
                        if (newUnit == selectedUnit) return@CommissionUnitToggle
                        val oldUnit = selectedUnit
                        selectedUnit = newUnit
                        val curText = line.manualCommissionInputText
                        if (curText.isBlank()) {
                            return@CommissionUnitToggle
                        }
                        val oldParsed = CommissionEngine.parseManualRateInput(curText, oldUnit)
                        val curPaise = if (oldParsed != null && oldParsed >= 0L) {
                            CommissionEngine.computeManualLineCommissionPaise(line.entryPricePaise, oldUnit, oldParsed)
                        } else null
                        val convertedText = when {
                            curPaise == null -> ""
                            newUnit == CommissionRateType.FIXED -> MoneyUtils.paiseToEditableRupees(curPaise)
                            newUnit == CommissionRateType.PERCENT -> {
                                if (line.entryPricePaise > 0L) {
                                    val bps = ((curPaise * 10000L + line.entryPricePaise / 2L) / line.entryPricePaise).toInt()
                                    MoneyUtils.bpsToEditablePercent(bps)
                                } else "0"
                            }
                            else -> ""
                        }
                        if (convertedText.isBlank()) {
                            onManualCommissionChange(CommissionRateType.NONE, 0L, "", false)
                        } else {
                            val newParsed = CommissionEngine.parseManualRateInput(convertedText, newUnit) ?: 0L
                            val valid = CommissionEngine.validateLineManualCommission(
                                pricePaise = line.entryPricePaise,
                                manualType = newUnit,
                                manualValue = newParsed
                            ) == CommissionEngine.LineCommissionValidation.Valid
                            onManualCommissionChange(newUnit, newParsed, convertedText, !valid)
                        }
                    },
                    testTagPrefix = "scan_line_unit_${line.lineId}",
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            if (commErrorText != null) {
                Text(
                    text = commErrorText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("scan_line_comm_error_${line.lineId}")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val effectiveComm = linePreview?.commissionPaise ?: 0L
                val infoText = if (isSelfDoctor) {
                    "${str(R.string.commission_label)}: ₹0"
                } else {
                    "${str(R.string.commission_label)}: ${MoneyUtils.formatPaise(effectiveComm)} • ${
                        str(R.string.auto_commission_hint_fmt, MoneyUtils.formatPaise(autoHintPaise))
                    }"
                }
                Text(
                    text = infoText,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (!isSelfDoctor && (line.manualCommissionInputText.isNotBlank() || line.manualCommissionType != CommissionRateType.NONE)) {
                    TextButton(
                        onClick = onResetCommissionToAuto,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.testTag("scan_line_reset_auto_${line.lineId}")
                    ) {
                        Text(str(R.string.reset_to_auto), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (canMoveTest) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onMoveTest,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("scan_move_test_btn_${line.lineId}")
                ) {
                    Text(
                        text = str(R.string.scan_move_test_to),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun SetDoctorBulkCommissionDialog(
    doctor: DoctorEntity,
    onApply: (CommissionRateType, Long, String) -> Unit,
    onResetAllToAuto: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedUnit by remember(doctor.id) { mutableStateOf(CommissionRateType.FIXED) }
    var valueText by remember(doctor.id) { mutableStateOf("") }
    var localError by remember(doctor.id) { mutableStateOf<String?>(null) }
    val errNegative = str(R.string.commission_negative_error)
    val errInvalid = str(R.string.commission_invalid_error)
    val errPercentMax = str(R.string.commission_exceeds_price_error)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.scan_set_doctor_comm_title_fmt, doctor.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = valueText,
                        onValueChange = {
                            valueText = it
                            localError = null
                        },
                        label = {
                            Text(
                                if (selectedUnit == CommissionRateType.PERCENT) "${str(R.string.commission_label)} (%)"
                                else "${str(R.string.commission_label)} (₹)"
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        isError = localError != null,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("scan_bulk_comm_input")
                    )
                    CommissionUnitToggle(
                        selectedType = selectedUnit,
                        onSelectType = {
                            selectedUnit = it
                            localError = null
                        },
                        testTagPrefix = "scan_bulk_comm_unit"
                    )
                }
                if (localError != null) {
                    Text(
                        text = localError!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                TextButton(
                    onClick = {
                        onResetAllToAuto()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("scan_bulk_reset_auto_btn")
                ) {
                    Text(str(R.string.scan_reset_all_manual_btn))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = CommissionEngine.parseManualRateInput(valueText, selectedUnit)
                    when {
                        parsed == null || valueText.isBlank() -> localError = errInvalid
                        parsed < 0L -> localError = errNegative
                        selectedUnit == CommissionRateType.PERCENT && parsed > 10000L -> localError = errPercentMax
                        else -> {
                            onApply(selectedUnit, parsed, valueText.trim())
                            onDismiss()
                        }
                    }
                },
                modifier = Modifier.testTag("scan_bulk_apply_btn")
            ) {
                Text(str(R.string.scan_apply_all_btn))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(str(R.string.cancel))
            }
        }
    )
}

@Composable
fun MergeTargetPickerDialog(
    sourceEntry: MergedPatientEntry,
    candidates: List<MergedPatientEntry>,
    onPickTarget: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.scan_merge_with_title)) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(candidates, key = { it.id }) { target ->
                    val docLabel = when (val dm = target.doctorMatch) {
                        is DoctorMatchResult.Matched -> dm.doctor.name
                        DoctorMatchResult.Self -> str(R.string.self_no_doctor)
                        is DoctorMatchResult.ChooseDoctor -> dm.rawName
                        is DoctorMatchResult.NotMatched -> dm.rawName.ifBlank { str(R.string.scan_not_matched) }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        onClick = { onPickTarget(target.id) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "${target.patientName.ifBlank { "Unnamed" }} ${if (target.age.isNotBlank()) "(${target.age})" else ""}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$docLabel • ${target.tests.size} test(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
        }
    )
}

@Composable
internal fun SourcePageOriginBadge(
    pageType: RegisterPageType,
    lineId: String
) {
    val label = if (pageType == RegisterPageType.USG) {
        str(R.string.scan_source_page_usg)
    } else {
        str(R.string.scan_source_page_path)
    }
    val tint = if (pageType == RegisterPageType.USG) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tint.copy(alpha = 0.12f),
        modifier = Modifier
            .border(0.8.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .testTag("scan_test_source_page_$lineId")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = tint,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

