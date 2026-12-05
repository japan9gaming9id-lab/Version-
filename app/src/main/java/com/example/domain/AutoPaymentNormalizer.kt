package com.example.domain

import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PatientEntryEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.model.PaymentSource

data class NormalizeEntryPlan(
    val entry: PatientEntryEntity,
    val keepPayment: PaymentEntity?,
    val newAmountPaise: Long?,
    val newReference: String,
    val deletePaymentIds: List<String>
)

data class DoctorNormalizeDelta(
    val doctor: DoctorEntity,
    val pendingBeforePaise: Long,
    val pendingAfterPaise: Long
) {
    val deltaPaise: Long get() = pendingAfterPaise - pendingBeforePaise
}

data class LockedMonthSkippedItem(
    val monthKey: String,
    val description: String
)

data class NormalizeAutoPreview(
    val autoPaymentsToFixCount: Int,
    val orphanAutoToRemoveCount: Int,
    val oldAutoReversalsToRemoveCount: Int,
    val entryPlans: List<NormalizeEntryPlan>,
    val standaloneDeletePaymentIds: List<String>,
    val doctorDeltas: List<DoctorNormalizeDelta>,
    val lockedSkipped: List<LockedMonthSkippedItem>,
    val totalPendingBeforePaise: Long,
    val totalPendingAfterPaise: Long
) {
    val totalActionableCount: Int
        get() = autoPaymentsToFixCount + orphanAutoToRemoveCount + oldAutoReversalsToRemoveCount

    val hasAnyActionable: Boolean
        get() = entryPlans.isNotEmpty() || standaloneDeletePaymentIds.isNotEmpty()
}

data class NormalizeAutoResult(
    val fixedCount: Int,
    val removedCount: Int,
    val skippedLockedCount: Int,
    val updatedTotalPendingPaise: Long
)

object AutoPaymentNormalizer {

