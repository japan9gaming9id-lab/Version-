package com.example.scan

import com.example.domain.RegisterPageType
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Normalized X fractions (0f..1f) dividing the 4 register columns left-to-right:
 * [0 .. nameEnd)      -> Patient Name (optional leading serial is stripped)
 * [nameEnd .. ageEnd) -> Age
 * [ageEnd .. doctorEnd) -> Referring Doctor
 * [doctorEnd .. 1f]   -> Tests
 */
data class ColumnDividers(
    val nameEnd: Float = 0.32f,
    val ageEnd: Float = 0.44f,
    val doctorEnd: Float = 0.70f
) {
    fun sanitized(): ColumnDividers {
        val minEdge = 0.08f
        val maxEdge = 0.94f
        val minGap = 0.06f
        val c1 = nameEnd.coerceIn(minEdge, maxEdge - 2 * minGap)
        val c2 = ageEnd.coerceIn(c1 + minGap, maxEdge - minGap)
        val c3 = doctorEnd.coerceIn(c2 + minGap, maxEdge)
        return ColumnDividers(nameEnd = c1, ageEnd = c2, doctorEnd = c3)
    }

    companion object {
        val DEFAULT_USG = ColumnDividers(nameEnd = 0.32f, ageEnd = 0.44f, doctorEnd = 0.70f)
        val DEFAULT_PATHOLOGY = ColumnDividers(nameEnd = 0.32f, ageEnd = 0.44f, doctorEnd = 0.70f)

        fun defaultFor(pageType: RegisterPageType): ColumnDividers = when (pageType) {
            RegisterPageType.USG -> DEFAULT_USG
            RegisterPageType.PATHOLOGY -> DEFAULT_PATHOLOGY
        }
    }
}

enum class RegisterColumn {
    NAME,
    AGE,
    DOCTOR,
    TESTS
}

/**
 * Normalized crop rectangle in 0f..1f coordinates of the upright (EXIF + user rotated) image.
 */
data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val isFullImage: Boolean
        get() = left <= 0.01f && top <= 0.01f && right >= 0.99f && bottom >= 0.99f

    fun sanitized(): NormalizedCropRect {
        val minSpan = 0.12f
        val l = left.coerceIn(0f, 1f - minSpan)
        val t = top.coerceIn(0f, 1f - minSpan)
        val r = right.coerceIn(l + minSpan, 1f)
        val b = bottom.coerceIn(t + minSpan, 1f)
        return NormalizedCropRect(l, t, r, b)
    }
}

data class OcrWordElement(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val confidence: Float? = null,
    val isDevanagari: Boolean = false
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
    val area: Float get() = width * height
}

data class OfflineParseResult(
    val rows: List<GeminiRegisterRow>,
    val rawText: String,
    val averageConfidence: Float?,
    val totalElementCount: Int,
    val lowConfidenceCount: Int,
    val emptyNameCount: Int
) {
    val isLowConfidence: Boolean
        get() = totalElementCount > 0 && (
            (averageConfidence != null && averageConfidence < 0.68f) ||
                (lowConfidenceCount * 2 >= totalElementCount)
            )

    val isMostlyEmptyNames: Boolean
        get() = rows.isNotEmpty() && emptyNameCount * 2 > rows.size
}

/**
 * Pure-Kotlin table reconstruction from OCR word elements (zero android.* dependencies).
 * Keeps rows with unreadable/empty names or unreadable tests so Review marks them "Check".
 */
object OfflineRegisterParser {

    private val DEVANAGARI_REGEX = Regex("[\\u0900-\\u097F]")
    private val RULED_LINE_REGEX = Regex("^[\\s\\-_=~.*|/\\\\:+•·]+$")
    private val LEADING_SERIAL_REGEX = Regex(
        "^(?:\\(?[0-9\\u0966-\\u096F]{1,4}\\)?\\s*[.):\\-]+\\s*|\\([0-9\\u0966-\\u096F]{1,4}\\)\\s*|[0-9\\u0966-\\u096F]{1,4}\\s+(?=[A-Za-z\\u0900-\\u097F]))"
    )
    private val SERIAL_ONLY_REGEX = Regex("^\\(?[0-9\\u0966-\\u096F]{1,4}\\)?[.):\\-]*$")
    private val TEST_SPLIT_REGEX = Regex("[,+&/;\\n\\r]+")

