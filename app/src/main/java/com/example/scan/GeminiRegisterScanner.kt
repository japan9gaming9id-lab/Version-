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
import kotlinx.coroutines.delay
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
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

data class GeminiRegisterRow(
    val patientName: String,
    val age: String,
    val doctorName: String,
    val tests: List<String>
)

data class GeminiScanErrorDetail(
    val summary: String,
    val httpStatus: Int? = null,
    val errorStatus: String = "",
    val errorMessage: String = "",
    val modelUsed: String = "",
    val imageSizeKb: Int = 0,
    val retryDelay: String? = null
) {
    val isModelNotFoundError: Boolean
        get() = httpStatus == 404 || (httpStatus == 400 && (
            errorStatus.equals("NOT_FOUND", ignoreCase = true) ||
                errorMessage.contains("not found", ignoreCase = true) ||
                errorMessage.contains("is not supported for generateContent", ignoreCase = true) ||
                errorMessage.contains("unknown model", ignoreCase = true) ||
                errorMessage.contains("unexpected model name", ignoreCase = true)
            ))

    fun toCopyableText(): String = buildString {
        appendLine("Error: $summary")
        appendLine("HTTP Status: ${httpStatus ?: "N/A"}")
        if (errorStatus.isNotBlank()) appendLine("Google Status: $errorStatus")
        appendLine("Model Used: ${modelUsed.ifBlank { "N/A" }}")
        if (imageSizeKb > 0) appendLine("Image Size: $imageSizeKb KB")
        if (!retryDelay.isNullOrBlank()) appendLine("Retry Delay: $retryDelay")
        if (errorMessage.isNotBlank()) append("Message: $errorMessage")
    }.trim()
}

