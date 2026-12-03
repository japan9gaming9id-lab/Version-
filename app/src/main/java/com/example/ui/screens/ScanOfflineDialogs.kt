package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.RegisterPageType
import com.example.scan.ColumnDividers
import com.example.scan.NormalizedCropRect
import com.example.scan.OfflineRegisterScanner
import com.example.scan.RegisterPagePhoto
import com.example.scan.ThumbnailLoadResult
import com.example.ui.theme.str
import kotlin.math.abs

private enum class CropDragTarget {
    LEFT, TOP, RIGHT, BOTTOM, MOVE
}

@Composable
fun RegisterCropDialog(
    photo: RegisterPagePhoto,
    onSaveCrop: (NormalizedCropRect?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var previewBitmap by remember(photo.id, photo.uriString, photo.rotationDegrees) {
        mutableStateOf<Bitmap?>(null)
    }
    var isLoading by remember(photo.id, photo.uriString, photo.rotationDegrees) {
        mutableStateOf(true)
    }
    var cropRect by remember(photo.id) {
        mutableStateOf((photo.cropRect ?: NormalizedCropRect()).sanitized())
    }

    LaunchedEffect(photo.id, photo.uriString, photo.rotationDegrees) {
        isLoading = true
        when (
            val res = OfflineRegisterScanner.loadEditablePreviewBitmap(
                context = context,
                uri = Uri.parse(photo.uriString),
                extraRotationDegrees = photo.rotationDegrees,
                cropRect = null,
                maxSidePx = 1280
            )
        ) {
            is ThumbnailLoadResult.Success -> previewBitmap = res.bitmap
            is ThumbnailLoadResult.Error -> previewBitmap = null
        }
        isLoading = false
    }

    DisposableEffect(photo.id, previewBitmap) {
        val toDispose = previewBitmap
        onDispose {
            if (toDispose != null && !toDispose.isRecycled) {
                toDispose.recycle()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.scan_crop_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = str(R.string.scan_crop_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val bmp = previewBitmap
                val aspect = if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                    bmp.width.toFloat() / bmp.height.toFloat()
                } else {
                    0.75f
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 220.dp, max = 380.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 0.85f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = str(R.string.scan_crop_title),
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }

                        var activeDragTarget by remember { mutableStateOf<CropDragTarget?>(null) }
                        var currentCropState by remember { mutableStateOf(cropRect) }
                        currentCropState = cropRect

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { startOffset ->
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            val h = size.height.toFloat().coerceAtLeast(1f)
                                            val cur = currentCropState
                                            val lPx = cur.left * w
                                            val tPx = cur.top * h
                                            val rPx = cur.right * w
                                            val bPx = cur.bottom * h
                                            val dists = listOf(
                                                CropDragTarget.LEFT to abs(startOffset.x - lPx),
                                                CropDragTarget.RIGHT to abs(startOffset.x - rPx),
                                                CropDragTarget.TOP to abs(startOffset.y - tPx),
                                                CropDragTarget.BOTTOM to abs(startOffset.y - bPx)
                                            )
                                            val closest = dists.minBy { it.second }
                                            activeDragTarget = if (closest.second <= 72f) {
                                                closest.first
                                            } else if (
                                                startOffset.x in lPx..rPx &&
                                                startOffset.y in tPx..bPx
                                            ) {
                                                CropDragTarget.MOVE
                                            } else {
                                                closest.first
                                            }
                                        },
                                        onDragEnd = { activeDragTarget = null },
                                        onDragCancel = { activeDragTarget = null },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            val h = size.height.toFloat().coerceAtLeast(1f)
                                            val dx = dragAmount.x / w
                                            val dy = dragAmount.y / h
                                            val cur = currentCropState
                                            val minSpan = 0.14f
                                            cropRect = when (activeDragTarget) {
                                                CropDragTarget.LEFT -> cur.copy(
                                                    left = (cur.left + dx).coerceIn(0f, cur.right - minSpan)
                                                )
                                                CropDragTarget.RIGHT -> cur.copy(
                                                    right = (cur.right + dx).coerceIn(cur.left + minSpan, 1f)
                                                )
                                                CropDragTarget.TOP -> cur.copy(
                                                    top = (cur.top + dy).coerceIn(0f, cur.bottom - minSpan)
                                                )
                                                CropDragTarget.BOTTOM -> cur.copy(
                                                    bottom = (cur.bottom + dy).coerceIn(cur.top + minSpan, 1f)
                                                )
                                                CropDragTarget.MOVE -> {
                                                    val cw = cur.right - cur.left
                                                    val ch = cur.bottom - cur.top
                                                    val nl = (cur.left + dx).coerceIn(0f, 1f - cw)
                                                    val nt = (cur.top + dy).coerceIn(0f, 1f - ch)
                                                    NormalizedCropRect(nl, nt, nl + cw, nt + ch)
                                                }
                                                null -> cur
                                            }
                                        }
                                    )
                                }
                        ) {
                            val w = size.width
                            val h = size.height
                            val l = cropRect.left * w
                            val t = cropRect.top * h
                            val r = cropRect.right * w
                            val b = cropRect.bottom * h
                            val dim = Color.Black.copy(alpha = 0.48f)

                            // Dim outside region
                            drawRect(dim, topLeft = Offset.Zero, size = Size(w, t))
                            drawRect(dim, topLeft = Offset(0f, b), size = Size(w, h - b))
                            drawRect(dim, topLeft = Offset(0f, t), size = Size(l, b - t))
                            drawRect(dim, topLeft = Offset(r, t), size = Size(w - r, b - t))

                            // Crop frame
                            drawRect(
                                color = Color.White,
                                topLeft = Offset(l, t),
                                size = Size(r - l, b - t),
                                style = Stroke(width = 3.dp.toPx())
                            )

                            // Midpoint edge handles
                            val handleR = 7.dp.toPx()
                            val handleColor = Color(0xFF00E676)
                            listOf(
                                Offset(l, (t + b) / 2f),
                                Offset(r, (t + b) / 2f),
                                Offset((l + r) / 2f, t),
                                Offset((l + r) / 2f, b)
                            ).forEach { pt ->
                                drawCircle(color = handleColor, radius = handleR, center = pt)
                                drawCircle(color = Color.White, radius = handleR, center = pt, style = Stroke(width = 2.dp.toPx()))
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { cropRect = NormalizedCropRect() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.scan_crop_reset))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveCrop(cropRect.takeUnless { it.isFullImage }) },
                modifier = Modifier.testTag("scan_crop_confirm_btn")
            ) {
                Text(str(R.string.confirm))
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
fun ColumnDividerSetupDialog(
    pageType: RegisterPageType,
    initialDividers: ColumnDividers,
    samplePhoto: RegisterPagePhoto?,
    isFirstTimeBeforeRead: Boolean,
    onConfirm: (ColumnDividers) -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var dividers by remember(pageType, initialDividers) { mutableStateOf(initialDividers.sanitized()) }
    var previewBitmap by remember(samplePhoto?.id, samplePhoto?.rotationDegrees, samplePhoto?.cropRect) {
        mutableStateOf<Bitmap?>(null)
    }
    var isLoading by remember(samplePhoto?.id) { mutableStateOf(samplePhoto != null) }

    LaunchedEffect(samplePhoto?.id, samplePhoto?.uriString, samplePhoto?.rotationDegrees, samplePhoto?.cropRect) {
        if (samplePhoto == null) {
            previewBitmap = null
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        when (
            val res = OfflineRegisterScanner.loadEditablePreviewBitmap(
                context = context,
                uri = Uri.parse(samplePhoto.uriString),
                extraRotationDegrees = samplePhoto.rotationDegrees,
                cropRect = samplePhoto.cropRect,
                maxSidePx = 1280
            )
        ) {
            is ThumbnailLoadResult.Success -> previewBitmap = res.bitmap
            is ThumbnailLoadResult.Error -> previewBitmap = null
        }
        isLoading = false
    }

    DisposableEffect(samplePhoto?.id, previewBitmap) {
        val toDispose = previewBitmap
        onDispose {
            if (toDispose != null && !toDispose.isRecycled) {
                toDispose.recycle()
            }
        }
    }

    val colName = str(R.string.scan_col_name)
    val colAge = str(R.string.scan_col_age)
    val colDoctor = str(R.string.scan_col_doctor)
    val colTests = str(R.string.scan_col_tests)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = str(R.string.scan_columns_setup_title_fmt, pageType.name),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = str(R.string.scan_columns_setup_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Legend pills matching the 4 zones
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        colName to Color(0xFF1E88E5),
                        colAge to Color(0xFFFB8C00),
                        colDoctor to Color(0xFF8E24AA),
                        colTests to Color(0xFF2E7D32)
                    ).forEach { (label, color) ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = color.copy(alpha = 0.16f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = color,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                                maxLines = 1
                            )
                        }
                    }
                }

                val bmp = previewBitmap
                val aspect = if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                    bmp.width.toFloat() / bmp.height.toFloat()
                } else {
                    0.78f
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 220.dp, max = 360.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 0.85f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = str(R.string.scan_adjust_columns),
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }

                        var activeLineIdx by remember { mutableIntStateOf(-1) }
                        var currentDivs by remember { mutableStateOf(dividers) }
                        currentDivs = dividers

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            val cur = currentDivs
                                            val xs = floatArrayOf(
                                                cur.nameEnd * w,
                                                cur.ageEnd * w,
                                                cur.doctorEnd * w
                                            )
                                            var bestIdx = 0
                                            var bestDist = Float.MAX_VALUE
                                            for (i in xs.indices) {
                                                val d = abs(offset.x - xs[i])
                                                if (d < bestDist) {
                                                    bestDist = d
                                                    bestIdx = i
                                                }
                                            }
                                            activeLineIdx = bestIdx
                                        },
                                        onDragEnd = { activeLineIdx = -1 },
                                        onDragCancel = { activeLineIdx = -1 },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            val dx = dragAmount.x / w
                                            val cur = currentDivs
                                            val minGap = 0.06f
                                            dividers = when (activeLineIdx) {
                                                0 -> cur.copy(
                                                    nameEnd = (cur.nameEnd + dx).coerceIn(0.08f, cur.ageEnd - minGap)
                                                )
                                                1 -> cur.copy(
                                                    ageEnd = (cur.ageEnd + dx).coerceIn(cur.nameEnd + minGap, cur.doctorEnd - minGap)
                                                )
                                                2 -> cur.copy(
                                                    doctorEnd = (cur.doctorEnd + dx).coerceIn(cur.ageEnd + minGap, 0.94f)
                                                )
                                                else -> cur
                                            }
                                        }
                                    )
                                }
                        ) {
                            val w = size.width
                            val h = size.height
                            val x1 = dividers.nameEnd * w
                            val x2 = dividers.ageEnd * w
                            val x3 = dividers.doctorEnd * w

                            // Subtle column zone tints
                            drawRect(Color(0xFF1E88E5).copy(alpha = 0.14f), Offset.Zero, Size(x1, h))
                            drawRect(Color(0xFFFB8C00).copy(alpha = 0.14f), Offset(x1, 0f), Size(x2 - x1, h))
                            drawRect(Color(0xFF8E24AA).copy(alpha = 0.14f), Offset(x2, 0f), Size(x3 - x2, h))
                            drawRect(Color(0xFF2E7D32).copy(alpha = 0.14f), Offset(x3, 0f), Size(w - x3, h))

                            val lineStroke = 3.dp.toPx()
                            val lines = listOf(
                                x1 to Color(0xFF1E88E5),
                                x2 to Color(0xFFFB8C00),
                                x3 to Color(0xFF8E24AA)
                            )
                            lines.forEach { (xPos, lineColor) ->
                                drawLine(
                                    color = Color.White,
                                    start = Offset(xPos, 0f),
                                    end = Offset(xPos, h),
                                    strokeWidth = lineStroke + 2.dp.toPx()
                                )
                                drawLine(
                                    color = lineColor,
                                    start = Offset(xPos, 0f),
                                    end = Offset(xPos, h),
                                    strokeWidth = lineStroke
                                )
                                drawCircle(
                                    color = lineColor,
                                    radius = 9.dp.toPx(),
                                    center = Offset(xPos, h * 0.5f)
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = 9.dp.toPx(),
                                    center = Offset(xPos, h * 0.5f),
                                    style = Stroke(width = 2.dp.toPx())
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        dividers = ColumnDividers.defaultFor(pageType)
                        onResetDefaults()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_reset_columns_btn")
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.scan_reset_columns))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(dividers.sanitized()) },
                modifier = Modifier.testTag("scan_confirm_columns_btn")
            ) {
                Text(if (isFirstTimeBeforeRead) str(R.string.scan_save_and_read) else str(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(str(R.string.cancel))
            }
        }
    )
}
