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
import com.example.domain.PriceAllocationMode
import com.example.domain.RegisterMerger
import com.example.domain.RegisterPageType
import com.example.domain.RemovedScanTest
import com.example.domain.ScanMergeAction
import com.example.domain.SourcePatientRow
import com.example.domain.TestMatchResult

data class ScanDraftTestRow(
    val pageType: RegisterPageType,
    val rawTestName: String,
    val matchedTestId: String?,
    val entryPricePaise: Long,
    val manualCommissionType: CommissionRateType = CommissionRateType.NONE,
    val manualCommissionValue: Long = 0L,
    val manualCommissionInputText: String = "",
    val listPricePaise: Long = entryPricePaise,
    val isPriceLocked: Boolean = false,
    val isAddedInPreview: Boolean = false
)

data class ScanDraftRemovedTest(
    val removedId: String,
    val sourceRowId: String? = null,
    val test: ScanDraftTestRow
)

data class ScanDraftSourceRow(
    val sourceId: String,
    val pageType: RegisterPageType,
    val pageIndex: Int,
    val rawPatientName: String,
    val rawAge: String,
    val parsedAge: Int?,
    val rawDoctorName: String,
    val matchedDoctorId: String?,
    val isSelfDoctor: Boolean,
    val candidateDoctorIds: List<String> = emptyList(),
    val tests: List<ScanDraftTestRow> = emptyList()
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
    val mergeReason: String? = null,
    val removedDuplicateTestNames: List<String> = emptyList(),
    val sameNameCheck: Boolean = false,
    val duplicateDismissed: Boolean = false,
    val mergeAction: ScanMergeAction? = null,
    val selectedTargetEntryId: String? = null,
    val mergeActionIsUserSelected: Boolean = false,
    val receivedTotalText: String = "",
    val receivedTotalPaise: Long? = null,
    val allocationMode: PriceAllocationMode = PriceAllocationMode.PROPORTIONAL,
    val tests: List<ScanDraftTestRow> = emptyList(),
    val sourceRows: List<ScanDraftSourceRow> = emptyList(),
    val removedTests: List<ScanDraftRemovedTest> = emptyList()
)

data class ScanDraftPayload(
    val entryDate: String,
    val payCommissionNow: Boolean,
    val rows: List<ScanDraftEntryRow>,
    val preMergeRows: List<ScanDraftEntryRow> = emptyList(),
    val mergeStepState: ScanMergeStepState = ScanMergeStepState.NONE,
    val differentPersonPairs: List<DifferentPersonPair> = emptyList()
)

/**
 * Pure-Kotlin JSON codec for scan review drafts, learned aliases, and "Different person" exclusions.
 *
 * Security/Privacy: drafts strictly store ONLY entry review fields — NEVER photo URIs/bytes, API keys,
 * and never log patient data.
 */
object ScanDraftCodec {

    const val SELF_ALIAS_SENTINEL = "__SELF__"

    fun fromReviewEntries(
        entryDate: String,
        payCommissionNow: Boolean,
        entries: List<MergedPatientEntry>,
        preMergeEntries: List<MergedPatientEntry> = emptyList(),
        mergeStepState: ScanMergeStepState = ScanMergeStepState.NONE,
        differentPersonPairs: List<DifferentPersonPair> = emptyList()
    ): ScanDraftPayload {
        return ScanDraftPayload(
            entryDate = entryDate,
            payCommissionNow = payCommissionNow,
            rows = entries.map(::toDraftEntryRow),
            preMergeRows = preMergeEntries.map(::toDraftEntryRow),
            mergeStepState = mergeStepState,
            differentPersonPairs = differentPersonPairs
        )
    }