data class GeminiScanPageResult(
    val rows: List<GeminiRegisterRow> = emptyList(),
    val errorDetail: GeminiScanErrorDetail? = null
) {
    val isSuccess: Boolean get() = errorDetail == null
    val errorMessage: String? get() = errorDetail?.summary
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

sealed class ScanAttemptStatus {
    data class Retrying(val model: String, val attempt: Int, val maxAttempts: Int) : ScanAttemptStatus()
    data class TryingFallback(val fallbackModel: String) : ScanAttemptStatus()
    data class SplitPart(val partIndex: Int, val partTotal: Int) : ScanAttemptStatus()
}

sealed class GeminiHttpResponse {
    data class HttpResult(
        val statusCode: Int,
        val body: String,
        val retryAfterHeader: String? = null
    ) : GeminiHttpResponse()

    data object Timeout : GeminiHttpResponse()
    data class NoInternet(val reason: String) : GeminiHttpResponse()
    data class NetworkFailure(val statusLabel: String, val reason: String) : GeminiHttpResponse()
}

fun interface GeminiHttpClient {
    suspend fun postGenerateContent(
        model: String,
        apiKey: String,
        payloadJson: String
    ): GeminiHttpResponse
}

data class ParsedGoogleErrorFields(
    val errorStatus: String = "",
    val errorMessage: String = "",
    val retryDelay: String? = null
)

/**
 * Pure-Kotlin retry, backoff, Retry-After/retryDelay parsing, error extraction, and fallback model policy.
 * Kept free of runtime `android.*` dependencies so pure-JVM unit tests can execute it directly.
 */
object GeminiRetryPolicy {
    const val ATTEMPTS_PER_MODEL = 2
    const val PAGE_GAP_MS = 1_000L
    const val MAX_OUTPUT_TOKENS = 4096
    const val TEMPERATURE = 0.1
    const val TIMEOUT_MS = 90_000
    const val PROMPT_TEXT =
        "This is a handwritten diagnostic lab register page (Hindi and/or English). " +
            "Extract every patient row from this image. Return ONLY a JSON object with this exact shape: " +
            "{\"rows\":[{\"patientName\":\"\",\"age\":\"\",\"doctorName\":\"\",\"tests\":[\"...\"]}]}. " +
            "Use empty string if a field is unreadable. Do not invent values. " +
            "Ignore everything else (price, serial, date, phone)."

    private fun escapeJsonString(raw: String): String = buildString(raw.length + 16) {
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    fun buildGenerateContentPayloadJson(
        base64Jpeg: String,
        includeThinkingBudgetZero: Boolean = false
    ): String {
        val escapedPrompt = escapeJsonString(PROMPT_TEXT)
        val escapedBase64 = escapeJsonString(base64Jpeg)
        val thinkingPart = if (includeThinkingBudgetZero) {
            ""","thinkingConfig":{"thinkingBudget":0}"""
        } else {
            ""
        }
        return """{"contents":[{"parts":[{"inline_data":{"mime_type":"image/jpeg","data":"$escapedBase64"}},{"text":"$escapedPrompt"}]}],"generationConfig":{"temperature":$TEMPERATURE,"maxOutputTokens":$MAX_OUTPUT_TOKENS,"responseMimeType":"application/json"$thinkingPart}}"""
    }

    private val RETRYABLE_HTTP_CODES = setOf(429, 500, 502, 503, 504)
    private val NON_RETRYABLE_CLIENT_CODES = setOf(400, 401, 403, 404)
    private val BASE_BACKOFF_MS = longArrayOf(2_000L, 4_000L)
    private const val MAX_JITTER_MS = 1_000L
    private const val MAX_RETRY_AFTER_MS = 60_000L

    fun isRetryableStatusCode(statusCode: Int): Boolean = statusCode in RETRYABLE_HTTP_CODES

    fun isNonRetryableStatusCode(statusCode: Int): Boolean = statusCode in NON_RETRYABLE_CLIENT_CODES

    fun isThinkingCapableModel(modelName: String): Boolean {
        val m = modelName.trim().lowercase()
        if (m.isBlank()) return false
        return m.contains("2.5") ||
            m.contains("gemini-3") ||
            m.contains("gemini-4") ||
            m.contains("thinking")
    }

    fun isThinkingConfigBadRequest(statusCode: Int, errorMessage: String): Boolean {
        if (statusCode != 400) return false
        val m = errorMessage.lowercase()
        return m.contains("thinking") ||
            m.contains("thinkingbudget") ||
            m.contains("thinking_budget") ||
            m.contains("thinkingconfig") ||
            m.contains("thinking_config")
    }

    fun scrubSecret(text: String, apiKey: String): String {
        val key = apiKey.trim()
        var out = text
        if (key.isNotEmpty()) {
            out = out.replace(key, "[REDACTED]")
        }
        return out.replace(Regex("AIza[0-9A-Za-z_-]{16,}"), "[REDACTED]")
    }

    fun extractGoogleErrorFields(
        errorBody: String,
        retryAfterHeader: String? = null,
        apiKeyToScrub: String = ""
    ): ParsedGoogleErrorFields {
        if (errorBody.isBlank()) {
            return ParsedGoogleErrorFields(
                retryDelay = retryAfterHeader?.trim()?.takeIf { it.isNotEmpty() }
            )
        }
        val statusMatch = Regex(""""status"\s*:\s*"((?:\\.|[^"\\])*)"""").find(errorBody)
        val msgMatch = Regex(""""message"\s*:\s*"((?:\\.|[^"\\])*)"""").find(errorBody)
        val retryDelayMatch = Regex(""""retryDelay"\s*:\s*"((?:\\.|[^"\\])*)"""").find(errorBody)

        val status = unescapeJsonString(statusMatch?.groupValues?.getOrNull(1).orEmpty()).trim()
        val rawMsg = unescapeJsonString(msgMatch?.groupValues?.getOrNull(1).orEmpty()).trim()
        val cleanMsg = scrubSecret(rawMsg, apiKeyToScrub)
        val delayStr = unescapeJsonString(retryDelayMatch?.groupValues?.getOrNull(1).orEmpty())
            .trim()
            .ifBlank { retryAfterHeader?.trim().orEmpty() }
            .ifBlank { null }

        return ParsedGoogleErrorFields(
            errorStatus = status,
            errorMessage = cleanMsg,
            retryDelay = delayStr
        )
    }

    fun unescapeJsonString(input: String): String {
        if (!input.contains('\\')) return input
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '\\' && i + 1 < input.length) {
                when (val next = input[i + 1]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i += 1
            }
        }
        return sb.toString()
    }

    fun buildHttpErrorDetail(
        statusCode: Int,
        errorBody: String,
        retryAfterHeader: String?,
        modelUsed: String,
        imageSizeKb: Int,
        apiKeyToScrub: String = ""
    ): GeminiScanErrorDetail {
        val parsed = extractGoogleErrorFields(errorBody, retryAfterHeader, apiKeyToScrub)
        val fallbackStatus = when (statusCode) {
            503 -> "UNAVAILABLE"
            429 -> "RESOURCE_EXHAUSTED"
            400 -> "INVALID_ARGUMENT"
            404 -> "NOT_FOUND"
            401 -> "UNAUTHENTICATED"
            403 -> "PERMISSION_DENIED"
            500 -> "INTERNAL"
            502 -> "BAD_GATEWAY"
            504 -> "DEADLINE_EXCEEDED"
            else -> "HTTP_$statusCode"
        }
        val effectiveStatus = parsed.errorStatus.ifBlank { fallbackStatus }
        val summary = when (statusCode) {
            503 -> "503 $effectiveStatus (Server busy)"
            429 -> if (!parsed.retryDelay.isNullOrBlank()) {
                "429 $effectiveStatus (Quota exceeded, retryDelay: ${parsed.retryDelay})"
            } else {
                "429 $effectiveStatus (Quota exceeded)"
            }
            400 -> "400 $effectiveStatus"
            404 -> "404 $effectiveStatus (Model not found: $modelUsed)"
            401, 403 -> "$statusCode $effectiveStatus (Check API key)"
            else -> "$statusCode $effectiveStatus"
        }
        val effectiveMessage = parsed.errorMessage.ifBlank {
            scrubSecret(errorBody.trim().take(240), apiKeyToScrub).ifBlank { "HTTP $statusCode" }
        }
        return GeminiScanErrorDetail(
            summary = summary,
            httpStatus = statusCode,
            errorStatus = effectiveStatus,
            errorMessage = effectiveMessage,
            modelUsed = modelUsed,
            imageSizeKb = imageSizeKb,
            retryDelay = parsed.retryDelay
        )
    }

    fun parseRetryAfterMs(headerValue: String?, nowMs: Long = System.currentTimeMillis()): Long? {
        val raw = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Delta-seconds e.g. "5" or RetryInfo "23s" / "23.5s"
        val cleanedSeconds = raw.removeSuffix("s").removeSuffix("S").trim()
        cleanedSeconds.toDoubleOrNull()?.let { seconds ->
            return (seconds * 1_000.0).roundToInt().toLong().coerceIn(0L, MAX_RETRY_AFTER_MS)
        }
        val dateFormats = arrayOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy"
        )
        for (pattern in dateFormats) {
            val parsedEpoch = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                    isLenient = false
                }.parse(raw)?.time
            }.getOrNull()
            if (parsedEpoch != null) {
                return (parsedEpoch - nowMs).coerceIn(0L, MAX_RETRY_AFTER_MS)
            }
        }
        return null
    }

    fun computeBackoffDelayMs(
        retryIndexZeroBased: Int,
        retryAfterOrDelay: String?,
        jitterMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val base = BASE_BACKOFF_MS[retryIndexZeroBased.coerceIn(0, BASE_BACKOFF_MS.lastIndex)]
        val retryAfter = parseRetryAfterMs(retryAfterOrDelay, nowMs)
        val clampedJitter = jitterMs.coerceIn(0L, MAX_JITTER_MS)
        val waitBase = if (retryAfter != null) max(base, retryAfter) else base
        return (waitBase + clampedJitter).coerceAtLeast(0L)
    }

    suspend fun executeWithRetryAndFallback(
        primaryModel: String,
        fallbackModel: String,
        apiKey: String,
        imageSizeKb: Int,
        payloadFactory: (includeThinkingBudgetZero: Boolean) -> String,
        httpClient: GeminiHttpClient,
        responseParser: (String) -> GeminiScanPageResult,
        onStatus: suspend (ScanAttemptStatus) -> Unit = {},
        delayFn: suspend (Long) -> Unit = { delay(it) },
        jitterProvider: () -> Long = { Random.nextLong(0L, MAX_JITTER_MS + 1L) },
        nowProvider: () -> Long = { System.currentTimeMillis() }
    ): GeminiScanPageResult {
        val cleanPrimary = primaryModel.trim()
        if (cleanPrimary.isBlank()) {
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "400 INVALID_ARGUMENT (Model name is empty)",
                    httpStatus = 400,
                    errorStatus = "INVALID_ARGUMENT",
                    errorMessage = "Set a Gemini model name in Settings.",
                    modelUsed = "",
                    imageSizeKb = imageSizeKb
                )
            )
        }
        val cleanFallback = fallbackModel.trim()
        val modelsToTry = buildList {
            add(cleanPrimary)
            if (cleanFallback.isNotEmpty() && !cleanFallback.equals(cleanPrimary, ignoreCase = true)) {
                add(cleanFallback)
            }
        }

        var lastError: GeminiScanErrorDetail? = null

        for ((modelIdx, activeModel) in modelsToTry.withIndex()) {
            if (modelIdx > 0) {
                currentCoroutineContext().ensureActive()
                onStatus(ScanAttemptStatus.TryingFallback(activeModel))
            }

            var includeThinkingZero = isThinkingCapableModel(activeModel)
            var shouldTryNextModel = false

            for (attemptIndex in 0 until ATTEMPTS_PER_MODEL) {
                currentCoroutineContext().ensureActive()
                if (attemptIndex > 0) {
                    onStatus(
                        ScanAttemptStatus.Retrying(
                            model = activeModel,
                            attempt = attemptIndex + 1,
                            maxAttempts = ATTEMPTS_PER_MODEL
                        )
                    )
                }

                var response = httpClient.postGenerateContent(
                    model = activeModel,
                    apiKey = apiKey,
                    payloadJson = payloadFactory(includeThinkingZero)
                )

                // If Google returns 400 specifically for thinkingConfig/thinkingBudget, retry once without it
                if (response is GeminiHttpResponse.HttpResult &&
                    includeThinkingZero &&
                    response.statusCode == 400
                ) {
                    val parsed400 = extractGoogleErrorFields(response.body, response.retryAfterHeader, apiKey)
                    if (isThinkingConfigBadRequest(400, parsed400.errorMessage)) {
                        includeThinkingZero = false
                        currentCoroutineContext().ensureActive()
                        response = httpClient.postGenerateContent(
                            model = activeModel,
                            apiKey = apiKey,
                            payloadJson = payloadFactory(false)
                        )
                    }
                }

                when (response) {
                    is GeminiHttpResponse.HttpResult -> {
                        if (response.statusCode in 200..299) {
                            val parsed = responseParser(response.body)
                            return if (parsed.isSuccess) {
                                parsed
                            } else {
                                val detail = parsed.errorDetail?.copy(
                                    modelUsed = activeModel,
                                    imageSizeKb = imageSizeKb
                                ) ?: GeminiScanErrorDetail(
                                    summary = "Invalid Gemini response",
                                    httpStatus = response.statusCode,
                                    errorStatus = "PARSE_ERROR",
                                    errorMessage = "Could not parse extracted rows JSON.",
                                    modelUsed = activeModel,
                                    imageSizeKb = imageSizeKb
                                )
                                GeminiScanPageResult(errorDetail = detail)
                            }
                        }

                        val errDetail = buildHttpErrorDetail(
                            statusCode = response.statusCode,
                            errorBody = response.body,
                            retryAfterHeader = response.retryAfterHeader,
                            modelUsed = activeModel,
                            imageSizeKb = imageSizeKb,
                            apiKeyToScrub = apiKey
                        )
                        lastError = errDetail

                        if (isNonRetryableStatusCode(response.statusCode) || !isRetryableStatusCode(response.statusCode)) {
                            // 400, 401, 403, 404 or other non-retryable -> stop immediately, no fallback
                            return GeminiScanPageResult(errorDetail = errDetail)
                        }

                        // Retryable error (503, 500, 502, 504, 429)
                        if (attemptIndex + 1 < ATTEMPTS_PER_MODEL) {
                            val waitMs = computeBackoffDelayMs(
                                retryIndexZeroBased = attemptIndex,
                                retryAfterOrDelay = errDetail.retryDelay ?: response.retryAfterHeader,
                                jitterMs = jitterProvider(),
                                nowMs = nowProvider()
                            )
                            onStatus(
                                ScanAttemptStatus.Retrying(
                                    model = activeModel,
                                    attempt = attemptIndex + 1,
                                    maxAttempts = ATTEMPTS_PER_MODEL
                                )
                            )
                            if (waitMs > 0L) delayFn(waitMs)
                        } else {
                            shouldTryNextModel = true
                        }
                    }

                    GeminiHttpResponse.Timeout -> {
                        val errDetail = GeminiScanErrorDetail(
                            summary = "Timeout (${TIMEOUT_MS / 1000}s)",
                            httpStatus = null,
                            errorStatus = "TIMEOUT",
                            errorMessage = "Request timed out after ${TIMEOUT_MS / 1000} seconds.",
                            modelUsed = activeModel,
                            imageSizeKb = imageSizeKb
                        )
                        lastError = errDetail
                        if (attemptIndex + 1 < ATTEMPTS_PER_MODEL) {
                            val waitMs = computeBackoffDelayMs(
                                retryIndexZeroBased = attemptIndex,
                                retryAfterOrDelay = null,
                                jitterMs = jitterProvider(),
                                nowMs = nowProvider()
                            )
                            onStatus(
                                ScanAttemptStatus.Retrying(
                                    model = activeModel,
                                    attempt = attemptIndex + 1,
                                    maxAttempts = ATTEMPTS_PER_MODEL
                                )
                            )
                            if (waitMs > 0L) delayFn(waitMs)
                        } else {
                            shouldTryNextModel = true
                        }
                    }

                    is GeminiHttpResponse.NoInternet -> {
                        return GeminiScanPageResult(
                            errorDetail = GeminiScanErrorDetail(
                                summary = "No internet",
                                httpStatus = null,
                                errorStatus = "NO_INTERNET",
                                errorMessage = scrubSecret(response.reason, apiKey),
                                modelUsed = activeModel,
                                imageSizeKb = imageSizeKb
                            )
                        )
                    }

                    is GeminiHttpResponse.NetworkFailure -> {
                        return GeminiScanPageResult(
                            errorDetail = GeminiScanErrorDetail(
                                summary = response.statusLabel,
                                httpStatus = null,
                                errorStatus = "NETWORK_ERROR",
                                errorMessage = scrubSecret(response.reason, apiKey),
                                modelUsed = activeModel,
                                imageSizeKb = imageSizeKb
                            )
                        )
                    }
                }
            }

            if (!shouldTryNextModel) break
        }

        return GeminiScanPageResult(
            errorDetail = lastError ?: GeminiScanErrorDetail(
                summary = "Request failed",
                httpStatus = null,
                errorStatus = "UNKNOWN",
                errorMessage = "Unknown Gemini failure",
                modelUsed = cleanPrimary,
                imageSizeKb = imageSizeKb
            )
        )
    }

    fun shouldKeepAvailableModel(
        modelId: String,
        displayName: String,
        supportedMethods: List<String>
    ): Boolean {
        if (modelId.isBlank()) return false
        val supportsGenerate = supportedMethods.any { it.equals("generateContent", ignoreCase = true) }
        if (!supportsGenerate) return false
        val combined = "${modelId.lowercase()} ${displayName.lowercase()}"
        if (combined.contains("tts") ||
            combined.contains("live") ||
            combined.contains("image") ||
            combined.contains("audio")
        ) {
            return false
        }
        return true
    }
}

