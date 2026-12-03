package com.example.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.roundToInt

data class OfflineScanPageOutcome(
    val pageResult: GeminiScanPageResult,
    val isLowConfidence: Boolean = false,
    val emptyNameCount: Int = 0
)

/**
 * 100% on-device OCR engine using bundled ML Kit Text Recognition v2 (Latin + Devanagari).
 * Never makes any network calls and never logs patient/recognized text.
 */
object OfflineRegisterScanner {

    private const val OFFLINE_MAX_LONG_SIDE = 2000
    private const val OFFLINE_MODEL_LABEL = "ML Kit v2 Offline (Latin + Devanagari)"

    private suspend fun <T> Task<T>.awaitCancellable(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    suspend fun loadEditablePreviewBitmap(
        context: Context,
        uri: Uri,
        extraRotationDegrees: Int,
        cropRect: NormalizedCropRect? = null,
        maxSidePx: Int = 1280
    ): ThumbnailLoadResult = withContext(Dispatchers.IO) {
        try {
            val bmp = GeminiRegisterScanner.loadAlignedBitmap(
                context = context,
                uri = uri,
                maxLongSide = maxSidePx,
                extraRotationDegrees = extraRotationDegrees,
                cropRect = cropRect
            )
            ThumbnailLoadResult.Success(bmp)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val detail = RegisterImageUtils.mapImageLoadError(t)
            ThumbnailLoadResult.Error(
                userMessage = detail.userMessage,
                technicalReason = detail.technicalReason
            )
        }
    }

    suspend fun scanPageImage(
        context: Context,
        uri: Uri,
        extraRotationDegrees: Int,
        cropRect: NormalizedCropRect?,
        dividers: ColumnDividers
    ): OfflineScanPageOutcome = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()

        val alignedBitmap = try {
            GeminiRegisterScanner.loadAlignedBitmap(
                context = context,
                uri = uri,
                maxLongSide = OFFLINE_MAX_LONG_SIDE,
                extraRotationDegrees = extraRotationDegrees,
                cropRect = cropRect
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val detail = RegisterImageUtils.mapImageLoadError(t)
            return@withContext OfflineScanPageOutcome(
                pageResult = GeminiScanPageResult(
                    errorDetail = GeminiScanErrorDetail(
                        summary = detail.userMessage,
                        errorStatus = "IMAGE_LOAD_ERROR",
                        errorMessage = detail.technicalReason,
                        modelUsed = OFFLINE_MODEL_LABEL
                    )
                )
            )
        }

        var enhancedBitmap: Bitmap? = null
        var deskewedBitmap: Bitmap? = null
        var latinRecognizer: TextRecognizer? = null
        var devanagariRecognizer: TextRecognizer? = null

        try {
            enhancedBitmap = enhanceForOcr(alignedBitmap)
            if (!alignedBitmap.isRecycled && enhancedBitmap !== alignedBitmap) {
                alignedBitmap.recycle()
            }

            currentCoroutineContext().ensureActive()
            latinRecognizer = try {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            } catch (t: Throwable) {
                return@withContext OfflineScanPageOutcome(
                    pageResult = GeminiScanPageResult(
                        errorDetail = GeminiScanErrorDetail(
                            summary = "Offline OCR init failed (Latin)",
                            errorStatus = "MLKIT_INIT_ERROR",
                            errorMessage = "${t::class.java.simpleName}: ${t.message ?: "Unable to initialize Latin OCR"}",
                            modelUsed = OFFLINE_MODEL_LABEL
                        )
                    )
                )
            }
            devanagariRecognizer = try {
                TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            } catch (t: Throwable) {
                return@withContext OfflineScanPageOutcome(
                    pageResult = GeminiScanPageResult(
                        errorDetail = GeminiScanErrorDetail(
                            summary = "Offline OCR init failed (Devanagari)",
                            errorStatus = "MLKIT_INIT_ERROR",
                            errorMessage = "${t::class.java.simpleName}: ${t.message ?: "Unable to initialize Devanagari OCR"}",
                            modelUsed = OFFLINE_MODEL_LABEL
                        )
                    )
                )
            }

            val firstInput = InputImage.fromBitmap(enhancedBitmap, 0)
            val latinResult1 = latinRecognizer.process(firstInput).awaitCancellable()
            currentCoroutineContext().ensureActive()
            val devaResult1 = devanagariRecognizer.process(firstInput).awaitCancellable()

            val skewAngle = computeMedianLineAngle(latinResult1, devaResult1)
            val activeBitmap: Bitmap
            val finalLatinText: Text
            val finalDevaText: Text

            if (skewAngle != null && abs(skewAngle) in 1.5f..15f) {
                currentCoroutineContext().ensureActive()
                val rotated = rotateBitmapForDeskew(enhancedBitmap, -skewAngle)
                if (rotated != null) {
                    deskewedBitmap = rotated
                    activeBitmap = rotated
                    val deskewInput = InputImage.fromBitmap(rotated, 0)
                    finalLatinText = latinRecognizer.process(deskewInput).awaitCancellable()
                    currentCoroutineContext().ensureActive()
                    finalDevaText = devanagariRecognizer.process(deskewInput).awaitCancellable()
                } else {
                    activeBitmap = enhancedBitmap
                    finalLatinText = latinResult1
                    finalDevaText = devaResult1
                }
            } else {
                activeBitmap = enhancedBitmap
                finalLatinText = latinResult1
                finalDevaText = devaResult1
            }

            val latinWords = extractWordElements(finalLatinText, isDevanagari = false)
            val devaWords = extractWordElements(finalDevaText, isDevanagari = true)
            val mergedWords = OfflineRegisterParser.mergeScriptElements(latinWords, devaWords)
            val parsed = OfflineRegisterParser.parse(
                elements = mergedWords,
                imageWidth = activeBitmap.width.toFloat(),
                dividers = dividers
            )

            val rawInfo = GeminiRawReplyInfo(
                rawText = parsed.rawText,
                finishReason = if (parsed.rows.isEmpty()) "OFFLINE_OCR_EMPTY" else "OFFLINE_OCR_OK",
                modelUsed = OFFLINE_MODEL_LABEL,
                maxOutputTokensUsed = 0,
                wasTruncated = false
            )

            OfflineScanPageOutcome(
                pageResult = GeminiScanPageResult(
                    rows = parsed.rows,
                    errorDetail = null,
                    rawReplyInfo = rawInfo,
                    readRowCount = parsed.rows.size
                ),
                isLowConfidence = parsed.isLowConfidence,
                emptyNameCount = parsed.emptyNameCount
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            OfflineScanPageOutcome(
                pageResult = GeminiScanPageResult(
                    errorDetail = GeminiScanErrorDetail(
                        summary = "Offline OCR failed",
                        errorStatus = "OCR_ERROR",
                        errorMessage = "${t::class.java.simpleName}: ${t.message ?: "OCR processing error"}",
                        modelUsed = OFFLINE_MODEL_LABEL
                    )
                )
            )
        } finally {
            runCatching { latinRecognizer?.close() }
            runCatching { devanagariRecognizer?.close() }
            if (!alignedBitmap.isRecycled) alignedBitmap.recycle()
            if (enhancedBitmap != null && !enhancedBitmap.isRecycled) enhancedBitmap.recycle()
            if (deskewedBitmap != null && !deskewedBitmap.isRecycled) deskewedBitmap.recycle()
        }
    }

    /**
     * Converts to grayscale and applies 2nd–98th percentile contrast stretching + mild S-boost
     * so faint handwritten ink separates clearly from paper & ruled lines.
     */
    internal fun enhanceForOcr(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val total = w * h
        if (total <= 0) return source

        val pixels = IntArray(total)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = IntArray(total)
        val hist = IntArray(256)
        for (i in 0 until total) {
            val px = pixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val y = (77 * r + 150 * g + 29 * b) ushr 8
            luma[i] = y
            hist[y]++
        }

        val lowTarget = (total * 0.02f).roundToInt()
        val highTarget = (total * 0.98f).roundToInt()

        var acc = 0
        var pLow = 0
        while (pLow < 255) {
            acc += hist[pLow]
            if (acc >= lowTarget) break
            pLow++
        }

        acc = 0
        var pHigh = 255
        while (pHigh > pLow) {
            acc += hist[pHigh]
            if (acc >= (total - highTarget)) break
            pHigh--
        }

        val span = (pHigh - pLow).coerceAtLeast(32)
        val lut = IntArray(256)
        for (v in 0..255) {
            val norm = ((v - pLow).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            // Mild contrast curve centered around 0.55 so ink darkens & paper brightens cleanly
            val boosted = (((norm - 0.55f) * 1.18f) + 0.55f).coerceIn(0f, 1f)
            val outVal = (boosted * 255f).roundToInt().coerceIn(0, 255)
            lut[v] = Color.rgb(outVal, outVal, outVal)
        }

        for (i in 0 until total) {
            pixels[i] = lut[luma[i]]
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun computeMedianLineAngle(latin: Text, devanagari: Text): Float? {
        val angles = mutableListOf<Float>()
        fun collect(t: Text) {
            for (block in t.textBlocks) {
                for (line in block.lines) {
                    if (line.text.trim().length >= 3) {
                        val ang = line.angle
                        if (ang.isFinite() && abs(ang) <= 25f) {
                            angles.add(ang)
                        }
                    }
                }
            }
        }
        collect(latin)
        collect(devanagari)
        if (angles.size < 3) return null
        angles.sort()
        val mid = angles.size / 2
        return if (angles.size % 2 == 1) angles[mid] else (angles[mid - 1] + angles[mid]) / 2f
    }

    private fun rotateBitmapForDeskew(bitmap: Bitmap, degrees: Float): Bitmap? {
        return runCatching {
            val matrix = Matrix().apply { postRotate(degrees) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrNull()
    }

    private fun extractWordElements(text: Text, isDevanagari: Boolean): List<OcrWordElement> {
        val elements = mutableListOf<OcrWordElement>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val lineElems = line.elements
                if (lineElems.isNotEmpty()) {
                    for (el in lineElems) {
                        val box = el.boundingBox ?: continue
                        val txt = el.text.trim()
                        if (txt.isEmpty()) continue
                        val conf = el.confidence.takeIf { it in 0f..1f }
                        elements.add(
                            OcrWordElement(
                                text = txt,
                                left = box.left.toFloat(),
                                top = box.top.toFloat(),
                                right = box.right.toFloat(),
                                bottom = box.bottom.toFloat(),
                                confidence = conf,
                                isDevanagari = isDevanagari
                            )
                        )
                    }
                } else {
                    val box = line.boundingBox ?: continue
                    val txt = line.text.trim()
                    if (txt.isEmpty()) continue
                    val conf = line.confidence.takeIf { it in 0f..1f }
                    elements.add(
                        OcrWordElement(
                            text = txt,
                            left = box.left.toFloat(),
                            top = box.top.toFloat(),
                            right = box.right.toFloat(),
                            bottom = box.bottom.toFloat(),
                            confidence = conf,
                            isDevanagari = isDevanagari
                        )
                    )
                }
            }
        }
        return elements
    }
}
