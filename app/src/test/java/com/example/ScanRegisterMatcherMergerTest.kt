package com.example

import com.example.data.catalog.StandardDoctors
import com.example.data.catalog.StandardTests
import com.example.data.local.entity.DoctorEntity
import com.example.domain.DoctorMatchResult
import com.example.domain.MatchedTestLine
import com.example.domain.RegisterMatcher
import com.example.domain.RegisterMerger
import com.example.domain.RegisterPageType
import com.example.domain.SourcePatientRow
import com.example.domain.TestMatchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanRegisterMatcherMergerTest {

    private val catalogTests = StandardTests.buildCatalogEntities(now = 1L)
    private val doctors = StandardDoctors.prepareMergeInsert(emptyList(), now = 1L).insertedDoctors

    @Test
    fun `test matching handles common spellings abbreviations and enforces department`() {
        // Pathology abbreviations & misspellings
        val creatMatch = RegisterMatcher.matchTest("CREATNINE", RegisterPageType.PATHOLOGY, catalogTests)
        assertTrue(creatMatch is TestMatchResult.Matched)
        assertEquals("CREATNINE", (creatMatch as TestMatchResult.Matched).test.name)

        val creatCorrectSpelling = RegisterMatcher.matchTest("Creatinine", RegisterPageType.PATHOLOGY, catalogTests)
        assertTrue(creatCorrectSpelling is TestMatchResult.Matched)
        assertEquals("CREATNINE", (creatCorrectSpelling as TestMatchResult.Matched).test.name)

        val lftNoDots = RegisterMatcher.matchTest("LFT", RegisterPageType.PATHOLOGY, catalogTests)
        assertTrue(lftNoDots is TestMatchResult.Matched)
        assertEquals("L.F.T.", (lftNoDots as TestMatchResult.Matched).test.name)

        val lftWithDots = RegisterMatcher.matchTest("L.F.T.", RegisterPageType.PATHOLOGY, catalogTests)
        assertTrue(lftWithDots is TestMatchResult.Matched)
        assertEquals("L.F.T.", (lftWithDots as TestMatchResult.Matched).test.name)

        val hbPlain = RegisterMatcher.matchTest("Hb", RegisterPageType.PATHOLOGY, catalogTests)
        assertTrue(hbPlain is TestMatchResult.Matched)
        assertEquals("HB %", (hbPlain as TestMatchResult.Matched).test.name)

        val sugarAlias = RegisterMatcher.matchTest("Sugar", RegisterPageType.PATHOLOGY, catalogTests)
        assertTrue(sugarAlias is TestMatchResult.Matched)
        assertEquals("P.P & FASTING (SUGAR)", (sugarAlias as TestMatchResult.Matched).test.name)

        // USG aliases on USG page
        val usgWa = RegisterMatcher.matchTest("W/A", RegisterPageType.USG, catalogTests)
        assertTrue(usgWa is TestMatchResult.Matched)
        assertEquals("USG - W/A", (usgWa as TestMatchResult.Matched).test.name)

        val usgKub = RegisterMatcher.matchTest("KUB", RegisterPageType.USG, catalogTests)
        assertTrue(usgKub is TestMatchResult.Matched)
        assertEquals("USG - KUB", (usgKub as TestMatchResult.Matched).test.name)

        // Cross-department must NOT match (LFT on USG page -> NotMatched; USG Whole Abdomen on Pathology -> NotMatched)
        val lftOnUsgPage = RegisterMatcher.matchTest("L.F.T.", RegisterPageType.USG, catalogTests)
        assertTrue(lftOnUsgPage is TestMatchResult.NotMatched)

        val waOnPathPage = RegisterMatcher.matchTest("USG - W/A", RegisterPageType.PATHOLOGY, catalogTests)
        assertTrue(waOnPathPage is TestMatchResult.NotMatched)

        // Totally unknown test -> NotMatched
        val gibberish = RegisterMatcher.matchTest("XYZABC", RegisterPageType.PATHOLOGY, catalogTests)
        assertTrue(gibberish is TestMatchResult.NotMatched)
    }

    @Test
    fun `doctor matching detects multiple doctors with same name and allows clinic disambiguation`() {
        // P.K Sarkar exists at Bawna and Batrauli
        val multiMatch = RegisterMatcher.matchDoctor("Dr. P.K Sarkar", doctors)
        assertTrue(multiMatch is DoctorMatchResult.ChooseDoctor)
        val candidates = (multiMatch as DoctorMatchResult.ChooseDoctor).candidates
        assertEquals(2, candidates.size)
        assertTrue(candidates.any { it.clinic.equals("Bawna", ignoreCase = true) })
        assertTrue(candidates.any { it.clinic.equals("Batrauli", ignoreCase = true) })

        // With clinic hint, resolves directly to single doctor
        val disambiguated = RegisterMatcher.matchDoctor("P.K Sarkar Bawna", doctors)
        assertTrue(disambiguated is DoctorMatchResult.Matched)
        assertEquals("Bawna", (disambiguated as DoctorMatchResult.Matched).doctor.clinic)

        // Self -> DoctorMatchResult.Self
        val self = RegisterMatcher.matchDoctor("Self", doctors)
        assertEquals(DoctorMatchResult.Self, self)

        // Unreadable / blank or unknown -> NotMatched
        assertTrue(RegisterMatcher.matchDoctor("", doctors) is DoctorMatchResult.NotMatched)
        assertTrue(RegisterMatcher.matchDoctor("Unknown XYZ Doctor", doctors) is DoctorMatchResult.NotMatched)
    }

    @Test
    fun `mergeRegisterRows merges matching patient pairs flags uncertain off-by-1-2 age and separates different doctors`() {
        val docBawna = DoctorEntity(id = "doc_bawna", name = "P.K Sarkar", clinic = "Bawna")
        val docOther = DoctorEntity(id = "doc_other", name = "Ravindra Kumar", clinic = "Jataur")

        val usgTest = catalogTests.first { it.name == "USG - W/A" }
        val cbcTest = catalogTests.first { it.name == "CBC" }
        val lftTest = catalogTests.first { it.name == "L.F.T." }

        val usgRows = listOf(
            // Exact merge case: Ram Kumar vs Ramkumar, same age 35, same doctor
            SourcePatientRow(
                pageType = RegisterPageType.USG,
                pageIndex = 0,
                rawPatientName = "Ram Kumar",
                rawAge = "35",
                parsedAge = 35,
                rawDoctorName = "P.K Sarkar Bawna",
                doctorMatch = DoctorMatchResult.Matched(docBawna),
                tests = listOf(
                    MatchedTestLine(
                        pageType = RegisterPageType.USG,
                        rawTestName = "W/A",
                        matchResult = TestMatchResult.Matched(usgTest)
                    )
                )
            ),
            // Same name & age, DIFFERENT doctor -> must NOT merge
            SourcePatientRow(
                pageType = RegisterPageType.USG,
                pageIndex = 0,
                rawPatientName = "Sunita Devi",
                rawAge = "28",
                parsedAge = 28,
                rawDoctorName = "P.K Sarkar Bawna",
                doctorMatch = DoctorMatchResult.Matched(docBawna),
                tests = listOf(
                    MatchedTestLine(
                        pageType = RegisterPageType.USG,
                        rawTestName = "W/A",
                        matchResult = TestMatchResult.Matched(usgTest)
                    )
                )
            ),
            // Uncertain merge case: age 40 vs 41, same doctor, same name -> merges with needsCheck = true
            SourcePatientRow(
                pageType = RegisterPageType.USG,
                pageIndex = 0,
                rawPatientName = "Mohan Lal",
                rawAge = "40",
                parsedAge = 40,
                rawDoctorName = "Ravindra Kumar",
                doctorMatch = DoctorMatchResult.Matched(docOther),
                tests = listOf(
                    MatchedTestLine(
                        pageType = RegisterPageType.USG,
                        rawTestName = "W/A",
                        matchResult = TestMatchResult.Matched(usgTest)
                    )
                )
            )
        )

        val pathRows = listOf(
            SourcePatientRow(
                pageType = RegisterPageType.PATHOLOGY,
                pageIndex = 0,
                rawPatientName = "Ramkumar",
                rawAge = "35Y",
                parsedAge = 35,
                rawDoctorName = "P.K Sarkar Bawna",
                doctorMatch = DoctorMatchResult.Matched(docBawna),
                tests = listOf(
                    MatchedTestLine(
                        pageType = RegisterPageType.PATHOLOGY,
                        rawTestName = "CBC",
                        matchResult = TestMatchResult.Matched(cbcTest)
                    ),
                    MatchedTestLine(
                        pageType = RegisterPageType.PATHOLOGY,
                        rawTestName = "LFT",
                        matchResult = TestMatchResult.Matched(lftTest)
                    )
                )
            ),
            SourcePatientRow(
                pageType = RegisterPageType.PATHOLOGY,
                pageIndex = 0,
                rawPatientName = "Sunita Devi",
                rawAge = "28",
                parsedAge = 28,
                rawDoctorName = "Ravindra Kumar",
                doctorMatch = DoctorMatchResult.Matched(docOther),
                tests = listOf(
                    MatchedTestLine(
                        pageType = RegisterPageType.PATHOLOGY,
                        rawTestName = "CBC",
                        matchResult = TestMatchResult.Matched(cbcTest)
                    )
                )
            ),
            SourcePatientRow(
                pageType = RegisterPageType.PATHOLOGY,
                pageIndex = 0,
                rawPatientName = "Mohan Lal",
                rawAge = "41",
                parsedAge = 41,
                rawDoctorName = "Ravindra Kumar",
                doctorMatch = DoctorMatchResult.Matched(docOther),
                tests = listOf(
                    MatchedTestLine(
                        pageType = RegisterPageType.PATHOLOGY,
                        rawTestName = "LFT",
                        matchResult = TestMatchResult.Matched(lftTest)
                    )
                )
            ),
            // Single-page only patient -> stays separate
            SourcePatientRow(
                pageType = RegisterPageType.PATHOLOGY,
                pageIndex = 0,
                rawPatientName = "Kamla Devi",
                rawAge = "50",
                parsedAge = 50,
                rawDoctorName = "Self",
                doctorMatch = DoctorMatchResult.Self,
                tests = listOf(
                    MatchedTestLine(
                        pageType = RegisterPageType.PATHOLOGY,
                        rawTestName = "CBC",
                        matchResult = TestMatchResult.Matched(cbcTest)
                    )
                )
            )
        )

        val merged = RegisterMerger.mergeRegisterRows(usgRows, pathRows)
        // Expected: Ram Kumar (merged 3 tests), Sunita Devi (USG), Mohan Lal (merged Check 2 tests), Sunita Devi (Path), Kamla Devi (Path) => 5 rows
        assertEquals(5, merged.size)

        val ram = merged.first { it.patientName == "Ram Kumar" }
        assertFalse(ram.needsCheck)
        assertTrue(ram.canSplit)
        assertEquals(3, ram.tests.size)

        val mohan = merged.first { it.patientName == "Mohan Lal" }
        assertTrue(mohan.needsCheck)
        assertTrue(mohan.canSplit)
        assertEquals(2, mohan.tests.size)

        // Splitting Mohan Lal restores 2 separate single-source rows
        val splitMohan = RegisterMerger.splitMergedEntry(mohan)
        assertEquals(2, splitMohan.size)
        assertFalse(splitMohan[0].canSplit)
        assertFalse(splitMohan[1].canSplit)

        // Sunita rows remained separate due to different doctors
        val sunitas = merged.filter { it.patientName == "Sunita Devi" }
        assertEquals(2, sunitas.size)
    }
}
