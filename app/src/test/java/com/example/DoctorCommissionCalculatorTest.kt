package com.example

import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.EntryCommissionEntity
import com.example.data.local.entity.EntryTestEntity
import com.example.data.local.entity.PatientEntryEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.DepartmentFilter
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.DateRangePreset
import com.example.domain.DoctorCommissionCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DoctorCommissionCalculatorTest {

    private val doctor = DoctorEntity(
        id = "d1",
        name = "Dr. अनिल Sharma",
        phone = "9876543210",
        clinic = "City Care Clinic",
        openingBalancePaise = 500_00L
    )

    private val otherDoctor = DoctorEntity(
        id = "d2",
        name = "Dr. Verma",
        phone = "9111122222",
        clinic = "Metro Hospital"
    )

    private fun makeMixedEntry(
        id: String,
        date: String,
        serial: Int,
        patientName: String,
        usgPrice: Long,
        usgComm: Long,
        pathPrice: Long,
        pathComm: Long,
        mobile: String = "9999900001",
        age: Int = 34,
        gender: Gender = Gender.FEMALE,
        doctorId: String = "d1"
    ): PatientEntryWithDetails {
        val entry = PatientEntryEntity(
            id = id,
            entryDate = date,
            serialNo = serial,
            patientName = patientName,
            patientAge = age,
            patientGender = gender,
            patientMobile = mobile,
            doctorId = doctorId,
            doctorNameSnapshot = doctor.name,
            totalOriginalPricePaise = usgPrice + pathPrice,
            discountPaise = 0L,
            finalCollectedPaise = usgPrice + pathPrice,
            totalCommissionPaise = usgComm + pathComm
        )
        val tests = listOf(
            EntryTestEntity(
                id = "${id}_t1",
                entryId = id,
                testId = "usg1",
                testNameSnapshot = "USG Whole Abdomen",
                categorySnapshot = "Abdomen",
                levelSnapshot = TestLevel.NORMAL,
                departmentSnapshot = TestDepartment.USG,
                catalogPricePaise = usgPrice,
                entryPricePaise = usgPrice
            ),
            EntryTestEntity(
                id = "${id}_t2",
                entryId = id,
                testId = "path1",
                testNameSnapshot = "CBC",
                categorySnapshot = "Hematology",
                levelSnapshot = TestLevel.NORMAL,
                departmentSnapshot = TestDepartment.PATHOLOGY,
                catalogPricePaise = pathPrice,
                entryPricePaise = pathPrice
            )
        )
        val commissions = listOf(
            EntryCommissionEntity(
                id = "${id}_c1",
                entryId = id,
                entryTestId = "${id}_t1",
                doctorId = doctorId,
                sourceRule = CommissionRuleSource.TEST_LEVEL,
                rateType = CommissionRateType.PERCENT,
                rateValue = 5000L,
                basePricePaise = usgPrice,
                commissionPaise = usgComm
            ),
            EntryCommissionEntity(
                id = "${id}_c2",
                entryId = id,
                entryTestId = "${id}_t2",
                doctorId = doctorId,
                sourceRule = CommissionRuleSource.TEST_LEVEL,
                rateType = CommissionRateType.PERCENT,
                rateValue = 5000L,
                basePricePaise = pathPrice,
                commissionPaise = pathComm
            )
        )
        return PatientEntryWithDetails(entry = entry, tests = tests, commissions = commissions)
    }

    @Test
    fun `preset date ranges resolve accurately`() {
        val today = LocalDate.of(2026, 11, 24) // Tuesday
        assertEquals("2026-11-24" to "2026-11-24", DoctorCommissionCalculator.resolvePresetDates(DateRangePreset.TODAY, today))
        assertEquals("2026-11-23" to "2026-11-23", DoctorCommissionCalculator.resolvePresetDates(DateRangePreset.YESTERDAY, today))
        assertEquals("2026-11-23" to "2026-11-24", DoctorCommissionCalculator.resolvePresetDates(DateRangePreset.THIS_WEEK, today))
        assertEquals("2026-11-01" to "2026-11-24", DoctorCommissionCalculator.resolvePresetDates(DateRangePreset.THIS_MONTH, today))
        assertEquals("2026-10-01" to "2026-10-31", DoctorCommissionCalculator.resolvePresetDates(DateRangePreset.LAST_MONTH, today))
    }

    @Test
    fun `date-wise grouping and range totals compute accurately across mixed USG and Pathology entries`() {
        val entries = listOf(
            // Inside range 2026-11-10..2026-11-24
            makeMixedEntry("e1", "2026-11-12", 2, "Sunita Devi", 1000_00L, 500_00L, 400_00L, 200_00L),
            makeMixedEntry("e2", "2026-11-12", 1, "Ramesh कुमार", 800_00L, 400_00L, 300_00L, 150_00L),
            makeMixedEntry("e3", "2026-11-15", 1, "Meena", 1200_00L, 600_00L, 500_00L, 250_00L),
            // Outside range (earlier month) -> affects overallPending only
            makeMixedEntry("e_old", "2026-10-05", 1, "Old Patient", 1000_00L, 500_00L, 0L, 0L),
            // Another doctor -> must be excluded
            makeMixedEntry("e_other", "2026-11-12", 3, "Other Doc Patient", 1000_00L, 500_00L, 200_00L, 100_00L, doctorId = "d2")
        )
        val payments = listOf(
            PaymentEntity(id = "p1", doctorId = "d1", paymentDate = "2026-11-14", amountPaise = 600_00L, method = PaymentMethod.UPI),
            PaymentEntity(id = "p_old", doctorId = "d1", paymentDate = "2026-10-10", amountPaise = 400_00L, method = PaymentMethod.CASH)
        )

        val allDeptReport = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = doctor,
            allEntries = entries,
            allPayments = payments,
            fromDate = "2026-11-10",
            toDate = "2026-11-24",
            departmentFilter = DepartmentFilter.ALL
        )

        assertEquals(3, allDeptReport.totalPatients)
        assertEquals(6, allDeptReport.totalTests)
        assertEquals(4200_00L, allDeptReport.totalBilledPaise)
        assertEquals(2100_00L, allDeptReport.totalCommissionPaise)
        assertEquals(600_00L, allDeptReport.paidInRangePaise)
        assertEquals(1500_00L, allDeptReport.rangePendingPaise)
        // Overall pending = opening (500) + allTimeComm (2100 + 500 = 2600) - allTimePaid (600 + 400 = 1000) = 2100
        assertEquals(2100_00L, allDeptReport.overallPendingPaise)

        // Department split across range
        assertEquals(3, allDeptReport.departmentSplit.usgTestCount)
        assertEquals(3000_00L, allDeptReport.departmentSplit.usgBilledPaise)
        assertEquals(1500_00L, allDeptReport.departmentSplit.usgCommissionPaise)
        assertEquals(3, allDeptReport.departmentSplit.pathologyTestCount)
        assertEquals(1200_00L, allDeptReport.departmentSplit.pathologyBilledPaise)
        assertEquals(600_00L, allDeptReport.departmentSplit.pathologyCommissionPaise)

        // Grouping: 2 dates; newest first puts 2026-11-15 first; rows within 2026-11-12 sorted by serial ascending (#1, #2)
        assertEquals(2, allDeptReport.dateGroupsNewestFirst.size)
        assertEquals("2026-11-15", allDeptReport.dateGroupsNewestFirst[0].dateIso)
        assertEquals("2026-11-12", allDeptReport.dateGroupsNewestFirst[1].dateIso)
        val nov12 = allDeptReport.dateGroupsNewestFirst[1]
        assertEquals(2, nov12.patientCount)
        assertEquals(2500_00L, nov12.totalBilledPaise)
        assertEquals(1250_00L, nov12.totalCommissionPaise)
        assertEquals(listOf(1, 2), nov12.rows.map { it.serialNo })

        // Chronological order puts 2026-11-12 first
        assertEquals("2026-11-12", allDeptReport.dateGroupsChronological[0].dateIso)

        // Department filter: PATHOLOGY only
        val pathOnly = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = doctor,
            allEntries = entries,
            allPayments = payments,
            fromDate = "2026-11-10",
            toDate = "2026-11-24",
            departmentFilter = DepartmentFilter.PATHOLOGY
        )
        assertEquals(3, pathOnly.totalPatients)
        assertEquals(3, pathOnly.totalTests)
        assertEquals(1200_00L, pathOnly.totalBilledPaise)
        assertEquals(600_00L, pathOnly.totalCommissionPaise)
    }

    @Test
    fun `search helpers and patient autocomplete support Hindi and English case-insensitive matching`() {
        assertTrue(DoctorCommissionCalculator.matchesDoctorQuery(doctor, "अनिल"))
        assertTrue(DoctorCommissionCalculator.matchesDoctorQuery(doctor, "city care"))
        assertTrue(DoctorCommissionCalculator.matchesDoctorQuery(doctor, "98765"))
        assertFalse(DoctorCommissionCalculator.matchesDoctorQuery(doctor, "Verma"))

        val pathTest = TestCatalogEntity(
            name = "HbA1c (ग्लाइकेटेड हीमोग्लोबिन)",
            category = "Diabetes",
            defaultPricePaise = 450_00L,
            department = TestDepartment.PATHOLOGY
        )
        assertTrue(DoctorCommissionCalculator.matchesTestQuery(pathTest, "hba1c"))
        assertTrue(DoctorCommissionCalculator.matchesTestQuery(pathTest, "pathology"))
        assertTrue(DoctorCommissionCalculator.matchesTestQuery(pathTest, "हीमोग्लोबिन"))

        val entries = listOf(
            makeMixedEntry("e1", "2026-11-24", 1, "रमेश शर्मा", 800_00L, 400_00L, 0L, 0L, mobile = "9811122233", age = 45, gender = Gender.MALE),
            makeMixedEntry("e2", "2026-11-23", 2, "रमेश शर्मा", 800_00L, 400_00L, 0L, 0L, mobile = "9811122233", age = 45, gender = Gender.MALE),
            makeMixedEntry("e3", "2026-11-22", 1, "Sunita Devi", 800_00L, 400_00L, 0L, 0L, mobile = "9800011122", age = 29, gender = Gender.FEMALE)
        )
        val byHindi = DoctorCommissionCalculator.suggestPatients(entries, "रमेश")
        assertEquals(1, byHindi.size)
        assertEquals(45, byHindi[0].patientAge)
        assertEquals(Gender.MALE, byHindi[0].patientGender)

        val byMobile = DoctorCommissionCalculator.suggestPatients(entries, "98000")
        assertEquals(1, byMobile.size)
        assertEquals("Sunita Devi", byMobile[0].patientName)
    }

    @Test
    fun `running serial numbers 1 to N across 3 days while preserving daily serial numbers`() {
        fun makeSingleDeptEntry(
            id: String,
            date: String,
            daySerial: Int,
            patient: String,
            dept: TestDepartment,
            testName: String,
            price: Long,
            comm: Long
        ): PatientEntryWithDetails {
            val entry = PatientEntryEntity(
                id = id,
                entryDate = date,
                serialNo = daySerial,
                patientName = patient,
                doctorId = doctor.id,
                doctorNameSnapshot = doctor.name,
                totalOriginalPricePaise = price,
                discountPaise = 0L,
                finalCollectedPaise = price,
                totalCommissionPaise = comm
            )
            val test = EntryTestEntity(
                id = "${id}_t",
                entryId = id,
                testId = "t_$dept",
                testNameSnapshot = testName,
                categorySnapshot = dept.name,
                levelSnapshot = TestLevel.NORMAL,
                departmentSnapshot = dept,
                catalogPricePaise = price,
                entryPricePaise = price
            )
            val c = EntryCommissionEntity(
                id = "${id}_c",
                entryId = id,
                entryTestId = "${id}_t",
                doctorId = doctor.id,
                sourceRule = CommissionRuleSource.TEST_LEVEL,
                rateType = CommissionRateType.PERCENT,
                rateValue = 3000L,
                basePricePaise = price,
                commissionPaise = comm
            )
            return PatientEntryWithDetails(entry, listOf(test), listOf(c))
        }

        // Day 1: 2 entries, Day 2: 1 entry, Day 3: 3 entries (intentionally unordered input)
        val entries = listOf(
            makeSingleDeptEntry("e6", "2026-11-03", 3, "P6", TestDepartment.XRAY, "CHEST AP/PA", 400_00L, 120_00L),
            makeSingleDeptEntry("e2", "2026-11-01", 2, "P2", TestDepartment.PATHOLOGY, "CBC", 400_00L, 120_00L),
            makeSingleDeptEntry("e4", "2026-11-03", 1, "P4", TestDepartment.USG, "USG - W/A", 800_00L, 400_00L),
            makeSingleDeptEntry("e3", "2026-11-02", 1, "P3", TestDepartment.XRAY, "KUB", 600_00L, 180_00L),
            makeSingleDeptEntry("e1", "2026-11-01", 1, "P1", TestDepartment.USG, "USG - L/A", 600_00L, 300_00L),
            makeSingleDeptEntry("e5", "2026-11-03", 2, "P5", TestDepartment.PATHOLOGY, "ESR", 100_00L, 30_00L)
        )

        val allReport = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = doctor,
            allEntries = entries,
            allPayments = emptyList(),
            fromDate = "2026-11-01",
            toDate = "2026-11-03",
            departmentFilter = DepartmentFilter.ALL
        )

        val chronologicalRows = allReport.dateGroupsChronological.flatMap { it.rows }
        assertEquals(listOf(1, 2, 3, 4, 5, 6), chronologicalRows.map { it.runningSerialNo })
        assertEquals(listOf(1, 2, 1, 1, 2, 3), chronologicalRows.map { it.serialNo })
        assertEquals(listOf("P1", "P2", "P3", "P4", "P5", "P6"), chronologicalRows.map { it.patientName })
        // Verify daily serialNo in source entities untouched
        assertEquals(listOf(1, 2), allReport.dateGroupsChronological[0].rows.map { it.serialNo })
        assertEquals(2, allReport.departmentSplit.xrayTestCount)
        assertEquals(1000_00L, allReport.departmentSplit.xrayBilledPaise)
        assertEquals(300_00L, allReport.departmentSplit.xrayCommissionPaise)

        // Category filter XRAY renumbers only matching rows 1..2 continuously
        val xrayOnly = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = doctor,
            allEntries = entries,
            allPayments = emptyList(),
            fromDate = "2026-11-01",
            toDate = "2026-11-03",
            departmentFilter = DepartmentFilter.XRAY
        )
        val xrayRows = xrayOnly.dateGroupsChronological.flatMap { it.rows }
        assertEquals(listOf(1, 2), xrayRows.map { it.runningSerialNo })
        assertEquals(listOf("P3", "P6"), xrayRows.map { it.patientName })
        assertEquals(listOf(1, 3), xrayRows.map { it.serialNo })

        // Empty range yields 0 rows without crashing
        val emptyReport = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = doctor,
            allEntries = entries,
            allPayments = emptyList(),
            fromDate = "2026-12-01",
            toDate = "2026-12-31",
            departmentFilter = DepartmentFilter.ALL
        )
        assertEquals(0, emptyReport.totalPatients)
        assertTrue(emptyReport.dateGroupsChronological.isEmpty())
    }
}
