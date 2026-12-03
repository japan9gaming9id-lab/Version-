package com.example

import com.example.domain.RegisterPageType
import com.example.scan.ColumnDividers
import com.example.scan.OcrWordElement
import com.example.scan.OfflineRegisterParser
import com.example.scan.RegisterColumn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineRegisterParserTest {

    @Test
    fun `clusterRows groups slightly misaligned words on the same row and orders rows top-to-bottom`() {
        val elements = listOf(
            // Row 2 (centerY ~ 200), inserted out of order
            OcrWordElement("35", left = 360f, top = 190f, right = 400f, bottom = 214f),
            OcrWordElement("Ram", left = 50f, top = 186f, right = 110f, bottom = 210f),
            OcrWordElement("Kumar", left = 120f, top = 192f, right = 210f, bottom = 216f),
            OcrWordElement("CBC", left = 750f, top = 190f, right = 820f, bottom = 214f),
            // Row 1 (centerY ~ 100)
            OcrWordElement("Sita", left = 60f, top = 88f, right = 120f, bottom = 112f),
            OcrWordElement("Devi", left = 130f, top = 92f, right = 190f, bottom = 116f),
            OcrWordElement("28", left = 360f, top = 88f, right = 400f, bottom = 112f),
            // Row 3 (centerY ~ 300)
            OcrWordElement("Mohan", left = 55f, top = 288f, right = 140f, bottom = 312f)
        )

        val rows = OfflineRegisterParser.clusterRows(elements)
        assertEquals(3, rows.size)
        assertEquals(listOf("Sita", "Devi", "28"), rows[0].map { it.text })
        assertEquals(listOf("Ram", "Kumar", "35", "CBC"), rows[1].map { it.text })
        assertEquals(listOf("Mohan"), rows[2].map { it.text })
    }

    @Test
    fun `mergeScriptElements deduplicates overlapping bounding boxes keeping higher confidence and retains unique elements`() {
        val latin = listOf(
            OcrWordElement("Ramesh", left = 40f, top = 100f, right = 160f, bottom = 130f, confidence = 0.88f, isDevanagari = false),
            OcrWordElement("am", left = 200f, top = 100f, right = 290f, bottom = 130f, confidence = 0.42f, isDevanagari = false),
            OcrWordElement("CBC", left = 720f, top = 100f, right = 800f, bottom = 130f, confidence = 0.91f, isDevanagari = false)
        )
        val devanagari = listOf(
            // Overlaps "Ramesh" with lower confidence -> Latin should win
            OcrWordElement("रमेश", left = 42f, top = 102f, right = 158f, bottom = 128f, confidence = 0.55f, isDevanagari = true),
            // Overlaps garbled "am" with higher confidence -> Devanagari should win
            OcrWordElement("राम", left = 198f, top = 100f, right = 292f, bottom = 130f, confidence = 0.84f, isDevanagari = true),
            // Non-overlapping element -> must be retained
            OcrWordElement("२५", left = 350f, top = 100f, right = 390f, bottom = 130f, confidence = 0.80f, isDevanagari = true)
        )

        val merged = OfflineRegisterParser.mergeScriptElements(latin, devanagari)
        assertEquals(4, merged.size)
        val texts = merged.map { it.text }
        assertTrue(texts.contains("Ramesh"))
        assertTrue(texts.contains("राम"))
        assertTrue(texts.contains("CBC"))
        assertTrue(texts.contains("२५"))
        assertFalse(texts.contains("am"))
        assertFalse(texts.contains("रमेश"))
    }

    @Test
    fun `assignColumn and sanitized dividers handle normal and degenerate values cleanly`() {
        val divs = ColumnDividers(nameEnd = 0.30f, ageEnd = 0.45f, doctorEnd = 0.70f)
        assertEquals(RegisterColumn.NAME, OfflineRegisterParser.assignColumn(150f, 1000f, divs))
        assertEquals(RegisterColumn.AGE, OfflineRegisterParser.assignColumn(380f, 1000f, divs))
        assertEquals(RegisterColumn.DOCTOR, OfflineRegisterParser.assignColumn(550f, 1000f, divs))
        assertEquals(RegisterColumn.TESTS, OfflineRegisterParser.assignColumn(820f, 1000f, divs))

        // Out-of-order/degenerate dividers are safely clamped with minimum gaps
        val clamped = ColumnDividers(nameEnd = 0.95f, ageEnd = 0.10f, doctorEnd = 0.20f).sanitized()
        assertTrue(clamped.nameEnd >= 0.08f)
        assertTrue(clamped.ageEnd >= clamped.nameEnd + 0.06f)
        assertTrue(clamped.doctorEnd >= clamped.ageEnd + 0.06f)
        assertTrue(clamped.doctorEnd <= 0.94f)
        assertEquals(ColumnDividers.DEFAULT_USG, ColumnDividers.defaultFor(RegisterPageType.USG))
    }

    @Test
    fun `stripLeadingSerial parseAgeDigits and splitTests handle Hindi digits serials and delimiters`() {
        assertEquals("Ramesh Kumar", OfflineRegisterParser.stripLeadingSerial("12. Ramesh Kumar"))
        assertEquals("Sita Devi", OfflineRegisterParser.stripLeadingSerial("(3) Sita Devi"))
        assertEquals("मोहन", OfflineRegisterParser.stripLeadingSerial("१२. मोहन"))
        assertEquals("Anil", OfflineRegisterParser.stripLeadingSerial("12) Anil"))
        assertEquals("Kiran", OfflineRegisterParser.stripLeadingSerial("5 Kiran"))
        assertEquals("", OfflineRegisterParser.stripLeadingSerial("12."))
        assertEquals("", OfflineRegisterParser.stripLeadingSerial("(4)"))

        assertEquals("25", OfflineRegisterParser.parseAgeDigits("२५"))
        assertEquals("25", OfflineRegisterParser.parseAgeDigits("25Y"))
        assertEquals("25", OfflineRegisterParser.parseAgeDigits("25 yr"))
        assertEquals("42", OfflineRegisterParser.parseAgeDigits("४२/F"))
        assertEquals("", OfflineRegisterParser.parseAgeDigits("yrs"))
        assertEquals("", OfflineRegisterParser.parseAgeDigits(""))
        assertEquals("", OfflineRegisterParser.parseAgeDigits("250"))

        assertEquals(
            listOf("CBC", "LFT", "KFT", "Hb", "TSH", "Urine"),
            OfflineRegisterParser.splitTests("CBC, LFT + KFT & Hb / TSH; Urine\n---")
        )
    }

    @Test
    fun `parse skips headers and ruled lines while preserving empty name and empty test rows`() {
        val divs = ColumnDividers(nameEnd = 0.32f, ageEnd = 0.44f, doctorEnd = 0.70f)
        val width = 1000f
        val elements = listOf(
            // Header row (y ~ 50) -> skipped
            OcrWordElement("Name", left = 40f, top = 40f, right = 120f, bottom = 64f, confidence = 0.9f),
            OcrWordElement("Age", left = 350f, top = 40f, right = 410f, bottom = 64f, confidence = 0.9f),
            OcrWordElement("Ref", left = 500f, top = 40f, right = 550f, bottom = 64f, confidence = 0.9f),
            OcrWordElement("Tests", left = 750f, top = 40f, right = 830f, bottom = 64f, confidence = 0.9f),

            // Hindi header row (y ~ 90) -> skipped
            OcrWordElement("मरीज़", left = 40f, top = 80f, right = 130f, bottom = 104f, confidence = 0.85f),
            OcrWordElement("उम्र", left = 350f, top = 80f, right = 400f, bottom = 104f, confidence = 0.85f),
            OcrWordElement("डॉक्टर", left = 500f, top = 80f, right = 600f, bottom = 104f, confidence = 0.85f),
            OcrWordElement("जांच", left = 750f, top = 80f, right = 820f, bottom = 104f, confidence = 0.85f),

            // Ruled line row (y ~ 125) -> skipped
            OcrWordElement("---------", left = 40f, top = 120f, right = 850f, bottom = 130f, confidence = 0.8f),

            // Valid Row 1 (y ~ 170): serial stripped, Devanagari age, doctor, multiple tests
            OcrWordElement("1.", left = 20f, top = 160f, right = 50f, bottom = 186f, confidence = 0.90f),
            OcrWordElement("Ramesh", left = 60f, top = 160f, right = 160f, bottom = 186f, confidence = 0.92f),
            OcrWordElement("२५", left = 355f, top = 160f, right = 395f, bottom = 186f, confidence = 0.88f),
            OcrWordElement("Dr.", left = 470f, top = 160f, right = 510f, bottom = 186f, confidence = 0.85f),
            OcrWordElement("Sharma", left = 520f, top = 160f, right = 620f, bottom = 186f, confidence = 0.87f),
            OcrWordElement("CBC,", left = 740f, top = 160f, right = 810f, bottom = 186f, confidence = 0.91f),
            OcrWordElement("LFT", left = 820f, top = 160f, right = 880f, bottom = 186f, confidence = 0.90f),

            // Row 2 (y ~ 220): serial-only in Name column -> patientName == "" BUT has Age + Tests -> MUST BE KEPT
            OcrWordElement("2.", left = 20f, top = 210f, right = 50f, bottom = 236f, confidence = 0.82f),
            OcrWordElement("34", left = 355f, top = 210f, right = 395f, bottom = 236f, confidence = 0.86f),
            OcrWordElement("Self", left = 480f, top = 210f, right = 540f, bottom = 236f, confidence = 0.89f),
            OcrWordElement("KFT", left = 750f, top = 210f, right = 810f, bottom = 236f, confidence = 0.88f),

            // Row 3 (y ~ 270): valid name, empty tests -> MUST BE KEPT
            OcrWordElement("Sunita", left = 50f, top = 260f, right = 140f, bottom = 286f, confidence = 0.45f),
            OcrWordElement("40", left = 355f, top = 260f, right = 395f, bottom = 286f, confidence = 0.50f),
            OcrWordElement("Dr", left = 480f, top = 260f, right = 510f, bottom = 286f, confidence = 0.48f),
            OcrWordElement("Verma", left = 520f, top = 260f, right = 600f, bottom = 286f, confidence = 0.46f)
        )

        val result = OfflineRegisterParser.parse(elements, imageWidth = width, dividers = divs)
        assertEquals(3, result.rows.size)

        assertEquals("Ramesh", result.rows[0].patientName)
        assertEquals("25", result.rows[0].age)
        assertEquals("Dr. Sharma", result.rows[0].doctorName)
        assertEquals(listOf("CBC", "LFT"), result.rows[0].tests)

        assertEquals("", result.rows[1].patientName)
        assertEquals("34", result.rows[1].age)
        assertEquals("Self", result.rows[1].doctorName)
        assertEquals(listOf("KFT"), result.rows[1].tests)

        assertEquals("Sunita", result.rows[2].patientName)
        assertEquals("40", result.rows[2].age)
        assertEquals("Dr Verma", result.rows[2].doctorName)
        assertTrue(result.rows[2].tests.isEmpty())

        assertEquals(1, result.emptyNameCount)
        assertFalse(result.isMostlyEmptyNames)
    }

    @Test
    fun `parse handles empty elements safely and detects low confidence and mostly empty names`() {
        val empty = OfflineRegisterParser.parse(emptyList(), 1000f, ColumnDividers.DEFAULT_USG)
        assertTrue(empty.rows.isEmpty())
        assertEquals("", empty.rawText)
        assertNull(empty.averageConfidence)
        assertFalse(empty.isLowConfidence)
        assertFalse(empty.isMostlyEmptyNames)

        val divs = ColumnDividers.DEFAULT_USG
        val poorElements = listOf(
            OcrWordElement("28", left = 360f, top = 100f, right = 400f, bottom = 124f, confidence = 0.40f),
            OcrWordElement("CBC", left = 760f, top = 100f, right = 820f, bottom = 124f, confidence = 0.50f),
            OcrWordElement("42", left = 360f, top = 160f, right = 400f, bottom = 184f, confidence = 0.45f),
            OcrWordElement("LFT", left = 760f, top = 160f, right = 820f, bottom = 184f, confidence = 0.52f)
        )
        val poorRes = OfflineRegisterParser.parse(poorElements, 1000f, divs)
        assertEquals(2, poorRes.rows.size)
        assertEquals(2, poorRes.emptyNameCount)
        assertTrue(poorRes.isLowConfidence)
        assertTrue(poorRes.isMostlyEmptyNames)
    }
}