    private val HEADER_TOKENS: Set<String> = setOf(
        "SR", "SRNO", "SNO", "SL", "SLNO", "SERIAL", "NO",
        "NAME", "PATIENT", "PATIENTNAME", "PTNAME", "PATIENTSNAME",
        "AGE", "SEX", "AGESEX", "AG", "YR", "YRS", "YEAR", "YEARS",
        "DOCTOR", "DR", "REF", "REFER", "REFERRED", "REFERREDBY", "REFDOCTOR", "REFBY", "DRNAME", "DOCTORNAME",
        "TEST", "TESTS", "INVESTIGATION", "INVESTIGATIONS", "TESTNAME", "EXAM", "EXAMINATION",
        "DATE", "FEE", "FEES", "AMT", "AMOUNT", "RS", "PAID", "REMARK", "REMARKS", "SIGN",
        "नाम", "मरीज़", "मरीज", "रोगी", "मरीजकानाम", "मरीज़कानाम", "क्रमांक", "क्र",
        "उम्र", "आयु", "डॉ", "डॉक्टर", "चिकित्सक", "जांच", "जाँच", "परीक्षण", "दिनांक", "तारीख"
    )

    private fun containsDevanagari(text: String): Boolean = DEVANAGARI_REGEX.containsMatchIn(text)