    private fun toDraftEntryRow(entry: MergedPatientEntry): ScanDraftEntryRow {
        val matchedDocId = (entry.doctorMatch as? DoctorMatchResult.Matched)?.doctor?.id
        val isSelf = entry.doctorMatch is DoctorMatchResult.Self
        val candidates = (entry.doctorMatch as? DoctorMatchResult.ChooseDoctor)?.candidates?.map { it.id }.orEmpty()
        return ScanDraftEntryRow(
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
            mergeReason = entry.mergeReason,
            removedDuplicateTestNames = entry.removedDuplicateTestNames,
            sameNameCheck = entry.sameNameCheck,
            duplicateDismissed = entry.duplicateDismissed,
            mergeAction = entry.mergeAction,
            selectedTargetEntryId = entry.existingMatch.selectedTargetEntryId,
            mergeActionIsUserSelected = entry.mergeActionIsUserSelected,
            receivedTotalText = entry.receivedTotalText,
            receivedTotalPaise = entry.receivedTotalPaise,
            allocationMode = entry.allocationMode,
            tests = entry.tests.map { toDraftTestRow(it, it.lineId in entry.lockedLineIds || it.isPriceLocked) },
            sourceRows = entry.sourceRows.map(::toDraftSourceRow),
            removedTests = entry.removedTests.map { rem ->
                ScanDraftRemovedTest(
                    removedId = rem.removedId,
                    sourceRowId = rem.sourceRowId,
                    test = toDraftTestRow(rem.line, rem.line.isPriceLocked)
                )
            }
        )
    }

    private fun toDraftSourceRow(src: SourcePatientRow): ScanDraftSourceRow {
        val matchedDocId = (src.doctorMatch as? DoctorMatchResult.Matched)?.doctor?.id
        val isSelf = src.doctorMatch is DoctorMatchResult.Self
        val candidates = (src.doctorMatch as? DoctorMatchResult.ChooseDoctor)?.candidates?.map { it.id }.orEmpty()
        return ScanDraftSourceRow(
            sourceId = src.sourceId,
            pageType = src.pageType,
            pageIndex = src.pageIndex,
            rawPatientName = src.rawPatientName,
            rawAge = src.rawAge,
            parsedAge = src.parsedAge,
            rawDoctorName = src.rawDoctorName,
            matchedDoctorId = matchedDocId,
            isSelfDoctor = isSelf,
            candidateDoctorIds = candidates,
            tests = src.tests.map { toDraftTestRow(it, it.isPriceLocked) }
        )
    }

    private fun toDraftTestRow(line: MatchedTestLine, locked: Boolean = line.isPriceLocked): ScanDraftTestRow {
        return ScanDraftTestRow(
            pageType = line.pageType,
            rawTestName = line.rawTestName,
            matchedTestId = line.matchedTest?.id,
            entryPricePaise = line.entryPricePaise,
            manualCommissionType = line.manualCommissionType,
            manualCommissionValue = line.manualCommissionValue,
            manualCommissionInputText = line.manualCommissionInputText,
            listPricePaise = line.listPricePaise,
            isPriceLocked = locked,
            isAddedInPreview = line.isAddedInPreview
        )
    }

    fun toReviewEntries(
        draft: ScanDraftPayload,
        doctors: List<DoctorEntity>,
        testsCatalog: List<TestCatalogEntity>
    ): List<MergedPatientEntry> {
        return toMergedEntries(draft.rows, doctors, testsCatalog)
    }

    fun toPreMergeEntries(
        draft: ScanDraftPayload,
        doctors: List<DoctorEntity>,
        testsCatalog: List<TestCatalogEntity>
    ): List<MergedPatientEntry> {
        return toMergedEntries(draft.preMergeRows, doctors, testsCatalog)
    }

