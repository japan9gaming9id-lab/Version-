package com.example.domain

import com.example.data.local.entity.EntryCommissionEntity
import com.example.data.local.entity.EntryTestEntity
import com.example.data.local.entity.PatientEntryWithDetails
import kotlin.math.abs

data class DuplicateTestMoveItem(
    val sourceSerialNo: Int,
    val entryTest: EntryTestEntity,
    val entryCommission: EntryCommissionEntity?
)

data class DuplicateTestDropItem(
    val sourceSerialNo: Int,
    val entryTest: EntryTestEntity
)

data class DuplicateEntryGroupPlan(
    val groupId: String,
    val entryDate: String,
    val doctorId: String?,
    val doctorNameSnapshot: String,
    val keptEntry: PatientEntryWithDetails,
    val removedEntries: List<PatientEntryWithDetails>,
    val testsToMove: List<DuplicateTestMoveItem>,
    val testsToDrop: List<DuplicateTestDropItem>,
    val oldGroupTotalPaise: Long,
    val newKeptTotalPaise: Long,
    val oldGroupCommissionPaise: Long,
    val newKeptCommissionPaise: Long,
    val commissionReductionPaise: Long,
    val isUnsure: Boolean,
    val unsureReason: String? = null,
    val isMonthLocked: Boolean,
    val checkedByDefault: Boolean
) {
    val allEntries: List<PatientEntryWithDetails>
        get() = listOf(keptEntry) + removedEntries

    val totalEntriesCount: Int
        get() = 1 + removedEntries.size

    val entriesRemovedCount: Int
        get() = removedEntries.size

    val canSelect: Boolean
        get() = !isMonthLocked
}

data class DuplicateEntryScanResult(
    val groups: List<DuplicateEntryGroupPlan> = emptyList()
) {
    val actionableGroupsCount: Int
        get() = groups.count { !it.isMonthLocked }

    val exactGroupsCount: Int
        get() = groups.count { !it.isUnsure && !it.isMonthLocked }

    val unsureGroupsCount: Int
        get() = groups.count { it.isUnsure && !it.isMonthLocked }

    val totalEntriesToRemoveSelectedByDefault: Int
        get() = groups.filter { it.checkedByDefault }.sumOf { it.entriesRemovedCount }
}

/**
 * Pure Kotlin planner for `More -> Merge Duplicate Entries`.
 * Finds duplicate or near-duplicate patient entries saved on the same date for the same doctor,
 * previews keeping the lowest serial number, moving non-duplicate tests (with frozen
 * prices and commissions), and dropping repeated tests.
 */
object DuplicateEntryPlanner {

    fun scan(
        entries: List<PatientEntryWithDetails>,
        lockedMonths: Set<String> = emptySet()
    ): DuplicateEntryScanResult {
        if (entries.size < 2) return DuplicateEntryScanResult(emptyList())

        val groups = mutableListOf<DuplicateEntryGroupPlan>()

        // Bucket strictly by (entryDate, doctorId)
        val buckets = entries.groupBy { it.entry.entryDate to it.entry.doctorId }
        buckets.forEach { (key, bucket) ->
            if (bucket.size < 2) return@forEach
            val (entryDate, _) = key
            val sortedBucket = bucket.sortedWith(
                compareBy<PatientEntryWithDetails> { it.entry.serialNo }
                    .thenBy { it.entry.createdAt }
                    .thenBy { it.entry.id }
            )
            val isLocked = lockedMonths.contains(DateUtils.monthKeyOf(entryDate))
            val bucketGroups = clusterBucket(sortedBucket, isLocked)
            groups.addAll(bucketGroups)
        }

        val sortedGroups = groups.sortedWith(
            compareByDescending<DuplicateEntryGroupPlan> { it.entryDate }
                .thenBy { it.keptEntry.entry.serialNo }
        )
        return DuplicateEntryScanResult(groups = sortedGroups)
    }

