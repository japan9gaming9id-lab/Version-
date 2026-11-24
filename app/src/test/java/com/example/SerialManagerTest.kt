package com.example

import com.example.domain.SerialManager
import org.junit.Assert.assertEquals
import org.junit.Test

class SerialManagerTest {

    @Test
    fun `empty day starts from serial 1`() {
        assertEquals(1, SerialManager.nextAvailableSerial(emptyList()))
    }

    @Test
    fun `gap filling reuses deleted last serial 2 from 1 and 2`() {
        val used = mutableListOf(1, 2)
        used.remove(2)
        val next = SerialManager.nextAvailableSerial(used)
        assertEquals(2, next)
        used.add(next)
        assertEquals(3, SerialManager.nextAvailableSerial(used))
    }

    @Test
    fun `gap filling reuses deleted first serial 1 from 1 2 3`() {
        val used = mutableListOf(1, 2, 3)
        used.remove(1)
        val next = SerialManager.nextAvailableSerial(used)
        assertEquals(1, next)
        used.add(next)
        assertEquals(4, SerialManager.nextAvailableSerial(used))
    }

    @Test
    fun `gap filling reuses deleted middle serial 2 then resumes sequence`() {
        val used = mutableListOf(1, 2, 3)
        assertEquals(4, SerialManager.nextAvailableSerial(used))

        used.remove(2)
        val nextAfterDelete = SerialManager.nextAvailableSerial(used)
        assertEquals(2, nextAfterDelete)

        used.add(nextAfterDelete)
        assertEquals(4, SerialManager.nextAvailableSerial(used))
    }

    @Test
    fun `unordered existing serials still pick smallest missing positive integer`() {
        assertEquals(2, SerialManager.nextAvailableSerial(listOf(5, 3, 1)))
        assertEquals(1, SerialManager.nextAvailableSerial(listOf(4, 2, 3)))
    }
}
