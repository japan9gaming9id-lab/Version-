package com.example.domain

import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PatientEntryEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.PaymentEntity
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.repository.DoctorBalanceSummary

data class PaymentTargetInfo(
    val serialNo: Int?,
    val patientName: String?,
    val isEntryDeleted: Boolean,
    val displayLabel: String
)

data class PatientLedgerRow(
    val entryId: String,
    val serialNo: Int,
    val entryDate: String,
    val patientName: String,
    val testsSummary: String,
    val commissionPaise: Long,
    val paidAutoPaise: Long,
    val balancePaise: Long,
    val isMismatch: Boolean,
    val isMonthLocked: Boolean
)

data class DoctorPatientLedgerResult(
    val doctor: DoctorEntity,
    val fromDate: String?,
    val toDate: String?,
    val rows: List<PatientLedgerRow>,
    val rangeCommissionPaise: Long,
    val rangeEntryPaidPaise: Long,
    val openingBalancePaise: Long,
    val allTimeCommissionPaise: Long,
    val allTimeEntryPaidPaise: Long,
    val generalManualPayments: List<PaymentEntity>,
    val generalManualPaidPaise: Long,
    val deletedEntryPayments: List<PaymentEntity>,
    val deletedEntryPaidPaise: Long,
    val allTimeNetPaidPaise: Long,
    val overallPendingPaise: Long
)

data class EntryPaymentMismatchIssue(
    val entryId: String,
    val doctorId: String,
    val doctorName: String,
    val serialNo: Int,
    val entryDate: String,
    val patientName: String,
    val commissionPaise: Long,
    val paidAutoPaise: Long,
    val deltaPaise: Long, // commissionPaise - paidAutoPaise
    val monthKey: String,
    val isMonthLocked: Boolean,
    val coveredByManualPayments: Boolean,
    val preferredMethod: PaymentMethod
) {
    val isReversalNeeded: Boolean get() = deltaPaise < 0L
    val isFixable: Boolean get() = !isMonthLocked && deltaPaise != 0L
    val autoFixSelectedByDefault: Boolean
        get() = isFixable && (!coveredByManualPayments || paidAutoPaise > 0L)
}

data class OrphanPaymentIssue(
    val payment: PaymentEntity,
    val doctorName: String,
    val parsedSerialNo: Int?,
    val parsedPatientName: String?,
    val targetLabel: String,
    val monthKey: String,
    val isMonthLocked: Boolean
) {
    val isFixable: Boolean get() = !isMonthLocked && payment.amountPaise > 0L
}

data class LedgerHealthReport(
    val doctorIdFilter: String?,
    val mismatchedEntries: List<EntryPaymentMismatchIssue>,
    val orphanPayments: List<OrphanPaymentIssue>,
    val overpaidDoctors: List<DoctorBalanceSummary>,
    val duplicateEntryGroups: List<DuplicateEntryGroupPlan>
) {
    val totalIssuesCount: Int
        get() = mismatchedEntries.size + orphanPayments.size + overpaidDoctors.size + duplicateEntryGroups.size

    val fixableCount: Int
        get() = mismatchedEntries.count { it.isFixable } + orphanPayments.count { it.isFixable }
}

sealed class LedgerFixRequest {
    data class FixEntryMismatch(
        val entryId: String,
        val expectedCommissionPaise: Long,
        val expectedCurrentPaidPaise: Long
    ) : LedgerFixRequest()

    data class ReverseOrphanPayment(
        val paymentId: String
    ) : LedgerFixRequest()
}

data class LedgerFixResult(
    val fixedCount: Int,
    val skippedLockedCount: Int,
    val skippedAlreadyCleanCount: Int,
    val updatedPendingPaise: Long
)

object PatientLedgerPlanner {

    private val hashSerialRegex = Regex("""#(\d+)(?:\s+([^()\n]+))?""")

