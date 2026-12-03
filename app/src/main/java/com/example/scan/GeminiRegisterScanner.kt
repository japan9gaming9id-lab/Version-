package com.example.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt

data class GeminiRegisterRow(
    val patientName: String,
    val age: String,
    val doctorName: String,
    val tests: List<String>
)

data class GeminiScanPageResult(
    val rows: List<GeminiRegisterRow> = emptyList(),
    val errorMessage: String? = null
) {
    val isSuccess: Boolean get() = errorMessage == null
}

data class ImageErrorDetail(
    val userMessage: String,
    val technicalReason: String
)

class ImageLoadException(
    val detail: ImageErrorDetail,
    cause: Throwable? = null
) : IOException("${detail.userMessage} (${detail.technicalReason})", cause)

sealed class ThumbnailLoadResult {
    data class Success(val bitmap: Bitmap) : ThumbnailLoadResult()
    data class Error(
        val userMessage: String,
        val technicalReason: String
    ) : ThumbnailLoadResult()
}

/**
 * Pure-Kotlin helpers for image downsampling, EXIF orientation mapping, and error classification.
 * Kept free of runtime `android.*` dependencies so pure-JVM unit tests can execute them directly.
 */
object RegisterImageUtils {
    const val EXIF_UNDEFINED = 0
    const val EXIF_NORMAL = 1
    const val EXIF_FLIP_HORIZONTAL = 2
    const val EXIF_ROTATE_180 = 3
    const val EXIF_FLIP_VERTICAL = 4
    const val EXIF_TRANSPOSE = 5
    const val EXIF_ROTATE_90 = 6
    const val EXIF_TRANSVERSE = 7
    const val EXIF_ROTATE_270 = 8

    const val MSG_FILE_NOT_FOUND = "File not found"
    const val MSG_FORMAT_NOT_SUPPORTED = "Format not supported"
    const val MSG_IMAGE_TOO_LARGE = "Image too large"
    const val MSG_PERMISSION_DENIED = "Permission denied"

    fun computeSampleSize(width: Int, height: Int, targetLongSide: Int): Int {
        if (width <= 0 || height <= 0 || targetLongSide <= 0) return 1
        val longSide = max(width, height)
        var sampleSize = 1
        while (longSide / (sampleSize * 2) >= targetLongSide) {
            sampleSize *= 2
        }
        return sampleSize.coerceAtLeast(1)
    }

    fun exifOrientationToDegrees(orientation: Int): Int = when (orientation) {
        EXIF_ROTATE_90, EXIF_TRANSPOSE -> 90
        EXIF_ROTATE_180, EXIF_FLIP_VERTICAL -> 180
        EXIF_ROTATE_270, EXIF_TRANSVERSE -> 270
        else -> 0
    }

    fun exifNeedsHorizontalFlip(orientation: Int): Boolean =
        orientation == EXIF_FLIP_HORIZONTAL ||
            orientation == EXIF_FLIP_VERTICAL ||
            orientation == EXIF_TRANSPOSE ||
            orientation == EXIF_TRANSVERSE

    fun mapImageLoadError(error: Throwable): ImageErrorDetail {
        if (error is ImageLoadException) return error.detail
        val rawMsg = error.message?.trim().orEmpty()
        val technicalReason = if (rawMsg.isNotEmpty()) {
            "${error::class.java.simpleName}: ${rawMsg.take(120)}"
        } else {
            error::class.java.simpleName
        }

        val chain = generateSequence(error) { it.cause }.take(6).toList()
        val userMessage = when {
            chain.any { it is SecurityException } -> MSG_PERMISSION_DENIED
            chain.any { it is FileNotFoundException } -> MSG_FILE_NOT_FOUND
            chain.any { it is OutOfMemoryError } -> MSG_IMAGE_TOO_LARGE
            chain.any { t ->
                val msg = t.message?.lowercase().orEmpty()
                msg.contains("enoent") || msg.contains("no such file") || msg.contains("file not found")
            } -> MSG_FILE_NOT_FOUND
            chain.any { t ->
                val msg = t.message?.lowercase().orEmpty()
                msg.contains("permission") || msg.contains("denied") || msg.contains("eacces")
            } -> MSG_PERMISSION_DENIED
            else -> MSG_FORMAT_NOT_SUPPORTED
        }
        return ImageErrorDetail(userMessage = userMessage, technicalReason = technicalReason)
    }
}

object GeminiRegisterScanner {

