package com.example.scan

import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
import com.example.domain.DoctorMatchResult
import com.example.domain.ExistingEntryMatcher
import com.example.domain.ExistingMatchInfo
import com.example.domain.MatchedTestLine
import com.example.domain.MergedPatientEntry
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergeAction
import com.example.domain.TestMatchResult

data class ScanDraftTestRow(
    val pageType: RegisterPageType,
    val rawTestName: String,
    val matchedTestId: String?,
    val entryPricePaise: Long,
    val manualCommissionType: CommissionRateType = CommissionRateType.NONE,
    val manualCommissionValue: Long = 0L,
    val manualCommissionInputText: String = ""
)

data class ScanDraftEntryRow(
    val id: String,
    val patientName: String,
    val age: String,
    val gender: Gender? = null,
    val patientMobile: String = "",
    val rawDoctorName: String,
    val matchedDoctorId: String?,
    val isSelfDoctor: Boolean,
    val candidateDoctorIds: List<String> = emptyList(),
    val needsCheck: Boolean = false,
    val checkReason: String? = null,
    val duplicateDismissed: Boolean = false,
    val mergeAction: ScanMergeAction? = null,
    val selectedTargetEntryId: String? = null,
    val mergeActionIsUserSelected: Boolean = false,
    val tests: List<ScanDraftTestRow> = emptyList()
)

data class ScanDraftPayload(
    val entryDate: String,
    val payCommissionNow: Boolean,
    val rows: List<ScanDraftEntryRow>
)

/**
 * Pure-Kotlin JSON codec for scan review drafts and learned aliases (no org.json / Android runtime dependency)
 * plus duplicate-entry detection helpers.
 *
 * Security/Privacy: drafts strictly store ONLY entry review fields — NEVER photo URIs/bytes or API keys.
 */
object ScanDraftCodec {

    const val SELF_ALIAS_SENTINEL = "__SELF__"

    fun fromReviewEntries(
        entryDate: String,
        payCommissionNow: Boolean,
        entries: List<MergedPatientEntry>
    ): ScanDraftPayload {
        val rows = entries.map { entry ->
            val matchedDocId = (entry.doctorMatch as? DoctorMatchResult.Matched)?.doctor?.id
            val isSelf = entry.doctorMatch is DoctorMatchResult.Self
            val candidates = (entry.doctorMatch as? DoctorMatchResult.ChooseDoctor)?.candidates?.map { it.id }.orEmpty()
            ScanDraftEntryRow(
                id = entry.id,
                patientName = entry.patientName,
                age = entry.age,
                gender = entry.gender,
                patientMobile = entry.patientMobile,
                rawDoctorName = entry.rawDoctorName,
                matchedDoctorId = matchedDocId,
                isSelfDoctor = isSelf,
                candidateDoctorIds = candidates,
                needsCheck = entry.needsCheck,
                checkReason = entry.checkReason,
                duplicateDismissed = entry.duplicateDismissed,
                mergeAction = entry.mergeAction,
                selectedTargetEntryId = entry.existingMatch.selectedTargetEntryId,
                mergeActionIsUserSelected = entry.mergeActionIsUserSelected,
                tests = entry.tests.map { line ->
                    ScanDraftTestRow(
                        pageType = line.pageType,
                        rawTestName = line.rawTestName,
                        matchedTestId = line.matchedTest?.id,
                        entryPricePaise = line.entryPricePaise,
                        manualCommissionType = line.manualCommissionType,
                        manualCommissionValue = line.manualCommissionValue,
                        manualCommissionInputText = line.manualCommissionInputText
                    )
                }
            )
        }
        return ScanDraftPayload(
            entryDate = entryDate,
            payCommissionNow = payCommissionNow,
            rows = rows
        )
    }

    fun toReviewEntries(
        draft: ScanDraftPayload,
        doctors: List<DoctorEntity>,
        testsCatalog: List<TestCatalogEntity>
    ): List<MergedPatientEntry> {
        val docById = doctors.associateBy { it.id }
        val testById = testsCatalog.associateBy { it.id }
        return draft.rows.map { row ->
            val doctorMatch: DoctorMatchResult = when {
                row.isSelfDoctor -> DoctorMatchResult.Self
                row.matchedDoctorId != null && docById[row.matchedDoctorId] != null ->
                    DoctorMatchResult.Matched(docById.getValue(row.matchedDoctorId))
                row.candidateDoctorIds.isNotEmpty() -> {
                    val candidates = row.candidateDoctorIds.mapNotNull { docById[it] }
                    if (candidates.isNotEmpty()) {
                        DoctorMatchResult.ChooseDoctor(candidates, row.rawDoctorName)
                    } else {
                        DoctorMatchResult.NotMatched(row.rawDoctorName)
                    }
                }
                else -> DoctorMatchResult.NotMatched(row.rawDoctorName)
            }
            val matchedLines = row.tests.map { t ->
                val catalogTest = t.matchedTestId?.let { testById[it] }
                val matchRes = if (catalogTest != null) {
                    TestMatchResult.Matched(catalogTest)
                } else {
                    TestMatchResult.NotMatched(t.rawTestName)
                }
                MatchedTestLine(
                    pageType = t.pageType,
                    rawTestName = t.rawTestName,
                    matchResult = matchRes,
                    matchedTest = catalogTest,
                    catalogPricePaise = catalogTest?.defaultPricePaise ?: t.entryPricePaise,
                    entryPricePaise = t.entryPricePaise.coerceAtLeast(0L),
                    manualCommissionType = t.manualCommissionType,
                    manualCommissionValue = t.manualCommissionValue,
                    manualCommissionInputText = t.manualCommissionInputText
                )
            }
            MergedPatientEntry(
                id = row.id,
                patientName = row.patientName,
                age = row.age,
                gender = row.gender,
                patientMobile = row.patientMobile,
                rawDoctorName = row.rawDoctorName,
                doctorMatch = doctorMatch,
                tests = matchedLines,
                needsCheck = row.needsCheck,
                checkReason = row.checkReason,
                duplicateDismissed = row.duplicateDismissed,
                existingMatch = ExistingMatchInfo(selectedTargetEntryId = row.selectedTargetEntryId),
                mergeAction = row.mergeAction,
                mergeActionIsUserSelected = row.mergeActionIsUserSelected,
                sourceRows = emptyList()
            )
        }
    }

