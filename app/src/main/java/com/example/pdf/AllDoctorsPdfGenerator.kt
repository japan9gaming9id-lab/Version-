package com.example.pdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.example.data.model.DepartmentFilter
import com.example.domain.AllDoctorsCommissionReport
import com.example.domain.AllDoctorsDoctorSummaryRow
import com.example.domain.AllDoctorsSortOption
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionPatientRow
import com.example.domain.MoneyUtils
import java.io.File
import java.io.FileOutputStream

object AllDoctorsPdfGenerator {
    const val PAGE_WIDTH = 595
    const val PAGE_HEIGHT = 842
    const val MARGIN = 28f
    const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN // 539f
    const val FOOTER_Y = PAGE_HEIGHT - 24f // 818f
    const val MAX_BODY_Y = PAGE_HEIGHT - 46f // 796f
    const val PAGE_1_START_Y = 198f
    const val NEXT_PAGE_START_Y = 96f
    const val TABLE_HEADER_HEIGHT = 24f

    // Summary 8 columns sum to 539f:
    // Sr.(28) + Doctor(139) + Pts(28) + Tests(32) + Billed(76) + Comm(78) + Paid(76) + Pending(82) = 539
    internal val summaryColWidths = floatArrayOf(28f, 139f, 28f, 32f, 76f, 78f, 76f, 82f)
    internal val summaryColTitles = listOf(
        "Sr. No.",
        "Doctor Name",
        "Pts",
        "Tests",
        "Total Billed",
        "Total Comm.",
        "Paid",
        "Pending"
    )

    // Detailed 6 columns sum to 539f:
    // Sr.(32) + Date(64) + Patient(118) + Tests(181) + Price(70) + Comm(74) = 539
    internal val detailedColWidths = floatArrayOf(32f, 64f, 118f, 181f, 70f, 74f)
    internal val detailedColTitles = listOf(
        "Sr. No.",
        "Date",
        "Patient Name",
        "Tests Performed",
        "Total Price",
        "Total Commission"
    )

    sealed class SummaryPdfItem {
        data class DoctorRow(
            val row: AllDoctorsDoctorSummaryRow,
            val zebra: Boolean
        ) : SummaryPdfItem()

        data class GrandTotal(
            val totalDoctors: Int,
            val totalPatients: Int,
            val totalTests: Int,
            val totalBilledPaise: Long,
            val totalCommissionPaise: Long,
            val totalPaidInRangePaise: Long,
            val totalPendingOverallPaise: Long
        ) : SummaryPdfItem()
    }

    sealed class DetailedPdfItem {
        data class DoctorHeading(
            val srNo: Int,
            val doctorName: String,
            val clinic: String,
            val patientCount: Int,
            val testCount: Int,
            val paidInRangePaise: Long,
            val pendingOverallPaise: Long
        ) : DetailedPdfItem()

        data class PatientRow(
            val perDoctorSrNo: Int,
            val data: DoctorCommissionPatientRow,
            val zebra: Boolean
        ) : DetailedPdfItem()

        data class DoctorTotal(
            val doctorName: String,
            val patientCount: Int,
            val testCount: Int,
            val billedPaise: Long,
            val commissionPaise: Long,
            val paidInRangePaise: Long,
            val pendingOverallPaise: Long
        ) : DetailedPdfItem()

        data class GrandTotal(
            val totalDoctors: Int,
            val totalPatients: Int,
            val totalTests: Int,
            val totalBilledPaise: Long,
            val totalCommissionPaise: Long,
            val totalPaidInRangePaise: Long,
            val totalPendingOverallPaise: Long
        ) : DetailedPdfItem()
    }

    fun buildSummaryPdfItems(report: AllDoctorsCommissionReport): List<SummaryPdfItem> {
        if (report.rows.isEmpty()) return emptyList()
        val out = ArrayList<SummaryPdfItem>(report.rows.size + 1)
        report.rows.forEachIndexed { idx, row ->
            out.add(SummaryPdfItem.DoctorRow(row = row, zebra = idx % 2 == 1))
        }
        out.add(
            SummaryPdfItem.GrandTotal(
                totalDoctors = report.totalDoctors,
                totalPatients = report.totalPatients,
                totalTests = report.totalTests,
                totalBilledPaise = report.totalBilledPaise,
                totalCommissionPaise = report.totalCommissionPaise,
                totalPaidInRangePaise = report.totalPaidInRangePaise,
                totalPendingOverallPaise = report.totalPendingOverallPaise
            )
        )
        return out
    }

