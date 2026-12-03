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
import com.example.scan.GeminiHttpClient
import com.example.scan.GeminiHttpResponse
import com.example.scan.GeminiRegisterRow
import com.example.scan.GeminiRetryPolicy
import com.example.scan.GeminiScanPageResult
import com.example.scan.ImageErrorDetail
import com.example.scan.ImageLoadException
import com.example.scan.RegisterImageUtils
import com.example.scan.ScanAttemptStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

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

    @Test
    fun `computeSampleSize returns power-of-two downsampling for large images and 1 for small images`() {
        // Small & invalid sizes -> 1
        assertEquals(1, RegisterImageUtils.computeSampleSize(800, 600, 1600))
        assertEquals(1, RegisterImageUtils.computeSampleSize(1600, 1200, 1600))
        assertEquals(1, RegisterImageUtils.computeSampleSize(0, 0, 1600))
        assertEquals(1, RegisterImageUtils.computeSampleSize(300, 200, 300))

        // Full 1600px upload target
        assertEquals(2, RegisterImageUtils.computeSampleSize(3200, 2400, 1600))
        assertEquals(2, RegisterImageUtils.computeSampleSize(4000, 3000, 1600))
        assertEquals(4, RegisterImageUtils.computeSampleSize(8000, 6000, 1600))
        assertEquals(4, RegisterImageUtils.computeSampleSize(12000, 9000, 1600))

        // Portrait orientation uses height as long side
        assertEquals(4, RegisterImageUtils.computeSampleSize(4500, 6400, 1600))

        // Thumbnail 300px target
        assertEquals(8, RegisterImageUtils.computeSampleSize(4000, 3000, 300))
        assertEquals(4, RegisterImageUtils.computeSampleSize(1200, 900, 300))
    }

    @Test
    fun `exifOrientationToDegrees and horizontal flip map all EXIF orientations correctly`() {
        assertEquals(0, RegisterImageUtils.exifOrientationToDegrees(RegisterImageUtils.EXIF_UNDEFINED))
        assertEquals(0, RegisterImageUtils.exifOrientationToDegrees(RegisterImageUtils.EXIF_NORMAL))
        assertEquals(0, RegisterImageUtils.exifOrientationToDegrees(RegisterImageUtils.EXIF_FLIP_HORIZONTAL))
        assertEquals(180, RegisterImageUtils.exifOrientationToDegrees(RegisterImageUtils.EXIF_ROTATE_180))
        assertEquals(180, RegisterImageUtils.exifOrientationToDegrees(RegisterImageUtils.EXIF_FLIP_VERTICAL))
        assertEquals(90, RegisterImageUtils.exifOrientationToDegrees(RegisterImageUtils.EXIF_TRANSPOSE))
        assertEquals(90, RegisterImageUtils.exifOrientationToDegrees(RegisterImageUtils.EXIF_ROTATE_90))
        assertEquals(270, RegisterImageUtils.exifOrientationToDegrees(RegisterImageUtils.EXIF_TRANSVERSE))
        assertEquals(270, RegisterImageUtils.exifOrientationToDegrees(RegisterImageUtils.EXIF_ROTATE_270))
        assertEquals(0, RegisterImageUtils.exifOrientationToDegrees(99))

        assertFalse(RegisterImageUtils.exifNeedsHorizontalFlip(RegisterImageUtils.EXIF_NORMAL))
        assertFalse(RegisterImageUtils.exifNeedsHorizontalFlip(RegisterImageUtils.EXIF_ROTATE_90))
        assertTrue(RegisterImageUtils.exifNeedsHorizontalFlip(RegisterImageUtils.EXIF_FLIP_HORIZONTAL))
        assertTrue(RegisterImageUtils.exifNeedsHorizontalFlip(RegisterImageUtils.EXIF_FLIP_VERTICAL))
        assertTrue(RegisterImageUtils.exifNeedsHorizontalFlip(RegisterImageUtils.EXIF_TRANSPOSE))
        assertTrue(RegisterImageUtils.exifNeedsHorizontalFlip(RegisterImageUtils.EXIF_TRANSVERSE))
    }

    @Test
    fun `mapImageLoadError classifies FileNotFound PermissionDenied OOM and unsupported format`() {
        val fnf = RegisterImageUtils.mapImageLoadError(FileNotFoundException("No entry for content://media/1"))
        assertEquals(RegisterImageUtils.MSG_FILE_NOT_FOUND, fnf.userMessage)
        assertTrue(fnf.technicalReason.contains("FileNotFoundException"))

        val sec = RegisterImageUtils.mapImageLoadError(SecurityException("Permission Denial: reading provider"))
        assertEquals(RegisterImageUtils.MSG_PERMISSION_DENIED, sec.userMessage)
        assertTrue(sec.technicalReason.contains("SecurityException"))

        val wrappedOom = RegisterImageUtils.mapImageLoadError(RuntimeException("decode fail", OutOfMemoryError("bitmap too big")))
        assertEquals(RegisterImageUtils.MSG_IMAGE_TOO_LARGE, wrappedOom.userMessage)

        val unsupported = RegisterImageUtils.mapImageLoadError(IOException("Corrupt HEIC stream"))
        assertEquals(RegisterImageUtils.MSG_FORMAT_NOT_SUPPORTED, unsupported.userMessage)
        assertTrue(unsupported.technicalReason.contains("Corrupt HEIC stream"))

        val prebuilt = RegisterImageUtils.mapImageLoadError(
            ImageLoadException(ImageErrorDetail(RegisterImageUtils.MSG_FORMAT_NOT_SUPPORTED, "mime=image/heic"))
        )
        assertEquals(RegisterImageUtils.MSG_FORMAT_NOT_SUPPORTED, prebuilt.userMessage)
        assertEquals("mime=image/heic", prebuilt.technicalReason)
    }

    @Test
    fun `503 once then 200 succeeds on attempt 2 with backoff and model status`() = runBlocking {
        val calledModels = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val statuses = mutableListOf<ScanAttemptStatus>()
        val responses = ArrayDeque(
            listOf(
                GeminiHttpResponse.HttpResult(
                    statusCode = 503,
                    body = """{"error":{"code":503,"message":"The model is overloaded.","status":"UNAVAILABLE"}}"""
                ),
                GeminiHttpResponse.HttpResult(statusCode = 200, body = "OK_PAYLOAD")
            )
        )
        val fakeClient = GeminiHttpClient { model, _, _ ->
            calledModels.add(model)
            responses.removeFirst()
        }

        val result = GeminiRetryPolicy.executeWithRetryAndFallback(
            primaryModel = "gemini-3.8-flash",
            fallbackModel = "",
            apiKey = "AIzaSyTestSecretKey123456",
            imageSizeKb = 185,
            payloadFactory = { includeThinking ->
                GeminiRetryPolicy.buildGenerateContentPayloadJson("BASE64", includeThinking)
            },
            httpClient = fakeClient,
            responseParser = { body ->
                assertEquals("OK_PAYLOAD", body)
                GeminiScanPageResult(
                    rows = listOf(GeminiRegisterRow("Ram Kumar", "35", "Self", listOf("CBC")))
                )
            },
            onStatus = { statuses.add(it) },
            delayFn = { delays.add(it) },
            jitterProvider = { 250L }
        )

        assertTrue(result.isSuccess)
        assertEquals(1, result.rows.size)
        assertEquals(listOf("gemini-3.8-flash", "gemini-3.8-flash"), calledModels)
        assertEquals(listOf(2_250L), delays)
        assertEquals(
            listOf(
                ScanAttemptStatus.Retrying(model = "gemini-3.8-flash", attempt = 1, maxAttempts = 2),
                ScanAttemptStatus.Retrying(model = "gemini-3.8-flash", attempt = 2, maxAttempts = 2)
            ),
            statuses
        )
    }

    @Test
    fun `main model 2 attempts failing triggers configured fallback 2 attempts and never hardcodes old models`() = runBlocking {
        // Without configured fallback, stops after 2 main attempts with real 503 UNAVAILABLE details
        val noFallbackCalls = mutableListOf<String>()
        val noFallbackRes = GeminiRetryPolicy.executeWithRetryAndFallback(
            primaryModel = "gemini-3.8-flash",
            fallbackModel = "",
            apiKey = "secret-key-123456",
            imageSizeKb = 210,
            payloadFactory = { "{}" },
            httpClient = { model, _, _ ->
                noFallbackCalls.add(model)
                GeminiHttpResponse.HttpResult(
                    statusCode = 503,
                    body = """{"error":{"code":503,"message":"Overloaded on secret-key-123456","status":"UNAVAILABLE"}}"""
                )
            },
            responseParser = { GeminiScanPageResult() },
            delayFn = {},
            jitterProvider = { 0L }
        )

        assertFalse(noFallbackRes.isSuccess)
        assertEquals(listOf("gemini-3.8-flash", "gemini-3.8-flash"), noFallbackCalls)
        val detail = noFallbackRes.errorDetail!!
        assertEquals(503, detail.httpStatus)
        assertEquals("UNAVAILABLE", detail.errorStatus)
        assertEquals("gemini-3.8-flash", detail.modelUsed)
        assertEquals(210, detail.imageSizeKb)
        assertFalse(detail.errorMessage.contains("secret-key-123456"))
        assertTrue(detail.errorMessage.contains("[REDACTED]"))
        assertTrue(detail.toCopyableText().contains("HTTP Status: 503"))
        assertTrue(detail.toCopyableText().contains("Image Size: 210 KB"))

        // With configured fallback, 2 main attempts -> 2 fallback attempts
        val calledModels = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val statuses = mutableListOf<ScanAttemptStatus>()
        val responses = ArrayDeque(
            listOf(
                GeminiHttpResponse.HttpResult(statusCode = 503, body = """{"error":{"status":"UNAVAILABLE","message":"Busy 1"}}"""),
                GeminiHttpResponse.Timeout,
                GeminiHttpResponse.HttpResult(statusCode = 500, body = """{"error":{"status":"INTERNAL","message":"Err 3"}}"""),
                GeminiHttpResponse.HttpResult(statusCode = 200, body = "FALLBACK_OK")
            )
        )
        val fallbackRes = GeminiRetryPolicy.executeWithRetryAndFallback(
            primaryModel = "gemini-3.8-flash",
            fallbackModel = "gemini-2.5-flash",
            apiKey = "secret-key",
            imageSizeKb = 190,
            payloadFactory = { "{}" },
            httpClient = { model, _, _ ->
                calledModels.add(model)
                responses.removeFirst()
            },
            responseParser = { body ->
                assertEquals("FALLBACK_OK", body)
                GeminiScanPageResult(rows = listOf(GeminiRegisterRow("Sita Devi", "28", "Self", listOf("USG - W/A"))))
            },
            onStatus = { statuses.add(it) },
            delayFn = { delays.add(it) },
            jitterProvider = { 100L }
        )

        assertTrue(fallbackRes.isSuccess)
        assertEquals(
            listOf("gemini-3.8-flash", "gemini-3.8-flash", "gemini-2.5-flash", "gemini-2.5-flash"),
            calledModels
        )
        assertEquals(listOf(2_100L, 2_100L), delays)
        assertEquals(
            listOf(
                ScanAttemptStatus.Retrying("gemini-3.8-flash", 1, 2),
                ScanAttemptStatus.Retrying("gemini-3.8-flash", 2, 2),
                ScanAttemptStatus.TryingFallback("gemini-2.5-flash"),
                ScanAttemptStatus.Retrying("gemini-2.5-flash", 1, 2),
                ScanAttemptStatus.Retrying("gemini-2.5-flash", 2, 2)
            ),
            statuses
        )
    }

    @Test
    fun `thinkingBudget 0 retries once without thinkingConfig on HTTP 400 and then succeeds`() = runBlocking {
        assertTrue(GeminiRetryPolicy.isThinkingCapableModel("gemini-3.8-flash"))
        assertTrue(GeminiRetryPolicy.isThinkingCapableModel("gemini-2.5-flash"))
        assertFalse(GeminiRetryPolicy.isThinkingCapableModel("gemini-2.0-flash"))

        val payloadsSent = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val result = GeminiRetryPolicy.executeWithRetryAndFallback(
            primaryModel = "gemini-3.8-flash",
            fallbackModel = "gemini-2.5-flash",
            apiKey = "secret-key",
            imageSizeKb = 140,
            payloadFactory = { includeThinking ->
                GeminiRetryPolicy.buildGenerateContentPayloadJson("IMG", includeThinking)
            },
            httpClient = { _, _, payload ->
                payloadsSent.add(payload)
                if (payloadsSent.size == 1) {
                    GeminiHttpResponse.HttpResult(
                        statusCode = 400,
                        body = """{"error":{"code":400,"status":"INVALID_ARGUMENT","message":"Unknown name \"thinkingConfig\" at generation_config"}}"""
                    )
                } else {
                    GeminiHttpResponse.HttpResult(statusCode = 200, body = "OK_NO_THINKING")
                }
            },
            responseParser = {
                GeminiScanPageResult(rows = listOf(GeminiRegisterRow("Gita", "30", "Self", listOf("CBC"))))
            },
            delayFn = { delays.add(it) }
        )

        assertTrue(result.isSuccess)
        assertEquals(2, payloadsSent.size)
        assertTrue(payloadsSent[0].contains(""""thinkingConfig":{"thinkingBudget":0}"""))
        assertFalse(payloadsSent[1].contains("thinkingConfig"))
        assertFalse(payloadsSent[0].contains("responseSchema"))
        assertTrue(payloadsSent[0].contains(""""maxOutputTokens":4096"""))
        assertTrue(delays.isEmpty())
    }

    @Test
    fun `400 401 403 404 extract Google error details and do not retry or call fallback`() = runBlocking {
        for (nonRetryableCode in listOf(400, 401, 403, 404)) {
            val calls = mutableListOf<String>()
            val delays = mutableListOf<Long>()
            val googleStatus = when (nonRetryableCode) {
                404 -> "NOT_FOUND"
                401 -> "UNAUTHENTICATED"
                403 -> "PERMISSION_DENIED"
                else -> "INVALID_ARGUMENT"
            }
            val result = GeminiRetryPolicy.executeWithRetryAndFallback(
                primaryModel = "gemini-3.8-flash",
                fallbackModel = "gemini-2.5-flash",
                apiKey = "secret-key",
                imageSizeKb = 175,
                payloadFactory = { "{}" },
                httpClient = { model, _, _ ->
                    calls.add(model)
                    GeminiHttpResponse.HttpResult(
                        statusCode = nonRetryableCode,
                        body = """{"error":{"code":$nonRetryableCode,"status":"$googleStatus","message":"Exact Google error $nonRetryableCode"}}"""
                    )
                },
                responseParser = { GeminiScanPageResult() },
                delayFn = { delays.add(it) },
                jitterProvider = { 0L }
            )

            assertFalse(result.isSuccess)
            val detail = result.errorDetail!!
            assertEquals(nonRetryableCode, detail.httpStatus)
            assertEquals(googleStatus, detail.errorStatus)
            assertEquals("Exact Google error $nonRetryableCode", detail.errorMessage)
            assertEquals("gemini-3.8-flash", detail.modelUsed)
            assertEquals(175, detail.imageSizeKb)
            assertEquals(nonRetryableCode == 404, detail.isModelNotFoundError)
            assertEquals(listOf("gemini-3.8-flash"), calls)
            assertTrue(delays.isEmpty())
        }
    }

    @Test
    fun `429 extracts retryDelay and overrides smaller exponential backoff`() = runBlocking {
        assertEquals(7_000L, GeminiRetryPolicy.parseRetryAfterMs("7"))
        assertEquals(23_000L, GeminiRetryPolicy.parseRetryAfterMs("23s"))
        assertNull(GeminiRetryPolicy.parseRetryAfterMs(null))

        val delays = mutableListOf<Long>()
        val responses = ArrayDeque(
            listOf(
                GeminiHttpResponse.HttpResult(
                    statusCode = 429,
                    body = """{"error":{"code":429,"status":"RESOURCE_EXHAUSTED","message":"Quota exceeded","details":[{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"9s"}]}}"""
                ),
                GeminiHttpResponse.HttpResult(statusCode = 200, body = "OK")
            )
        )
        val result = GeminiRetryPolicy.executeWithRetryAndFallback(
            primaryModel = "gemini-3.8-flash",
            fallbackModel = "",
            apiKey = "secret-key",
            imageSizeKb = 150,
            payloadFactory = { "{}" },
            httpClient = GeminiHttpClient { _, _, _ -> responses.removeFirst() },
            responseParser = { GeminiScanPageResult(rows = listOf(GeminiRegisterRow("Test", "20", "Self", emptyList()))) },
            delayFn = { delays.add(it) },
            jitterProvider = { 150L }
        )

        assertTrue(result.isSuccess)
        assertEquals(listOf(9_150L), delays)
    }

    @Test
    fun `split page bounds use 10 percent overlap portrait defaults split and mergeSplitHalfRows deduplicates overlap`() {
        assertTrue(RegisterImageUtils.shouldDefaultSplitPage(1080, 1920))
        assertFalse(RegisterImageUtils.shouldDefaultSplitPage(1200, 1000))

        val bounds = RegisterImageUtils.computeSplitHalfBounds(1000)
        assertEquals(0, bounds.topY)
        assertEquals(550, bounds.topHeight)
        assertEquals(450, bounds.bottomY)
        assertEquals(550, bounds.bottomHeight) // 550 + 550 = 1100 => 100px = 10% overlap

        val topRows = listOf(
            GeminiRegisterRow("Ram Kumar", "35", "Dr A", listOf("CBC")),
            GeminiRegisterRow("Sita Devi", "28", "Dr B", listOf("W/A"))
        )
        val bottomRows = listOf(
            GeminiRegisterRow("Sita Devi", "28", "", listOf("W/A", "KUB")),
            GeminiRegisterRow("Mohan Lal", "42", "Dr C", listOf("LFT"))
        )
        val merged = RegisterImageUtils.mergeSplitHalfRows(topRows, bottomRows)
        assertEquals(3, merged.size)
        assertEquals("Sita Devi", merged[1].patientName)
        assertEquals("Dr B", merged[1].doctorName)
        assertEquals(listOf("W/A", "KUB"), merged[1].tests)
        assertEquals("Mohan Lal", merged[2].patientName)
    }

    @Test
    fun `available models filter keeps generateContent models and hides tts live image and audio`() {
        assertTrue(GeminiRetryPolicy.shouldKeepAvailableModel("gemini-2.5-flash", "Gemini 2.5 Flash", listOf("generateContent")))
        assertTrue(GeminiRetryPolicy.shouldKeepAvailableModel("gemini-3.8-flash", "Gemini 3.8 Flash", listOf("generateContent")))
        assertFalse(GeminiRetryPolicy.shouldKeepAvailableModel("gemini-2.5-flash-tts", "Gemini TTS", listOf("generateContent")))
        assertFalse(GeminiRetryPolicy.shouldKeepAvailableModel("gemini-live-2.5", "Gemini Live", listOf("generateContent")))
        assertFalse(GeminiRetryPolicy.shouldKeepAvailableModel("imagen-3.0", "Imagen Image", listOf("generateContent")))
        assertFalse(GeminiRetryPolicy.shouldKeepAvailableModel("gemini-native-audio", "Native Audio", listOf("generateContent")))
        assertFalse(GeminiRetryPolicy.shouldKeepAvailableModel("text-embedding-004", "Embedding", listOf("embedContent")))
    }
}