    fun flagPossibleDuplicates(
        reviewEntries: List<MergedPatientEntry>,
        existingEntries: List<PatientEntryWithDetails>,
        entryDate: String,
        lockedMonths: Set<String> = emptySet()
    ): List<MergedPatientEntry> {
        return ExistingEntryMatcher.matchReviewRows(
            reviewEntries = reviewEntries,
            existingEntries = existingEntries,
            entryDate = entryDate,
            lockedMonths = lockedMonths
        )
    }

    fun encodeDraft(draft: ScanDraftPayload): String {
        val sb = StringBuilder()
        sb.append("{")
        sb.append("\"entryDate\":").append(quote(draft.entryDate)).append(",")
        sb.append("\"payCommissionNow\":").append(draft.payCommissionNow).append(",")
        sb.append("\"rows\":[")
        draft.rows.forEachIndexed { idx, row ->
            if (idx > 0) sb.append(",")
            sb.append("{")
            sb.append("\"id\":").append(quote(row.id)).append(",")
            sb.append("\"patientName\":").append(quote(row.patientName)).append(",")
            sb.append("\"age\":").append(quote(row.age)).append(",")
            sb.append("\"gender\":").append(row.gender?.name?.let(::quote) ?: "null").append(",")
            sb.append("\"patientMobile\":").append(quote(row.patientMobile)).append(",")
            sb.append("\"rawDoctorName\":").append(quote(row.rawDoctorName)).append(",")
            sb.append("\"matchedDoctorId\":").append(row.matchedDoctorId?.let(::quote) ?: "null").append(",")
            sb.append("\"isSelfDoctor\":").append(row.isSelfDoctor).append(",")
            sb.append("\"candidateDoctorIds\":[")
            row.candidateDoctorIds.forEachIndexed { cIdx, cid ->
                if (cIdx > 0) sb.append(",")
                sb.append(quote(cid))
            }
            sb.append("],")
            sb.append("\"needsCheck\":").append(row.needsCheck).append(",")
            sb.append("\"checkReason\":").append(row.checkReason?.let(::quote) ?: "null").append(",")
            sb.append("\"duplicateDismissed\":").append(row.duplicateDismissed).append(",")
            sb.append("\"mergeAction\":").append(row.mergeAction?.name?.let(::quote) ?: "null").append(",")
            sb.append("\"selectedTargetEntryId\":").append(row.selectedTargetEntryId?.let(::quote) ?: "null").append(",")
            sb.append("\"mergeActionIsUserSelected\":").append(row.mergeActionIsUserSelected).append(",")
            sb.append("\"tests\":[")
            row.tests.forEachIndexed { tIdx, test ->
                if (tIdx > 0) sb.append(",")
                sb.append("{")
                sb.append("\"pageType\":").append(quote(test.pageType.name)).append(",")
                sb.append("\"rawTestName\":").append(quote(test.rawTestName)).append(",")
                sb.append("\"matchedTestId\":").append(test.matchedTestId?.let(::quote) ?: "null").append(",")
                sb.append("\"entryPricePaise\":").append(test.entryPricePaise).append(",")
                sb.append("\"manualCommissionType\":").append(quote(test.manualCommissionType.name)).append(",")
                sb.append("\"manualCommissionValue\":").append(test.manualCommissionValue).append(",")
                sb.append("\"manualCommissionInputText\":").append(quote(test.manualCommissionInputText))
                sb.append("}")
            }
            sb.append("]")
            sb.append("}")
        }
        sb.append("]")
        sb.append("}")
        return sb.toString()
    }