    private const val GEMINI_PROMPT =
        "This is a handwritten diagnostic lab register page (Hindi and/or English). " +
            "Extract every patient row. For each row return only: patientName, age, doctorName, " +
            "tests (list of test names as written). Do not invent values. If unreadable use empty string. " +
            "Ignore everything else (price, serial, date, phone)."

    private const val MAX_IMAGE_LONG_SIDE = 1600
    private const val JPEG_QUALITY = 85
    private const val TIMEOUT_MS = 60_000
    private const val MAX_RETRY_SAMPLE_SIZE = 64

    private data class DecodedBitmapResult(
        val bitmap: Bitmap,
        val exifAlreadyApplied: Boolean
    )

    fun buildGeminiRequestBodyJson(base64Jpeg: String): String {
        val rowProperties = JSONObject().apply {
            put("patientName", JSONObject().put("type", "STRING"))
            put("age", JSONObject().put("type", "STRING"))
            put("doctorName", JSONObject().put("type", "STRING"))
            put(
                "tests",
                JSONObject()
                    .put("type", "ARRAY")
                    .put("items", JSONObject().put("type", "STRING"))
            )
        }
        val rowSchema = JSONObject().apply {
            put("type", "OBJECT")
            put("properties", rowProperties)
            put("required", JSONArray(listOf("patientName", "age", "doctorName", "tests")))
        }
        val responseSchema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().put(
                    "rows",
                    JSONObject()
                        .put("type", "ARRAY")
                        .put("items", rowSchema)
                )
            )
            put("required", JSONArray(listOf("rows")))
        }

        val inlineData = JSONObject().apply {
            put("mime_type", "image/jpeg")
            put("data", base64Jpeg)
        }
        val parts = JSONArray().apply {
            put(JSONObject().put("inline_data", inlineData))
            put(JSONObject().put("text", GEMINI_PROMPT))
        }
        val contents = JSONArray().apply {
            put(JSONObject().put("parts", parts))
        }
        val generationConfig = JSONObject().apply {
            put("temperature", 0.1)
            put("responseMimeType", "application/json")
            put("responseSchema", responseSchema)
        }
        return JSONObject().apply {
            put("contents", contents)
            put("generationConfig", generationConfig)
        }.toString()
    }

    fun parseGeminiRegisterResponse(responseBody: String): GeminiScanPageResult {
        if (responseBody.isBlank()) {
            return GeminiScanPageResult(errorMessage = "Empty response from Gemini.")
        }
        val root = try {
            JSONObject(responseBody)
        } catch (_: Exception) {
            return GeminiScanPageResult(errorMessage = "Invalid response format from Gemini.")
        }

        if (root.has("error") && !root.isNull("error")) {
            val errObj = root.optJSONObject("error")
            val code = errObj?.optInt("code", 0) ?: 0
            val msg = errObj?.optString("message", "")?.takeIf { it.isNotBlank() }
            return GeminiScanPageResult(
                errorMessage = if (code > 0) mapHttpError(code, responseBody) else (msg ?: "Gemini API error.")
            )
        }

        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason", "").orEmpty()
            val reasonHint = if (blockReason.isNotBlank()) " ($blockReason)" else ""
            return GeminiScanPageResult(errorMessage = "Gemini returned no candidates$reasonHint.")
        }

        val firstCandidate = candidates.optJSONObject(0)
        val contentObj = firstCandidate?.optJSONObject("content")
        val parts = contentObj?.optJSONArray("parts")
        if (parts == null || parts.length() == 0) {
            val finishReason = firstCandidate?.optString("finishReason", "").orEmpty()
            val hint = if (finishReason.isNotBlank()) " ($finishReason)" else ""
            return GeminiScanPageResult(errorMessage = "No extracted text returned by Gemini$hint.")
        }

        val textBuilder = StringBuilder()
        for (i in 0 until parts.length()) {
            val partText = parts.optJSONObject(i)?.optString("text", "").orEmpty()
            if (partText.isNotBlank()) {
                if (textBuilder.isNotEmpty()) textBuilder.append('\n')
                textBuilder.append(partText)
            }
        }
        val cleanedText = stripMarkdownFences(textBuilder.toString()).trim()
        if (cleanedText.isBlank()) {
            return GeminiScanPageResult(errorMessage = "Gemini returned blank JSON output.")
        }

        val rowsArray: JSONArray? = try {
            if (cleanedText.startsWith("[")) {
                JSONArray(cleanedText)
            } else {
                val obj = JSONObject(cleanedText)
                when {
                    obj.has("rows") && !obj.isNull("rows") -> obj.optJSONArray("rows")
                    obj.has("patients") && !obj.isNull("patients") -> obj.optJSONArray("patients")
                    else -> null
                }
            }
        } catch (_: Exception) {
            return GeminiScanPageResult(errorMessage = "Could not parse extracted rows JSON.")
        }

        if (rowsArray == null) {
            return GeminiScanPageResult(errorMessage = "Missing 'rows' list in Gemini JSON.")
        }

        val parsedRows = mutableListOf<GeminiRegisterRow>()
        for (i in 0 until rowsArray.length()) {
            val rowObj = rowsArray.optJSONObject(i) ?: continue
            val patientName = safeString(rowObj, "patientName")
            val age = safeString(rowObj, "age")
            val doctorName = safeString(rowObj, "doctorName")
            val testsArray = rowObj.optJSONArray("tests")
            val testNames = mutableListOf<String>()
            if (testsArray != null) {
                for (t in 0 until testsArray.length()) {
                    if (!testsArray.isNull(t)) {
                        val rawTest = testsArray.optString(t, "").trim()
                        if (rawTest.isNotEmpty() && !rawTest.equals("null", ignoreCase = true)) {
                            testNames.add(rawTest)
                        }
                    }
                }
            }
            if (patientName.isNotBlank() || doctorName.isNotBlank() || testNames.isNotEmpty()) {
                parsedRows.add(
                    GeminiRegisterRow(
                        patientName = patientName,
                        age = age,
                        doctorName = doctorName,
                        tests = testNames
                    )
                )
            }
        }
        return GeminiScanPageResult(rows = parsedRows, errorMessage = null)
    }

    fun mapHttpError(statusCode: Int, errorBody: String): String {
        val apiMessage = runCatching {
            JSONObject(errorBody).optJSONObject("error")?.optString("message", "").orEmpty()
        }.getOrDefault("").trim()
        return when (statusCode) {
            401, 403 -> "Invalid Gemini API key or permission denied (HTTP $statusCode). Check Settings."
            404 -> "Gemini model not found (HTTP 404). Check model name in Settings."
            429 -> "Gemini quota or rate limit reached (HTTP 429). Please wait and retry."
            400 -> if (apiMessage.isNotBlank()) "Request error: ${apiMessage.take(140)}" else "Invalid request to Gemini (HTTP 400)."
            in 500..599 -> "Gemini server error (HTTP $statusCode). Tap Retry."
            else -> if (apiMessage.isNotBlank()) "HTTP $statusCode: ${apiMessage.take(140)}" else "HTTP error $statusCode"
        }
    }

    private fun stripMarkdownFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val withoutStart = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
        val endFence = withoutStart.lastIndexOf("```")
        return if (endFence >= 0) withoutStart.substring(0, endFence).trim() else withoutStart.trim()
    }

    private fun safeString(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        val value = obj.optString(key, "").trim()
        return if (value.equals("null", ignoreCase = true)) "" else value
    }

    suspend fun preprocessRegisterImageToJpegBytes(
        context: Context,
        uri: Uri,
        extraRotationDegrees: Int
    ): ByteArray = withContext(Dispatchers.IO) {
        val prepared = decodeAndTransformBitmap(
            context = context,
            uri = uri,
            maxLongSide = MAX_IMAGE_LONG_SIDE,
            extraRotationDegrees = extraRotationDegrees
        )
        try {
            val baos = ByteArrayOutputStream()
            val ok = prepared.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos)
            if (!ok) {
                throw ImageLoadException(
                    ImageErrorDetail(
                        userMessage = RegisterImageUtils.MSG_FORMAT_NOT_SUPPORTED,
                        technicalReason = "JPEG compression returned false"
                    )
                )
            }
            baos.toByteArray()
        } finally {
            if (!prepared.isRecycled) {
                prepared.recycle()
            }
        }
    }

    suspend fun loadThumbnailBitmap(
        context: Context,
        uri: Uri,
        extraRotationDegrees: Int,
        maxSidePx: Int = 300
    ): ThumbnailLoadResult = withContext(Dispatchers.IO) {
        try {
            val bitmap = decodeAndTransformBitmap(
                context = context,
                uri = uri,
                maxLongSide = maxSidePx,
                extraRotationDegrees = extraRotationDegrees
            )
            ThumbnailLoadResult.Success(bitmap)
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

    private fun decodeAndTransformBitmap(
        context: Context,
        uri: Uri,
        maxLongSide: Int,
        extraRotationDegrees: Int
    ): Bitmap {
        var decodedBitmap: Bitmap? = null
        var scaledBitmap: Bitmap? = null
        var finalBitmap: Bitmap? = null
        try {
            val decodedResult = decodeSampledBitmap(context, uri, maxLongSide)
            decodedBitmap = decodedResult.bitmap

            val exifOrientation = if (decodedResult.exifAlreadyApplied) {
                RegisterImageUtils.EXIF_NORMAL
            } else {
                readExifOrientation(context, uri)
            }

            // Downscale first so subsequent matrix rotation uses minimal memory
            scaledBitmap = scaleDownToLongSide(decodedBitmap, maxLongSide)
            if (scaledBitmap !== decodedBitmap && !decodedBitmap.isRecycled) {
                decodedBitmap.recycle()
            }

            val exifDegrees = if (decodedResult.exifAlreadyApplied) {
                0
            } else {
                RegisterImageUtils.exifOrientationToDegrees(exifOrientation)
            }
            val needsFlip = !decodedResult.exifAlreadyApplied &&
                RegisterImageUtils.exifNeedsHorizontalFlip(exifOrientation)
            val totalRotation = ((exifDegrees + extraRotationDegrees) % 360 + 360) % 360

            finalBitmap = if (totalRotation != 0 || needsFlip) {
                val matrix = Matrix()
                if (needsFlip) {
                    matrix.postScale(-1f, 1f)
                }
                if (totalRotation != 0) {
                    matrix.postRotate(totalRotation.toFloat())
                }
                val rotated = Bitmap.createBitmap(
                    scaledBitmap,
                    0,
                    0,
                    scaledBitmap.width,
                    scaledBitmap.height,
                    matrix,
                    true
                )
                if (rotated !== scaledBitmap && !scaledBitmap.isRecycled) {
                    scaledBitmap.recycle()
                }
                rotated
            } else {
                scaledBitmap
            }
            return finalBitmap
        } catch (ce: CancellationException) {
            cleanupUnusedBitmaps(decodedBitmap, scaledBitmap, finalBitmap)
            throw ce
        } catch (t: Throwable) {
            cleanupUnusedBitmaps(decodedBitmap, scaledBitmap, finalBitmap)
            if (t is ImageLoadException) throw t
            throw ImageLoadException(RegisterImageUtils.mapImageLoadError(t), t)
        }
    }

    private fun cleanupUnusedBitmaps(vararg bitmaps: Bitmap?) {
        bitmaps.forEach { bmp ->
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }

    private fun decodeSampledBitmap(
        context: Context,
        uri: Uri,
        targetLongSide: Int
    ): DecodedBitmapResult {
        val resolver = context.contentResolver

        // Step 1: Probe bounds with BitmapFactory (inJustDecodeBounds = true)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = resolver.openInputStream(uri)
            ?: throw FileNotFoundException("ContentResolver openInputStream returned null for $uri")
        boundsStream.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }

        val hasValidBounds = bounds.outWidth > 0 && bounds.outHeight > 0
        val initialSampleSize = if (hasValidBounds) {
            RegisterImageUtils.computeSampleSize(bounds.outWidth, bounds.outHeight, targetLongSide)
        } else {
            1
        }

        var lastOom: OutOfMemoryError? = null

        // Step 2: Re-open stream and decode with BitmapFactory (with OOM retry increasing sampleSize)
        if (hasValidBounds) {
            var sampleSize = initialSampleSize
            while (sampleSize <= MAX_RETRY_SAMPLE_SIZE) {
                try {
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val decodeStream = resolver.openInputStream(uri)
                        ?: throw FileNotFoundException("ContentResolver openInputStream returned null for $uri")
                    val bmp = decodeStream.use { stream ->
                        BitmapFactory.decodeStream(stream, null, decodeOpts)
                    }
                    if (bmp != null) {
                        return DecodedBitmapResult(bitmap = bmp, exifAlreadyApplied = false)
                    }
                    // BitmapFactory returned null: fall through to API 28+ ImageDecoder fallback
                    break
                } catch (oom: OutOfMemoryError) {
                    lastOom = oom
                    sampleSize *= 2
                } catch (t: Throwable) {
                    if (t is FileNotFoundException || t is SecurityException) {
                        throw t
                    }
                    break
                }
            }
        }

        // Step 3: API 28+ ImageDecoder fallback (e.g. HEIC / HEIF / animated or unusual WEBP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            var sampleSize = initialSampleSize
            while (sampleSize <= MAX_RETRY_SAMPLE_SIZE) {
                try {
                    val source = ImageDecoder.createSource(resolver, uri)
                    val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        val computed = RegisterImageUtils.computeSampleSize(
                            info.size.width,
                            info.size.height,
                            targetLongSide
                        )
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.setTargetSampleSize(max(sampleSize, computed))
                    }
                    return DecodedBitmapResult(bitmap = bmp, exifAlreadyApplied = true)
                } catch (oom: OutOfMemoryError) {
                    lastOom = oom
                    sampleSize *= 2
                }
            }
        }

        if (lastOom != null) {
            throw ImageLoadException(
                ImageErrorDetail(
                    userMessage = RegisterImageUtils.MSG_IMAGE_TOO_LARGE,
                    technicalReason = "OutOfMemoryError: failed even at sampleSize=$MAX_RETRY_SAMPLE_SIZE"
                ),
                lastOom
            )
        }

        val mimeHint = bounds.outMimeType ?: "unknown"
        throw ImageLoadException(
            ImageErrorDetail(
                userMessage = RegisterImageUtils.MSG_FORMAT_NOT_SUPPORTED,
                technicalReason = "BitmapFactory returned null (mime=$mimeHint, sdk=${Build.VERSION.SDK_INT})"
            )
        )
    }

    suspend fun scanPageImage(
        context: Context,
        uri: Uri,
        extraRotationDegrees: Int,
        apiKey: String,
        model: String
    ): GeminiScanPageResult = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isBlank()) {
            return@withContext GeminiScanPageResult(errorMessage = "Add API key in Settings")
        }
        val cleanModel = model.trim().ifBlank { "gemini-2.5-flash" }

        val jpegBytes = try {
            preprocessRegisterImageToJpegBytes(context, uri, extraRotationDegrees)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val detail = RegisterImageUtils.mapImageLoadError(t)
            return@withContext GeminiScanPageResult(
                errorMessage = "${detail.userMessage} (${detail.technicalReason})"
            )
        }

        currentCoroutineContext().ensureActive()
        val base64Image = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val payload = buildGeminiRequestBodyJson(base64Image)
        val encodedModel = URLEncoder.encode(cleanModel, "UTF-8")
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$encodedModel:generateContent")

        var connection: HttpURLConnection? = null
        var cancelHandle: kotlinx.coroutines.DisposableHandle? = null
        try {
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doInput = true
                doOutput = true
                useCaches = false
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", trimmedKey)
            }
            cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    runCatching { connection.disconnect() }
                }
            }

            currentCoroutineContext().ensureActive()
            connection.outputStream.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
            }

            currentCoroutineContext().ensureActive()
            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            currentCoroutineContext().ensureActive()
            if (statusCode !in 200..299) {
                return@withContext GeminiScanPageResult(errorMessage = mapHttpError(statusCode, body))
            }
            parseGeminiRegisterResponse(body)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: UnknownHostException) {
            GeminiScanPageResult(errorMessage = "No internet connection. Connect and tap Retry.")
        } catch (_: ConnectException) {
            GeminiScanPageResult(errorMessage = "Unable to connect to Gemini. Check internet and Retry.")
        } catch (_: NoRouteToHostException) {
            GeminiScanPageResult(errorMessage = "No network route to Gemini. Check connection and Retry.")
        } catch (_: SocketTimeoutException) {
            GeminiScanPageResult(errorMessage = "Request timed out (60s). Tap Retry.")
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            GeminiScanPageResult(errorMessage = "Network error: ${e.message ?: "Request failed"}")
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            GeminiScanPageResult(errorMessage = "Scan error: ${e.message ?: e::class.java.simpleName}")
        } finally {
            cancelHandle?.dispose()
            runCatching { connection?.disconnect() }
        }
    }

    private fun readExifOrientation(context: Context, uri: Uri): Int {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: RegisterImageUtils.EXIF_NORMAL
        }.getOrDefault(RegisterImageUtils.EXIF_NORMAL)
    }

    private fun scaleDownToLongSide(bitmap: Bitmap, maxLongSide: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longSide = max(w, h)
        if (longSide <= maxLongSide || longSide <= 0) return bitmap
        val ratio = maxLongSide.toDouble() / longSide.toDouble()
        val targetW = (w * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (h * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
