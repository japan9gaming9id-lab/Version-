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
    fun `gap filling reuses deleted serial then resumes sequence`() {
        val used = mutableListOf(1, 2, 3)
        assertEquals(4, SerialManager.nextAvailableSerial(used))

        // Delete 2 -> next must be 2, then 4
        used.remove(2)
        val nextAfterDelete = SerialManager.nextAvailableSerial(used)
        assertEquals(2, nextAfterDelete)

        used.add(nextAfterDelete)
        assertEquals(4, SerialManager.nextAvailableSerial(used))
    }
}
