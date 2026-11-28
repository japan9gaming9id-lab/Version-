package com.example

import com.example.data.catalog.StandardTests
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StandardTestsTest {

    @Test
    fun `standard catalog contains exact counts per department`() {
        assertEquals(39, StandardTests.pathologyTests.size)
        assertEquals(28, StandardTests.xrayTests.size)
        assertEquals(11, StandardTests.usgTests.size)
        assertEquals(78, StandardTests.allSpecs.size)
    }

    @Test
    fun `only USG LEVEL 2 has LEVEL_2 commission tier and prices match spec`() {
        val level2Tests = StandardTests.allSpecs.filter { it.level == TestLevel.LEVEL_2 }
        assertEquals(1, level2Tests.size)
        assertEquals("USG - LEVEL 2", level2Tests[0].name)
        assertEquals(TestDepartment.USG, level2Tests[0].department)
        assertEquals(2200_00L, level2Tests[0].pricePaise)

        val cbc = StandardTests.pathologyTests.first { it.name == "CBC" }
        assertEquals(400_00L, cbc.pricePaise)
        assertEquals(TestDepartment.PATHOLOGY, cbc.department)

        val tbGold = StandardTests.pathologyTests.first { it.name == "T.B. GOLD" }
        assertEquals(3000_00L, tbGold.pricePaise)

        val headAp = StandardTests.xrayTests.first { it.name == "HEAD AP" }
        assertEquals(400_00L, headAp.pricePaise)
        assertEquals(TestDepartment.XRAY, headAp.department)

        val earBoth = StandardTests.xrayTests.first { it.name == "EAR BOTH AP/LAT" }
        assertEquals(1200_00L, earBoth.pricePaise)

        val guided = StandardTests.usgTests.first { it.name == "USG - GUIDED ASPIRATION" }
        assertEquals(2000_00L, guided.pricePaise)
        assertEquals(TestLevel.NORMAL, guided.level)
    }

    @Test
    fun `buildCatalogEntities creates 78 active tests with deterministic unique ids`() {
        val entities = StandardTests.buildCatalogEntities(now = 1700000000000L)
        val entitiesSecondRun = StandardTests.buildCatalogEntities(now = 1700000009000L)
        assertEquals(78, entities.size)
        assertEquals(78, entities.map { it.id }.toSet().size)
        assertEquals(entities.map { it.id }, entitiesSecondRun.map { it.id })
        assertEquals(
            StandardTests.deterministicId(TestDepartment.PATHOLOGY, "CBC"),
            StandardTests.deterministicId(TestDepartment.PATHOLOGY, "  cbc ")
        )
        assertEquals(78, entities.map { "${it.department}_${it.name}" }.toSet().size)
        assertTrue(entities.all { it.isActive })
    }
}
