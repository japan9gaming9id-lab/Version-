package com.example

import com.example.data.catalog.StandardDoctors
import com.example.data.catalog.StandardTests
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.EntryCommissionEntity
import com.example.data.local.entity.EntryTestEntity
import com.example.data.local.entity.PatientEntryEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.Gender
import com.example.data.model.TestDepartment
import com.example.domain.DoctorMatchResult
import com.example.domain.ExistingMatchClassification
import com.example.domain.MatchedTestLine
import com.example.domain.MergedPatientEntry
import com.example.domain.RegisterMatcher
import com.example.domain.RegisterMerger
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergeAction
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
import com.example.scan.ScanDraftCodec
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
            // Uncertain merge case: age 40 vs 41, same doctor, same name -> stays separate with needsCheck = true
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
        // Expected: Ram Kumar (merged 3 tests), Sunita Devi (USG), Mohan Lal (USG Check), Sunita Devi (Path), Mohan Lal (Path Check), Kamla Devi (Path) => 6 rows
        assertEquals(6, merged.size)

        val ram = merged.first { it.patientName == "Ram Kumar" }
        assertFalse(ram.needsCheck)
        assertTrue(ram.canSplit)
        assertTrue(ram.isCrossPageMerged)
        assertEquals(3, ram.tests.size)

        // Splitting Ram Kumar restores 2 separate single-source rows
        val splitRam = RegisterMerger.splitMergedEntry(ram)
        assertEquals(2, splitRam.size)
        assertFalse(splitRam[0].canSplit)
        assertFalse(splitRam[1].canSplit)

        // Mohan Lal rows remain separate and both are flagged needsCheck = true (red Check badge)
        val mohans = merged.filter { it.patientName == "Mohan Lal" }
        assertEquals(2, mohans.size)
        assertTrue(mohans.all { it.needsCheck && !it.canSplit && it.hasProblem })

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
            GeminiRegisterRow("Sita Devi", "28", "Dr B", listOf("W/A")),
            GeminiRegisterRow("Anil Verma", "40", "Dr X", listOf("USG - KUB"))
        )
        val bottomRows = listOf(
            GeminiRegisterRow("Sita Devi", "28", "Dr. B", listOf("W/A", "KUB")),
            // Same name & age as Anil Verma, but DIFFERENT doctor -> must NOT merge!
            GeminiRegisterRow("Anil Verma", "40", "Dr Y", listOf("CBC")),
            GeminiRegisterRow("Mohan Lal", "42", "Dr C", listOf("LFT"))
        )
        val merged = RegisterImageUtils.mergeSplitHalfRows(topRows, bottomRows)
        assertEquals(5, merged.size)
        assertEquals("Sita Devi", merged[1].patientName)
        assertEquals("Dr B", merged[1].doctorName)
        assertEquals(listOf("W/A", "KUB"), merged[1].tests)
        assertEquals("Anil Verma", merged[2].patientName)
        assertEquals("Dr X", merged[2].doctorName)
        assertEquals("Anil Verma", merged[3].patientName)
        assertEquals("Dr Y", merged[3].doctorName)
        assertEquals("Mohan Lal", merged[4].patientName)
    }

    @Test
    fun `empty rows response returns 0 rows with rawReplyInfo and token counts`() {
        val body = """
            {
              "candidates": [{
                "content": {"parts": [{"text": "{\"rows\":[]}"}]},
                "finishReason": "STOP"
              }],
              "usageMetadata": {
                "promptTokenCount": 512,
                "candidatesTokenCount": 8,
                "thoughtsTokenCount": 0,
                "totalTokenCount": 520
              }
            }
        """.trimIndent()

        val result = GeminiRetryPolicy.parseGenerateContentResponse(body, modelUsed = "gemini-2.5-flash")
        assertTrue(result.isSuccess)
        assertEquals(0, result.rows.size)
        assertEquals(0, result.readRowCount)
        val raw = result.rawReplyInfo!!
        assertEquals("STOP", raw.finishReason)
        assertEquals("{\"rows\":[]}", raw.rawText)
        assertEquals(512, raw.promptTokenCount)
        assertEquals(8, raw.candidatesTokenCount)
        assertEquals(520, raw.totalTokenCount)
        assertFalse(raw.wasTruncated)
    }

    @Test
    fun `truncated JSON keeps complete rows and flags wasTruncated`() {
        val body = """
            {
              "candidates": [{
                "content": {"parts": [{"text": "{\"rows\":[{\"patientName\":\"Raju\",\"age\":\"30\",\"doctorName\":\"Dr A\",\"tests\":[\"CBC\"]},{\"patientName\":\"Meena\",\"age\":\"25\",\"doctorName\":\"Dr B\",\"tests\":[\"LFT\"]},{\"patientName\":\"CutOff\",\"tests\":[\"CB"}]},
                "finishReason": "MAX_TOKENS"
              }],
              "usageMetadata": {"promptTokenCount": 400, "candidatesTokenCount": 4096, "totalTokenCount": 4496}
            }
        """.trimIndent()

        val result = GeminiRetryPolicy.parseGenerateContentResponse(body)
        assertTrue(result.isSuccess)
        assertEquals(2, result.rows.size)
        assertEquals("Raju", result.rows[0].patientName)
        assertEquals("Meena", result.rows[1].patientName)
        assertTrue(result.rawReplyInfo?.wasTruncated == true)
        assertEquals("MAX_TOKENS", result.rawReplyInfo?.finishReason)
    }

    @Test
    fun `fenced JSON and bare array with key variants parse cleanly`() {
        val fencedWrapped = """
            Here are the rows extracted from the page:
            ```json
            [
              {"name": "Sohan Lal", "age": 45, "doctor": "Dr. Sharma", "test": "CBC, W/A; LFT"},
              {"patient_name": "Kiran", "patientAge": "32", "refDoctor": "Self", "testsPerformed": ["KFT"]}
            ]
            ```
            Hope that helps!
        """.trimIndent().replace("\"", "\\\"").replace("\n", "\\n")

        val body = """
            {
              "candidates": [{
                "content": {"parts": [{"text": "$fencedWrapped"}]},
                "finishReason": "STOP"
              }]
            }
        """.trimIndent()

        val result = GeminiRetryPolicy.parseGenerateContentResponse(body)
        assertTrue(result.isSuccess)
        assertEquals(2, result.rows.size)
        assertEquals("Sohan Lal", result.rows[0].patientName)
        assertEquals("45", result.rows[0].age)
        assertEquals("Dr. Sharma", result.rows[0].doctorName)
        assertEquals(listOf("CBC", "W/A", "LFT"), result.rows[0].tests)

        assertEquals("Kiran", result.rows[1].patientName)
        assertEquals("32", result.rows[1].age)
        assertEquals("Self", result.rows[1].doctorName)
        assertEquals(listOf("KFT"), result.rows[1].tests)
    }

    @Test
    fun `empty name and empty tests rows are preserved without hidden filtering and marked problem without false auto merge`() {
        val body = """
            {
              "candidates": [{
                "content": {"parts": [{"text": "{\"rows\":[{\"patientName\":\"\",\"age\":\"29\",\"doctorName\":\"Self\",\"tests\":[\"CBC\"]},{\"patientName\":\"Unnamed Testless\",\"age\":\"\",\"doctorName\":\"Self\",\"tests\":[]}]}"}]},
                "finishReason": "STOP"
              }]
            }
        """.trimIndent()

        val parsed = GeminiRetryPolicy.parseGenerateContentResponse(body)
        assertTrue(parsed.isSuccess)
        assertEquals(2, parsed.rows.size)
        assertEquals("", parsed.rows[0].patientName)
        assertEquals(listOf("CBC"), parsed.rows[0].tests)
        assertEquals("Unnamed Testless", parsed.rows[1].patientName)
        assertTrue(parsed.rows[1].tests.isEmpty())

        // Verify RegisterMerger preserves both & flags hasProblem == true (red Check badge),
        // and two unnamed rows on USG + Pathology do NOT merge together
        val cbc = catalogTests.first { it.name == "CBC" }
        val usgBlank = SourcePatientRow(
            pageType = RegisterPageType.USG,
            pageIndex = 0,
            rawPatientName = "",
            rawAge = "29",
            parsedAge = 29,
            rawDoctorName = "Self",
            doctorMatch = DoctorMatchResult.Self,
            tests = emptyList()
        )
        val pathBlank = SourcePatientRow(
            pageType = RegisterPageType.PATHOLOGY,
            pageIndex = 0,
            rawPatientName = "",
            rawAge = "29",
            parsedAge = 29,
            rawDoctorName = "Self",
            doctorMatch = DoctorMatchResult.Self,
            tests = listOf(
                MatchedTestLine(
                    pageType = RegisterPageType.PATHOLOGY,
                    rawTestName = "CBC",
                    matchResult = TestMatchResult.Matched(cbc)
                )
            )
        )
        val merged = RegisterMerger.mergeRegisterRows(listOf(usgBlank), listOf(pathBlank))
        assertEquals(2, merged.size)
        assertTrue(merged[0].hasProblem)
        assertTrue(merged[1].hasProblem)
    }

    @Test
    fun `MAX_TOKENS finishReason automatically retries once with 8192 maxOutputTokens and thinkingBudget 0`() = runBlocking {
        val payloads = mutableListOf<String>()
        val statuses = mutableListOf<ScanAttemptStatus>()
        val truncatedResp = """
            {
              "candidates": [{
                "content": {"parts": [{"text": "{\"rows\":[{\"patientName\":\"P1\",\"age\":\"20\",\"doctorName\":\"Self\",\"tests\":[\"CBC\"]},{\"patientName\":\"P2\",\"age\":\""}]},
                "finishReason": "MAX_TOKENS"
              }],
              "usageMetadata": {"promptTokenCount": 300, "candidatesTokenCount": 4096, "totalTokenCount": 4396}
            }
        """.trimIndent()
        val completeResp = """
            {
              "candidates": [{
                "content": {"parts": [{"text": "{\"rows\":[{\"patientName\":\"P1\",\"age\":\"20\",\"doctorName\":\"Self\",\"tests\":[\"CBC\"]},{\"patientName\":\"P2\",\"age\":\"30\",\"doctorName\":\"Self\",\"tests\":[\"LFT\"]}]}"}]},
                "finishReason": "STOP"
              }],
              "usageMetadata": {"promptTokenCount": 300, "candidatesTokenCount": 120, "totalTokenCount": 420}
            }
        """.trimIndent()

        val responses = ArrayDeque(
            listOf(
                GeminiHttpResponse.HttpResult(200, truncatedResp),
                GeminiHttpResponse.HttpResult(200, completeResp)
            )
        )

        val res = GeminiRetryPolicy.executeWithRetryAndFallback(
            primaryModel = "gemini-2.0-flash",
            fallbackModel = "",
            apiKey = "secret-key",
            imageSizeKb = 150,
            payloadFactoryWithMaxTokens = { includeThinking, maxTokens ->
                GeminiRetryPolicy.buildGenerateContentPayloadJson("IMG", includeThinking, maxTokens)
            },
            httpClient = { _, _, payload ->
                payloads.add(payload)
                responses.removeFirst()
            },
            responseParserWithMeta = { body, maxTokens, modelUsed ->
                GeminiRetryPolicy.parseGenerateContentResponse(
                    responseBody = body,
                    maxOutputTokensUsed = maxTokens,
                    modelUsed = modelUsed
                )
            },
            onStatus = { statuses.add(it) },
            delayFn = {}
        )

        assertTrue(res.isSuccess)
        assertEquals(2, res.rows.size)
        assertEquals(2, payloads.size)
        assertTrue(payloads[0].contains(""""maxOutputTokens":4096"""))
        assertTrue(payloads[1].contains(""""maxOutputTokens":8192"""))
        assertTrue(payloads[1].contains(""""thinkingConfig":{"thinkingBudget":0}"""))
        assertEquals(listOf(ScanAttemptStatus.RetryingMaxTokens("gemini-2.0-flash", 8192)), statuses)
        assertFalse(res.rawReplyInfo?.wasTruncated == true)
    }

    @Test
    fun `promptFeedback blockReason and SAFETY finishReason produce clear block messages`() {
        val promptBlockedBody = """
            {
              "promptFeedback": {"blockReason": "PROHIBITED_CONTENT"},
              "candidates": []
            }
        """.trimIndent()
        val res1 = GeminiRetryPolicy.parseGenerateContentResponse(promptBlockedBody)
        assertFalse(res1.isSuccess)
        assertTrue(res1.errorDetail!!.summary.contains("Blocked by Gemini"))
        assertTrue(res1.errorDetail.summary.contains("PROHIBITED_CONTENT"))

        val safetyFinishBody = """
            {
              "candidates": [{
                "finishReason": "SAFETY",
                "content": {"parts": []}
              }]
            }
        """.trimIndent()
        val res2 = GeminiRetryPolicy.parseGenerateContentResponse(safetyFinishBody)
        assertFalse(res2.isSuccess)
        assertTrue(res2.errorDetail!!.summary.contains("SAFETY"))
        assertEquals("SAFETY", res2.rawReplyInfo?.finishReason)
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

    @Test
    fun `ScanDraftCodec round-trips review entries mobile manual commissions and aliases without photo URIs or keys`() {
        val doc = doctors.first()
        val usgTest = catalogTests.first { it.department == TestDepartment.USG }
        val entries = listOf(
            MergedPatientEntry(
                id = "row-1",
                patientName = "Ramesh Kumar",
                age = "35",
                gender = Gender.MALE,
                patientMobile = "9876543210",
                rawDoctorName = "Dr. S. K.",
                doctorMatch = DoctorMatchResult.Matched(doc),
                tests = listOf(
                    MatchedTestLine(
                        pageType = RegisterPageType.USG,
                        rawTestName = "WA",
                        matchResult = TestMatchResult.Matched(usgTest),
                        matchedTest = usgTest,
                        catalogPricePaise = usgTest.defaultPricePaise,
                        entryPricePaise = 800_00L,
                        manualCommissionType = CommissionRateType.FIXED,
                        manualCommissionValue = 150_00L,
                        manualCommissionInputText = "150"
                    )
                ),
                needsCheck = false,
                duplicateDismissed = true
            ),
            MergedPatientEntry(
                id = "row-2",
                patientName = "Sita \"Devi\"",
                age = "28",
                gender = Gender.FEMALE,
                patientMobile = "",
                rawDoctorName = "Self",
                doctorMatch = DoctorMatchResult.Self,
                tests = emptyList()
            )
        )

        val draft = ScanDraftCodec.fromReviewEntries(
            entryDate = "2026-12-01",
            payCommissionNow = false,
            entries = entries
        )
        val encoded = ScanDraftCodec.encodeDraft(draft)
        assertFalse(encoded.contains("content://"))
        assertFalse(encoded.contains("apiKey", ignoreCase = true))

        val decoded = ScanDraftCodec.decodeDraft(encoded)!!
        assertEquals("2026-12-01", decoded.entryDate)
        assertFalse(decoded.payCommissionNow)
        assertEquals(2, decoded.rows.size)

        val restored = ScanDraftCodec.toReviewEntries(decoded, doctors, catalogTests)
        assertEquals("Ramesh Kumar", restored[0].patientName)
        assertEquals("9876543210", restored[0].patientMobile)
        assertEquals(Gender.MALE, restored[0].gender)
        assertTrue(restored[0].duplicateDismissed)
        assertEquals(doc.id, (restored[0].doctorMatch as DoctorMatchResult.Matched).doctor.id)
        assertEquals(CommissionRateType.FIXED, restored[0].tests[0].manualCommissionType)
        assertEquals(150_00L, restored[0].tests[0].manualCommissionValue)
        assertEquals("150", restored[0].tests[0].manualCommissionInputText)
        assertTrue(restored[1].doctorMatch is DoctorMatchResult.Self)
        assertEquals("Sita \"Devi\"", restored[1].patientName)

        val aliasMap = mapOf("SK" to doc.id, "OWN" to ScanDraftCodec.SELF_ALIAS_SENTINEL)
        val decodedAliases = ScanDraftCodec.decodeAliases(ScanDraftCodec.encodeAliases(aliasMap))
        assertEquals(aliasMap, decodedAliases)
    }

    @Test
    fun `RegisterMatcher applies learned doctor and test aliases before fuzzy matching`() {
        val targetDoc = doctors.first()
        val otherDoc = doctors.last()
        val docAliases = mapOf(
            RegisterMatcher.normalizeToken("Chacha Ji") to targetDoc.id,
            RegisterMatcher.normalizeToken("Walkin Pt") to ScanDraftCodec.SELF_ALIAS_SENTINEL
        )
        val m1 = RegisterMatcher.matchDoctor("Dr. Chacha Ji", listOf(otherDoc, targetDoc), docAliases)
        assertTrue(m1 is DoctorMatchResult.Matched)
        assertEquals(targetDoc.id, (m1 as DoctorMatchResult.Matched).doctor.id)

        val m2 = RegisterMatcher.matchDoctor("Walkin Pt", doctors, docAliases)
        assertTrue(m2 is DoctorMatchResult.Self)

        val cbcTest = catalogTests.first { it.name.equals("CBC", ignoreCase = true) }
        val testAliases = mapOf(RegisterMatcher.normalizeToken("Khun Janch") to cbcTest.id)
        val tm = RegisterMatcher.matchTest("Khun Janch", RegisterPageType.PATHOLOGY, catalogTests, testAliases)
        assertTrue(tm is TestMatchResult.Matched)
        assertEquals(cbcTest.id, (tm as TestMatchResult.Matched).test.id)
    }

    @Test
    fun `ScanDraftCodec flagPossibleDuplicates matches entryDate patientName and doctorId or Self`() {
        val doc1 = doctors[0]
        val doc2 = doctors[1]
        val existing = listOf(
            PatientEntryWithDetails(
                entry = PatientEntryEntity(
                    id = "e1",
                    entryDate = "2026-12-01",
                    serialNo = 1,
                    patientName = "Ramesh Kumar",
                    doctorId = doc1.id,
                    doctorNameSnapshot = doc1.name,
                    totalOriginalPricePaise = 500_00L,
                    finalCollectedPaise = 500_00L,
                    totalCommissionPaise = 100_00L
                ),
                tests = emptyList(),
                commissions = emptyList()
            ),
            PatientEntryWithDetails(
                entry = PatientEntryEntity(
                    id = "e2",
                    entryDate = "2026-12-01",
                    serialNo = 2,
                    patientName = "Mohan",
                    doctorId = null,
                    doctorNameSnapshot = "Self / No Doctor",
                    totalOriginalPricePaise = 400_00L,
                    finalCollectedPaise = 400_00L,
                    totalCommissionPaise = 0L
                ),
                tests = emptyList(),
                commissions = emptyList()
            )
        )

        val rows = listOf(
            MergedPatientEntry(
                id = "r1",
                patientName = "ramesh   kumar",
                age = "30",
                rawDoctorName = doc1.name,
                doctorMatch = DoctorMatchResult.Matched(doc1),
                tests = emptyList()
            ),
            MergedPatientEntry(
                id = "r2",
                patientName = "Ramesh Kumar",
                age = "30",
                rawDoctorName = doc2.name,
                doctorMatch = DoctorMatchResult.Matched(doc2), // different doctor -> NOT duplicate
                tests = emptyList()
            ),
            MergedPatientEntry(
                id = "r3",
                patientName = "MOHAN",
                age = "40",
                rawDoctorName = "Self",
                doctorMatch = DoctorMatchResult.Self,
                tests = emptyList(),
                mergeAction = ScanMergeAction.SAVE_AS_NEW,
                mergeActionIsUserSelected = true
            )
        )

        val flaggedSameDate = ScanDraftCodec.flagPossibleDuplicates(rows, existing, "2026-12-01")
        assertTrue(flaggedSameDate[0].isPossibleDuplicate)
        assertEquals(ExistingMatchClassification.MERGE_CANDIDATE, flaggedSameDate[0].existingMatch.classification)
        assertEquals(1, flaggedSameDate[0].existingMatch.selectedCandidate?.serialNo)
        assertEquals(ScanMergeAction.MERGE, flaggedSameDate[0].mergeAction)
        assertFalse(flaggedSameDate[0].showDuplicateWarning)
        assertFalse(flaggedSameDate[1].isPossibleDuplicate)
        assertEquals(ExistingMatchClassification.NEW, flaggedSameDate[1].existingMatch.classification)
        assertNull(flaggedSameDate[1].mergeAction)
        assertTrue(flaggedSameDate[2].isPossibleDuplicate)
        assertEquals(ExistingMatchClassification.MERGE_CANDIDATE, flaggedSameDate[2].existingMatch.classification)
        assertEquals(ScanMergeAction.SAVE_AS_NEW, flaggedSameDate[2].mergeAction)

        val flaggedOtherDate = ScanDraftCodec.flagPossibleDuplicates(rows, existing, "2026-12-02")
        assertTrue(flaggedOtherDate.none { it.isPossibleDuplicate })
        assertTrue(flaggedOtherDate.all { it.existingMatch.classification == ExistingMatchClassification.NEW })
    }

    @Test
    fun `offline RegisterMatcher applies learned aliases auto-accepts clear lead and offers top 3 candidates on ambiguity`() {
        val tAlpha = TestCatalogEntity(
            id = "t1",
            name = "CALCIUM",
            category = "Pathology",
            defaultPricePaise = 300_00L,
            department = TestDepartment.PATHOLOGY
        )
        val tBeta1 = TestCatalogEntity(
            id = "t2",
            name = "PROLACTIN",
            category = "Pathology",
            defaultPricePaise = 500_00L,
            department = TestDepartment.PATHOLOGY
        )
        val tBeta2 = TestCatalogEntity(
            id = "t3",
            name = "PROLACTINE",
            category = "Pathology",
            defaultPricePaise = 550_00L,
            department = TestDepartment.PATHOLOGY
        )
        val tBeta3 = TestCatalogEntity(
            id = "t4",
            name = "PROLACTIN A",
            category = "Pathology",
            defaultPricePaise = 600_00L,
            department = TestDepartment.PATHOLOGY
        )
        val tBeta4 = TestCatalogEntity(
            id = "t5",
            name = "PROLACTIN B",
            category = "Pathology",
            defaultPricePaise = 600_00L,
            department = TestDepartment.PATHOLOGY
        )
        val customCatalog = listOf(tAlpha, tBeta1, tBeta2, tBeta3, tBeta4)

        // 1. Learned alias checked first in offline mode
        val aliased = RegisterMatcher.matchTest(
            rawTestName = "CA_OCR",
            pageType = RegisterPageType.PATHOLOGY,
            catalogTests = customCatalog,
            testAliases = mapOf(RegisterMatcher.normalizeToken("CA_OCR") to "t1"),
            isOfflineMode = true
        )
        assertTrue(aliased is TestMatchResult.Matched)
        assertEquals("t1", (aliased as TestMatchResult.Matched).test.id)

        // 2. Lowered threshold (>= 0.60) auto-accepts ONLY when clearly ahead of 2nd candidate
        // "CALCIUM" vs "CALCIX" -> distance 2 -> 5/7 = 0.714 (far ahead of PROLACTIN ~0.11)
        val clearLeadMatch = RegisterMatcher.matchTest(
            rawTestName = "CALCIX",
            pageType = RegisterPageType.PATHOLOGY,
            catalogTests = customCatalog,
            isOfflineMode = true
        )
        assertTrue(clearLeadMatch is TestMatchResult.Matched)
        assertEquals("t1", (clearLeadMatch as TestMatchResult.Matched).test.id)

        // Same typo in online mode (< 0.75) -> NotMatched
        assertTrue(
            RegisterMatcher.matchTest("CALCIX", RegisterPageType.PATHOLOGY, customCatalog, isOfflineMode = false)
                is TestMatchResult.NotMatched
        )

        // 3. Ambiguous / close candidates -> ChooseTest capped at top 3 candidates
        val ambiguousTest = RegisterMatcher.matchTest(
            rawTestName = "PROLACTX",
            pageType = RegisterPageType.PATHOLOGY,
            catalogTests = customCatalog,
            isOfflineMode = true
        )
        assertTrue(ambiguousTest is TestMatchResult.ChooseTest)
        val testCandidates = (ambiguousTest as TestMatchResult.ChooseTest).candidates
        assertTrue(testCandidates.size in 2..3)

        // ChooseTest line flags MergedPatientEntry.hasProblem = true
        val entryWithChooseTest = MergedPatientEntry(
            id = "e-choose",
            patientName = "Raju",
            age = "30",
            rawDoctorName = "Self",
            doctorMatch = DoctorMatchResult.Self,
            tests = listOf(
                MatchedTestLine(
                    pageType = RegisterPageType.PATHOLOGY,
                    rawTestName = "PROLACTX",
                    matchResult = ambiguousTest,
                    matchedTest = null
                )
            )
        )
        assertTrue(entryWithChooseTest.hasProblem)

        // 4. Gibberish / blank -> NotMatched
        assertTrue(RegisterMatcher.matchTest("ZZZZZZZ", RegisterPageType.PATHOLOGY, customCatalog, isOfflineMode = true) is TestMatchResult.NotMatched)
        assertTrue(RegisterMatcher.matchTest("", RegisterPageType.PATHOLOGY, customCatalog, isOfflineMode = true) is TestMatchResult.NotMatched)

        // 5. Offline doctor matching: clear lead (>= 0.60, < 0.78) auto-accepts, ambiguous offers up to 3 candidates
        val d1 = DoctorEntity(id = "d1", name = "Dr. Arvind Kumar", clinic = "Bawna")
        val d2 = DoctorEntity(id = "d2", name = "Dr. Mahendra", clinic = "Batrauli")
        val d3 = DoctorEntity(id = "d3", name = "Dr. Mahendri", clinic = "City")
        val d4 = DoctorEntity(id = "d4", name = "Dr. Mahendro", clinic = "North")
        val d5 = DoctorEntity(id = "d5", name = "Dr. Mahendru", clinic = "South")
        val customDocs = listOf(d1, d2, d3, d4, d5)

        // Clear lead (>= 0.60, < 0.78, and >= secondBest + 0.14): "Arvnd Kmr" vs "Arvind Kumar" (8/11 = 0.727)
        val clearDoc = RegisterMatcher.matchDoctor("Dr. Arvnd Kmr", customDocs, isOfflineMode = true)
        assertTrue(clearDoc is DoctorMatchResult.Matched)
        assertEquals("d1", (clearDoc as DoctorMatchResult.Matched).doctor.id)

        // Ambiguous close cluster ("Mahend" -> all 4 score 0.75) -> ChooseDoctor capped at 3
        val ambiguousDoc = RegisterMatcher.matchDoctor("Dr. Mahend", customDocs, isOfflineMode = true)
        assertTrue(ambiguousDoc is DoctorMatchResult.ChooseDoctor)
        assertEquals(3, (ambiguousDoc as DoctorMatchResult.ChooseDoctor).candidates.size)
    }
}
