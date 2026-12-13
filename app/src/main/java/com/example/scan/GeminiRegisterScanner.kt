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

data class GeminiRawReplyInfo(
    val rawText: String,
    val finishReason: String = "",
    val blockReason: String = "",
    val promptTokenCount: Int? = null,
    val candidatesTokenCount: Int? = null,
    val thoughtsTokenCount: Int? = null,
    val totalTokenCount: Int? = null,
    val modelUsed: String = "",
    val maxOutputTokensUsed: Int = GeminiRetryPolicy.MAX_OUTPUT_TOKENS,
    val wasTruncated: Boolean = false
) {
    fun toCopyableText(): String = buildString {
        if (modelUsed.isNotBlank()) appendLine("Model Used: $modelUsed")
        appendLine("maxOutputTokens: $maxOutputTokensUsed")
        if (finishReason.isNotBlank()) appendLine("finishReason: $finishReason")
        if (blockReason.isNotBlank()) appendLine("blockReason: $blockReason")
        if (wasTruncated) appendLine("wasTruncated: true")
        val tokens = listOfNotNull(
            promptTokenCount?.let { "prompt=$it" },
            candidatesTokenCount?.let { "output=$it" },
            thoughtsTokenCount?.let { "thoughts=$it" },
            totalTokenCount?.let { "total=$it" }
        )
        if (tokens.isNotEmpty()) appendLine("Tokens: ${tokens.joinToString(", ")}")
        if (rawText.isNotBlank()) {
            appendLine("--- Raw Text ---")
            append(rawText)
        } else {
            append("(Empty raw text)")
        }
    }.trim()
}

data class GeminiScanErrorDetail(
    val summary: String,
    val httpStatus: Int? = null,
    val errorStatus: String = "",
    val errorMessage: String = "",
    val modelUsed: String = "",
    val imageSizeKb: Int = 0,
    val retryDelay: String? = null,
    val isTruncatedError: Boolean = false,
    val rawReplyInfo: GeminiRawReplyInfo? = null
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
        if (isTruncatedError) appendLine("Truncated: true")
        rawReplyInfo?.finishReason?.takeIf { it.isNotBlank() }?.let { appendLine("finishReason: $it") }
        rawReplyInfo?.blockReason?.takeIf { it.isNotBlank() }?.let { appendLine("blockReason: $it") }
        val tokens = listOfNotNull(
            rawReplyInfo?.promptTokenCount?.let { "prompt=$it" },
            rawReplyInfo?.candidatesTokenCount?.let { "output=$it" },
            rawReplyInfo?.thoughtsTokenCount?.let { "thoughts=$it" },
            rawReplyInfo?.totalTokenCount?.let { "total=$it" }
        )
        if (tokens.isNotEmpty()) appendLine("Tokens: ${tokens.joinToString(", ")}")
        if (errorMessage.isNotBlank()) appendLine("Message: $errorMessage")
        val raw = rawReplyInfo?.rawText?.takeIf { it.isNotBlank() }
        if (raw != null) {
            appendLine("--- Raw Reply ---")
            append(raw)
        }
    }.trim()
}