    private fun clusterBucket(
        sortedBucket: List<PatientEntryWithDetails>,
        isLocked: Boolean
    ): List<DuplicateEntryGroupPlan> {
        val n = sortedBucket.size
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var cur = x
            while (parent[cur] != r) {
                val nxt = parent[cur]
                parent[cur] = r
                cur = nxt
            }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        val exactPair = HashSet<Pair<Int, Int>>()
        val unsureReasons = HashMap<Int, MutableSet<String>>()

        // Pass 1: union exact compact-name + compatible-age pairs first
        for (i in 0 until n) {
            val a = sortedBucket[i].entry
            val keyA = ExistingEntryMatcher.compactNameKey(a.patientName)
            if (keyA.isEmpty()) continue
            for (j in i + 1 until n) {
                val b = sortedBucket[j].entry
                val keyB = ExistingEntryMatcher.compactNameKey(b.patientName)
                if (keyB.isEmpty()) continue

                if (keyA == keyB) {
                    val ageA = a.patientAge
                    val ageB = b.patientAge
                    val ageCompatible = ageA == null || ageB == null || ageA == ageB
                    val ageDiff = if (ageA != null && ageB != null) abs(ageA - ageB) else 0
                    if (ageCompatible) {
                        union(i, j)
                        exactPair.add(i to j)
                    } else if (ageDiff in 1..2) {
                        union(i, j)
                        unsureReasons.getOrPut(find(i)) { LinkedHashSet() }
                            .add("Age $ageA vs $ageB")
                    }
                }
            }
        }

        // Guard against a null-age bridge uniting two incompatible non-null ages > 2yr apart
        // Pass 2: connect close fuzzy names (>= 0.85) within same bucket
        for (i in 0 until n) {
            val a = sortedBucket[i].entry
            val keyA = ExistingEntryMatcher.compactNameKey(a.patientName)
            if (keyA.isEmpty()) continue
            for (j in i + 1 until n) {
                if (find(i) == find(j)) continue
                val b = sortedBucket[j].entry
                val keyB = ExistingEntryMatcher.compactNameKey(b.patientName)
                if (keyB.isEmpty()) continue
                val sim = RegisterMatcher.similarityRatio(a.patientName, b.patientName)
                if (sim >= 0.85) {
                    val ageA = a.patientAge
                    val ageB = b.patientAge
                    val ageDiff = if (ageA != null && ageB != null) abs(ageA - ageB) else 0
                    if (ageDiff <= 2) {
                        val oldRootI = find(i)
                        val oldRootJ = find(j)
                        val carried = (unsureReasons[oldRootI].orEmpty() + unsureReasons[oldRootJ].orEmpty()).toMutableSet()
                        carried.add("Similar name (${a.patientName.trim()} / ${b.patientName.trim()})")
                        if (ageDiff in 1..2) {
                            carried.add("Age ${ageA ?: "?"} vs ${ageB ?: "?"}")
                        }
                        union(i, j)
                        unsureReasons[find(i)] = carried
                    }
                }
            }
        }

        val components = LinkedHashMap<Int, MutableList<Int>>()
        for (i in 0 until n) {
            val r = find(i)
            components.getOrPut(r) { mutableListOf() }.add(i)
        }

        return components.entries.mapNotNull { (root, indices) ->
            if (indices.size < 2) return@mapNotNull null
            val clusterEntries = indices
                .map { sortedBucket[it] }
                .sortedWith(
                    compareBy<PatientEntryWithDetails> { it.entry.serialNo }
                        .thenBy { it.entry.createdAt }
                        .thenBy { it.entry.id }
                )

            val nonNullAges = clusterEntries.mapNotNull { it.entry.patientAge }
            val distinctAges = nonNullAges.distinct()
            val maxAgeSpread = if (distinctAges.size >= 2) {
                (nonNullAges.max() - nonNullAges.min())
            } else {
                0
            }
            val compactKeys = clusterEntries.map { ExistingEntryMatcher.compactNameKey(it.entry.patientName) }.distinct()
            val isUnsure = compactKeys.size > 1 || maxAgeSpread > 0 || !unsureReasons[root].isNullOrEmpty()
            val reasonText = if (isUnsure) {
                val reasons = LinkedHashSet<String>()
                unsureReasons[root]?.let { reasons.addAll(it) }
                if (compactKeys.size > 1 && reasons.none { it.startsWith("Similar name") }) {
                    reasons.add(
                        "Similar name (${clusterEntries.joinToString(" / ") { it.entry.patientName.trim() }})"
                    )
                }
                if (maxAgeSpread > 0 && reasons.none { it.startsWith("Age") }) {
                    reasons.add("Age ${distinctAges.joinToString(" / ")}")
                }
                reasons.joinToString("; ").ifBlank { "Check patient details" }
            } else {
                null
            }

            buildPlan(
                clusterEntries = clusterEntries,
                isUnsure = isUnsure,
                unsureReason = reasonText,
                isLocked = isLocked
            )
        }
    }