    private fun toMergedEntries(
        draftRows: List<ScanDraftEntryRow>,
        doctors: List<DoctorEntity>,
        testsCatalog: List<TestCatalogEntity>
    ): List<MergedPatientEntry> {
        val docById = doctors.associateBy { it.id }
        val testById = testsCatalog.associateBy { it.id }
        return draftRows.map { row ->
            val doctorMatch = resolveDoctorMatch(
                isSelfDoctor = row.isSelfDoctor,
                matchedDoctorId = row.matchedDoctorId,
                candidateDoctorIds = row.candidateDoctorIds,
                rawDoctorName = row.rawDoctorName,
                docById = docById
            )
            val rawLines = resolveTestLines(row.tests, testById)
            val deduped = RegisterMerger.dedupeTests(rawLines)
            val combinedRemovedNames = if (deduped.droppedCount > 0) {
                (row.removedDuplicateTestNames + deduped.droppedNames).distinct()
            } else {
                row.removedDuplicateTestNames
            }
            val restoredSources = row.sourceRows.map { src ->
                SourcePatientRow(
                    sourceId = src.sourceId,
                    pageType = src.pageType,
                    pageIndex = src.pageIndex,
                    rawPatientName = src.rawPatientName,
                    rawAge = src.rawAge,
                    parsedAge = src.parsedAge,
                    rawDoctorName = src.rawDoctorName,
                    doctorMatch = resolveDoctorMatch(
                        isSelfDoctor = src.isSelfDoctor,
                        matchedDoctorId = src.matchedDoctorId,
                        candidateDoctorIds = src.candidateDoctorIds,
                        rawDoctorName = src.rawDoctorName,
                        docById = docById
                    ),
                    tests = RegisterMerger.dedupeTests(resolveTestLines(src.tests, testById)).tests
                )
            }
            val restoredLockedIds = deduped.tests.filter { it.isPriceLocked }.map { it.lineId }.toSet()
            val restoredRemoved = row.removedTests.map { rem ->
                RemovedScanTest(
                    removedId = rem.removedId.ifBlank { java.util.UUID.randomUUID().toString() },
                    sourceRowId = rem.sourceRowId,
                    line = resolveSingleTestLine(rem.test, testById)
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
                tests = deduped.tests,
                needsCheck = row.needsCheck,
                checkReason = row.checkReason,
                mergeReason = row.mergeReason,
                removedDuplicateTestNames = combinedRemovedNames,
                sameNameCheck = row.sameNameCheck,
                duplicateDismissed = row.duplicateDismissed,
                existingMatch = ExistingMatchInfo(selectedTargetEntryId = row.selectedTargetEntryId),
                mergeAction = row.mergeAction,
                mergeActionIsUserSelected = row.mergeActionIsUserSelected,
                sourceRows = restoredSources,
                receivedTotalText = row.receivedTotalText,
                receivedTotalPaise = row.receivedTotalPaise,
                allocationMode = row.allocationMode,
                lockedLineIds = restoredLockedIds,
                removedTests = restoredRemoved
            ).reapplyPriceAllocation(showResplitNoteIfActive = false)
        }
    }

    private fun resolveDoctorMatch(
        isSelfDoctor: Boolean,
        matchedDoctorId: String?,
        candidateDoctorIds: List<String>,
        rawDoctorName: String,
        docById: Map<String, DoctorEntity>
    ): DoctorMatchResult {
        return when {
            isSelfDoctor -> DoctorMatchResult.Self
            matchedDoctorId != null && docById[matchedDoctorId] != null ->
                DoctorMatchResult.Matched(docById.getValue(matchedDoctorId))
            candidateDoctorIds.isNotEmpty() -> {
                val candidates = candidateDoctorIds.mapNotNull { docById[it] }
                if (candidates.isNotEmpty()) {
                    DoctorMatchResult.ChooseDoctor(candidates, rawDoctorName)
                } else {
                    DoctorMatchResult.NotMatched(rawDoctorName)
                }
            }
            else -> DoctorMatchResult.NotMatched(rawDoctorName)
        }
    }

    private fun resolveTestLines(
        draftTests: List<ScanDraftTestRow>,
        testById: Map<String, TestCatalogEntity>
    ): List<MatchedTestLine> = draftTests.map { resolveSingleTestLine(it, testById) }

    private fun resolveSingleTestLine(
        t: ScanDraftTestRow,
        testById: Map<String, TestCatalogEntity>
    ): MatchedTestLine {
        val catalogTest = t.matchedTestId?.let { testById[it] }
        val matchRes = if (catalogTest != null) {
            TestMatchResult.Matched(catalogTest)
        } else {
            TestMatchResult.NotMatched(t.rawTestName)
        }
        val ep = t.entryPricePaise.coerceAtLeast(0L)
        return MatchedTestLine(
            pageType = t.pageType,
            rawTestName = t.rawTestName,
            matchResult = matchRes,
            matchedTest = catalogTest,
            catalogPricePaise = catalogTest?.defaultPricePaise ?: ep,
            entryPricePaise = ep,
            manualCommissionType = t.manualCommissionType,
            manualCommissionValue = t.manualCommissionValue,
            manualCommissionInputText = t.manualCommissionInputText,
            listPricePaise = t.listPricePaise.coerceAtLeast(0L),
            isPriceLocked = t.isPriceLocked,
            isAddedInPreview = t.isAddedInPreview
        )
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
        sb.append("\"mergeStepState\":").append(quote(draft.mergeStepState.name)).append(",")
        sb.append("\"rows\":")
        appendEntryRowList(sb, draft.rows)
        sb.append(",\"preMergeRows\":")
        appendEntryRowList(sb, draft.preMergeRows)
        sb.append(",\"differentPersonPairs\":")
        appendDifferentPersonPairs(sb, draft.differentPersonPairs)
        sb.append("}")
        return sb.toString()
    }

    private fun appendEntryRowList(sb: StringBuilder, rows: List<ScanDraftEntryRow>) {
        sb.append("[")
        rows.forEachIndexed { idx, row ->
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
            sb.append("\"mergeReason\":").append(row.mergeReason?.let(::quote) ?: "null").append(",")
            sb.append("\"removedDuplicateTestNames\":[")
            row.removedDuplicateTestNames.forEachIndexed { rIdx, rName ->
                if (rIdx > 0) sb.append(",")
                sb.append(quote(rName))
            }
            sb.append("],")
            sb.append("\"sameNameCheck\":").append(row.sameNameCheck).append(",")
            sb.append("\"duplicateDismissed\":").append(row.duplicateDismissed).append(",")
            sb.append("\"mergeAction\":").append(row.mergeAction?.name?.let(::quote) ?: "null").append(",")
            sb.append("\"selectedTargetEntryId\":").append(row.selectedTargetEntryId?.let(::quote) ?: "null").append(",")
            sb.append("\"mergeActionIsUserSelected\":").append(row.mergeActionIsUserSelected).append(",")
            sb.append("\"receivedTotalText\":").append(quote(row.receivedTotalText)).append(",")
            sb.append("\"receivedTotalPaise\":").append(row.receivedTotalPaise?.toString() ?: "null").append(",")
            sb.append("\"allocationMode\":").append(quote(row.allocationMode.name)).append(",")
            sb.append("\"tests\":")
            appendTestRowList(sb, row.tests)
            sb.append(",\"sourceRows\":[")
            row.sourceRows.forEachIndexed { sIdx, src ->
                if (sIdx > 0) sb.append(",")
                sb.append("{")
                sb.append("\"sourceId\":").append(quote(src.sourceId)).append(",")
                sb.append("\"pageType\":").append(quote(src.pageType.name)).append(",")
                sb.append("\"pageIndex\":").append(src.pageIndex).append(",")
                sb.append("\"rawPatientName\":").append(quote(src.rawPatientName)).append(",")
                sb.append("\"rawAge\":").append(quote(src.rawAge)).append(",")
                sb.append("\"parsedAge\":").append(src.parsedAge?.toString() ?: "null").append(",")
                sb.append("\"rawDoctorName\":").append(quote(src.rawDoctorName)).append(",")
                sb.append("\"matchedDoctorId\":").append(src.matchedDoctorId?.let(::quote) ?: "null").append(",")
                sb.append("\"isSelfDoctor\":").append(src.isSelfDoctor).append(",")
                sb.append("\"candidateDoctorIds\":[")
                src.candidateDoctorIds.forEachIndexed { cIdx, cid ->
                    if (cIdx > 0) sb.append(",")
                    sb.append(quote(cid))
                }
                sb.append("],")
                sb.append("\"tests\":")
                appendTestRowList(sb, src.tests)
                sb.append("}")
            }
            sb.append("],\"removedTests\":[")
            row.removedTests.forEachIndexed { rIdx, rem ->
                if (rIdx > 0) sb.append(",")
                sb.append("{")
                sb.append("\"removedId\":").append(quote(rem.removedId)).append(",")
                sb.append("\"sourceRowId\":").append(rem.sourceRowId?.let(::quote) ?: "null").append(",")
                sb.append("\"test\":")
                appendSingleTestRow(sb, rem.test)
                sb.append("}")
            }
            sb.append("]")
            sb.append("}")
        }
        sb.append("]")
    }

    private fun appendTestRowList(sb: StringBuilder, tests: List<ScanDraftTestRow>) {
        sb.append("[")
        tests.forEachIndexed { tIdx, test ->
            if (tIdx > 0) sb.append(",")
            appendSingleTestRow(sb, test)
        }
        sb.append("]")
    }

    private fun appendSingleTestRow(sb: StringBuilder, test: ScanDraftTestRow) {
        sb.append("{")
        sb.append("\"pageType\":").append(quote(test.pageType.name)).append(",")
        sb.append("\"rawTestName\":").append(quote(test.rawTestName)).append(",")
        sb.append("\"matchedTestId\":").append(test.matchedTestId?.let(::quote) ?: "null").append(",")
        sb.append("\"entryPricePaise\":").append(test.entryPricePaise).append(",")
        sb.append("\"listPricePaise\":").append(test.listPricePaise).append(",")
        sb.append("\"isPriceLocked\":").append(test.isPriceLocked).append(",")
        sb.append("\"isAddedInPreview\":").append(test.isAddedInPreview).append(",")
        sb.append("\"manualCommissionType\":").append(quote(test.manualCommissionType.name)).append(",")
        sb.append("\"manualCommissionValue\":").append(test.manualCommissionValue).append(",")
        sb.append("\"manualCommissionInputText\":").append(quote(test.manualCommissionInputText))
        sb.append("}")
    }

    private fun appendDifferentPersonPairs(sb: StringBuilder, pairs: List<DifferentPersonPair>) {
        sb.append("[")
        pairs.forEachIndexed { idx, p ->
            if (idx > 0) sb.append(",")
            sb.append("{")
            sb.append("\"pairKey\":").append(quote(p.pairKey)).append(",")
            sb.append("\"displayLabel\":").append(quote(p.displayLabel))
            sb.append("}")
        }
        sb.append("]")
    }

    fun encodeDifferentPersonPairs(pairs: List<DifferentPersonPair>): String {
        val sb = StringBuilder()
        appendDifferentPersonPairs(sb, pairs)
        return sb.toString()
    }

    fun decodeDifferentPersonPairs(raw: String?): List<DifferentPersonPair> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = SimpleJsonReader(raw).parseValue() as? List<*> ?: return emptyList()
            parseDifferentPersonList(arr)
        }.getOrDefault(emptyList())
    }

    private fun parseDifferentPersonList(rawList: List<*>?): List<DifferentPersonPair> {
        return rawList.orEmpty().mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val key = (obj["pairKey"] as? String)?.trim().orEmpty()
            val label = (obj["displayLabel"] as? String)?.trim().orEmpty()
            if (key.isBlank()) null else DifferentPersonPair(pairKey = key, displayLabel = label.ifBlank { key })
        }.distinctBy { it.pairKey }
    }

    fun decodeDraft(raw: String?): ScanDraftPayload? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val root = SimpleJsonReader(raw).parseValue() as? Map<*, *> ?: return null
            val entryDate = root["entryDate"] as? String ?: return null
            val payNow = root["payCommissionNow"] as? Boolean ?: true
            val stepState = (root["mergeStepState"] as? String)?.let {
                runCatching { ScanMergeStepState.valueOf(it) }.getOrNull()
            } ?: ScanMergeStepState.NONE
            val rowsList = root["rows"] as? List<*> ?: return null
            val rows = parseEntryRowList(rowsList)
            val preMergeRows = (root["preMergeRows"] as? List<*>)?.let(::parseEntryRowList).orEmpty()
            val diffPairs = parseDifferentPersonList(root["differentPersonPairs"] as? List<*>)
            ScanDraftPayload(
                entryDate = entryDate,
                payCommissionNow = payNow,
                rows = rows,
                preMergeRows = preMergeRows,
                mergeStepState = stepState,
                differentPersonPairs = diffPairs
            )
        }.getOrNull()
    }

    private fun parseEntryRowList(rawList: List<*>): List<ScanDraftEntryRow> {
        return rawList.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val testsList = parseTestRowList(obj["tests"] as? List<*>)
            val sourcesList = (obj["sourceRows"] as? List<*>).orEmpty().mapNotNull { sItem ->
                val sObj = sItem as? Map<*, *> ?: return@mapNotNull null
                val sPageType = (sObj["pageType"] as? String)?.let {
                    runCatching { RegisterPageType.valueOf(it) }.getOrNull()
                } ?: RegisterPageType.USG
                val sCandidates = (sObj["candidateDoctorIds"] as? List<*>).orEmpty().mapNotNull { it as? String }
                ScanDraftSourceRow(
                    sourceId = (sObj["sourceId"] as? String).orEmpty().ifBlank { java.util.UUID.randomUUID().toString() },
                    pageType = sPageType,
                    pageIndex = (sObj["pageIndex"] as? Number)?.toInt() ?: 0,
                    rawPatientName = sObj["rawPatientName"] as? String ?: "",
                    rawAge = sObj["rawAge"] as? String ?: "",
                    parsedAge = (sObj["parsedAge"] as? Number)?.toInt(),
                    rawDoctorName = sObj["rawDoctorName"] as? String ?: "",
                    matchedDoctorId = sObj["matchedDoctorId"] as? String,
                    isSelfDoctor = sObj["isSelfDoctor"] as? Boolean ?: false,
                    candidateDoctorIds = sCandidates,
                    tests = parseTestRowList(sObj["tests"] as? List<*>)
                )
            }
            val gender = (obj["gender"] as? String)?.let {
                runCatching { Gender.valueOf(it) }.getOrNull()
            }
            val candidates = (obj["candidateDoctorIds"] as? List<*>).orEmpty().mapNotNull { it as? String }
            val mergeAction = (obj["mergeAction"] as? String)?.let {
                runCatching { ScanMergeAction.valueOf(it) }.getOrNull()
            }
            val removedDupNames = (obj["removedDuplicateTestNames"] as? List<*>).orEmpty().mapNotNull { it as? String }
            val allocMode = (obj["allocationMode"] as? String)?.let {
                runCatching { PriceAllocationMode.valueOf(it) }.getOrNull()
            } ?: PriceAllocationMode.PROPORTIONAL
            val recPaise = (obj["receivedTotalPaise"] as? Number)?.toLong()
            val removedTestsList = (obj["removedTests"] as? List<*>).orEmpty().mapNotNull { rItem ->
                val rObj = rItem as? Map<*, *> ?: return@mapNotNull null
                val testMap = rObj["test"] as? Map<*, *> ?: return@mapNotNull null
                val parsedTest = parseSingleTestRow(testMap)
                ScanDraftRemovedTest(
                    removedId = (rObj["removedId"] as? String).orEmpty().ifBlank { java.util.UUID.randomUUID().toString() },
                    sourceRowId = rObj["sourceRowId"] as? String,
                    test = parsedTest
                )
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
                mergeReason = obj["mergeReason"] as? String,
                removedDuplicateTestNames = removedDupNames,
                sameNameCheck = obj["sameNameCheck"] as? Boolean ?: false,
                duplicateDismissed = obj["duplicateDismissed"] as? Boolean ?: false,
                mergeAction = mergeAction,
                selectedTargetEntryId = obj["selectedTargetEntryId"] as? String,
                mergeActionIsUserSelected = obj["mergeActionIsUserSelected"] as? Boolean ?: false,
                receivedTotalText = obj["receivedTotalText"] as? String ?: "",
                receivedTotalPaise = recPaise,
                allocationMode = allocMode,
                tests = testsList,
                sourceRows = sourcesList,
                removedTests = removedTestsList
            )
        }
    }

    private fun parseTestRowList(rawList: List<*>?): List<ScanDraftTestRow> {
        return rawList.orEmpty().mapNotNull { tItem ->
            val tObj = tItem as? Map<*, *> ?: return@mapNotNull null
            parseSingleTestRow(tObj)
        }
    }

    private fun parseSingleTestRow(tObj: Map<*, *>): ScanDraftTestRow {
        val pageType = (tObj["pageType"] as? String)?.let {
            runCatching { RegisterPageType.valueOf(it) }.getOrNull()
        } ?: RegisterPageType.USG
        val commType = (tObj["manualCommissionType"] as? String)?.let {
            runCatching { CommissionRateType.valueOf(it) }.getOrNull()
        } ?: CommissionRateType.NONE
        val ep = (tObj["entryPricePaise"] as? Number)?.toLong() ?: 0L
        val lp = (tObj["listPricePaise"] as? Number)?.toLong() ?: ep
        return ScanDraftTestRow(
            pageType = pageType,
            rawTestName = tObj["rawTestName"] as? String ?: "",
            matchedTestId = tObj["matchedTestId"] as? String,
            entryPricePaise = ep,
            manualCommissionType = commType,
            manualCommissionValue = (tObj["manualCommissionValue"] as? Number)?.toLong() ?: 0L,
            manualCommissionInputText = tObj["manualCommissionInputText"] as? String ?: "",
            listPricePaise = lp,
            isPriceLocked = tObj["isPriceLocked"] as? Boolean ?: false,
            isAddedInPreview = tObj["isAddedInPreview"] as? Boolean ?: false
        )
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