data class GeminiScanPageResult(
    val rows: List<GeminiRegisterRow> = emptyList(),
    val errorDetail: GeminiScanErrorDetail? = null,
    val rawReplyInfo: GeminiRawReplyInfo? = null,
    val readRowCount: Int = rows.size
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
    data class RetryingMaxTokens(val model: String, val maxOutputTokens: Int) : ScanAttemptStatus()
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
    const val RETRY_MAX_OUTPUT_TOKENS = 8192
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
        includeThinkingBudgetZero: Boolean = false,
        maxOutputTokens: Int = MAX_OUTPUT_TOKENS
    ): String {
        val escapedPrompt = escapeJsonString(PROMPT_TEXT)
        val escapedBase64 = escapeJsonString(base64Jpeg)
        val thinkingPart = if (includeThinkingBudgetZero) {
            ""","thinkingConfig":{"thinkingBudget":0}"""
        } else {
            ""
        }
        return """{"contents":[{"parts":[{"inline_data":{"mime_type":"image/jpeg","data":"$escapedBase64"}},{"text":"$escapedPrompt"}]}],"generationConfig":{"temperature":$TEMPERATURE,"maxOutputTokens":$maxOutputTokens,"responseMimeType":"application/json"$thinkingPart}}"""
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

    // ---- Pure-Kotlin minimal JSON parser (avoids org.json JVM test stubs) ----

    private sealed class JsonVal {
        data class JObj(val map: Map<String, JsonVal>) : JsonVal() {
            fun getCI(vararg names: String): JsonVal? {
                for (n in names) {
                    map[n]?.let { return it }
                }
                for ((k, v) in map) {
                    if (names.any { it.equals(k, ignoreCase = true) }) return v
                }
                return null
            }

            fun obj(key: String): JObj? = getCI(key) as? JObj
            fun arr(key: String): JArr? = getCI(key) as? JArr
            fun str(vararg keys: String): String {
                val v = getCI(*keys) ?: return ""
                return when (v) {
                    is JStr -> v.value.trim().let { if (it.equals("null", ignoreCase = true)) "" else it }
                    is JNum -> v.raw.trim()
                    else -> ""
                }
            }
            fun intOrNull(key: String): Int? = (getCI(key) as? JNum)?.raw?.toDoubleOrNull()?.roundToInt()
        }

        data class JArr(val list: List<JsonVal>) : JsonVal()
        data class JStr(val value: String) : JsonVal()
        data class JNum(val raw: String) : JsonVal()
        data class JBool(val value: Boolean) : JsonVal()
        data object JNull : JsonVal()
    }

    private class MiniJsonParser(private val s: String) {
        private var pos = 0

        fun parseRoot(): JsonVal? {
            skipWs()
            if (pos >= s.length) return null
            val v = parseValue() ?: return null
            skipWs()
            return if (pos == s.length) v else null
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun parseValue(): JsonVal? {
            skipWs()
            if (pos >= s.length) return null
            return when (s[pos]) {
                '{' -> parseObj()
                '[' -> parseArr()
                '"' -> parseStr()?.let { JsonVal.JStr(it) }
                't', 'f' -> parseBool()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNum()
                else -> null
            }
        }

        private fun parseObj(): JsonVal.JObj? {
            if (s[pos] != '{') return null
            pos++
            val map = LinkedHashMap<String, JsonVal>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return JsonVal.JObj(map)
            }
            while (pos < s.length) {
                skipWs()
                if (pos >= s.length || s[pos] != '"') return null
                val key = parseStr() ?: return null
                skipWs()
                if (pos >= s.length || s[pos] != ':') return null
                pos++
                val value = parseValue() ?: return null
                map[key] = value
                skipWs()
                if (pos >= s.length) return null
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonVal.JObj(map)
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun parseArr(): JsonVal.JArr? {
            if (s[pos] != '[') return null
            pos++
            val list = ArrayList<JsonVal>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return JsonVal.JArr(list)
            }
            while (pos < s.length) {
                val value = parseValue() ?: return null
                list.add(value)
                skipWs()
                if (pos >= s.length) return null
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return JsonVal.JArr(list)
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun parseStr(): String? {
            if (pos >= s.length || s[pos] != '"') return null
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) return null
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) return null
                                val hex = s.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: return null
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return null
        }

        private fun parseBool(): JsonVal.JBool? {
            return if (s.startsWith("true", pos)) {
                pos += 4
                JsonVal.JBool(true)
            } else if (s.startsWith("false", pos)) {
                pos += 5
                JsonVal.JBool(false)
            } else {
                null
            }
        }

        private fun parseNull(): JsonVal.JNull? {
            return if (s.startsWith("null", pos)) {
                pos += 4
                JsonVal.JNull
            } else {
                null
            }
        }

        private fun parseNum(): JsonVal.JNum? {
            val start = pos
            if (s[pos] == '-') pos++
            if (pos >= s.length || !s[pos].isDigit()) return null
            while (pos < s.length && s[pos].isDigit()) pos++
            if (pos < s.length && s[pos] == '.') {
                pos++
                if (pos >= s.length || !s[pos].isDigit()) return null
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                if (pos >= s.length || !s[pos].isDigit()) return null
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            return JsonVal.JNum(s.substring(start, pos))
        }
    }

    private fun parseJsonValue(text: String): JsonVal? = runCatching {
        MiniJsonParser(text.trim()).parseRoot()
    }.getOrNull()

    fun stripMarkdownFences(raw: String): String {
        val trimmed = raw.trim()
        val fenceRegex = Regex("```[a-zA-Z0-9_-]*\\s*([\\s\\S]*?)```")
        val match = fenceRegex.find(trimmed)
        if (match != null) {
            return match.groupValues[1].trim()
        }
        val openIdx = trimmed.indexOf("```")
        if (openIdx >= 0) {
            val afterOpen = trimmed.substring(openIdx + 3)
            val nl = afterOpen.indexOf('\n')
            val content = if (nl >= 0) afterOpen.substring(nl + 1) else afterOpen
            val closeIdx = content.lastIndexOf("```")
            return (if (closeIdx >= 0) content.substring(0, closeIdx) else content).trim()
        }
        return trimmed
    }

    private data class JsonSliceResult(
        val jsonSlice: String,
        val isCompleteDelimiters: Boolean
    )

    private fun extractBalancedOrTailJsonSlice(text: String): JsonSliceResult? {
        val objStart = text.indexOf('{')
        val arrStart = text.indexOf('[')
        val startIdx = when {
            objStart < 0 && arrStart < 0 -> return null
            objStart < 0 -> arrStart
            arrStart < 0 -> objStart
            else -> minOf(objStart, arrStart)
        }
        val openChar = text[startIdx]
        val closeChar = if (openChar == '{') '}' else ']'

        var depth = 0
        var inString = false
        var escaped = false
        var endIdx = -1
        for (i in startIdx until text.length) {
            val c = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                openChar -> depth++
                closeChar -> {
                    depth--
                    if (depth == 0) {
                        endIdx = i
                        break
                    }
                }
            }
        }
        return if (endIdx >= startIdx) {
            JsonSliceResult(text.substring(startIdx, endIdx + 1), isCompleteDelimiters = true)
        } else {
            JsonSliceResult(text.substring(startIdx), isCompleteDelimiters = false)
        }
    }

    private fun repairCompleteRowObjectsFromArraySlice(slice: String): List<JsonVal.JObj> {
        val arrayStart = slice.indexOf('[')
        if (arrayStart < 0) return emptyList()

        val completeObjects = mutableListOf<JsonVal.JObj>()
        var inString = false
        var escaped = false
        var objDepth = 0
        var objStart = -1

        for (i in (arrayStart + 1) until slice.length) {
            val c = slice[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> {
                    if (objDepth == 0) {
                        objStart = i
                    }
                    objDepth++
                }
                '}' -> {
                    if (objDepth > 0) {
                        objDepth--
                        if (objDepth == 0 && objStart >= 0) {
                            val candidateObjText = slice.substring(objStart, i + 1)
                            val parsedObj = parseJsonValue(candidateObjText) as? JsonVal.JObj
                            if (parsedObj != null) {
                                completeObjects.add(parsedObj)
                            }
                            objStart = -1
                        }
                    }
                }
                ']' -> {
                    if (objDepth == 0) break
                }
            }
        }
        return completeObjects
    }

    private fun mapJsonObjectToRow(obj: JsonVal.JObj): GeminiRegisterRow {
        val patientName = obj.str("patientName", "patient_name", "name", "patient")
        val age = obj.str("age", "patientAge", "patient_age")
        val doctorName = obj.str(
            "doctorName",
            "doctor_name",
            "doctor",
            "refDoctor",
            "ref_doctor",
            "referringDoctor",
            "referring_doctor",
            "dr"
        )
        val rawTestsVal = obj.getCI("tests", "test", "testsPerformed", "tests_performed", "testNames", "test_names")
        val parsedTests = mutableListOf<String>()
        when (rawTestsVal) {
            is JsonVal.JArr -> {
                for (elem in rawTestsVal.list) {
                    val text = when (elem) {
                        is JsonVal.JStr -> elem.value.trim()
                        is JsonVal.JObj -> elem.str("name", "test", "testName", "test_name")
                        is JsonVal.JNum -> elem.raw.trim()
                        else -> ""
                    }
                    if (text.isNotEmpty() && !text.equals("null", ignoreCase = true)) {
                        parsedTests.add(text)
                    }
                }
            }
            is JsonVal.JStr -> {
                rawTestsVal.value
                    .split(',', ';', '\n', '\r')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                    .forEach { parsedTests.add(it) }
            }
            else -> Unit
        }
        // Keep ALL parsed row objects (no hidden filtering of blank-name or blank-test rows).
        return GeminiRegisterRow(
            patientName = patientName,
            age = age,
            doctorName = doctorName,
            tests = parsedTests
        )
    }

    private fun extractRowsArrayFromParsedJson(parsedVal: JsonVal): JsonVal.JArr? = when (parsedVal) {
        is JsonVal.JArr -> parsedVal
        is JsonVal.JObj -> {
            parsedVal.arr("rows")
                ?: parsedVal.arr("patients")
                ?: parsedVal.arr("data")
                ?: parsedVal.arr("entries")
                ?: parsedVal.arr("items")
                ?: parsedVal.map.values.firstOrNull { it is JsonVal.JArr } as? JsonVal.JArr
        }
        else -> null
    }

    private val BLOCKED_FINISH_REASONS = setOf(
        "SAFETY",
        "PROHIBITED_CONTENT",
        "BLOCKLIST",
        "SPII",
        "IMAGE_SAFETY",
        "RECITATION"
    )

    fun parseGenerateContentResponse(
        responseBody: String,
        maxOutputTokensUsed: Int = MAX_OUTPUT_TOKENS,
        apiKeyToScrub: String = "",
        modelUsed: String = ""
    ): GeminiScanPageResult {
        if (responseBody.isBlank()) {
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "Empty response from Gemini",
                    errorStatus = "EMPTY_RESPONSE",
                    errorMessage = "Gemini returned an empty response body.",
                    modelUsed = modelUsed,
                    rawReplyInfo = GeminiRawReplyInfo(
                        rawText = "",
                        modelUsed = modelUsed,
                        maxOutputTokensUsed = maxOutputTokensUsed
                    )
                )
            )
        }

        val root = parseJsonValue(responseBody) as? JsonVal.JObj
        if (root == null) {
            val scrubbedSnippet = scrubSecret(responseBody.trim().take(2000), apiKeyToScrub)
            val rawInfo = GeminiRawReplyInfo(
                rawText = scrubbedSnippet,
                modelUsed = modelUsed,
                maxOutputTokensUsed = maxOutputTokensUsed
            )
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "Invalid JSON response",
                    errorStatus = "PARSE_ERROR",
                    errorMessage = "Invalid response format from Gemini.",
                    modelUsed = modelUsed,
                    rawReplyInfo = rawInfo
                ),
                rawReplyInfo = rawInfo
            )
        }

        val errObj = root.obj("error")
        if (errObj != null) {
            val code = errObj.intOrNull("code") ?: 0
            val status = errObj.str("status")
            val msg = scrubSecret(errObj.str("message"), apiKeyToScrub)
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = if (code > 0) "$code ${status.ifBlank { "API_ERROR" }}" else "Gemini API error",
                    httpStatus = code.takeIf { it > 0 },
                    errorStatus = status,
                    errorMessage = msg.ifBlank { "Gemini API error." },
                    modelUsed = modelUsed
                )
            )
        }

        val promptFeedback = root.obj("promptFeedback")
        val blockReason = promptFeedback?.str("blockReason").orEmpty()
        val usageMeta = root.obj("usageMetadata")
        val promptTokens = usageMeta?.intOrNull("promptTokenCount")
        val candidatesTokens = usageMeta?.intOrNull("candidatesTokenCount")
        val thoughtsTokens = usageMeta?.intOrNull("thoughtsTokenCount")
        val totalTokens = usageMeta?.intOrNull("totalTokenCount")

        val candidates = root.arr("candidates")?.list.orEmpty()
        if (candidates.isEmpty()) {
            val scrubbedRaw = scrubSecret(responseBody.trim().take(2000), apiKeyToScrub)
            val rawInfo = GeminiRawReplyInfo(
                rawText = scrubbedRaw,
                blockReason = blockReason,
                promptTokenCount = promptTokens,
                candidatesTokenCount = candidatesTokens,
                thoughtsTokenCount = thoughtsTokens,
                totalTokenCount = totalTokens,
                modelUsed = modelUsed,
                maxOutputTokensUsed = maxOutputTokensUsed
            )
            val summary = if (blockReason.isNotBlank()) {
                "Blocked by Gemini ($blockReason)"
            } else {
                "No candidates returned"
            }
            val msg = if (blockReason.isNotBlank()) {
                "Request blocked by Gemini safety/policy filter ($blockReason)."
            } else {
                "Gemini returned no candidates."
            }
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = summary,
                    errorStatus = blockReason.ifBlank { "NO_CANDIDATES" },
                    errorMessage = msg,
                    modelUsed = modelUsed,
                    rawReplyInfo = rawInfo
                ),
                rawReplyInfo = rawInfo
            )
        }

        val firstCandidate = candidates.firstOrNull() as? JsonVal.JObj
        val finishReason = firstCandidate?.str("finishReason").orEmpty()
        val partsList = firstCandidate?.obj("content")?.arr("parts")?.list.orEmpty()
        val combinedText = buildString {
            for (partVal in partsList) {
                val partObj = partVal as? JsonVal.JObj ?: continue
                val t = (partObj.getCI("text") as? JsonVal.JStr)?.value.orEmpty()
                if (t.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append(t)
                }
            }
        }
        val scrubbedRawText = scrubSecret(combinedText.trim(), apiKeyToScrub)
        val isFinishMaxTokens = finishReason.equals("MAX_TOKENS", ignoreCase = true)
        val isSafetyBlocked = blockReason.isNotBlank() || finishReason.uppercase() in BLOCKED_FINISH_REASONS

        val baseRawInfo = GeminiRawReplyInfo(
            rawText = scrubbedRawText,
            finishReason = finishReason,
            blockReason = blockReason,
            promptTokenCount = promptTokens,
            candidatesTokenCount = candidatesTokens,
            thoughtsTokenCount = thoughtsTokens,
            totalTokenCount = totalTokens,
            modelUsed = modelUsed,
            maxOutputTokensUsed = maxOutputTokensUsed,
            wasTruncated = isFinishMaxTokens
        )

        if (isSafetyBlocked) {
            val activeReason = blockReason.ifBlank { finishReason }
            val summary = if (blockReason.isNotBlank()) {
                "Blocked by Gemini ($blockReason)"
            } else {
                "Blocked by safety filter ($finishReason)"
            }
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = summary,
                    errorStatus = activeReason,
                    errorMessage = "Gemini blocked output ($activeReason). Try retaking or cropping the photo.",
                    modelUsed = modelUsed,
                    rawReplyInfo = baseRawInfo
                ),
                rawReplyInfo = baseRawInfo
            )
        }

        if (scrubbedRawText.isBlank()) {
            val summary = if (isFinishMaxTokens) "Reply was cut off" else "No text returned"
            val msg = if (isFinishMaxTokens) {
                "Reply was cut off before producing rows (finishReason: MAX_TOKENS). Try Split page."
            } else if (finishReason.isNotBlank()) {
                "No extracted text returned (finishReason: $finishReason)."
            } else {
                "No extracted text returned."
            }
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = summary,
                    errorStatus = finishReason.ifBlank { "BLANK_OUTPUT" },
                    errorMessage = msg,
                    modelUsed = modelUsed,
                    isTruncatedError = isFinishMaxTokens,
                    rawReplyInfo = baseRawInfo
                ),
                rawReplyInfo = baseRawInfo
            )
        }

        val unfenced = stripMarkdownFences(scrubbedRawText)
        val sliceResult = extractBalancedOrTailJsonSlice(unfenced)
        if (sliceResult == null) {
            val trunc = isFinishMaxTokens
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = if (trunc) "Reply was cut off" else "Invalid rows JSON",
                    errorStatus = if (trunc) finishReason.ifBlank { "MAX_TOKENS" } else "JSON_PARSE_ERROR",
                    errorMessage = if (trunc) {
                        "Reply was cut off before completing JSON output. Try Split page."
                    } else {
                        "Could not find JSON object or array in Gemini reply."
                    },
                    modelUsed = modelUsed,
                    isTruncatedError = trunc,
                    rawReplyInfo = baseRawInfo.copy(wasTruncated = trunc)
                ),
                rawReplyInfo = baseRawInfo.copy(wasTruncated = trunc)
            )
        }

        val parsedVal = if (sliceResult.isCompleteDelimiters) {
            parseJsonValue(sliceResult.jsonSlice)
        } else {
            null
        }

        if (parsedVal != null) {
            val rowsArray = extractRowsArrayFromParsedJson(parsedVal)
            if (rowsArray != null) {
                val parsedRows = rowsArray.list.mapNotNull { item ->
                    (item as? JsonVal.JObj)?.let { mapJsonObjectToRow(it) }
                }
                val finalRawInfo = baseRawInfo.copy(wasTruncated = isFinishMaxTokens)
                return GeminiScanPageResult(
                    rows = parsedRows,
                    errorDetail = null,
                    rawReplyInfo = finalRawInfo,
                    readRowCount = parsedRows.size
                )
            }
            return GeminiScanPageResult(
                errorDetail = GeminiScanErrorDetail(
                    summary = "Missing 'rows' list",
                    errorStatus = "JSON_SCHEMA_MISMATCH",
                    errorMessage = "Response JSON did not contain 'rows' array.",
                    modelUsed = modelUsed,
                    rawReplyInfo = baseRawInfo
                ),
                rawReplyInfo = baseRawInfo
            )
        }

        // JSON was cut off or malformed: try salvaging every complete {...} row object from the array
        val salvagedObjects = repairCompleteRowObjectsFromArraySlice(sliceResult.jsonSlice)
        val truncRawInfo = baseRawInfo.copy(wasTruncated = true)
        if (salvagedObjects.isNotEmpty()) {
            val salvagedRows = salvagedObjects.map { mapJsonObjectToRow(it) }
            return GeminiScanPageResult(
                rows = salvagedRows,
                errorDetail = null,
                rawReplyInfo = truncRawInfo,
                readRowCount = salvagedRows.size
            )
        }

        val looksTruncated = isFinishMaxTokens || !sliceResult.isCompleteDelimiters
        return GeminiScanPageResult(
            errorDetail = GeminiScanErrorDetail(
                summary = if (looksTruncated) "Reply was cut off" else "Invalid rows JSON",
                errorStatus = if (looksTruncated) finishReason.ifBlank { "TRUNCATED_JSON" } else "JSON_PARSE_ERROR",
                errorMessage = if (looksTruncated) {
                    "Reply was cut off before completing any patient rows. Try Split page."
                } else {
                    "Could not parse extracted rows JSON. Try enabling Split page."
                },
                modelUsed = modelUsed,
                isTruncatedError = looksTruncated,
                rawReplyInfo = truncRawInfo
            ),
            rawReplyInfo = truncRawInfo
        )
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
    ): GeminiScanPageResult = executeWithRetryAndFallback(
        primaryModel = primaryModel,
        fallbackModel = fallbackModel,
        apiKey = apiKey,
        imageSizeKb = imageSizeKb,
        payloadFactoryWithMaxTokens = { includeThinkingZero, _ -> payloadFactory(includeThinkingZero) },
        httpClient = httpClient,
        responseParserWithMeta = { body, _, _ -> responseParser(body) },
        onStatus = onStatus,
        delayFn = delayFn,
        jitterProvider = jitterProvider,
        nowProvider = nowProvider
    )

    suspend fun executeWithRetryAndFallback(
        primaryModel: String,
        fallbackModel: String,
        apiKey: String,
        imageSizeKb: Int,
        payloadFactoryWithMaxTokens: (includeThinkingBudgetZero: Boolean, maxOutputTokens: Int) -> String,
        httpClient: GeminiHttpClient,
        responseParserWithMeta: (responseBody: String, maxOutputTokensUsed: Int, modelUsed: String) -> GeminiScanPageResult,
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
                    payloadJson = payloadFactoryWithMaxTokens(includeThinkingZero, MAX_OUTPUT_TOKENS)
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
                            payloadJson = payloadFactoryWithMaxTokens(false, MAX_OUTPUT_TOKENS)
                        )
                    }
                }

                when (response) {
                    is GeminiHttpResponse.HttpResult -> {
                        if (response.statusCode in 200..299) {
                            val firstParsed = enrichParsedResultMeta(
                                result = responseParserWithMeta(response.body, MAX_OUTPUT_TOKENS, activeModel),
                                modelUsed = activeModel,
                                imageSizeKb = imageSizeKb,
                                httpStatus = response.statusCode
                            )
                            val truncated = firstParsed.rawReplyInfo?.wasTruncated == true ||
                                firstParsed.errorDetail?.isTruncatedError == true

                            if (!truncated) {
                                return firstParsed
                            }

                            // Automatic single retry with maxOutputTokens = 8192 and thinkingBudget = 0
                            currentCoroutineContext().ensureActive()
                            onStatus(
                                ScanAttemptStatus.RetryingMaxTokens(
                                    model = activeModel,
                                    maxOutputTokens = RETRY_MAX_OUTPUT_TOKENS
                                )
                            )
                            var retryThinkingZero = true
                            var retryResp = httpClient.postGenerateContent(
                                model = activeModel,
                                apiKey = apiKey,
                                payloadJson = payloadFactoryWithMaxTokens(retryThinkingZero, RETRY_MAX_OUTPUT_TOKENS)
                            )
                            if (retryResp is GeminiHttpResponse.HttpResult && retryResp.statusCode == 400) {
                                val parsed400 = extractGoogleErrorFields(
                                    retryResp.body,
                                    retryResp.retryAfterHeader,
                                    apiKey
                                )
                                if (isThinkingConfigBadRequest(400, parsed400.errorMessage)) {
                                    retryThinkingZero = false
                                    currentCoroutineContext().ensureActive()
                                    retryResp = httpClient.postGenerateContent(
                                        model = activeModel,
                                        apiKey = apiKey,
                                        payloadJson = payloadFactoryWithMaxTokens(false, RETRY_MAX_OUTPUT_TOKENS)
                                    )
                                }
                            }
                            if (retryResp is GeminiHttpResponse.HttpResult && retryResp.statusCode in 200..299) {
                                val secondParsed = enrichParsedResultMeta(
                                    result = responseParserWithMeta(
                                        retryResp.body,
                                        RETRY_MAX_OUTPUT_TOKENS,
                                        activeModel
                                    ),
                                    modelUsed = activeModel,
                                    imageSizeKb = imageSizeKb,
                                    httpStatus = retryResp.statusCode
                                )
                                val secondTruncated = secondParsed.rawReplyInfo?.wasTruncated == true ||
                                    secondParsed.errorDetail?.isTruncatedError == true
                                return when {
                                    secondParsed.isSuccess && !secondTruncated -> secondParsed
                                    !secondParsed.isSuccess && firstParsed.isSuccess && firstParsed.rows.isNotEmpty() ->
                                        firstParsed
                                    firstParsed.isSuccess && secondParsed.isSuccess &&
                                        firstParsed.rows.size > secondParsed.rows.size ->
                                        firstParsed
                                    else -> secondParsed
                                }
                            }
                            return firstParsed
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

    private fun enrichParsedResultMeta(
        result: GeminiScanPageResult,
        modelUsed: String,
        imageSizeKb: Int,
        httpStatus: Int
    ): GeminiScanPageResult {
        val enrichedRaw = result.rawReplyInfo?.copy(
            modelUsed = result.rawReplyInfo.modelUsed.ifBlank { modelUsed }
        )
        return if (result.isSuccess) {
            result.copy(
                rawReplyInfo = enrichedRaw,
                readRowCount = result.rows.size
            )
        } else {
            val err = result.errorDetail?.copy(
                modelUsed = result.errorDetail.modelUsed.ifBlank { modelUsed },
                imageSizeKb = if (result.errorDetail.imageSizeKb > 0) result.errorDetail.imageSizeKb else imageSizeKb,
                httpStatus = result.errorDetail.httpStatus ?: httpStatus,
                rawReplyInfo = result.errorDetail.rawReplyInfo ?: enrichedRaw
            ) ?: GeminiScanErrorDetail(
                summary = "Invalid Gemini response",
                httpStatus = httpStatus,
                errorStatus = "PARSE_ERROR",
                errorMessage = "Could not parse extracted rows JSON.",
                modelUsed = modelUsed,
                imageSizeKb = imageSizeKb,
                rawReplyInfo = enrichedRaw
            )
            result.copy(
                errorDetail = err,
                rawReplyInfo = enrichedRaw ?: err.rawReplyInfo,
                readRowCount = 0
            )
        }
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

    private fun normalizeRowNameForOverlap(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^\\p{L}\\p{Nd}]"), "")
            .trim()

    private fun normalizeDoctorForOverlap(raw: String): String =
        raw.trim()
            .replace(Regex("^(dr\\.?|doctor|डॉ\\.?)\\s+", RegexOption.IGNORE_CASE), "")
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{Nd}]"), "")
            .trim()

    fun mergeSplitHalfRows(
        topRows: List<GeminiRegisterRow>,
        bottomRows: List<GeminiRegisterRow>
    ): List<GeminiRegisterRow> {
        if (topRows.isEmpty()) return bottomRows
        if (bottomRows.isEmpty()) return topRows

        val result = topRows.toMutableList()
        val overlapTailStart = (topRows.size - 6).coerceAtLeast(0)
        val usedTopIndices = HashSet<Int>()

        for (bRow in bottomRows) {
            val normBName = normalizeRowNameForOverlap(bRow.patientName)
            val normBAge = bRow.age.filter(Char::isDigit)
            val normBDoc = normalizeDoctorForOverlap(bRow.doctorName)
            var matchedIdx = -1
            if (normBName.isNotEmpty()) {
                for (idx in overlapTailStart until topRows.size) {
                    if (usedTopIndices.contains(idx)) continue
                    val existing = result[idx]
                    val normEName = normalizeRowNameForOverlap(existing.patientName)
                    val normEAge = existing.age.filter(Char::isDigit)
                    val normEDoc = normalizeDoctorForOverlap(existing.doctorName)
                    val ageCompatible = normBAge.isEmpty() || normEAge.isEmpty() || normBAge == normEAge
                    val doctorCompatible = normBDoc.isEmpty() || normEDoc.isEmpty() || normEDoc == normBDoc
                    if (normEName == normBName && ageCompatible && doctorCompatible) {
                        matchedIdx = idx
                        break
                    }
                }
            }
            if (matchedIdx >= 0) {
                usedTopIndices.add(matchedIdx)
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

    fun computeDownscaledImageHash(
        context: Context,
        uri: Uri,
        extraRotationDegrees: Int = 0,
        cropRect: com.example.scan.NormalizedCropRect? = null
    ): String? {
        return runCatching {
            val bitmap = GeminiRegisterScanner.loadAlignedBitmap(
                context = context,
                uri = uri,
                maxLongSide = 64,
                extraRotationDegrees = extraRotationDegrees,
                cropRect = cropRect
            )
            val scaled = if (bitmap.width != 32 || bitmap.height != 32) {
                Bitmap.createScaledBitmap(bitmap, 32, 32, true).also {
                    if (it !== bitmap && !bitmap.isRecycled) bitmap.recycle()
                }
            } else {
                bitmap
            }
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            if (!scaled.isRecycled) scaled.recycle()

            val digest = java.security.MessageDigest.getInstance("SHA-256")
            for (px in pixels) {
                // Quantize slightly or hash grayscale luminance + RGB so identical downscaled photos match reliably
                val r = ((px shr 16) and 0xFF) / 4
                val g = ((px shr 8) and 0xFF) / 4
                val b = (px and 0xFF) / 4
                digest.update(byteArrayOf(r.toByte(), g.toByte(), b.toByte()))
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrElse {
            // Fallback when URI points to non-image test resource or stream bytes
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(4096)
                    var read = stream.read(buf)
                    var total = 0
                    while (read > 0 && total < 256 * 1024) {
                        digest.update(buf, 0, read)
                        total += read
                        read = stream.read(buf)
                    }
                    if (total > 0) digest.digest().joinToString("") { "%02x".format(it) } else null
                }
            }.getOrNull()
        }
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
        includeThinkingBudgetZero: Boolean = false,
        maxOutputTokens: Int = GeminiRetryPolicy.MAX_OUTPUT_TOKENS
    ): String = GeminiRetryPolicy.buildGenerateContentPayloadJson(
        base64Jpeg = base64Jpeg,
        includeThinkingBudgetZero = includeThinkingBudgetZero,
        maxOutputTokens = maxOutputTokens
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

    fun parseGeminiRegisterResponse(
        responseBody: String,
        maxOutputTokensUsed: Int = GeminiRetryPolicy.MAX_OUTPUT_TOKENS,
        apiKeyToScrub: String = "",
        modelUsed: String = ""
    ): GeminiScanPageResult = GeminiRetryPolicy.parseGenerateContentResponse(
        responseBody = responseBody,
        maxOutputTokensUsed = maxOutputTokensUsed,
        apiKeyToScrub = apiKeyToScrub,
        modelUsed = modelUsed
    )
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
        maxSidePx: Int = 300,
        cropRect: NormalizedCropRect? = null
    ): ThumbnailLoadResult = withContext(Dispatchers.IO) {
        try {
            val bitmap = loadAlignedBitmap(
                context = context,
                uri = uri,
                maxLongSide = maxSidePx,
                extraRotationDegrees = extraRotationDegrees,
                cropRect = cropRect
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

    internal fun loadAlignedBitmap(
        context: Context,
        uri: Uri,
        maxLongSide: Int,
        extraRotationDegrees: Int,
        cropRect: NormalizedCropRect? = null
    ): Bitmap {
        val aligned = decodeAndTransformBitmap(
            context = context,
            uri = uri,
            maxLongSide = maxLongSide,
            extraRotationDegrees = extraRotationDegrees
        )
        if (cropRect == null || cropRect.isFullImage) {
            return aligned
        }
        return cropBitmapNormalized(aligned, cropRect, recycleSource = true)
    }

    internal fun cropBitmapNormalized(
        source: Bitmap,
        cropRect: NormalizedCropRect,
        recycleSource: Boolean = true
    ): Bitmap {
        val safe = cropRect.sanitized()
        val w = source.width
        val h = source.height
        val x = (safe.left * w).roundToInt().coerceIn(0, (w - 1).coerceAtLeast(0))
        val y = (safe.top * h).roundToInt().coerceIn(0, (h - 1).coerceAtLeast(0))
        val cw = ((safe.right - safe.left) * w).roundToInt().coerceIn(1, (w - x).coerceAtLeast(1))
        val ch = ((safe.bottom - safe.top) * h).roundToInt().coerceIn(1, (h - y).coerceAtLeast(1))
        val cropped = Bitmap.createBitmap(source, x, y, cw, ch)
        if (recycleSource && cropped !== source && !source.isRecycled) {
            source.recycle()
        }
        return cropped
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
                payloadFactoryWithMaxTokens = { includeThinkingZero, maxTokens ->
                    buildGeminiRequestBodyJson(
                        base64Jpeg = base64Image,
                        includeThinkingBudgetZero = includeThinkingZero,
                        maxOutputTokens = maxTokens
                    )
                },
                httpClient = defaultHttpClient,
                responseParserWithMeta = { body, maxTokens, activeModel ->
                    parseGeminiRegisterResponse(
                        responseBody = body,
                        maxOutputTokensUsed = maxTokens,
                        apiKeyToScrub = trimmedKey,
                        modelUsed = activeModel
                    )
                },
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
            payloadFactoryWithMaxTokens = { includeThinkingZero, maxTokens ->
                buildGeminiRequestBodyJson(
                    base64Jpeg = topBase64,
                    includeThinkingBudgetZero = includeThinkingZero,
                    maxOutputTokens = maxTokens
                )
            },
            httpClient = defaultHttpClient,
            responseParserWithMeta = { body, maxTokens, activeModel ->
                parseGeminiRegisterResponse(
                    responseBody = body,
                    maxOutputTokensUsed = maxTokens,
                    apiKeyToScrub = trimmedKey,
                    modelUsed = activeModel
                )
            },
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
            payloadFactoryWithMaxTokens = { includeThinkingZero, maxTokens ->
                buildGeminiRequestBodyJson(
                    base64Jpeg = bottomBase64,
                    includeThinkingBudgetZero = includeThinkingZero,
                    maxOutputTokens = maxTokens
                )
            },
            httpClient = defaultHttpClient,
            responseParserWithMeta = { body, maxTokens, activeModel ->
                parseGeminiRegisterResponse(
                    responseBody = body,
                    maxOutputTokensUsed = maxTokens,
                    apiKeyToScrub = trimmedKey,
                    modelUsed = activeModel
                )
            },
            onStatus = onStatus
        )
        if (!bottomResult.isSuccess) {
            return@withContext bottomResult
        }

        val mergedRows = RegisterImageUtils.mergeSplitHalfRows(topResult.rows, bottomResult.rows)
        val sumNullable: (Int?, Int?) -> Int? = { a, b ->
            if (a == null && b == null) null else (a ?: 0) + (b ?: 0)
        }
        val combinedRawInfo = GeminiRawReplyInfo(
            rawText = listOfNotNull(
                topResult.rawReplyInfo?.rawText?.takeIf { it.isNotBlank() }?.let { "--- Part 1 ---\n$it" },
                bottomResult.rawReplyInfo?.rawText?.takeIf { it.isNotBlank() }?.let { "--- Part 2 ---\n$it" }
            ).joinToString("\n\n"),
            finishReason = listOfNotNull(
                topResult.rawReplyInfo?.finishReason?.takeIf { it.isNotBlank() }?.let { "P1:$it" },
                bottomResult.rawReplyInfo?.finishReason?.takeIf { it.isNotBlank() }?.let { "P2:$it" }
            ).joinToString(" | "),
            blockReason = listOfNotNull(
                topResult.rawReplyInfo?.blockReason?.takeIf { it.isNotBlank() },
                bottomResult.rawReplyInfo?.blockReason?.takeIf { it.isNotBlank() }
            ).joinToString(" | "),
            promptTokenCount = sumNullable(
                topResult.rawReplyInfo?.promptTokenCount,
                bottomResult.rawReplyInfo?.promptTokenCount
            ),
            candidatesTokenCount = sumNullable(
                topResult.rawReplyInfo?.candidatesTokenCount,
                bottomResult.rawReplyInfo?.candidatesTokenCount
            ),
            thoughtsTokenCount = sumNullable(
                topResult.rawReplyInfo?.thoughtsTokenCount,
                bottomResult.rawReplyInfo?.thoughtsTokenCount
            ),
            totalTokenCount = sumNullable(
                topResult.rawReplyInfo?.totalTokenCount,
                bottomResult.rawReplyInfo?.totalTokenCount
            ),
            modelUsed = bottomResult.rawReplyInfo?.modelUsed
                ?.ifBlank { topResult.rawReplyInfo?.modelUsed.orEmpty() }
                .orEmpty(),
            maxOutputTokensUsed = maxOf(
                topResult.rawReplyInfo?.maxOutputTokensUsed ?: GeminiRetryPolicy.MAX_OUTPUT_TOKENS,
                bottomResult.rawReplyInfo?.maxOutputTokensUsed ?: GeminiRetryPolicy.MAX_OUTPUT_TOKENS
            ),
            wasTruncated = (topResult.rawReplyInfo?.wasTruncated == true) ||
                (bottomResult.rawReplyInfo?.wasTruncated == true)
        )
        GeminiScanPageResult(
            rows = mergedRows,
            errorDetail = null,
            rawReplyInfo = combinedRawInfo,
            readRowCount = mergedRows.size
        )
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