    fun buildPreview(
        doctors: List<DoctorEntity>,
        entries: List<PatientEntryEntity>,
        payments: List<PaymentEntity>,
        lockedMonthKeys: Set<String>
    ): NormalizeAutoPreview {
        val cls = PatientLedgerPlanner.classifyAutoPayments(payments)
        val entriesById = entries.associateBy { it.id }
        val paymentsByEntryId = payments.groupBy { it.entryId }

        val entryPlans = mutableListOf<NormalizeEntryPlan>()
        val standaloneDeleteIds = LinkedHashSet<String>()
        val lockedSkipped = mutableListOf<LockedMonthSkippedItem>()

        var autoPaymentsToFixCount = 0
        var orphanAutoToRemoveCount = 0
        var oldAutoReversalsToRemoveCount = 0

        val handledPaymentIds = HashSet<String>()

        // 1. Scan every live entry that has any AUTO, AUTO_REVERSAL, or AUTO_UNDO payment
        for (entry in entries.sortedWith(compareBy<PatientEntryEntity> { it.entryDate }.thenBy { it.serialNo })) {
            val ePayments = paymentsByEntryId[entry.id].orEmpty()
            val baseAutos = ePayments.filter { it.source == PaymentSource.AUTO && !it.isReversal }
                .sortedBy { it.createdAt }
            val autoRevs = ePayments.filter { cls.autoReversalIds.contains(it.id) }
            val autoUndos = ePayments.filter { cls.autoUndoIds.contains(it.id) }

            val allEntryAutoRelated = (baseAutos + autoRevs + autoUndos).distinctBy { it.id }
            if (allEntryAutoRelated.isEmpty()) continue
            allEntryAutoRelated.forEach { handledPaymentIds.add(it.id) }

            val targetComm = entry.totalCommissionPaise
            val shouldHaveZeroAuto = entry.doctorId == null || targetComm <= 0L

            if (!shouldHaveZeroAuto &&
                baseAutos.size == 1 &&
                autoRevs.isEmpty() &&
                autoUndos.isEmpty() &&
                baseAutos.first().amountPaise == targetComm
            ) {
                continue
            }

            // Determine locked status for this entry or any attached auto-related payments
            val involvedMonths = linkedSetOf(DateUtils.monthKeyOf(entry.entryDate))
            allEntryAutoRelated.forEach { involvedMonths.add(DateUtils.monthKeyOf(it.paymentDate)) }
            val lockedMonth = involvedMonths.firstOrNull { lockedMonthKeys.contains(it) }
            if (lockedMonth != null) {
                lockedSkipped.add(
                    LockedMonthSkippedItem(
                        monthKey = lockedMonth,
                        description = "#${entry.serialNo} ${entry.patientName} (${entry.entryDate}) — Month locked, skipped"
                    )
                )
                continue
            }

            val netAuto = allEntryAutoRelated.sumOf { it.amountPaise }
            val isCancelledPair = !shouldHaveZeroAuto && autoRevs.isNotEmpty() && netAuto <= 0L && baseAutos.isNotEmpty()

            if (shouldHaveZeroAuto || isCancelledPair) {
                val toDelete = allEntryAutoRelated.map { it.id }
                oldAutoReversalsToRemoveCount += autoRevs.size + autoUndos.size
                if (baseAutos.isNotEmpty()) {
                    // Cleaning away dead/zero-comm AUTO rows
                    orphanAutoToRemoveCount += baseAutos.size
                }
                entryPlans.add(
                    NormalizeEntryPlan(
                        entry = entry,
                        keepPayment = null,
                        newAmountPaise = null,
                        newReference = "",
                        deletePaymentIds = toDelete
                    )
                )
            } else {
                val keep = baseAutos.firstOrNull()
                val deleteIds = buildList {
                    baseAutos.drop(1).forEach { add(it.id) }
                    autoRevs.forEach { add(it.id) }
                    autoUndos.forEach { add(it.id) }
                }
                val newRef = "AUTO #${entry.serialNo} ${entry.patientName}"
                val amountOrRefDiffers = keep == null || keep.amountPaise != targetComm
                if (amountOrRefDiffers || deleteIds.isNotEmpty()) {
                    if (amountOrRefDiffers || baseAutos.size > 1) {
                        autoPaymentsToFixCount++
                    }
                    oldAutoReversalsToRemoveCount += autoRevs.size + autoUndos.size
                    entryPlans.add(
                        NormalizeEntryPlan(
                            entry = entry,
                            keepPayment = keep,
                            newAmountPaise = targetComm,
                            newReference = newRef,
                            deletePaymentIds = deleteIds
                        )
                    )
                }
            }
        }

        // 2. Scan remaining orphan AUTO rows, orphan AUTO reversals, or general AUTO-related rows
        for (p in payments.sortedBy { it.paymentDate }) {
            if (handledPaymentIds.contains(p.id)) continue
            if (!cls.isAutoRelated(p)) continue
            val isLiveEntry = p.entryId != null && entriesById.containsKey(p.entryId)
            if (isLiveEntry) continue

            val monthKey = DateUtils.monthKeyOf(p.paymentDate)
            if (lockedMonthKeys.contains(monthKey)) {
                val targetDesc = if (!p.entryId.isNullOrBlank()) p.reference.ifBlank { p.entryId } else p.reference
                lockedSkipped.add(
                    LockedMonthSkippedItem(
                        monthKey = monthKey,
                        description = "${targetDesc.ifBlank { "Payment" }} (${p.paymentDate}) — Month locked, skipped"
                    )
                )
                continue
            }

            if (standaloneDeleteIds.add(p.id)) {
                if (cls.autoReversalIds.contains(p.id) || cls.autoUndoIds.contains(p.id) || p.isReversal) {
                    oldAutoReversalsToRemoveCount++
                } else {
                    orphanAutoToRemoveCount++
                }
            }
        }

        // 3. Simulate post-normalize payment list for accurate Pending Before -> After preview
        val simulatedPayments = buildSimulatedPaymentsAfterNormalize(
            originalPayments = payments,
            entryPlans = entryPlans,
            standaloneDeleteIds = standaloneDeleteIds
        )

        val entriesByDoc = entries.groupBy { it.doctorId }
        val beforePaymentsByDoc = payments.groupBy { it.doctorId }
        val afterPaymentsByDoc = simulatedPayments.groupBy { it.doctorId }

        val doctorDeltas = mutableListOf<DoctorNormalizeDelta>()
        var totalPendingBefore = 0L
        var totalPendingAfter = 0L

        for (doc in doctors.sortedWith(compareBy<DoctorEntity> { it.name.lowercase() }.thenBy { it.clinic.lowercase() })) {
            val docEntries = entriesByDoc[doc.id].orEmpty()
            val pendingBefore = PatientLedgerPlanner.computeDoctorPendingPaise(
                openingBalancePaise = doc.openingBalancePaise,
                docEntries = docEntries,
                docPayments = beforePaymentsByDoc[doc.id].orEmpty()
            )
            val pendingAfter = PatientLedgerPlanner.computeDoctorPendingPaise(
                openingBalancePaise = doc.openingBalancePaise,
                docEntries = docEntries,
                docPayments = afterPaymentsByDoc[doc.id].orEmpty()
            )
            totalPendingBefore += pendingBefore
            totalPendingAfter += pendingAfter
            if (pendingBefore != pendingAfter ||
                hasDocNormalizeWork(doc.id, entryPlans, payments, standaloneDeleteIds)
            ) {
                doctorDeltas.add(
                    DoctorNormalizeDelta(
                        doctor = doc,
                        pendingBeforePaise = pendingBefore,
                        pendingAfterPaise = pendingAfter
                    )
                )
            }
        }

        return NormalizeAutoPreview(
            autoPaymentsToFixCount = autoPaymentsToFixCount,
            orphanAutoToRemoveCount = orphanAutoToRemoveCount,
            oldAutoReversalsToRemoveCount = oldAutoReversalsToRemoveCount,
            entryPlans = entryPlans,
            standaloneDeletePaymentIds = standaloneDeleteIds.toList(),
            doctorDeltas = doctorDeltas,
            lockedSkipped = lockedSkipped,
            totalPendingBeforePaise = totalPendingBefore,
            totalPendingAfterPaise = totalPendingAfter
        )
    }

    private fun hasDocNormalizeWork(
        doctorId: String,
        entryPlans: List<NormalizeEntryPlan>,
        allPayments: List<PaymentEntity>,
        standaloneDeleteIds: Set<String>
    ): Boolean {
        if (entryPlans.any { it.entry.doctorId == doctorId }) return true
        return allPayments.any { it.doctorId == doctorId && standaloneDeleteIds.contains(it.id) }
    }

    private fun buildSimulatedPaymentsAfterNormalize(
        originalPayments: List<PaymentEntity>,
        entryPlans: List<NormalizeEntryPlan>,
        standaloneDeleteIds: Set<String>
    ): List<PaymentEntity> {
        val deletedIds = HashSet<String>(standaloneDeleteIds)
        val updatedById = HashMap<String, PaymentEntity>()
        for (plan in entryPlans) {
            deletedIds.addAll(plan.deletePaymentIds)
            val keep = plan.keepPayment
            val newAmt = plan.newAmountPaise
            if (keep != null && newAmt != null) {
                updatedById[keep.id] = keep.copy(
                    amountPaise = newAmt,
                    reference = plan.newReference
                )
            }
        }
        return originalPayments.mapNotNull { p ->
            if (deletedIds.contains(p.id)) null else (updatedById[p.id] ?: p)
        }
    }
}