    private fun buildPlan(
        clusterEntries: List<PatientEntryWithDetails>,
        isUnsure: Boolean,
        unsureReason: String?,
        isLocked: Boolean
    ): DuplicateEntryGroupPlan {
        val kept = clusterEntries.first()
        val removed = clusterEntries.drop(1)

        val acceptedTests = kept.tests.toMutableList()
        val testsToMove = mutableListOf<DuplicateTestMoveItem>()
        val testsToDrop = mutableListOf<DuplicateTestDropItem>()

        removed.forEach { rem ->
            val commByEntryTestId = rem.commissions.associateBy { it.entryTestId }
            rem.tests.forEach { t ->
                val alreadyPresent = ExistingEntryMatcher.isTestAlreadyPresent(
                    testId = t.testId,
                    testName = t.testNameSnapshot,
                    department = t.departmentSnapshot,
                    existingTests = acceptedTests,
                    allowPathologyXrayFallback = false
                )
                if (alreadyPresent) {
                    testsToDrop.add(DuplicateTestDropItem(sourceSerialNo = rem.entry.serialNo, entryTest = t))
                } else {
                    acceptedTests.add(t)
                    testsToMove.add(
                        DuplicateTestMoveItem(
                            sourceSerialNo = rem.entry.serialNo,
                            entryTest = t,
                            entryCommission = commByEntryTestId[t.id]
                        )
                    )
                }
            }
        }

        val addedPricePaise = testsToMove.sumOf { it.entryTest.entryPricePaise }
        val addedCommissionPaise = testsToMove.sumOf { it.entryCommission?.commissionPaise ?: 0L }

        val oldGroupOriginalTotal = clusterEntries.sumOf { it.entry.totalOriginalPricePaise }
        val newKeptOriginal = kept.entry.totalOriginalPricePaise + addedPricePaise
        val newKeptFinal = (newKeptOriginal - kept.entry.discountPaise).coerceAtLeast(0L)
        val oldGroupCommission = clusterEntries.sumOf { it.entry.totalCommissionPaise }
        val newKeptCommission = kept.entry.totalCommissionPaise + addedCommissionPaise
        val reductionPaise = (oldGroupCommission - newKeptCommission).coerceAtLeast(0L)

        return DuplicateEntryGroupPlan(
            groupId = clusterEntries.joinToString("_") { it.entry.id },
            entryDate = kept.entry.entryDate,
            doctorId = kept.entry.doctorId,
            doctorNameSnapshot = kept.entry.doctorNameSnapshot,
            keptEntry = kept,
            removedEntries = removed,
            testsToMove = testsToMove,
            testsToDrop = testsToDrop,
            oldGroupTotalPaise = oldGroupOriginalTotal,
            newKeptTotalPaise = newKeptFinal,
            oldGroupCommissionPaise = oldGroupCommission,
            newKeptCommissionPaise = newKeptCommission,
            commissionReductionPaise = reductionPaise,
            isUnsure = isUnsure,
            unsureReason = unsureReason,
            isMonthLocked = isLocked,
            checkedByDefault = !isLocked && !isUnsure
        )
    }
}