    fun decodeDraft(raw: String?): ScanDraftPayload? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val root = SimpleJsonReader(raw).parseValue() as? Map<*, *> ?: return null
            val entryDate = root["entryDate"] as? String ?: return null
            val payNow = root["payCommissionNow"] as? Boolean ?: true
            val rowsList = root["rows"] as? List<*> ?: return null
            val rows = rowsList.mapNotNull { item ->
                val obj = item as? Map<*, *> ?: return@mapNotNull null
                val testsList = (obj["tests"] as? List<*>).orEmpty().mapNotNull { tItem ->
                    val tObj = tItem as? Map<*, *> ?: return@mapNotNull null
                    val pageType = (tObj["pageType"] as? String)?.let {
                        runCatching { RegisterPageType.valueOf(it) }.getOrNull()
                    } ?: RegisterPageType.USG
                    val commType = (tObj["manualCommissionType"] as? String)?.let {
                        runCatching { CommissionRateType.valueOf(it) }.getOrNull()
                    } ?: CommissionRateType.NONE
                    ScanDraftTestRow(
                        pageType = pageType,
                        rawTestName = tObj["rawTestName"] as? String ?: "",
                        matchedTestId = tObj["matchedTestId"] as? String,
                        entryPricePaise = (tObj["entryPricePaise"] as? Number)?.toLong() ?: 0L,
                        manualCommissionType = commType,
                        manualCommissionValue = (tObj["manualCommissionValue"] as? Number)?.toLong() ?: 0L,
                        manualCommissionInputText = tObj["manualCommissionInputText"] as? String ?: ""
                    )
                }
                val gender = (obj["gender"] as? String)?.let {
                    runCatching { Gender.valueOf(it) }.getOrNull()
                }
                val candidates = (obj["candidateDoctorIds"] as? List<*>).orEmpty().mapNotNull { it as? String }
                val mergeAction = (obj["mergeAction"] as? String)?.let {
                    runCatching { ScanMergeAction.valueOf(it) }.getOrNull()
                }
                ScanDraftEntryRow(
                    id = (obj["id"] as? String).orEmpty().ifBlank { java.util.UUID.randomUUID().toString() },
                    patientName = obj["patientName"] as? String ?: "",
                    age = obj["age"] as? String ?: "",
                    gender = gender,
                    patientMobile = obj["patientMobile"] as? String ?: "",
                    rawDoctorName = obj["rawDoctorName"] as? String ?: "",
                    matchedDoctorId = obj["matchedDoctorId"] as? String,
                    isSelfDoctor = obj["isSelfDoctor"] as? Boolean ?: false,
                    candidateDoctorIds = candidates,
                    needsCheck = obj["needsCheck"] as? Boolean ?: false,
                    checkReason = obj["checkReason"] as? String,
                    duplicateDismissed = obj["duplicateDismissed"] as? Boolean ?: false,
                    mergeAction = mergeAction,
                    selectedTargetEntryId = obj["selectedTargetEntryId"] as? String,
                    mergeActionIsUserSelected = obj["mergeActionIsUserSelected"] as? Boolean ?: false,
                    tests = testsList
                )
            }
            ScanDraftPayload(
                entryDate = entryDate,
                payCommissionNow = payNow,
                rows = rows
            )
        }.getOrNull()
    }

    fun encodeAliases(aliases: Map<String, String>): String {
        val sb = StringBuilder()
        sb.append("{")
        aliases.entries.forEachIndexed { idx, (k, v) ->
            if (idx > 0) sb.append(",")
            sb.append(quote(k)).append(":").append(quote(v))
        }
        sb.append("}")
        return sb.toString()
    }

    fun decodeAliases(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = SimpleJsonReader(raw).parseValue() as? Map<*, *> ?: return emptyMap()
            val out = LinkedHashMap<String, String>(obj.size)
            obj.forEach { (k, v) ->
                val key = k as? String
                val value = v as? String
                if (!key.isNullOrBlank() && !value.isNullOrBlank()) {
                    out[key] = value
                }
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun quote(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (ch < ' ') {
                        sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private class SimpleJsonReader(private val input: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= input.length) error("Unexpected EOF")
            return when (val ch = input[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> expectLiteral("true", true)
                'f' -> expectLiteral("false", false)
                'n' -> expectLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> error("Unexpected char $ch at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == '}') {
                pos++
                return map
            }
            while (pos < input.length) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                require(pos < input.length && input[pos] == ':')
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                } else {
                    break
                }
            }
            skipWhitespace()
            if (pos < input.length && input[pos] == '}') pos++
            return map
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == ']') {
                pos++
                return list
            }
            while (pos < input.length) {
                list.add(parseValue())
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                } else {
                    break
                }
            }
            skipWhitespace()
            if (pos < input.length && input[pos] == ']') pos++
            return list
        }

        private fun parseString(): String {
            require(pos < input.length && input[pos] == '"')
            pos++
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) error("Unterminated escape")
                        when (val esc = input[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = input.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            var isDouble = false
            if (pos < input.length && input[pos] == '.') {
                isDouble = true
                pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                isDouble = true
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            val rawNum = input.substring(start, pos)
            return if (isDouble) rawNum.toDouble() else rawNum.toLong()
        }

        private fun <T> expectLiteral(lit: String, value: T): T {
            require(input.startsWith(lit, pos))
            pos += lit.length
            return value
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) pos++
        }
    }
}