data class SplitHalfBounds(
    val topY: Int,
    val topHeight: Int,
    val bottomY: Int,
    val bottomHeight: Int
)

/**
 * Pure-Kotlin helpers for image downsampling, EXIF orientation mapping, split-page bounds/merging, and error classification.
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

    fun shouldDefaultSplitPage(uprightWidth: Int, uprightHeight: Int): Boolean {
        if (uprightWidth <= 0 || uprightHeight <= 0) return false
        return uprightHeight >= (uprightWidth * 1.25f)
    }

    fun computeSplitHalfBounds(height: Int): SplitHalfBounds {
        val safeH = height.coerceAtLeast(2)
        val topHeight = (safeH * 0.55f).roundToInt().coerceIn(1, safeH)
        val bottomY = (safeH * 0.45f).roundToInt().coerceIn(0, safeH - 1)
        val bottomHeight = (safeH - bottomY).coerceAtLeast(1)
        return SplitHalfBounds(
            topY = 0,
            topHeight = topHeight,
            bottomY = bottomY,
            bottomHeight = bottomHeight
        )
    }

    fun mergeSplitHalfRows(
        topRows: List<GeminiRegisterRow>,
        bottomRows: List<GeminiRegisterRow>
    ): List<GeminiRegisterRow> {
        if (topRows.isEmpty()) return bottomRows
        if (bottomRows.isEmpty()) return topRows

        val result = topRows.toMutableList()
        val overlapTailStart = (topRows.size - 5).coerceAtLeast(0)

        for (bRow in bottomRows) {
            val normBName = bRow.patientName.lowercase().replace(Regex("\\s+"), " ").trim()
            val normBAge = bRow.age.filter(Char::isDigit)
            var matchedIdx = -1
            if (normBName.isNotEmpty()) {
                for (idx in overlapTailStart until result.size) {
                    val existing = result[idx]
                    val normEName = existing.patientName.lowercase().replace(Regex("\\s+"), " ").trim()
                    val normEAge = existing.age.filter(Char::isDigit)
                    val ageCompatible = normBAge.isEmpty() || normEAge.isEmpty() || normBAge == normEAge
                    if (normEName == normBName && ageCompatible) {
                        matchedIdx = idx
                        break
                    }
                }
            }
            if (matchedIdx >= 0) {
                val existing = result[matchedIdx]
                val mergedTests = (existing.tests + bRow.tests)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinctBy { it.lowercase() }
                result[matchedIdx] = existing.copy(
                    age = existing.age.ifBlank { bRow.age },
                    doctorName = existing.doctorName.ifBlank { bRow.doctorName },
                    tests = mergedTests
                )
            } else {
                result.add(bRow)
            }
        }
        return result
    }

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

    private const val MAX_IMAGE_LONG_SIDE = 1280
    private const val MAX_SPLIT_SOURCE_LONG_SIDE = 2400
    private const val JPEG_QUALITY = 75
    private const val MAX_RETRY_SAMPLE_SIZE = 64

    private data class DecodedBitmapResult(
        val bitmap: Bitmap,
        val exifAlreadyApplied: Boolean
    )

    fun buildGeminiRequestBodyJson(
        base64Jpeg: String,
        includeThinkingBudgetZero: Boolean = false
    ): String = GeminiRetryPolicy.buildGenerateContentPayloadJson(
        base64Jpeg = base64Jpeg,
        includeThinkingBudgetZero = includeThinkingBudgetZero
    )

    fun buildTextConnectionTestBodyJson(): String {
        val parts = JSONArray().apply {
            put(JSONObject().put("text", "Reply OK"))
        }
        val contents = JSONArray().apply {
            put(JSONObject().put("parts", parts))
        }
        val generationConfig = JSONObject().apply {
            put("temperature", GeminiRetryPolicy.TEMPERATURE)
            put("maxOutputTokens", 32)
        }
        return JSONObject().apply {
            put("contents", contents)
            put("generationConfig", generationConfig)
        }.toString()
    }

    fun parseGeminiRegisterResponse(responseBody: String): GeminiScanPageResult {
        if (responseBody.isBlank()) {
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "Empty response from Gemini",
                    errorStatus = "EMPTY_RESPONSE",
                    errorMessage = "Gemini returned an empty response body."
                )
            )
        }
        val root = try {
            JSONObject(responseBody)
        } catch (_: Exception) {
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "Invalid JSON response",
                    errorStatus = "PARSE_ERROR",
                    errorMessage = "Invalid response format from Gemini."
                )
            )
        }

        if (root.has("error") && !root.isNull("error")) {
            val errObj = root.optJSONObject("error")
            val code = errObj?.optInt("code", 0) ?: 0
            val status = errObj?.optString("status", "").orEmpty()
            val msg = errObj?.optString("message", "").orEmpty()
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = if (code > 0) "$code ${status.ifBlank { "API_ERROR" }}" else "Gemini API error",
                    httpStatus = code.takeIf { it > 0 },
                    errorStatus = status,
                    errorMessage = msg.ifBlank { "Gemini API error." }
                )
            )
        }

        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason", "").orEmpty()
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "No candidates returned",
                    errorStatus = blockReason.ifBlank { "NO_CANDIDATES" },
                    errorMessage = if (blockReason.isNotBlank()) "Blocked: $blockReason" else "Gemini returned no candidates."
                )
            )
        }

        val firstCandidate = candidates.optJSONObject(0)
        val contentObj = firstCandidate?.optJSONObject("content")
        val parts = contentObj?.optJSONArray("parts")
        if (parts == null || parts.length() == 0) {
            val finishReason = firstCandidate?.optString("finishReason", "").orEmpty()
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "No text returned",
                    errorStatus = finishReason.ifBlank { "EMPTY_CONTENT" },
                    errorMessage = if (finishReason.isNotBlank()) "Finish reason: $finishReason" else "No extracted text returned."
                )
            )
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
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "Blank JSON output",
                    errorStatus = "BLANK_OUTPUT",
                    errorMessage = "Gemini returned blank JSON text."
                )
            )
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
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "Invalid rows JSON",
                    errorStatus = "JSON_PARSE_ERROR",
                    errorMessage = "Could not parse extracted rows JSON. Try enabling Split page."
                )
            )
        }

        if (rowsArray == null) {
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "Missing 'rows' list",
                    errorStatus = "JSON_SCHEMA_MISMATCH",
                    errorMessage = "Response JSON did not contain 'rows' array."
                )
            )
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
        return GeminiScanPageResult(rows = parsedRows, errorDetail = null)
    }

    fun parseAvailableModelsJson(responseBody: String): List<GeminiModelOption> {
        if (responseBody.isBlank()) return emptyList()
        val root = JSONObject(responseBody)
        val modelsArray = root.optJSONArray("models") ?: return emptyList()
        val result = mutableListOf<GeminiModelOption>()
        for (i in 0 until modelsArray.length()) {
            val obj = modelsArray.optJSONObject(i) ?: continue
            val rawName = obj.optString("name", "").trim()
            val modelId = rawName.removePrefix("models/").trim()
            val displayName = obj.optString("displayName", modelId).trim().ifBlank { modelId }
            val description = obj.optString("description", "").trim()
            val methodsArr = obj.optJSONArray("supportedGenerationMethods")
            val methods = mutableListOf<String>()
            if (methodsArr != null) {
                for (m in 0 until methodsArr.length()) {
                    methods.add(methodsArr.optString(m, ""))
                }
            }
            if (GeminiRetryPolicy.shouldKeepAvailableModel(modelId, displayName, methods)) {
                result.add(
                    GeminiModelOption(
                        id = modelId,
                        displayName = displayName,
                        description = description
                    )
                )
            }
        }
        return result.sortedBy { it.id }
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

    suspend fun detectDefaultSplitPage(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            if (rawW <= 0 || rawH <= 0) return@runCatching false

            val exifDeg = RegisterImageUtils.exifOrientationToDegrees(readExifOrientation(context, uri))
            val uprightW = if (exifDeg == 90 || exifDeg == 270) rawH else rawW
            val uprightH = if (exifDeg == 90 || exifDeg == 270) rawW else rawH
            RegisterImageUtils.shouldDefaultSplitPage(uprightW, uprightH)
        }.getOrDefault(false)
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
            compressBitmapToJpegBytes(prepared)
        } finally {
            if (!prepared.isRecycled) {
                prepared.recycle()
            }
        }
    }

    suspend fun preprocessSplitHalvesToJpegBytes(
        context: Context,
        uri: Uri,
        extraRotationDegrees: Int
    ): Pair<ByteArray, ByteArray> = withContext(Dispatchers.IO) {
        val upright = decodeAndTransformBitmap(
            context = context,
            uri = uri,
            maxLongSide = MAX_SPLIT_SOURCE_LONG_SIDE,
            extraRotationDegrees = extraRotationDegrees
        )
        var topRaw: Bitmap? = null
        var topScaled: Bitmap? = null
        var bottomRaw: Bitmap? = null
        var bottomScaled: Bitmap? = null
        try {
            val bounds = RegisterImageUtils.computeSplitHalfBounds(upright.height)
            topRaw = Bitmap.createBitmap(upright, 0, bounds.topY, upright.width, bounds.topHeight)
            bottomRaw = Bitmap.createBitmap(upright, 0, bounds.bottomY, upright.width, bounds.bottomHeight)
            if (!upright.isRecycled) upright.recycle()

            topScaled = scaleDownToLongSide(topRaw, MAX_IMAGE_LONG_SIDE)
            if (topScaled !== topRaw && !topRaw.isRecycled) topRaw.recycle()

            bottomScaled = scaleDownToLongSide(bottomRaw, MAX_IMAGE_LONG_SIDE)
            if (bottomScaled !== bottomRaw && !bottomRaw.isRecycled) bottomRaw.recycle()

            val topBytes = compressBitmapToJpegBytes(topScaled)
            val bottomBytes = compressBitmapToJpegBytes(bottomScaled)
            topBytes to bottomBytes
        } finally {
            cleanupUnusedBitmaps(upright, topRaw, topScaled, bottomRaw, bottomScaled)
        }
    }

    private fun compressBitmapToJpegBytes(bitmap: Bitmap): ByteArray {
        val baos = ByteArrayOutputStream()
        val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos)
        if (!ok) {
            throw ImageLoadException(
                ImageErrorDetail(
                    userMessage = RegisterImageUtils.MSG_FORMAT_NOT_SUPPORTED,
                    technicalReason = "JPEG compression returned false"
                )
            )
        }
        return baos.toByteArray()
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

    private val defaultHttpClient = GeminiHttpClient { targetModel, trimmedKey, payload ->
        val encodedModel = URLEncoder.encode(targetModel, "UTF-8")
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$encodedModel:generateContent")

        var connection: HttpURLConnection? = null
        var cancelHandle: kotlinx.coroutines.DisposableHandle? = null
        try {
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = GeminiRetryPolicy.TIMEOUT_MS
                readTimeout = GeminiRetryPolicy.TIMEOUT_MS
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
            val retryAfterHeader = connection.getHeaderField("Retry-After")
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            currentCoroutineContext().ensureActive()
            GeminiHttpResponse.HttpResult(
                statusCode = statusCode,
                body = body,
                retryAfterHeader = retryAfterHeader
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: SocketTimeoutException) {
            GeminiHttpResponse.Timeout
        } catch (e: UnknownHostException) {
            GeminiHttpResponse.NoInternet(e.message ?: "No internet connection (DNS lookup failed)")
        } catch (e: ConnectException) {
            GeminiHttpResponse.NoInternet(e.message ?: "Unable to connect to Google servers")
        } catch (e: NoRouteToHostException) {
            GeminiHttpResponse.NoInternet(e.message ?: "No network route to Google servers")
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            GeminiHttpResponse.NetworkFailure(
                statusLabel = "Network error",
                reason = e.message ?: "I/O request failed"
            )
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            GeminiHttpResponse.NetworkFailure(
                statusLabel = "Request error",
                reason = e.message ?: e::class.java.simpleName
            )
        } finally {
            cancelHandle?.dispose()
            runCatching { connection?.disconnect() }
        }
    }

    suspend fun scanPageImage(
        context: Context,
        uri: Uri,
        extraRotationDegrees: Int,
        splitPage: Boolean,
        apiKey: String,
        model: String,
        fallbackModel: String = "",
        onStatus: suspend (ScanAttemptStatus) -> Unit = {}
    ): GeminiScanPageResult = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val trimmedKey = apiKey.trim()
        val cleanModel = model.trim()
        if (trimmedKey.isBlank()) {
            return@withContext GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "API key missing",
                    errorStatus = "MISSING_API_KEY",
                    errorMessage = "Add Gemini API key in Settings",
                    modelUsed = cleanModel
                )
            )
        }

        if (!splitPage) {
            val jpegBytes = try {
                preprocessRegisterImageToJpegBytes(context, uri, extraRotationDegrees)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val detail = RegisterImageUtils.mapImageLoadError(t)
                return@withContext GeminiScanPageResult(
                    errorDetail = GeminiScanErrorDetail(
                        summary = detail.userMessage,
                        errorStatus = "IMAGE_LOAD_ERROR",
                        errorMessage = detail.technicalReason,
                        modelUsed = cleanModel
                    )
                )
            }
            val sizeKb = ((jpegBytes.size + 512) / 1024).coerceAtLeast(1)
            val base64Image = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            return@withContext GeminiRetryPolicy.executeWithRetryAndFallback(
                primaryModel = cleanModel,
                fallbackModel = fallbackModel,
                apiKey = trimmedKey,
                imageSizeKb = sizeKb,
                payloadFactory = { includeThinkingZero ->
                    buildGeminiRequestBodyJson(
                        base64Jpeg = base64Image,
                        includeThinkingBudgetZero = includeThinkingZero
                    )
                },
                httpClient = defaultHttpClient,
                responseParser = ::parseGeminiRegisterResponse,
                onStatus = onStatus
            )
        }

        // Split page mode: Top half + Bottom half (10% overlap) as 2 separate sequential requests
        val (topBytes, bottomBytes) = try {
            preprocessSplitHalvesToJpegBytes(context, uri, extraRotationDegrees)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val detail = RegisterImageUtils.mapImageLoadError(t)
            return@withContext GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = detail.userMessage,
                    errorStatus = "IMAGE_LOAD_ERROR",
                    errorMessage = detail.technicalReason,
                    modelUsed = cleanModel
                )
            )
        }

        onStatus(ScanAttemptStatus.SplitPart(1, 2))
        val topSizeKb = ((topBytes.size + 512) / 1024).coerceAtLeast(1)
        val topBase64 = Base64.encodeToString(topBytes, Base64.NO_WRAP)
        val topResult = GeminiRetryPolicy.executeWithRetryAndFallback(
            primaryModel = cleanModel,
            fallbackModel = fallbackModel,
            apiKey = trimmedKey,
            imageSizeKb = topSizeKb,
            payloadFactory = { includeThinkingZero ->
                buildGeminiRequestBodyJson(
                    base64Jpeg = topBase64,
                    includeThinkingBudgetZero = includeThinkingZero
                )
            },
            httpClient = defaultHttpClient,
            responseParser = ::parseGeminiRegisterResponse,
            onStatus = onStatus
        )
        if (!topResult.isSuccess) {
            return@withContext topResult
        }

        currentCoroutineContext().ensureActive()
        delay(GeminiRetryPolicy.PAGE_GAP_MS)
        onStatus(ScanAttemptStatus.SplitPart(2, 2))

        val bottomSizeKb = ((bottomBytes.size + 512) / 1024).coerceAtLeast(1)
        val bottomBase64 = Base64.encodeToString(bottomBytes, Base64.NO_WRAP)
        val bottomResult = GeminiRetryPolicy.executeWithRetryAndFallback(
            primaryModel = cleanModel,
            fallbackModel = fallbackModel,
            apiKey = trimmedKey,
            imageSizeKb = bottomSizeKb,
            payloadFactory = { includeThinkingZero ->
                buildGeminiRequestBodyJson(
                    base64Jpeg = bottomBase64,
                    includeThinkingBudgetZero = includeThinkingZero
                )
            },
            httpClient = defaultHttpClient,
            responseParser = ::parseGeminiRegisterResponse,
            onStatus = onStatus
        )
        if (!bottomResult.isSuccess) {
            return@withContext bottomResult
        }

        val mergedRows = RegisterImageUtils.mergeSplitHalfRows(topResult.rows, bottomResult.rows)
        GeminiScanPageResult(rows = mergedRows, errorDetail = null)
    }

    suspend fun testConnection(
        apiKey: String,
        model: String
    ): GeminiConnectionTestState = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        val cleanModel = model.trim()
        if (trimmedKey.isBlank()) {
            return@withContext GeminiConnectionTestState.Failure(
                GeminiScanErrorDetail(
                    summary = "API key missing",
                    errorStatus = "MISSING_API_KEY",
                    errorMessage = "Enter a Gemini API key first.",
                    modelUsed = cleanModel
                )
            )
        }
        if (cleanModel.isBlank()) {
            return@withContext GeminiConnectionTestState.Failure(
                GeminiScanErrorDetail(
                    summary = "400 INVALID_ARGUMENT",
                    httpStatus = 400,
                    errorStatus = "INVALID_ARGUMENT",
                    errorMessage = "Enter a model name first.",
                    modelUsed = ""
                )
            )
        }

        val payload = buildTextConnectionTestBodyJson()
        when (val response = defaultHttpClient.postGenerateContent(cleanModel, trimmedKey, payload)) {
            is GeminiHttpResponse.HttpResult -> {
                if (response.statusCode in 200..299) {
                    val replyText = extractPlainTextReply(response.body).ifBlank { "OK" }
                    GeminiConnectionTestState.Success(modelUsed = cleanModel, replyText = replyText)
                } else {
                    GeminiConnectionTestState.Failure(
                        GeminiRetryPolicy.buildHttpErrorDetail(
                            statusCode = response.statusCode,
                            errorBody = response.body,
                            retryAfterHeader = response.retryAfterHeader,
                            modelUsed = cleanModel,
                            imageSizeKb = 0,
                            apiKeyToScrub = trimmedKey
                        )
                    )
                }
            }
            GeminiHttpResponse.Timeout -> GeminiConnectionTestState.Failure(
                GeminiScanErrorDetail(
                    summary = "Timeout (${GeminiRetryPolicy.TIMEOUT_MS / 1000}s)",
                    errorStatus = "TIMEOUT",
                    errorMessage = "Timed out after ${GeminiRetryPolicy.TIMEOUT_MS / 1000}s",
                    modelUsed = cleanModel
                )
            )
            is GeminiHttpResponse.NoInternet -> GeminiConnectionTestState.Failure(
                GeminiScanErrorDetail(
                    summary = "No internet",
                    errorStatus = "NO_INTERNET",
                    errorMessage = response.reason,
                    modelUsed = cleanModel
                )
            )
            is GeminiHttpResponse.NetworkFailure -> GeminiConnectionTestState.Failure(
                GeminiScanErrorDetail(
                    summary = response.statusLabel,
                    errorStatus = "NETWORK_ERROR",
                    errorMessage = response.reason,
                    modelUsed = cleanModel
                )
            )
        }
    }

    suspend fun fetchAvailableModels(apiKey: String): GeminiAvailableModelsState = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isBlank()) {
            return@withContext GeminiAvailableModelsState.Error(
                GeminiScanErrorDetail(
                    summary = "API key missing",
                    errorStatus = "MISSING_API_KEY",
                    errorMessage = "Add Gemini API key in Settings first."
                )
            )
        }
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models")
        var connection: HttpURLConnection? = null
        var cancelHandle: kotlinx.coroutines.DisposableHandle? = null
        try {
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = GeminiRetryPolicy.TIMEOUT_MS
                readTimeout = GeminiRetryPolicy.TIMEOUT_MS
                doInput = true
                useCaches = false
                setRequestProperty("x-goog-api-key", trimmedKey)
            }
            cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    runCatching { connection.disconnect() }
                }
            }
            currentCoroutineContext().ensureActive()
            val statusCode = connection.responseCode
            val retryAfterHeader = connection.getHeaderField("Retry-After")
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (statusCode !in 200..299) {
                return@withContext GeminiAvailableModelsState.Error(
                    GeminiRetryPolicy.buildHttpErrorDetail(
                        statusCode = statusCode,
                        errorBody = body,
                        retryAfterHeader = retryAfterHeader,
                        modelUsed = "models.list",
                        imageSizeKb = 0,
                        apiKeyToScrub = trimmedKey
                    )
                )
            }

            val models = parseAvailableModelsJson(body)
            GeminiAvailableModelsState.Loaded(models)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: SocketTimeoutException) {
            GeminiAvailableModelsState.Error(
                GeminiScanErrorDetail(
                    summary = "Timeout (${GeminiRetryPolicy.TIMEOUT_MS / 1000}s)",
                    errorStatus = "TIMEOUT",
                    errorMessage = "Timed out loading available models"
                )
            )
        } catch (e: UnknownHostException) {
            GeminiAvailableModelsState.Error(
                GeminiScanErrorDetail(
                    summary = "No internet",
                    errorStatus = "NO_INTERNET",
                    errorMessage = e.message ?: "No internet connection"
                )
            )
        } catch (e: ConnectException) {
            GeminiAvailableModelsState.Error(
                GeminiScanErrorDetail(
                    summary = "No internet",
                    errorStatus = "NO_INTERNET",
                    errorMessage = e.message ?: "Unable to connect to Google servers"
                )
            )
        } catch (e: Exception) {
            GeminiAvailableModelsState.Error(
                GeminiScanErrorDetail(
                    summary = "Failed to load models",
                    errorStatus = "NETWORK_ERROR",
                    errorMessage = GeminiRetryPolicy.scrubSecret(e.message ?: e::class.java.simpleName, trimmedKey)
                )
            )
        } finally {
            cancelHandle?.dispose()
            runCatching { connection?.disconnect() }
        }
    }

    private fun extractPlainTextReply(responseBody: String): String {
        return runCatching {
            val root = JSONObject(responseBody)
            val candidates = root.optJSONArray("candidates") ?: return@runCatching ""
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return@runCatching ""
            buildString {
                for (i in 0 until parts.length()) {
                    val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                    if (t.isNotBlank()) {
                        if (isNotEmpty()) append(' ')
                        append(t.trim())
                    }
                }
            }
        }.getOrDefault("")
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