    fun buildDetailedPdfItems(report: AllDoctorsCommissionReport): List<DetailedPdfItem> {
        if (report.rows.isEmpty()) return emptyList()
        val out = mutableListOf<DetailedPdfItem>()
        report.rows.forEach { docRow ->
            out.add(
                DetailedPdfItem.DoctorHeading(
                    srNo = docRow.srNo,
                    doctorName = docRow.doctor.name,
                    clinic = docRow.doctor.clinic,
                    patientCount = docRow.patientCount,
                    testCount = docRow.testCount,
                    paidInRangePaise = docRow.paidInRangePaise,
                    pendingOverallPaise = docRow.pendingOverallPaise
                )
            )
            docRow.patientRows.forEachIndexed { idx, pRow ->
                out.add(
                    DetailedPdfItem.PatientRow(
                        perDoctorSrNo = idx + 1,
                        data = pRow,
                        zebra = idx % 2 == 1
                    )
                )
            }
            out.add(
                DetailedPdfItem.DoctorTotal(
                    doctorName = docRow.doctor.name,
                    patientCount = docRow.patientCount,
                    testCount = docRow.testCount,
                    billedPaise = docRow.billedPaise,
                    commissionPaise = docRow.commissionPaise,
                    paidInRangePaise = docRow.paidInRangePaise,
                    pendingOverallPaise = docRow.pendingOverallPaise
                )
            )
        }
        out.add(
            DetailedPdfItem.GrandTotal(
                totalDoctors = report.totalDoctors,
                totalPatients = report.totalPatients,
                totalTests = report.totalTests,
                totalBilledPaise = report.totalBilledPaise,
                totalCommissionPaise = report.totalCommissionPaise,
                totalPaidInRangePaise = report.totalPaidInRangePaise,
                totalPendingOverallPaise = report.totalPendingOverallPaise
            )
        )
        return out
    }

    fun <T> paginateDetailedItems(
        items: List<T>,
        heightOf: (T) -> Float,
        isHeading: (T) -> Boolean,
        isTrailingSummary: (T) -> Boolean,
        page1StartY: Float = PAGE_1_START_Y,
        nextPageStartY: Float = NEXT_PAGE_START_Y,
        tableHeaderHeight: Float = TABLE_HEADER_HEIGHT,
        maxBodyY: Float = MAX_BODY_Y
    ): List<DoctorStatementPdfGenerator.PaginatedPage<T>> {
        val rawPages = mutableListOf<MutableList<T>>()
        var currentList = mutableListOf<T>()
        var yCursor = page1StartY + tableHeaderHeight

        for (i in items.indices) {
            val item = items[i]
            val h = heightOf(item).coerceAtLeast(1f)
            val neededWithFollowing = if (isHeading(item) && i + 1 < items.size) {
                h + heightOf(items[i + 1]).coerceAtLeast(1f)
            } else {
                h
            }
            if (yCursor + neededWithFollowing > maxBodyY && currentList.isNotEmpty()) {
                rawPages.add(currentList)
                currentList = mutableListOf()
                yCursor = nextPageStartY + tableHeaderHeight
            }
            currentList.add(item)
            yCursor += h
        }
        if (currentList.isNotEmpty() || rawPages.isEmpty()) {
            rawPages.add(currentList)
        }

        // Prevent trailing GrandTotal from being orphaned alone, without leaving a DoctorHeading orphaned
        if (rawPages.size >= 2 &&
            rawPages.last().size == 1 &&
            isTrailingSummary(rawPages.last().single())
        ) {
            val prevPage = rawPages[rawPages.lastIndex - 1]
            if (prevPage.size >= 2) {
                val grand = rawPages.last().single()
                val carried = mutableListOf(prevPage.removeAt(prevPage.lastIndex))
                if (prevPage.isNotEmpty() && isHeading(prevPage.last()) && prevPage.size >= 2) {
                    carried.add(0, prevPage.removeAt(prevPage.lastIndex))
                }
                if (prevPage.isNotEmpty()) {
                    carried.add(grand)
                    rawPages[rawPages.lastIndex] = carried
                } else {
                    // Restore if prevPage would become empty
                    prevPage.addAll(carried)
                }
            }
        }

        val total = rawPages.size
        return rawPages.mapIndexed { idx, pageRows ->
            DoctorStatementPdfGenerator.PaginatedPage(
                pageNumber = idx + 1,
                totalPages = total,
                rows = pageRows
            )
        }
    }

    private sealed class MeasuredSummaryItem {
        abstract val height: Float

        data class DoctorRow(
            val row: AllDoctorsDoctorSummaryRow,
            val doctorLayout: StaticLayout,
            val srText: String,
            val ptsText: String,
            val testsText: String,
            val billedText: String,
            val commText: String,
            val paidText: String,
            val pendingText: String,
            val zebra: Boolean,
            override val height: Float
        ) : MeasuredSummaryItem()

        data class GrandTotal(
            val label: String,
            val ptsText: String,
            val testsText: String,
            val billedText: String,
            val commText: String,
            val paidText: String,
            val pendingText: String,
            val pendingPositive: Boolean,
            override val height: Float = 26f
        ) : MeasuredSummaryItem()
    }

    private sealed class MeasuredDetailedItem {
        abstract val height: Float

        data class DoctorHeading(
            val titleLayout: StaticLayout,
            val rightMeta: String,
            val heading: DetailedPdfItem.DoctorHeading,
            override val height: Float
        ) : MeasuredDetailedItem()