    fun resolvePaymentTargetInfo(
        payment: PaymentEntity,
        entriesById: Map<String, PatientEntryWithDetails>
    ): PaymentTargetInfo {
        val eId = payment.entryId
        if (eId.isNullOrBlank()) {
            val label = payment.reference.trim().ifBlank { "General payment" }
            return PaymentTargetInfo(
                serialNo = null,
                patientName = null,
                isEntryDeleted = false,
                displayLabel = label
            )
        }
        val live = entriesById[eId]
        if (live != null) {
            return PaymentTargetInfo(
                serialNo = live.entry.serialNo,
                patientName = live.entry.patientName,
                isEntryDeleted = false,
                displayLabel = "#${live.entry.serialNo} • ${live.entry.patientName}"
            )
        }
        val parsed = parseDeletedTargetFromText(payment.reference, payment.notes)
        val display = when {
            parsed.first != null && !parsed.second.isNullOrBlank() -> "#${parsed.first} • ${parsed.second}"
            parsed.first != null -> "#${parsed.first} • Deleted entry"
            !parsed.second.isNullOrBlank() -> parsed.second!!
            else -> payment.reference.trim().ifBlank { "Deleted entry" }
        }
        return PaymentTargetInfo(
            serialNo = parsed.first,
            patientName = parsed.second,
            isEntryDeleted = true,
            displayLabel = display
        )
    }

