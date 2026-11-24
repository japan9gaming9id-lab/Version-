package com.example.domain

/**
 * Daily serial number allocator with gap-filling.
 *
 * Rules:
 * - Serial restarts from 1 every day.
 * - Within a day, allocates the smallest positive integer (>= 1) not currently in use.
 *   Example: used = [1, 2, 3] -> delete 2 -> used = [1, 3] -> next = 2, then 4.
 * - Locked months prohibit deleting entries, so locked-month serials remain reserved forever.
 */
object SerialManager {

    fun nextAvailableSerial(existingSerialsForDate: Collection<Int>): Int {
        if (existingSerialsForDate.isEmpty()) return 1
        val used = existingSerialsForDate.filter { it > 0 }.toHashSet()
        var candidate = 1
        while (used.contains(candidate)) {
            candidate++
        }
        return candidate
    }
}
