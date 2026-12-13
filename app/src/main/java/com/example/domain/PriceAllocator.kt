package com.example.domain

import kotlin.math.roundToLong

enum class PriceAllocationMode {
    PROPORTIONAL,
    MANUAL_LOCK
}

data class AllocationLineInput(
    val lineId: String,
    val listPricePaise: Long,
    val lockedPricePaise: Long? = null
)

data class AllocationResult(
    val listTotalPaise: Long,
    val receivedTotalPaise: Long?,
    val adjustedTotalPaise: Long,
    val discountPaise: Long,
    val overchargePaise: Long,
    val adjustedPricesByLineId: Map<String, Long>,
    val lockedLineIds: Set<String>,
    val errorMessage: String? = null,
    val warningMessage: String? = null
) {
    val isActive: Boolean get() = receivedTotalPaise != null
    val hasError: Boolean get() = !errorMessage.isNullOrBlank()
    val hasOverchargeWarning: Boolean get() = overchargePaise > 0L
}

object PriceAllocator {

    const val ERROR_NEGATIVE_TOTAL = "Total cannot be negative"
    const val ERROR_LOCKED_EXCEEDS_TOTAL = "Locked prices exceed total"
    const val ERROR_LOCKED_LESS_THAN_TOTAL = "Locked prices total less than received; unlock a test or adjust"
    const val ERROR_LOCKED_NEGATIVE = "Locked price cannot be negative"
    const val WARNING_RECEIVED_MORE_THAN_LIST = "Received more than list price"