    internal fun parseDeletedTargetFromText(reference: String, notes: String): Pair<Int?, String?> {
        val candidates = listOf(reference, notes)
        var bestSerial: Int? = null
        var bestName: String? = null
        for (raw in candidates) {
            if (raw.isBlank()) continue
            val m = hashSerialRegex.find(raw) ?: continue
            val serial = m.groupValues.getOrNull(1)?.toIntOrNull()
            if (bestSerial == null && serial != null) {
                bestSerial = serial
            }
            val rawName = m.groupValues.getOrNull(2).orEmpty()
                .replace(Regex("""(?:\s*-\s*)?\b(?:deleted\s+entry|entry\s+deleted)\b.*""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""(?:\s*-\s*)?\bmerged\b.*""", RegexOption.IGNORE_CASE), "")
                .trim()
                .trim('-', ':', ',', ')')
                .trim()
            if (bestName == null && rawName.isNotBlank() &&
                !rawName.equals("entry", ignoreCase = true) &&
                !rawName.equals("deleted", ignoreCase = true)
            ) {
                bestName = rawName
            }
            if (bestSerial != null && bestName != null) break
        }
        if (bestName == null && reference.isNotBlank()) {
            val cleanedRef = reference
                .removePrefix("REV-")
                .removePrefix("AUTO REVERSAL")
                .removePrefix("AUTO")
                .removePrefix("MANUAL")
                .replace(Regex("""#\d+"""), "")
                .replace(Regex("""\(merged\)""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (cleanedRef.isNotBlank()) {
                bestName = cleanedRef
            }
        }
        return bestSerial to bestName
    }

    data class AutoPaymentClassification(
        val baseAutoIds: Set<String>,
        val autoReversalIds: Set<String>,
        val autoUndoIds: Set<String>,
        val activeAutoEntryIds: Set<String>
    ) {
        val allAutoRelatedIds: Set<String> by lazy { baseAutoIds + autoReversalIds + autoUndoIds }

        fun isAutoRelated(payment: PaymentEntity): Boolean =
            payment.source == PaymentSource.AUTO ||
                allAutoRelatedIds.contains(payment.id) ||
                (payment.isReversal && payment.reference.startsWith("AUTO REVERSAL", ignoreCase = true))
    }

    fun classifyAutoPayments(payments: List<PaymentEntity>): AutoPaymentClassification {
        val baseAutoIds = payments
            .filter { it.source == PaymentSource.AUTO && !it.isReversal }
            .mapTo(HashSet()) { it.id }
        val autoReversalIds = payments
            .filter {
                it.isReversal && (
                    it.source == PaymentSource.AUTO ||
                        it.reference.startsWith("AUTO REVERSAL", ignoreCase = true) ||
                        (it.reversedPaymentId != null && baseAutoIds.contains(it.reversedPaymentId))
                    )
            }
            .mapTo(HashSet()) { it.id }
        val autoUndoIds = payments
            .filter {
                it.source == PaymentSource.REVERSAL_UNDO &&
                    it.linkedPaymentId != null &&
                    autoReversalIds.contains(it.linkedPaymentId)
            }
            .mapTo(HashSet()) { it.id }

        val netAutoByEntry = HashMap<String, Long>()
        val hasPositiveBaseAuto = HashSet<String>()
        for (p in payments) {
            val eId = p.entryId ?: continue
            val isAutoRow = baseAutoIds.contains(p.id) ||
                autoReversalIds.contains(p.id) ||
                autoUndoIds.contains(p.id) ||
                p.source == PaymentSource.AUTO
            if (isAutoRow) {
                netAutoByEntry[eId] = (netAutoByEntry[eId] ?: 0L) + p.amountPaise
                if (p.source == PaymentSource.AUTO && !p.isReversal && p.amountPaise > 0L) {
                    hasPositiveBaseAuto.add(eId)
                }
            }
        }
        val activeAutoEntryIds = hasPositiveBaseAuto.filterTo(HashSet()) { eId ->
            (netAutoByEntry[eId] ?: 0L) > 0L
        }

        return AutoPaymentClassification(
            baseAutoIds = baseAutoIds,
            autoReversalIds = autoReversalIds,
            autoUndoIds = autoUndoIds,
            activeAutoEntryIds = activeAutoEntryIds
        )
    }

    fun collectEntryAutoPaymentIds(payments: List<PaymentEntity>): Set<String> {
        val cls = classifyAutoPayments(payments)
        return cls.baseAutoIds + cls.autoUndoIds
    }

    fun isEntryAutoPayment(
        payment: PaymentEntity,
        autoPaymentIds: Set<String>
    ): Boolean {
        return payment.source == PaymentSource.AUTO ||
            autoPaymentIds.contains(payment.id) ||
            (payment.isReversal && (
                payment.reference.startsWith("AUTO REVERSAL", ignoreCase = true) ||
                    (payment.reversedPaymentId != null && autoPaymentIds.contains(payment.reversedPaymentId))
                ))
    }

    fun computeNetManualPaid(
        payments: List<PaymentEntity>,
        classification: AutoPaymentClassification = classifyAutoPayments(payments)
    ): Long {
        var total = 0L
        for (p in payments) {
            if (!classification.isAutoRelated(p)) {
                total += p.amountPaise
            }
        }
        return total
    }

    data class PendingCalculationBreakdown(
        val activeAutoEntryIds: Set<String>,
        val totalEntriesCommissionPaise: Long,
        val settledAutoCommissionPaise: Long,
        val nonAutoCommissionPaise: Long,
        val netManualPaidPaise: Long,
        val totalPaidAllModesPaise: Long,
        val pendingPaise: Long
    )

    fun computeDoctorPendingBreakdown(
        openingBalancePaise: Long,
        docEntries: List<PatientEntryEntity>,
        docPayments: List<PaymentEntity>
    ): PendingCalculationBreakdown {
        val cls = classifyAutoPayments(docPayments)
        var totalComm = 0L
        var settledAutoComm = 0L
        var nonAutoComm = 0L
        for (entry in docEntries) {
            val comm = entry.totalCommissionPaise
            totalComm += comm
            if (cls.activeAutoEntryIds.contains(entry.id)) {
                settledAutoComm += comm
            } else {
                nonAutoComm += comm
            }
        }
        val netManualPaid = computeNetManualPaid(docPayments, cls)
        val pending = openingBalancePaise + nonAutoComm - netManualPaid
        return PendingCalculationBreakdown(
            activeAutoEntryIds = cls.activeAutoEntryIds,
            totalEntriesCommissionPaise = totalComm,
            settledAutoCommissionPaise = settledAutoComm,
            nonAutoCommissionPaise = nonAutoComm,
            netManualPaidPaise = netManualPaid,
            totalPaidAllModesPaise = settledAutoComm + netManualPaid,
            pendingPaise = pending
        )
    }

    fun computeDoctorPendingPaise(
        openingBalancePaise: Long,
        docEntries: List<PatientEntryEntity>,
        docPayments: List<PaymentEntity>
    ): Long = computeDoctorPendingBreakdown(openingBalancePaise, docEntries, docPayments).pendingPaise

    fun findLinkedPaymentsForManualDelete(
        target: PaymentEntity,
        allPayments: List<PaymentEntity>
    ): List<PaymentEntity> {
        val cls = classifyAutoPayments(allPayments)
        if (cls.isAutoRelated(target)) return emptyList()
        val result = LinkedHashMap<String, PaymentEntity>()
        result[target.id] = target
        when {
            target.source == PaymentSource.REVERSAL_UNDO -> Unit
            target.isReversal -> {
                allPayments.filter {
                    it.source == PaymentSource.REVERSAL_UNDO &&
                        it.linkedPaymentId == target.id &&
                        !cls.isAutoRelated(it)
                }.forEach { result[it.id] = it }
            }
            else -> {
                val linkedReversals = allPayments.filter {
                    it.isReversal &&
                        it.reversedPaymentId == target.id &&
                        !cls.isAutoRelated(it)
                }
                linkedReversals.forEach { rev ->
                    result[rev.id] = rev
                    allPayments.filter {
                        it.source == PaymentSource.REVERSAL_UNDO &&
                            it.linkedPaymentId == rev.id &&
                            !cls.isAutoRelated(it)
                    }.forEach { undo -> result[undo.id] = undo }
                }
            }
        }
        return result.values.toList()
    }

    fun previewPendingAfterManualDelete(
        target: PaymentEntity,
        openingBalancePaise: Long,
        docEntries: List<PatientEntryEntity>,
        docPayments: List<PaymentEntity>
    ): Pair<Long, Long> {
        val pendingBefore = computeDoctorPendingPaise(openingBalancePaise, docEntries, docPayments)
        val toDeleteIds = findLinkedPaymentsForManualDelete(target, docPayments).mapTo(HashSet()) { it.id }
        val remainingPayments = docPayments.filter { !toDeleteIds.contains(it.id) }
        val pendingAfter = computeDoctorPendingPaise(openingBalancePaise, docEntries, remainingPayments)
        return pendingBefore to pendingAfter
    }

    fun isOrphanUnreversed(
        payment: PaymentEntity,
        entriesById: Map<String, PatientEntryWithDetails>,
        reversedPaymentIds: Set<String>,
        netByMissingEntryId: Map<String, Long>
    ): Boolean {
        if (payment.source != PaymentSource.MANUAL) return false
        val eId = payment.entryId ?: return false
        if (entriesById.containsKey(eId)) return false
        if (payment.isReversal || payment.amountPaise <= 0L) return false
        if (reversedPaymentIds.contains(payment.id)) return false
        val netRemaining = netByMissingEntryId[eId] ?: payment.amountPaise
        return netRemaining != 0L
    }

    fun computeNetByMissingEntryId(
        payments: List<PaymentEntity>,
        existingEntryIds: Set<String>
    ): Map<String, Long> {
        val out = HashMap<String, Long>()
        for (p in payments) {
            val eId = p.entryId ?: continue
            if (existingEntryIds.contains(eId)) continue
            out[eId] = (out[eId] ?: 0L) + p.amountPaise
        }
        return out
    }

    fun buildDoctorLedger(
        doctor: DoctorEntity,
        allEntries: List<PatientEntryWithDetails>,
        allPayments: List<PaymentEntity>,
        fromDate: String? = null,
        toDate: String? = null,
        lockedMonthKeys: Set<String> = emptySet()
    ): DoctorPatientLedgerResult {
        val docEntries = allEntries.filter { it.entry.doctorId == doctor.id }
        val docEntryEntities = docEntries.map { it.entry }
        val docEntryIds = docEntryEntities.mapTo(HashSet(docEntryEntities.size * 2 + 1)) { it.id }
        val docPayments = allPayments.filter { it.doctorId == doctor.id }

        val cls = classifyAutoPayments(docPayments)
        val breakdown = computeDoctorPendingBreakdown(doctor.openingBalancePaise, docEntryEntities, docPayments)

        val generalPayments = mutableListOf<PaymentEntity>()
        val deletedEntryPayments = mutableListOf<PaymentEntity>()

        for (p in docPayments) {
            if (cls.isAutoRelated(p)) continue
            val eId = p.entryId
            when {
                eId == null -> generalPayments.add(p)
                !docEntryIds.contains(eId) -> deletedEntryPayments.add(p)
                else -> generalPayments.add(p)
            }
        }

        val effectiveFrom: String?
        val effectiveTo: String?
        if (!fromDate.isNullOrBlank() && !toDate.isNullOrBlank()) {
            effectiveFrom = if (fromDate <= toDate) fromDate else toDate
            effectiveTo = if (fromDate <= toDate) toDate else fromDate
        } else {
            effectiveFrom = null
            effectiveTo = null
        }

        val filteredEntries = if (effectiveFrom != null && effectiveTo != null) {
            docEntries.filter { it.entry.entryDate in effectiveFrom..effectiveTo }
        } else {
            docEntries
        }.sortedWith(
            compareBy<PatientEntryWithDetails> { it.entry.entryDate }
                .thenBy { it.entry.serialNo }
        )

        val rows = filteredEntries.map { item ->
            val comm = item.entry.totalCommissionPaise
            val isAutoSettled = cls.activeAutoEntryIds.contains(item.entry.id)
            val paid = if (isAutoSettled) comm else 0L
            val bal = comm - paid
            PatientLedgerRow(
                entryId = item.entry.id,
                serialNo = item.entry.serialNo,
                entryDate = item.entry.entryDate,
                patientName = item.entry.patientName,
                testsSummary = item.tests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "-" },
                commissionPaise = comm,
                paidAutoPaise = paid,
                balancePaise = bal,
                isMismatch = false,
                isMonthLocked = lockedMonthKeys.contains(DateUtils.monthKeyOf(item.entry.entryDate))
            )
        }

        val generalPaidTotal = generalPayments.sumOf { it.amountPaise }
        val deletedPaidTotal = deletedEntryPayments.sumOf { it.amountPaise }

        return DoctorPatientLedgerResult(
            doctor = doctor,
            fromDate = effectiveFrom,
            toDate = effectiveTo,
            rows = rows,
            rangeCommissionPaise = rows.sumOf { it.commissionPaise },
            rangeEntryPaidPaise = rows.sumOf { it.paidAutoPaise },
            openingBalancePaise = doctor.openingBalancePaise,
            allTimeCommissionPaise = breakdown.totalEntriesCommissionPaise,
            allTimeEntryPaidPaise = breakdown.settledAutoCommissionPaise,
            generalManualPayments = generalPayments.sortedByDescending { it.paymentDate },
            generalManualPaidPaise = generalPaidTotal,
            deletedEntryPayments = deletedEntryPayments.sortedByDescending { it.paymentDate },
            deletedEntryPaidPaise = deletedPaidTotal,
            allTimeNetPaidPaise = breakdown.totalPaidAllModesPaise,
            overallPendingPaise = breakdown.pendingPaise
        )
    }

    fun scanLedgerHealth(
        doctors: List<DoctorEntity>,
        allEntries: List<PatientEntryWithDetails>,
        allPayments: List<PaymentEntity>,
        balances: List<DoctorBalanceSummary>,
        lockedMonthKeys: Set<String>,
        preferredAutoPayMethod: PaymentMethod = PaymentMethod.CASH,
        doctorIdFilter: String? = null
    ): LedgerHealthReport {
        val doctorById = doctors.associateBy { it.id }
        val entriesById = allEntries.associateBy { it.entry.id }
        val existingEntryIds = entriesById.keys
        val reversedIds = allPayments.mapNotNullTo(HashSet()) { it.reversedPaymentId }

        val manualPayments = allPayments.filter { it.source == PaymentSource.MANUAL }
        val netByMissingEntryId = computeNetByMissingEntryId(manualPayments, existingEntryIds)
        val orphans = mutableListOf<OrphanPaymentIssue>()
        for (p in manualPayments) {
            if (doctorIdFilter != null && p.doctorId != doctorIdFilter) continue
            if (isOrphanUnreversed(p, entriesById, reversedIds, netByMissingEntryId)) {
                val target = resolvePaymentTargetInfo(p, entriesById)
                val monthKey = DateUtils.monthKeyOf(p.paymentDate)
                orphans.add(
                    OrphanPaymentIssue(
                        payment = p,
                        doctorName = doctorById[p.doctorId]?.name ?: "Doctor",
                        parsedSerialNo = target.serialNo,
                        parsedPatientName = target.patientName,
                        targetLabel = target.displayLabel,
                        monthKey = monthKey,
                        isMonthLocked = lockedMonthKeys.contains(monthKey)
                    )
                )
            }
        }
        orphans.sortByDescending { it.payment.paymentDate }

        val overpaid = balances
            .filter { bal ->
                bal.pendingPaise < 0L && (doctorIdFilter == null || bal.doctor.id == doctorIdFilter)
            }
            .sortedBy { it.pendingPaise }

        val dupEntriesScope = if (doctorIdFilter != null) {
            allEntries.filter { it.entry.doctorId == doctorIdFilter }
        } else {
            allEntries
        }
        val dupScan = DuplicateEntryPlanner.scan(dupEntriesScope, lockedMonthKeys)

        return LedgerHealthReport(
            doctorIdFilter = doctorIdFilter,
            mismatchedEntries = emptyList(),
            orphanPayments = orphans,
            overpaidDoctors = overpaid,
            duplicateEntryGroups = dupScan.groups
        )
    }
}
