package com.example.domain

import com.example.data.local.entity.DoctorEntity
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
                .replace(Regex("""\bdeleted\b.*""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\bmerged\b.*""", RegexOption.IGNORE_CASE), "")
                .trim()
                .trim('-', ':', ',', ')')
                .trim()
            if (bestName == null && rawName.isNotBlank() && !rawName.equals("entry", ignoreCase = true)) {
                bestName = rawName
            }
            if (bestSerial != null && bestName != null) break
        }
        if (bestName == null && reference.isNotBlank()) {
            val cleanedRef = reference
                .removePrefix("REV-")
                .removePrefix("AUTO REVERSAL")
                .removePrefix("AUTO")
                .replace(Regex("""#\d+"""), "")
                .replace(Regex("""\(merged\)""", RegexOption.IGNORE_CASE), "")
                .trim()
            if (cleanedRef.isNotBlank()) {
                bestName = cleanedRef
            }
        }
        return bestSerial to bestName
    }

    fun isEntryAutoPayment(
        payment: PaymentEntity,
        autoPaymentIds: Set<String>
    ): Boolean {
        return payment.source == PaymentSource.AUTO ||
            (payment.isReversal && payment.reversedPaymentId != null && autoPaymentIds.contains(payment.reversedPaymentId))
    }

    fun isOrphanUnreversed(
        payment: PaymentEntity,
        entriesById: Map<String, PatientEntryWithDetails>,
        reversedPaymentIds: Set<String>,
        netByMissingEntryId: Map<String, Long>
    ): Boolean {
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
        val docEntryIds = docEntries.mapTo(HashSet(docEntries.size * 2 + 1)) { it.entry.id }
        val docPayments = allPayments.filter { it.doctorId == doctor.id }

        val autoIds = docPayments.filter { it.source == PaymentSource.AUTO }.mapTo(HashSet()) { it.id }

        val entryAutoPaidById = HashMap<String, Long>(docEntries.size + 4)
        val generalPayments = mutableListOf<PaymentEntity>()
        val deletedEntryPayments = mutableListOf<PaymentEntity>()

        for (p in docPayments) {
            val eId = p.entryId
            when {
                eId == null -> generalPayments.add(p)
                !docEntryIds.contains(eId) -> deletedEntryPayments.add(p)
                isEntryAutoPayment(p, autoIds) -> {
                    entryAutoPaidById[eId] = (entryAutoPaidById[eId] ?: 0L) + p.amountPaise
                }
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
            val paid = entryAutoPaidById[item.entry.id] ?: 0L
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
                isMismatch = paid != comm,
                isMonthLocked = lockedMonthKeys.contains(DateUtils.monthKeyOf(item.entry.entryDate))
            )
        }

        val allTimeCommission = docEntries.sumOf { it.entry.totalCommissionPaise }
        val allTimeEntryPaid = docEntries.sumOf { entryAutoPaidById[it.entry.id] ?: 0L }
        val generalPaidTotal = generalPayments.sumOf { it.amountPaise }
        val deletedPaidTotal = deletedEntryPayments.sumOf { it.amountPaise }
        val netPaidAllTime = allTimeEntryPaid + generalPaidTotal + deletedPaidTotal
        val overallPending = doctor.openingBalancePaise + allTimeCommission - netPaidAllTime

        return DoctorPatientLedgerResult(
            doctor = doctor,
            fromDate = effectiveFrom,
            toDate = effectiveTo,
            rows = rows,
            rangeCommissionPaise = rows.sumOf { it.commissionPaise },
            rangeEntryPaidPaise = rows.sumOf { it.paidAutoPaise },
            openingBalancePaise = doctor.openingBalancePaise,
            allTimeCommissionPaise = allTimeCommission,
            allTimeEntryPaidPaise = allTimeEntryPaid,
            generalManualPayments = generalPayments.sortedByDescending { it.paymentDate },
            generalManualPaidPaise = generalPaidTotal,
            deletedEntryPayments = deletedEntryPayments.sortedByDescending { it.paymentDate },
            deletedEntryPaidPaise = deletedPaidTotal,
            allTimeNetPaidPaise = netPaidAllTime,
            overallPendingPaise = overallPending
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
        val balanceByDocId = balances.associateBy { it.doctor.id }
        val entriesById = allEntries.associateBy { it.entry.id }
        val existingEntryIds = entriesById.keys
        val reversedIds = allPayments.mapNotNullTo(HashSet()) { it.reversedPaymentId }
        val autoIds = allPayments.filter { it.source == PaymentSource.AUTO }.mapTo(HashSet()) { it.id }

        val entryAutoPaidById = HashMap<String, Long>(allEntries.size + 4)
        for (p in allPayments) {
            val eId = p.entryId ?: continue
            if (existingEntryIds.contains(eId) && isEntryAutoPayment(p, autoIds)) {
                entryAutoPaidById[eId] = (entryAutoPaidById[eId] ?: 0L) + p.amountPaise
            }
        }

        val mismatched = mutableListOf<EntryPaymentMismatchIssue>()
        for (item in allEntries) {
            val e = item.entry
            val docId = e.doctorId ?: continue
            if (doctorIdFilter != null && docId != doctorIdFilter) continue
            val docName = doctorById[docId]?.name ?: e.doctorNameSnapshot.ifBlank { "Doctor" }
            val paidAuto = entryAutoPaidById[e.id] ?: 0L
            val comm = e.totalCommissionPaise
            if (paidAuto != comm) {
                val monthKey = DateUtils.monthKeyOf(e.entryDate)
                val docPending = balanceByDocId[docId]?.pendingPaise ?: 0L
                val coveredManually = (paidAuto == 0L && comm > 0L && docPending <= 0L)
                mismatched.add(
                    EntryPaymentMismatchIssue(
                        entryId = e.id,
                        doctorId = docId,
                        doctorName = docName,
                        serialNo = e.serialNo,
                        entryDate = e.entryDate,
                        patientName = e.patientName,
                        commissionPaise = comm,
                        paidAutoPaise = paidAuto,
                        deltaPaise = comm - paidAuto,
                        monthKey = monthKey,
                        isMonthLocked = lockedMonthKeys.contains(monthKey),
                        coveredByManualPayments = coveredManually,
                        preferredMethod = preferredAutoPayMethod
                    )
                )
            }
        }
        mismatched.sortWith(compareByDescending<EntryPaymentMismatchIssue> { it.entryDate }.thenBy { it.serialNo })

        val netByMissingEntryId = computeNetByMissingEntryId(allPayments, existingEntryIds)
        val orphans = mutableListOf<OrphanPaymentIssue>()
        for (p in allPayments) {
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
            mismatchedEntries = mismatched,
            orphanPayments = orphans,
            overpaidDoctors = overpaid,
            duplicateEntryGroups = dupScan.groups
        )
    }
}