    /**
     * Allocates [receivedPaise] across [lines] in integer paise (`Long`).
     *
     * - When [receivedPaise] is `null`, returns each line's [AllocationLineInput.listPricePaise] unchanged.
     * - When [receivedPaise] < 0, returns an error.
     * - In [PriceAllocationMode.MANUAL_LOCK], lines whose IDs are in [lockedLineIds] (and have a non-null
     *   `lockedPricePaise`) keep their locked price, and the remaining amount splits proportionally across
     *   all unlocked lines. If `sum(locked) > receivedPaise`, returns [ERROR_LOCKED_EXCEEDS_TOTAL].
     * - Remainder from rounding goes onto the unlocked line with the largest list price (stable tie-breaker:
     *   first in list order) so `sum(adjusted) == receivedPaise` exactly.
     */
    fun allocateTotal(
        lines: List<AllocationLineInput>,
        receivedPaise: Long?,
        mode: PriceAllocationMode = PriceAllocationMode.PROPORTIONAL,
        lockedLineIds: Set<String> = emptySet()
    ): AllocationResult {
        val sanitizedList = lines.map { line ->
            line.copy(
                listPricePaise = line.listPricePaise.coerceAtLeast(0L),
                lockedPricePaise = line.lockedPricePaise
            )
        }
        val listTotalPaise = sanitizedList.sumOf { it.listPricePaise }

        if (receivedPaise == null) {
            return AllocationResult(
                listTotalPaise = listTotalPaise,
                receivedTotalPaise = null,
                adjustedTotalPaise = listTotalPaise,
                discountPaise = 0L,
                overchargePaise = 0L,
                adjustedPricesByLineId = sanitizedList.associate { it.lineId to it.listPricePaise },
                lockedLineIds = emptySet(),
                errorMessage = null,
                warningMessage = null
            )
        }

        if (receivedPaise < 0L) {
            return AllocationResult(
                listTotalPaise = listTotalPaise,
                receivedTotalPaise = receivedPaise,
                adjustedTotalPaise = listTotalPaise,
                discountPaise = 0L,
                overchargePaise = 0L,
                adjustedPricesByLineId = sanitizedList.associate { it.lineId to it.listPricePaise },
                lockedLineIds = if (mode == PriceAllocationMode.MANUAL_LOCK) lockedLineIds else emptySet(),
                errorMessage = ERROR_NEGATIVE_TOTAL,
                warningMessage = null
            )
        }

        if (sanitizedList.isEmpty()) {
            return AllocationResult(
                listTotalPaise = 0L,
                receivedTotalPaise = receivedPaise,
                adjustedTotalPaise = 0L,
                discountPaise = 0L,
                overchargePaise = 0L,
                adjustedPricesByLineId = emptyMap(),
                lockedLineIds = emptySet(),
                errorMessage = null,
                warningMessage = if (receivedPaise > 0L) WARNING_RECEIVED_MORE_THAN_LIST else null
            )
        }

        val effectiveLockedIds = if (mode == PriceAllocationMode.MANUAL_LOCK) {
            sanitizedList.filter { it.lineId in lockedLineIds && it.lockedPricePaise != null }
                .map { it.lineId }
                .toSet()
        } else {
            emptySet()
        }

        val adjusted = linkedMapOf<String, Long>()
        var lockedSum = 0L
        val unlockedLines = mutableListOf<AllocationLineInput>()

        for (line in sanitizedList) {
            if (line.lineId in effectiveLockedIds) {
                val lockedPrice = line.lockedPricePaise ?: line.listPricePaise
                if (lockedPrice < 0L) {
                    return AllocationResult(
                        listTotalPaise = listTotalPaise,
                        receivedTotalPaise = receivedPaise,
                        adjustedTotalPaise = listTotalPaise,
                        discountPaise = 0L,
                        overchargePaise = 0L,
                        adjustedPricesByLineId = sanitizedList.associate { it.lineId to it.listPricePaise },
                        lockedLineIds = effectiveLockedIds,
                        errorMessage = ERROR_LOCKED_NEGATIVE,
                        warningMessage = null
                    )
                }
                adjusted[line.lineId] = lockedPrice
                lockedSum += lockedPrice
            } else {
                unlockedLines.add(line)
            }
        }

        if (lockedSum > receivedPaise) {
            // Still populate locked values and zeroes on unlocked so UI previews show the mismatch cleanly
            unlockedLines.forEach { adjusted[it.lineId] = 0L }
            return AllocationResult(
                listTotalPaise = listTotalPaise,
                receivedTotalPaise = receivedPaise,
                adjustedTotalPaise = lockedSum,
                discountPaise = 0L,
                overchargePaise = (receivedPaise - listTotalPaise).coerceAtLeast(0L),
                adjustedPricesByLineId = adjusted,
                lockedLineIds = effectiveLockedIds,
                errorMessage = ERROR_LOCKED_EXCEEDS_TOTAL,
                warningMessage = null
            )
        }

        val remainingToSplit = receivedPaise - lockedSum

        if (unlockedLines.isEmpty()) {
            val error = if (lockedSum < receivedPaise) ERROR_LOCKED_LESS_THAN_TOTAL else null
            val discount = (listTotalPaise - lockedSum).coerceAtLeast(0L)
            val overcharge = (lockedSum - listTotalPaise).coerceAtLeast(0L)
            return AllocationResult(
                listTotalPaise = listTotalPaise,
                receivedTotalPaise = receivedPaise,
                adjustedTotalPaise = lockedSum,
                discountPaise = discount,
                overchargePaise = overcharge,
                adjustedPricesByLineId = adjusted,
                lockedLineIds = effectiveLockedIds,
                errorMessage = error,
                warningMessage = if (overcharge > 0L) WARNING_RECEIVED_MORE_THAN_LIST else null
            )
        }

        val wholeRupeeUnits = remainingToSplit % 100L == 0L &&
            unlockedLines.all { it.listPricePaise % 100L == 0L }
        val unitPaise = if (wholeRupeeUnits) 100L else 1L
        val remainingUnits = remainingToSplit / unitPaise

        val unlockedListSum = unlockedLines.sumOf { it.listPricePaise }
        if (unlockedListSum <= 0L) {
            // Equal split when all unlocked lines have 0 list price
            val baseUnits = remainingUnits / unlockedLines.size
            var remUnits = remainingUnits - (baseUnits * unlockedLines.size)
            unlockedLines.forEach { line ->
                val extra = if (remUnits > 0L) {
                    remUnits--
                    1L
                } else {
                    0L
                }
                adjusted[line.lineId] = (baseUnits + extra) * unitPaise
            }
        } else {
            val unlockedListUnits = unlockedListSum / unitPaise
            var allocatedUnits = 0L
            for (line in unlockedLines) {
                val lineListUnits = line.listPricePaise / unitPaise
                val shareUnits = ((remainingUnits.toDouble() * lineListUnits.toDouble()) / unlockedListUnits.toDouble())
                    .roundToLong()
                    .coerceAtLeast(0L)
                adjusted[line.lineId] = shareUnits * unitPaise
                allocatedUnits += shareUnits
            }

            // Reconcile rounding difference on unlocked lines.
            // Prefer the unlocked line with the largest list price (stable: first max).
            var diffUnits = remainingUnits - allocatedUnits
            if (diffUnits != 0L) {
                val orderedIndices = unlockedLines.indices.sortedWith(
                    compareByDescending<Int> { unlockedLines[it].listPricePaise }.thenBy { it }
                )
                if (diffUnits > 0L) {
                    val diffPaise = diffUnits * unitPaise
                    // Add positive delta onto the largest-list unlocked line;
                    // if cap guard applies (remainingToSplit <= unlockedListSum), avoid pushing a line above its listPricePaise unless needed.
                    val primaryLine = unlockedLines[orderedIndices.first()]
                    val currentVal = adjusted[primaryLine.lineId] ?: 0L
                    if (remainingToSplit > unlockedListSum || currentVal + diffPaise <= primaryLine.listPricePaise) {
                        adjusted[primaryLine.lineId] = currentVal + diffPaise
                    } else {
                        var remDiff = diffPaise
                        for (idx in orderedIndices) {
                            if (remDiff <= 0L) break
                            val l = unlockedLines[idx]
                            val cur = adjusted[l.lineId] ?: 0L
                            val headroom = (l.listPricePaise - cur).coerceAtLeast(0L)
                            val add = minOf(remDiff, headroom)
                            if (add > 0L) {
                                adjusted[l.lineId] = cur + add
                                remDiff -= add
                            }
                        }
                        if (remDiff > 0L) {
                            val l = unlockedLines[orderedIndices.first()]
                            adjusted[l.lineId] = (adjusted[l.lineId] ?: 0L) + remDiff
                        }
                    }
                } else {
                    // Subtract excess from largest-list unlocked lines without dropping below 0
                    var toSubtractPaise = (-diffUnits) * unitPaise
                    for (idx in orderedIndices) {
                        if (toSubtractPaise <= 0L) break
                        val l = unlockedLines[idx]
                        val cur = adjusted[l.lineId] ?: 0L
                        val sub = minOf(toSubtractPaise, cur)
                        if (sub > 0L) {
                            adjusted[l.lineId] = cur - sub
                            toSubtractPaise -= sub
                        }
                    }
                }
            }
        }

        val finalTotal = adjusted.values.sum()
        val discountPaise = (listTotalPaise - finalTotal).coerceAtLeast(0L)
        val overchargePaise = (finalTotal - listTotalPaise).coerceAtLeast(0L)
        val warning = if (overchargePaise > 0L) WARNING_RECEIVED_MORE_THAN_LIST else null

        return AllocationResult(
            listTotalPaise = listTotalPaise,
            receivedTotalPaise = receivedPaise,
            adjustedTotalPaise = finalTotal,
            discountPaise = discountPaise,
            overchargePaise = overchargePaise,
            adjustedPricesByLineId = adjusted,
            lockedLineIds = effectiveLockedIds,
            errorMessage = null,
            warningMessage = warning
        )
    }

    /**
     * Computes target received total in paise after applying [percent] discount to [listTotalPaise].
     * Rounded to nearest whole rupee (`* 100L`) when list total is in whole rupees so UI inputs stay clean,
     * falling back to exact paise if sub-rupee list prices exist.
     */
    fun applyBulkDiscountPercent(listTotalPaise: Long, percent: Double): Long? {
        if (listTotalPaise <= 0L || percent.isNaN() || percent < 0.0 || percent > 100.0) return null
        val exactPaise = (listTotalPaise.toDouble() * (100.0 - percent) / 100.0).roundToLong().coerceAtLeast(0L)
        return if (listTotalPaise % 100L == 0L) {
            val roundedRupees = (exactPaise / 100.0).roundToLong().coerceAtLeast(0L)
            roundedRupees * 100L
        } else {
            exactPaise
        }
    }
}