    private fun normalizeHeaderToken(raw: String): String {
        return raw.trim()
            .uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9\\u0900-\\u097F]"), "")
    }

    private fun isPureHeaderText(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || RULED_LINE_REGEX.matches(trimmed)) return false
        val fullNorm = normalizeHeaderToken(trimmed)
        if (fullNorm in HEADER_TOKENS) return true
        val parts = trimmed.split(Regex("[\\s./,:|\\-()]+"))
            .map { normalizeHeaderToken(it) }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return false
        return parts.all { it in HEADER_TOKENS }
    }

    fun intersectionOverMinArea(a: OcrWordElement, b: OcrWordElement): Float {
        val xOverlap = min(a.right, b.right) - max(a.left, b.left)
        val yOverlap = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (xOverlap <= 0f || yOverlap <= 0f) return 0f
        val inter = xOverlap * yOverlap
        val minArea = min(a.area, b.area)
        if (minArea <= 0f) return 0f
        return inter / minArea
    }

    fun intersectionOverUnion(a: OcrWordElement, b: OcrWordElement): Float {
        val xOverlap = min(a.right, b.right) - max(a.left, b.left)
        val yOverlap = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (xOverlap <= 0f || yOverlap <= 0f) return 0f
        val inter = xOverlap * yOverlap
        val union = a.area + b.area - inter
        if (union <= 0f) return 0f
        return inter / union
    }

    /**
     * Merges word elements returned by Latin and Devanagari bundled ML Kit recognizers.
     * Overlapping bounding boxes are deduplicated by keeping the higher-confidence element.
     */
    fun mergeScriptElements(
        latinElements: List<OcrWordElement>,
        devanagariElements: List<OcrWordElement>
    ): List<OcrWordElement> {
        val validLatin = latinElements.filter { it.text.isNotBlank() }
        val validDeva = devanagariElements.filter { it.text.isNotBlank() }
        if (validLatin.isEmpty()) return validDeva
        if (validDeva.isEmpty()) return validLatin

        val merged = validLatin.toMutableList()
        for (deva in validDeva) {
            var overlappingIdx = -1
            var bestOverlap = 0f
            for (i in merged.indices) {
                val existing = merged[i]
                val overlapMin = intersectionOverMinArea(existing, deva)
                val iou = intersectionOverUnion(existing, deva)
                if (overlapMin >= 0.45f || iou >= 0.35f) {
                    val score = max(overlapMin, iou)
                    if (score > bestOverlap) {
                        bestOverlap = score
                        overlappingIdx = i
                    }
                }
            }
            if (overlappingIdx < 0) {
                merged.add(deva)
            } else {
                val existing = merged[overlappingIdx]
                val devaConf = deva.confidence ?: -1f
                val existConf = existing.confidence ?: -1f
                val chooseDeva = when {
                    devaConf >= 0f && existConf >= 0f && abs(devaConf - existConf) > 0.02f -> devaConf > existConf
                    devaConf >= 0f && existConf < 0f -> true
                    existConf >= 0f && devaConf < 0f -> false
                    containsDevanagari(deva.text) && !containsDevanagari(existing.text) -> true
                    else -> deva.text.trim().length > existing.text.trim().length
                }
                if (chooseDeva) {
                    merged[overlappingIdx] = deva
                }
            }
        }
        return merged
    }

    /**
     * Groups word elements into visual rows using vertical centers within 0.6 * medianTextHeight.
     * Rows are ordered top-to-bottom; words within each row are ordered left-to-right.
     */
    fun clusterRows(elements: List<OcrWordElement>): List<List<OcrWordElement>> {
        val clean = elements.filter { it.text.isNotBlank() }
        if (clean.isEmpty()) return emptyList()

        val heights = clean.map { it.height }.filter { it > 0.5f }.sorted()
        val medianHeight = if (heights.isEmpty()) {
            24f
        } else {
            val mid = heights.size / 2
            if (heights.size % 2 == 1) heights[mid] else (heights[mid - 1] + heights[mid]) / 2f
        }
        val yTolerance = max(4f, 0.6f * medianHeight)

        val sortedByY = clean.sortedWith(compareBy<OcrWordElement> { it.centerY }.thenBy { it.left })
        val clusters = mutableListOf<MutableList<OcrWordElement>>()
        val clusterMeans = mutableListOf<Float>()

        for (el in sortedByY) {
            var targetIdx = -1
            var bestDist = Float.MAX_VALUE
            for (i in clusters.indices) {
                val dist = abs(el.centerY - clusterMeans[i])
                if (dist <= yTolerance && dist < bestDist) {
                    bestDist = dist
                    targetIdx = i
                }
            }
            if (targetIdx < 0) {
                clusters.add(mutableListOf(el))
                clusterMeans.add(el.centerY)
            } else {
                val list = clusters[targetIdx]
                list.add(el)
                clusterMeans[targetIdx] = list.map { it.centerY }.average().toFloat()
            }
        }

        return clusters
            .zip(clusterMeans)
            .sortedBy { it.second }
            .map { (rowEls, _) -> rowEls.sortedBy { it.left } }
    }

    fun assignColumn(
        centerX: Float,
        imageWidth: Float,
        dividers: ColumnDividers
    ): RegisterColumn {
        val safeDivs = dividers.sanitized()
        val w = max(1f, imageWidth)
        val frac = (centerX / w).coerceIn(0f, 1f)
        return when {
            frac < safeDivs.nameEnd -> RegisterColumn.NAME
            frac < safeDivs.ageEnd -> RegisterColumn.AGE
            frac < safeDivs.doctorEnd -> RegisterColumn.DOCTOR
            else -> RegisterColumn.TESTS
        }
    }

    fun stripLeadingSerial(rawName: String): String {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return ""
        if (SERIAL_ONLY_REGEX.matches(trimmed)) return ""
        return trimmed.replace(LEADING_SERIAL_REGEX, "").trim()
    }

    fun devanagariDigitsToAscii(raw: String): String {
        if (raw.isEmpty()) return raw
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            if (ch in '\u0966'..'\u096F') {
                sb.append(('0'.code + (ch.code - '\u0966'.code)).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun parseAgeDigits(rawAge: String): String {
        val ascii = devanagariDigitsToAscii(rawAge).trim()
        if (ascii.isEmpty()) return ""
        val match = Regex("\\d{1,3}").find(ascii) ?: return ""
        val num = match.value.toIntOrNull() ?: return ""
        return if (num in 0..125) num.toString() else ""
    }

    fun splitTests(rawTests: String): List<String> {
        val trimmed = rawTests.trim()
        if (trimmed.isEmpty() || RULED_LINE_REGEX.matches(trimmed)) return emptyList()
        return trimmed
            .split(TEST_SPLIT_REGEX)
            .map { it.trim().trim('-', '.', ':') }
            .filter { token ->
                token.isNotEmpty() && !RULED_LINE_REGEX.matches(token)
            }
    }

    fun parse(
        elements: List<OcrWordElement>,
        imageWidth: Float,
        dividers: ColumnDividers
    ): OfflineParseResult {
        val cleanElements = elements.filter { el ->
            val t = el.text.trim()
            t.isNotEmpty()
        }
        if (cleanElements.isEmpty()) {
            return OfflineParseResult(
                rows = emptyList(),
                rawText = "",
                averageConfidence = null,
                totalElementCount = 0,
                lowConfidenceCount = 0,
                emptyNameCount = 0
            )
        }

        val safeDivs = dividers.sanitized()
        val clusteredRows = clusterRows(cleanElements)
        val parsedRows = mutableListOf<GeminiRegisterRow>()
        val rawTextLines = mutableListOf<String>()

        var confSum = 0.0
        var confCount = 0
        var lowConfCount = 0

        cleanElements.forEach { el ->
            val conf = el.confidence
            if (conf != null && conf >= 0f) {
                confSum += conf
                confCount++
                if (conf < 0.55f) lowConfCount++
            }
        }

        for (rowElements in clusteredRows) {
            val nonNoise = rowElements.filter { !RULED_LINE_REGEX.matches(it.text.trim()) }
            if (nonNoise.isEmpty()) continue

            val rawLineText = rowElements.joinToString(" ") { it.text.trim() }
            rawTextLines.add(rawLineText)

            val nameWords = mutableListOf<String>()
            val ageWords = mutableListOf<String>()
            val docWords = mutableListOf<String>()
            val testWords = mutableListOf<String>()

            for (el in nonNoise) {
                val word = el.text.trim()
                if (word.isEmpty()) continue
                when (assignColumn(el.centerX, imageWidth, safeDivs)) {
                    RegisterColumn.NAME -> nameWords.add(word)
                    RegisterColumn.AGE -> ageWords.add(word)
                    RegisterColumn.DOCTOR -> docWords.add(word)
                    RegisterColumn.TESTS -> testWords.add(word)
                }
            }

            val rawNameCol = nameWords.joinToString(" ").trim()
            val rawAgeCol = ageWords.joinToString(" ").trim()
            val rawDocCol = docWords.joinToString(" ").trim()
            val rawTestsCol = testWords.joinToString(" ").trim()

            // Header skipping check
            val cleanedName = if (isPureHeaderText(rawNameCol)) {
                // Entire row is likely a table header
                continue
            } else {
                stripLeadingSerial(rawNameCol)
            }

            val headerColCount = listOf(rawNameCol, rawAgeCol, rawDocCol, rawTestsCol)
                .count { it.isNotEmpty() && isPureHeaderText(it) }
            if (headerColCount >= 2) {
                continue
            }

            val cleanAge = if (isPureHeaderText(rawAgeCol)) "" else parseAgeDigits(rawAgeCol)
            val cleanDoc = if (isPureHeaderText(rawDocCol)) "" else rawDocCol
            val cleanTests = if (isPureHeaderText(rawTestsCol)) emptyList() else splitTests(rawTestsCol)

            // If Name is empty and no real non-header patient data exists in any other column, skip (ruled/blank/stray serial row)
            val hasOtherPatientData = cleanAge.isNotEmpty() || cleanDoc.isNotEmpty() || cleanTests.isNotEmpty() ||
                (!isPureHeaderText(rawAgeCol) && rawAgeCol.isNotEmpty())
            if (cleanedName.isEmpty() && !hasOtherPatientData) {
                continue
            }

            parsedRows.add(
                GeminiRegisterRow(
                    patientName = cleanedName,
                    age = cleanAge,
                    doctorName = cleanDoc,
                    tests = cleanTests
                )
            )
        }

        val emptyNames = parsedRows.count { it.patientName.isBlank() }
        val avgConf = if (confCount > 0) (confSum / confCount).toFloat() else null

        return OfflineParseResult(
            rows = parsedRows,
            rawText = rawTextLines.joinToString("\n"),
            averageConfidence = avgConf,
            totalElementCount = confCount.takeIf { it > 0 } ?: cleanElements.size,
            lowConfidenceCount = lowConfCount,
            emptyNameCount = emptyNames
        )
    }
}