        data class PatientRow(
            val layouts: List<StaticLayout>,
            val zebra: Boolean,
            override val height: Float
        ) : MeasuredDetailedItem()

        data class DoctorTotal(
            val label: String,
            val billedText: String,
            val commText: String,
            override val height: Float = 22f
        ) : MeasuredDetailedItem()

        data class GrandTotal(
            val label: String,
            val billedText: String,
            val commText: String,
            override val height: Float = 26f
        ) : MeasuredDetailedItem()
    }

    fun generateAllDoctorsSummaryPdf(
        context: Context,
        report: AllDoctorsCommissionReport
    ): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(exportDir, "Medico_AllDoctors_Summary_${System.currentTimeMillis()}.pdf")

        val docNamePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.1f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val docAddrPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 7.3f
        }
        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 7.9f
            textAlign = Paint.Align.RIGHT
        }
        val boldNumPaint = Paint(numPaint).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val leftCellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 7.9f
            textAlign = Paint.Align.LEFT
        }
        val docAvailW = (summaryColWidths[1] - 6f).toInt().coerceAtLeast(40)

        val measuredItems = buildSummaryPdfItems(report).map { item ->
            when (item) {
                is SummaryPdfItem.DoctorRow -> {
                    val nameText = item.row.doctor.name.ifBlank { "Doctor" }
                    val addrText = item.row.doctor.clinic.trim()
                    val combined = if (addrText.isNotEmpty()) "$nameText\n$addrText" else nameText
                    val ssb = android.text.SpannableStringBuilder(combined).apply {
                        setSpan(
                            android.text.style.StyleSpan(Typeface.BOLD),
                            0,
                            nameText.length,
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        if (addrText.isNotEmpty()) {
                            setSpan(
                                android.text.style.AbsoluteSizeSpan(7, true),
                                nameText.length + 1,
                                combined.length,
                                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                            setSpan(
                                android.text.style.ForegroundColorSpan(Color.parseColor("#475569")),
                                nameText.length + 1,
                                combined.length,
                                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                        }
                    }
                    val layout = StaticLayout.Builder.obtain(ssb, 0, ssb.length, docNamePaint, docAvailW)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(0f, 1.12f)
                        .setIncludePad(false)
                        .setMaxLines(3)
                        .setEllipsize(TextUtils.TruncateAt.END)
                        .build()
                    val h = (layout.height.toFloat() + 10f).coerceIn(22f, 64f)
                    MeasuredSummaryItem.DoctorRow(
                        row = item.row,
                        doctorLayout = layout,
                        srText = item.row.srNo.toString(),
                        ptsText = item.row.patientCount.toString(),
                        testsText = item.row.testCount.toString(),
                        billedText = MoneyUtils.formatPaise(item.row.billedPaise),
                        commText = MoneyUtils.formatPaise(item.row.commissionPaise),
                        paidText = MoneyUtils.formatPaise(item.row.paidInRangePaise),
                        pendingText = MoneyUtils.formatBalanceCell(item.row.pendingOverallPaise, compact = true),
                        zebra = item.zebra,
                        height = h
                    )
                }
                is SummaryPdfItem.GrandTotal -> {
                    MeasuredSummaryItem.GrandTotal(
                        label = "GRAND TOTAL (${item.totalDoctors} doctors)",
                        ptsText = item.totalPatients.toString(),
                        testsText = item.totalTests.toString(),
                        billedText = MoneyUtils.formatPaise(item.totalBilledPaise),
                        commText = MoneyUtils.formatPaise(item.totalCommissionPaise),
                        paidText = MoneyUtils.formatPaise(item.totalPaidInRangePaise),
                        pendingText = MoneyUtils.formatBalanceCell(item.totalPendingOverallPaise, compact = true),
                        pendingPositive = item.totalPendingOverallPaise > 0L
                    )
                }
            }
        }

        val mainPages = DoctorStatementPdfGenerator.paginateByHeight(
            items = measuredItems,
            heightOf = { it.height },
            page1StartY = PAGE_1_START_Y,
            nextPageStartY = NEXT_PAGE_START_Y,
            tableHeaderHeight = TABLE_HEADER_HEIGHT,
            maxBodyY = MAX_BODY_Y,
            isTrailingSummary = { it is MeasuredSummaryItem.GrandTotal }
        )

        val pages = PdfAccountAndPaymentsHelper.appendTrailingSections(
            mainPages = mainPages,
            mainHeightOf = { it.height },
            accountSummary = report.accountSummary,
            payments = report.paymentsInRange,
            contentWidth = CONTENT_WIDTH,
            showDoctorColumn = true,
            page1StartY = PAGE_1_START_Y,
            nextPageStartY = NEXT_PAGE_START_Y,
            tableHeaderHeight = TABLE_HEADER_HEIGHT,
            maxBodyY = MAX_BODY_Y
        )

        val zebraPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val rowLinePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.6f
        }
        val grandBgPaint = Paint().apply { color = Color.parseColor("#E0F2FE") }
        val grandLinePaint = Paint().apply {
            color = Color.parseColor("#0B4F6C")
            strokeWidth = 1.1f
        }
        val colOffsets = FloatArray(summaryColWidths.size + 1)
        var acc = MARGIN
        for (i in summaryColWidths.indices) {
            colOffsets[i] = acc
            acc += summaryColWidths[i]
        }
        colOffsets[summaryColWidths.size] = acc

        val pdfDocument = PdfDocument()
        try {
            pages.forEach { pageObj ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageObj.pageNumber).create()
                val page = pdfDocument.startPage(pageInfo)
                var pageFinished = false
                try {
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    drawAllDoctorsHeader(
                        canvas = canvas,
                        report = report,
                        subtitle = "ALL DOCTORS COMMISSION STATEMENT",
                        includeSummaryBoxes = pageObj.pageNumber == 1
                    )

                    var y = if (pageObj.pageNumber == 1) PAGE_1_START_Y else NEXT_PAGE_START_Y
                    val drawMainHeader = pageObj.mainItems.isNotEmpty() || (pageObj.pageNumber == 1 && measuredItems.isEmpty())
                    if (drawMainHeader) {
                        drawTableHeaderRow(canvas, y, summaryColWidths, summaryColTitles, rightAlignFromIndex = 2)
                        y += TABLE_HEADER_HEIGHT

                        if (pageObj.mainItems.isEmpty()) {
                            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = Color.parseColor("#64748B")
                                textSize = 10f
                            }
                            canvas.drawText("No doctor entries in selected period.", MARGIN + 8f, y + 22f, emptyPaint)
                            y += 36f
                        } else {
                            pageObj.mainItems.forEach { item ->
                                when (item) {
                                    is MeasuredSummaryItem.DoctorRow -> {
                                        if (item.zebra) {
                                            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, zebraPaint)
                                        }
                                        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, rowLinePaint)

                                        val textBaseY = y + 13.5f
                                        canvas.drawText(item.srText, colOffsets[0] + 3f, textBaseY, leftCellPaint)

                                        canvas.save()
                                        canvas.translate(colOffsets[1] + 3f, y + 5f)
                                        item.doctorLayout.draw(canvas)
                                        canvas.restore()

                                        canvas.drawText(item.ptsText, colOffsets[3] - 3f, textBaseY, numPaint)
                                        canvas.drawText(item.testsText, colOffsets[4] - 3f, textBaseY, numPaint)
                                        canvas.drawText(item.billedText, colOffsets[5] - 3f, textBaseY, numPaint)

                                        boldNumPaint.color = Color.parseColor("#0B4F6C")
                                        canvas.drawText(item.commText, colOffsets[6] - 3f, textBaseY, boldNumPaint)

                                        numPaint.color = Color.parseColor("#047857")
                                        canvas.drawText(item.paidText, colOffsets[7] - 3f, textBaseY, numPaint)
                                        numPaint.color = Color.parseColor("#0F172A")

                                        boldNumPaint.color = if (item.row.pendingOverallPaise > 0L) {
                                            Color.parseColor("#B45309")
                                        } else {
                                            Color.parseColor("#047857")
                                        }
                                        val safePending = TextUtils.ellipsize(
                                            item.pendingText,
                                            TextPaint(boldNumPaint),
                                            summaryColWidths[7] - 5f,
                                            TextUtils.TruncateAt.END
                                        ).toString()
                                        canvas.drawText(safePending, colOffsets[8] - 3f, textBaseY, boldNumPaint)
                                    }
                                    is MeasuredSummaryItem.GrandTotal -> {
                                        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, grandBgPaint)
                                        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, grandLinePaint)

                                        val textBaseY = y + 16f
                                        leftCellPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                                        leftCellPaint.textSize = 8.2f
                                        val safeGrandLabel = TextUtils.ellipsize(
                                            item.label,
                                            TextPaint(leftCellPaint),
                                            summaryColWidths[1] - 6f,
                                            TextUtils.TruncateAt.END
                                        ).toString()
                                        canvas.drawText(safeGrandLabel, colOffsets[1] + 3f, textBaseY, leftCellPaint)
                                        leftCellPaint.typeface = Typeface.DEFAULT
                                        leftCellPaint.textSize = 7.9f

                                        boldNumPaint.color = Color.parseColor("#0F172A")
                                        canvas.drawText(item.ptsText, colOffsets[3] - 3f, textBaseY, boldNumPaint)
                                        canvas.drawText(item.testsText, colOffsets[4] - 3f, textBaseY, boldNumPaint)
                                        canvas.drawText(item.billedText, colOffsets[5] - 3f, textBaseY, boldNumPaint)

                                        boldNumPaint.color = Color.parseColor("#0B4F6C")
                                        canvas.drawText(item.commText, colOffsets[6] - 3f, textBaseY, boldNumPaint)

                                        boldNumPaint.color = Color.parseColor("#047857")
                                        canvas.drawText(item.paidText, colOffsets[7] - 3f, textBaseY, boldNumPaint)

                                        boldNumPaint.color = if (item.pendingPositive) {
                                            Color.parseColor("#B45309")
                                        } else {
                                            Color.parseColor("#047857")
                                        }
                                        val safeGrandPending = TextUtils.ellipsize(
                                            item.pendingText,
                                            TextPaint(boldNumPaint),
                                            summaryColWidths[7] - 5f,
                                            TextUtils.TruncateAt.END
                                        ).toString()
                                        canvas.drawText(safeGrandPending, colOffsets[8] - 3f, textBaseY, boldNumPaint)
                                    }
                                }
                                y += item.height
                            }
                            y += 10f
                        }
                    }

                    if (pageObj.trailingItems.isNotEmpty()) {
                        PdfAccountAndPaymentsHelper.drawTrailingItems(
                            canvas = canvas,
                            items = pageObj.trailingItems,
                            margin = MARGIN,
                            pageWidth = PAGE_WIDTH,
                            startY = y
                        )
                    }

                    drawFooter(canvas, pageObj.pageFooterLabel())
                } finally {
                    if (!pageFinished) {
                        pdfDocument.finishPage(page)
                        pageFinished = true
                    }
                }
            }

            FileOutputStream(outFile).use { fos ->
                pdfDocument.writeTo(fos)
                fos.flush()
            }
        } finally {
            pdfDocument.close()
        }

        // Prevent unused warning on docAddrPaint while keeping explicit paint ready if extended
        @Suppress("UNUSED_EXPRESSION")
        docAddrPaint
        return outFile
    }

    fun generateAllDoctorsDetailedPdf(
        context: Context,
        report: AllDoctorsCommissionReport
    ): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(exportDir, "Medico_AllDoctors_Detailed_${System.currentTimeMillis()}.pdf")

        val bodyTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.1f
        }
        val rightBodyPaint = TextPaint(bodyTextPaint)
        val headingTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B4F6C")
            textSize = 8.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headingAvailW = (CONTENT_WIDTH * 0.56f).toInt()

        val measuredItems = buildDetailedPdfItems(report).map { item ->
            when (item) {
                is DetailedPdfItem.DoctorHeading -> {
                    val headingText = buildString {
                        append("${item.srNo}. ${item.doctorName}")
                        if (item.clinic.isNotBlank()) append(" — ${item.clinic}")
                    }
                    val layout = StaticLayout.Builder.obtain(headingText, 0, headingText.length, headingTitlePaint, headingAvailW)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(0f, 1.1f)
                        .setIncludePad(false)
                        .setMaxLines(2)
                        .setEllipsize(TextUtils.TruncateAt.END)
                        .build()
                    val h = (layout.height.toFloat() + 10f).coerceAtLeast(22f)
                    val pendingMetaStr = if (item.pendingOverallPaise < 0L) {
                        "Overpaid: ${MoneyUtils.formatPaise(-item.pendingOverallPaise)}"
                    } else {
                        "Pending: ${MoneyUtils.formatPaise(item.pendingOverallPaise)}"
                    }
                    val meta = "${item.patientCount} pts  |  ${item.testCount} tests  |  Paid: ${MoneyUtils.formatPaise(item.paidInRangePaise)}  |  $pendingMetaStr"
                    MeasuredDetailedItem.DoctorHeading(
                        titleLayout = layout,
                        rightMeta = meta,
                        heading = item,
                        height = h
                    )
                }
                is DetailedPdfItem.PatientRow -> {
                    val texts = listOf(
                        item.perDoctorSrNo.toString(),
                        item.data.entryDate,
                        item.data.patientName.ifBlank { "-" },
                        item.data.testsSummary.ifBlank { "-" },
                        MoneyUtils.formatPaise(item.data.billedPaise),
                        MoneyUtils.formatPaise(item.data.commissionPaise)
                    )
                    val layouts = texts.mapIndexed { idx, txt ->
                        val align = if (idx >= 4) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                        val paint = if (idx >= 4) rightBodyPaint else bodyTextPaint
                        val avail = (detailedColWidths[idx] - 6f).toInt().coerceAtLeast(18)
                        val maxLines = when (idx) {
                            2 -> 3
                            3 -> 8
                            else -> 2
                        }
                        StaticLayout.Builder.obtain(txt, 0, txt.length, paint, avail)
                            .setAlignment(align)
                            .setLineSpacing(0f, 1.12f)
                            .setIncludePad(false)
                            .setMaxLines(maxLines)
                            .setEllipsize(TextUtils.TruncateAt.END)
                            .build()
                    }
                    val maxH = layouts.maxOfOrNull { it.height.toFloat() } ?: 13f
                    MeasuredDetailedItem.PatientRow(
                        layouts = layouts,
                        zebra = item.zebra,
                        height = (maxH + 9f).coerceAtMost(210f)
                    )
                }
                is DetailedPdfItem.DoctorTotal -> {
                    val pendingTotStr = if (item.pendingOverallPaise < 0L) {
                        "Overpaid: ${MoneyUtils.formatPaise(-item.pendingOverallPaise)}"
                    } else {
                        "Pending: ${MoneyUtils.formatPaise(item.pendingOverallPaise)}"
                    }
                    MeasuredDetailedItem.DoctorTotal(
                        label = "Doctor Total (${item.patientCount} pts, ${item.testCount} tests) • Paid: ${MoneyUtils.formatPaise(item.paidInRangePaise)} • $pendingTotStr",
                        billedText = MoneyUtils.formatPaise(item.billedPaise),
                        commText = MoneyUtils.formatPaise(item.commissionPaise)
                    )
                }
                is DetailedPdfItem.GrandTotal -> {
                    MeasuredDetailedItem.GrandTotal(
                        label = "GRAND TOTAL (${item.totalDoctors} doctors, ${item.totalPatients} patients, ${item.totalTests} tests)",
                        billedText = MoneyUtils.formatPaise(item.totalBilledPaise),
                        commText = MoneyUtils.formatPaise(item.totalCommissionPaise)
                    )
                }
            }
        }

        val mainPages = paginateDetailedItems(
            items = measuredItems,
            heightOf = { it.height },
            isHeading = { it is MeasuredDetailedItem.DoctorHeading },
            isTrailingSummary = { it is MeasuredDetailedItem.GrandTotal },
            page1StartY = PAGE_1_START_Y,
            nextPageStartY = NEXT_PAGE_START_Y,
            tableHeaderHeight = TABLE_HEADER_HEIGHT,
            maxBodyY = MAX_BODY_Y
        )

        val pages = PdfAccountAndPaymentsHelper.appendTrailingSections(
            mainPages = mainPages,
            mainHeightOf = { it.height },
            accountSummary = report.accountSummary,
            payments = report.paymentsInRange,
            contentWidth = CONTENT_WIDTH,
            showDoctorColumn = true,
            page1StartY = PAGE_1_START_Y,
            nextPageStartY = NEXT_PAGE_START_Y,
            tableHeaderHeight = TABLE_HEADER_HEIGHT,
            maxBodyY = MAX_BODY_Y
        )

        val headingBgPaint = Paint().apply { color = Color.parseColor("#EFF6FF") }
        val headingBorderPaint = Paint().apply {
            color = Color.parseColor("#93C5FD")
            strokeWidth = 0.8f
        }
        val headingMetaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E3A8A")
            textSize = 7.4f
            textAlign = Paint.Align.RIGHT
        }
        val zebraPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val rowLinePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.6f
        }
        val docTotalBgPaint = Paint().apply { color = Color.parseColor("#F1F5F9") }
        val docTotalLinePaint = Paint().apply {
            color = Color.parseColor("#94A3B8")
            strokeWidth = 0.8f
        }
        val docTotalLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 7.7f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val docTotalRightPaint = Paint(docTotalLabelPaint).apply {
            textAlign = Paint.Align.RIGHT
        }
        val grandBgPaint = Paint().apply { color = Color.parseColor("#E0F2FE") }
        val grandLinePaint = Paint().apply {
            color = Color.parseColor("#0B4F6C")
            strokeWidth = 1.1f
        }
        val grandLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.4f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val grandRightPaint = Paint(grandLabelPaint).apply {
            textAlign = Paint.Align.RIGHT
        }

        val pdfDocument = PdfDocument()
        try {
            pages.forEach { pageObj ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageObj.pageNumber).create()
                val page = pdfDocument.startPage(pageInfo)
                var pageFinished = false
                try {
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    drawAllDoctorsHeader(
                        canvas = canvas,
                        report = report,
                        subtitle = "ALL DOCTORS COMMISSION (DETAILED)",
                        includeSummaryBoxes = pageObj.pageNumber == 1
                    )

                    var y = if (pageObj.pageNumber == 1) PAGE_1_START_Y else NEXT_PAGE_START_Y
                    val drawMainHeader = pageObj.mainItems.isNotEmpty() || (pageObj.pageNumber == 1 && measuredItems.isEmpty())
                    if (drawMainHeader) {
                        drawTableHeaderRow(canvas, y, detailedColWidths, detailedColTitles, rightAlignFromIndex = 4)
                        y += TABLE_HEADER_HEIGHT

                        if (pageObj.mainItems.isEmpty()) {
                            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = Color.parseColor("#64748B")
                                textSize = 10f
                            }
                            canvas.drawText("No doctor entries in selected period.", MARGIN + 8f, y + 22f, emptyPaint)
                            y += 36f
                        } else {
                            pageObj.mainItems.forEach { item ->
                                when (item) {
                                    is MeasuredDetailedItem.DoctorHeading -> {
                                        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, headingBgPaint)
                                        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, headingBorderPaint)
                                        canvas.save()
                                        canvas.translate(MARGIN + 5f, y + 4.5f)
                                        item.titleLayout.draw(canvas)
                                        canvas.restore()
                                        canvas.drawText(item.rightMeta, PAGE_WIDTH - MARGIN - 5f, y + 14.5f, headingMetaPaint)
                                    }
                                    is MeasuredDetailedItem.PatientRow -> {
                                        if (item.zebra) {
                                            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, zebraPaint)
                                        }
                                        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, rowLinePaint)
                                        var x = MARGIN
                                        item.layouts.forEachIndexed { idx, layout ->
                                            canvas.save()
                                            canvas.translate(x + 3f, y + 4.5f)
                                            layout.draw(canvas)
                                            canvas.restore()
                                            x += detailedColWidths[idx]
                                        }
                                    }
                                    is MeasuredDetailedItem.DoctorTotal -> {
                                        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, docTotalBgPaint)
                                        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, docTotalLinePaint)
                                        val maxLabelW = detailedColWidths[0] + detailedColWidths[1] + detailedColWidths[2] + detailedColWidths[3] - 12f
                                        val safeLabel = TextUtils.ellipsize(item.label, TextPaint(docTotalLabelPaint), maxLabelW, TextUtils.TruncateAt.END).toString()
                                        canvas.drawText(safeLabel, MARGIN + 6f, y + 14f, docTotalLabelPaint)
                                        val priceRightX = PAGE_WIDTH - MARGIN - detailedColWidths[5] - 3f
                                        val commRightX = PAGE_WIDTH - MARGIN - 3f
                                        docTotalRightPaint.color = Color.parseColor("#0F172A")
                                        canvas.drawText(item.billedText, priceRightX, y + 14f, docTotalRightPaint)
                                        docTotalRightPaint.color = Color.parseColor("#0B4F6C")
                                        canvas.drawText(item.commText, commRightX, y + 14f, docTotalRightPaint)
                                    }
                                    is MeasuredDetailedItem.GrandTotal -> {
                                        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, grandBgPaint)
                                        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, grandLinePaint)
                                        val maxLabelW = detailedColWidths[0] + detailedColWidths[1] + detailedColWidths[2] + detailedColWidths[3] - 12f
                                        val safeLabel = TextUtils.ellipsize(item.label, TextPaint(grandLabelPaint), maxLabelW, TextUtils.TruncateAt.END).toString()
                                        canvas.drawText(safeLabel, MARGIN + 6f, y + 16.5f, grandLabelPaint)
                                        val priceRightX = PAGE_WIDTH - MARGIN - detailedColWidths[5] - 3f
                                        val commRightX = PAGE_WIDTH - MARGIN - 3f
                                        grandRightPaint.color = Color.parseColor("#0F172A")
                                        canvas.drawText(item.billedText, priceRightX, y + 16.5f, grandRightPaint)
                                        grandRightPaint.color = Color.parseColor("#0B4F6C")
                                        canvas.drawText(item.commText, commRightX, y + 16.5f, grandRightPaint)
                                    }
                                }
                                y += item.height
                            }
                            y += 10f
                        }
                    }

                    if (pageObj.trailingItems.isNotEmpty()) {
                        PdfAccountAndPaymentsHelper.drawTrailingItems(
                            canvas = canvas,
                            items = pageObj.trailingItems,
                            margin = MARGIN,
                            pageWidth = PAGE_WIDTH,
                            startY = y
                        )
                    }

                    drawFooter(canvas, pageObj.pageFooterLabel())
                } finally {
                    if (!pageFinished) {
                        pdfDocument.finishPage(page)
                        pageFinished = true
                    }
                }
            }

            FileOutputStream(outFile).use { fos ->
                pdfDocument.writeTo(fos)
                fos.flush()
            }
        } finally {
            pdfDocument.close()
        }

        return outFile
    }

    private fun drawAllDoctorsHeader(
        canvas: Canvas,
        report: AllDoctorsCommissionReport,
        subtitle: String,
        includeSummaryBoxes: Boolean
    ) {
        val bannerPaint = Paint().apply { color = Color.parseColor("#0B4F6C") }
        canvas.drawRect(MARGIN, 22f, PAGE_WIDTH - MARGIN, 66f, bannerPaint)

        val labTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 14.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D2F1FC")
            textSize = 9.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("MEDICO ULTRASOUND", MARGIN + 12f, 41f, labTitlePaint)
        canvas.drawText(subtitle, MARGIN + 12f, 57f, subtitlePaint)

        val rightLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 8.6f
            textAlign = Paint.Align.RIGHT
        }
        val deptLabel = when (report.departmentFilter) {
            DepartmentFilter.ALL -> "All Depts"
            DepartmentFilter.USG -> "USG"
            DepartmentFilter.PATHOLOGY -> "Pathology"
            DepartmentFilter.XRAY -> "X-Ray"
        }
        canvas.drawText("Period: ${report.fromDate} to ${report.toDate}", PAGE_WIDTH - MARGIN - 12f, 40f, rightLabelPaint)
        canvas.drawText("Dept: $deptLabel", PAGE_WIDTH - MARGIN - 12f, 55f, rightLabelPaint)

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 8.4f
        }
        val filterLabel = if (report.onlyWithEntriesInRange) "Doctors with entries" else "All doctors"
        val sortLabel = when (report.sortOption) {
            AllDoctorsSortOption.NAME_ASC -> "Name A-Z"
            AllDoctorsSortOption.COMMISSION_DESC -> "Commission High-Low"
            AllDoctorsSortOption.PENDING_DESC -> "Pending High-Low"
        }
        val generatedStr = DateUtils.formatDisplayDate(DateUtils.todayIso())
        canvas.drawText(
            "Generated: $generatedStr  |  Filter: $filterLabel  |  Sort: $sortLabel",
            MARGIN,
            82f,
            metaPaint
        )

        if (includeSummaryBoxes) {
            val boxBg = Paint().apply { color = Color.parseColor("#F1F5F9") }
            val boxBorder = Paint().apply {
                color = Color.parseColor("#CBD5E1")
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                textSize = 7.4f
            }
            val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 9.8f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val gap = 6f

            // Row 1: 4 cards
            val row1Y = 92f
            val rowH = 44f
            val boxW1 = (CONTENT_WIDTH - gap * 3) / 4f
            val row1Metrics = listOf(
                "Total Doctors" to report.totalDoctors.toString(),
                "Total Patients" to report.totalPatients.toString(),
                "Total Tests" to report.totalTests.toString(),
                "Total Billed" to MoneyUtils.formatPaise(report.totalBilledPaise)
            )
            row1Metrics.forEachIndexed { idx, (label, value) ->
                val x = MARGIN + idx * (boxW1 + gap)
                canvas.drawRoundRect(x, row1Y, x + boxW1, row1Y + rowH, 6f, 6f, boxBg)
                canvas.drawRoundRect(x, row1Y, x + boxW1, row1Y + rowH, 6f, 6f, boxBorder)
                canvas.drawText(label, x + 7f, row1Y + 15f, labelPaint)
                valuePaint.color = Color.parseColor("#0F172A")
                canvas.drawText(value, x + 7f, row1Y + 33f, valuePaint)
            }

            // Row 2: 3 cards
            val row2Y = 142f
            val boxW2 = (CONTENT_WIDTH - gap * 2) / 3f
            val thirdLabel = MoneyUtils.pendingLabelFor(report.totalPendingOverallPaise, "Pending (Overall)", compact = true) +
                if (report.totalPendingOverallPaise < 0L) " (Overall)" else ""
            val thirdValue = MoneyUtils.formatBalanceCell(report.totalPendingOverallPaise, compact = true)
            val row2Metrics = listOf(
                Triple("Total Commission", MoneyUtils.formatPaise(report.totalCommissionPaise), Color.parseColor("#0B4F6C")),
                Triple("Paid (In Range)", MoneyUtils.formatPaise(report.totalPaidInRangePaise), Color.parseColor("#047857")),
                Triple(
                    thirdLabel,
                    thirdValue,
                    if (report.totalPendingOverallPaise > 0L) Color.parseColor("#B45309") else Color.parseColor("#047857")
                )
            )
            row2Metrics.forEachIndexed { idx, (label, value, color) ->
                val x = MARGIN + idx * (boxW2 + gap)
                canvas.drawRoundRect(x, row2Y, x + boxW2, row2Y + rowH, 6f, 6f, boxBg)
                canvas.drawRoundRect(x, row2Y, x + boxW2, row2Y + rowH, 6f, 6f, boxBorder)
                canvas.drawText(label, x + 7f, row2Y + 15f, labelPaint)
                valuePaint.color = color
                canvas.drawText(value, x + 7f, row2Y + 33f, valuePaint)
            }
        }
    }

    private fun drawTableHeaderRow(
        canvas: Canvas,
        y: Float,
        colWidths: FloatArray,
        colTitles: List<String>,
        rightAlignFromIndex: Int
    ) {
        val bgPaint = Paint().apply { color = Color.parseColor("#E2E8F0") }
        val borderPaint = Paint().apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 7.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + TABLE_HEADER_HEIGHT, bgPaint)
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + TABLE_HEADER_HEIGHT, borderPaint)

        var x = MARGIN
        colTitles.forEachIndexed { idx, title ->
            if (idx >= rightAlignFromIndex) {
                textPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(title, x + colWidths[idx] - 3f, y + 15f, textPaint)
            } else {
                textPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(title, x + 3f, y + 15f, textPaint)
            }
            x += colWidths[idx]
        }
    }

    private fun drawFooter(canvas: Canvas, pageLabel: String) {
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.6f
        }
        canvas.drawLine(MARGIN, FOOTER_Y - 12f, PAGE_WIDTH - MARGIN, FOOTER_Y - 12f, linePaint)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8.2f
        }
        canvas.drawText("Medico Ultrasound — Offline Commission Ledger", MARGIN, FOOTER_Y, footerPaint)
        footerPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(pageLabel, PAGE_WIDTH - MARGIN, FOOTER_Y, footerPaint)
    }
}
