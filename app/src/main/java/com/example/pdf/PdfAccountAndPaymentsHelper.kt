package com.example.pdf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.example.domain.AccountSummaryData
import com.example.domain.MoneyUtils
import com.example.domain.PaymentReportRow

object PdfAccountAndPaymentsHelper {

    sealed class TrailingMeasuredItem {
        abstract val height: Float

        data class AccountSummaryCard(
            val data: AccountSummaryData,
            override val height: Float = 72f
        ) : TrailingMeasuredItem()

        data class PaymentsSectionTitle(
            val title: String,
            override val height: Float = 24f
        ) : TrailingMeasuredItem()

        data class PaymentsTableHeader(
            val widths: FloatArray,
            val showDoctorColumn: Boolean,
            override val height: Float = 22f
        ) : TrailingMeasuredItem()

        data class PaymentRow(
            val layouts: List<StaticLayout>,
            val widths: FloatArray,
            val isReversal: Boolean,
            val zebra: Boolean,
            override val height: Float
        ) : TrailingMeasuredItem()

        data class EmptyPaymentsRow(
            val message: String = "No payments recorded in selected range.",
            override val height: Float = 24f
        ) : TrailingMeasuredItem()
    }

    data class CombinedPage<M>(
        val pageNumber: Int,
        val totalPages: Int,
        val mainItems: List<M>,
        val trailingItems: List<TrailingMeasuredItem>
    ) {
        fun pageFooterLabel(): String = "Page $pageNumber of $totalPages"
    }

    fun buildPaymentTableWidths(contentWidth: Float, showDoctorColumn: Boolean): FloatArray {
        return if (showDoctorColumn) {
            // Date(56), Method(46), Amount(64), Doctor(95), Reference(remaining), Type(74)
            val fixed = 56f + 46f + 64f + 95f + 74f
            floatArrayOf(56f, 46f, 64f, 95f, (contentWidth - fixed).coerceAtLeast(80f), 74f)
        } else {
            // Date(62), Method(54), Amount(72), Reference(remaining), Type(84)
            val fixed = 62f + 54f + 72f + 84f
            floatArrayOf(62f, 54f, 72f, (contentWidth - fixed).coerceAtLeast(100f), 84f)
        }
    }

    fun measurePaymentRows(
        payments: List<PaymentReportRow>,
        contentWidth: Float,
        showDoctorColumn: Boolean
    ): List<TrailingMeasuredItem> {
        val widths = buildPaymentTableWidths(contentWidth, showDoctorColumn)
        val out = mutableListOf<TrailingMeasuredItem>()
        out.add(TrailingMeasuredItem.PaymentsSectionTitle("Payments in range (${payments.size})"))
        out.add(TrailingMeasuredItem.PaymentsTableHeader(widths, showDoctorColumn))

        if (payments.isEmpty()) {
            out.add(TrailingMeasuredItem.EmptyPaymentsRow())
            return out
        }

        val normalPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 7.9f
        }
        val posAmtPaint = TextPaint(normalPaint).apply {
            color = Color.parseColor("#047857")
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val revAmtPaint = TextPaint(normalPaint).apply {
            color = Color.parseColor("#B91C1C")
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        payments.forEachIndexed { idx, p ->
            val amtText = MoneyUtils.formatPaise(p.amountPaise)
            val texts = if (showDoctorColumn) {
                listOf(
                    p.paymentDate,
                    p.method,
                    amtText,
                    p.doctorName.ifBlank { "-" },
                    p.reference.ifBlank { "-" },
                    p.typeLabel
                )
            } else {
                listOf(
                    p.paymentDate,
                    p.method,
                    amtText,
                    p.reference.ifBlank { "-" },
                    p.typeLabel
                )
            }
            val layouts = texts.mapIndexed { colIdx, txt ->
                val align = if (colIdx == 2) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                val paint = when (colIdx) {
                    2 -> if (p.isReversal || p.amountPaise < 0L) revAmtPaint else posAmtPaint
                    else -> normalPaint
                }
                val avail = (widths[colIdx] - 6f).toInt().coerceAtLeast(16)
                val maxLines = when {
                    showDoctorColumn && (colIdx == 3 || colIdx == 4) -> 3
                    !showDoctorColumn && colIdx == 3 -> 3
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
            out.add(
                TrailingMeasuredItem.PaymentRow(
                    layouts = layouts,
                    widths = widths,
                    isReversal = p.isReversal || p.amountPaise < 0L,
                    zebra = idx % 2 == 1,
                    height = (maxH + 8f).coerceAtLeast(18f)
                )
            )
        }
        return out
    }

    fun <M> appendTrailingSections(
        mainPages: List<DoctorStatementPdfGenerator.PaginatedPage<M>>,
        mainHeightOf: (M) -> Float,
        accountSummary: AccountSummaryData,
        payments: List<PaymentReportRow>,
        contentWidth: Float,
        showDoctorColumn: Boolean,
        page1StartY: Float,
        nextPageStartY: Float,
        tableHeaderHeight: Float,
        maxBodyY: Float
    ): List<CombinedPage<M>> {
        val rawPages = mainPages.map {
            MutableCombinedPage(it.rows.toList(), mutableListOf<TrailingMeasuredItem>())
        }.toMutableList()
        if (rawPages.isEmpty()) {
            rawPages.add(MutableCombinedPage(emptyList(), mutableListOf()))
        }

        val lastMainPage = rawPages.last()
        val lastMainStartY = if (rawPages.size == 1) page1StartY else nextPageStartY
        val emptyMsgReserve = if (lastMainPage.mainItems.isEmpty()) 36f else 0f
        var yCursor = lastMainStartY + tableHeaderHeight + emptyMsgReserve +
            lastMainPage.mainItems.sumOf { mainHeightOf(it).toDouble() }.toFloat() + 10f

        var activePage = lastMainPage
        fun advancePage() {
            activePage = MutableCombinedPage(emptyList(), mutableListOf())
            rawPages.add(activePage)
            yCursor = nextPageStartY
        }

        // 1. Account Summary Card
        val summaryCard = TrailingMeasuredItem.AccountSummaryCard(accountSummary)
        if (yCursor + summaryCard.height > maxBodyY) {
            advancePage()
        }
        activePage.trailingItems.add(summaryCard)
        yCursor += summaryCard.height + 6f

        // 2. Payments in range
        val widths = buildPaymentTableWidths(contentWidth, showDoctorColumn)
        val paymentItems = measurePaymentRows(payments, contentWidth, showDoctorColumn)
        val titleItem = paymentItems[0] as TrailingMeasuredItem.PaymentsSectionTitle
        val headerItem = paymentItems[1] as TrailingMeasuredItem.PaymentsTableHeader
        val firstBodyHeight = paymentItems.getOrNull(2)?.height ?: 24f

        // Never leave heading + header orphaned without at least the first row / empty message
        val minNeededForHeaderAndFirstRow = titleItem.height + headerItem.height + firstBodyHeight
        if (yCursor + minNeededForHeaderAndFirstRow > maxBodyY) {
            advancePage()
        }
        activePage.trailingItems.add(titleItem)
        activePage.trailingItems.add(headerItem)
        yCursor += titleItem.height + headerItem.height

        for (i in 2 until paymentItems.size) {
            val rowItem = paymentItems[i]
            if (yCursor + rowItem.height > maxBodyY) {
                advancePage()
                val repeatHeader = TrailingMeasuredItem.PaymentsTableHeader(widths, showDoctorColumn)
                activePage.trailingItems.add(repeatHeader)
                yCursor += repeatHeader.height
            }
            activePage.trailingItems.add(rowItem)
            yCursor += rowItem.height
        }

        val total = rawPages.size
        return rawPages.mapIndexed { idx, p ->
            CombinedPage(
                pageNumber = idx + 1,
                totalPages = total,
                mainItems = p.mainItems,
                trailingItems = p.trailingItems
            )
        }
    }

    private data class MutableCombinedPage<M>(
        val mainItems: List<M>,
        val trailingItems: MutableList<TrailingMeasuredItem>
    )

    fun drawTrailingItems(
        canvas: Canvas,
        items: List<TrailingMeasuredItem>,
        margin: Float,
        pageWidth: Int,
        startY: Float
    ): Float {
        var y = startY
        items.forEach { item ->
            when (item) {
                is TrailingMeasuredItem.AccountSummaryCard -> {
                    drawAccountSummary(canvas, item.data, margin, pageWidth, y)
                    y += item.height + 6f
                }
                is TrailingMeasuredItem.PaymentsSectionTitle -> {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#0B4F6C")
                        textSize = 9.5f
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    }
                    canvas.drawText(item.title, margin, y + 16f, paint)
                    y += item.height
                }
                is TrailingMeasuredItem.PaymentsTableHeader -> {
                    drawPaymentsTableHeader(canvas, margin, pageWidth, y, item.widths, item.showDoctorColumn)
                    y += item.height
                }
                is TrailingMeasuredItem.PaymentRow -> {
                    drawPaymentRow(canvas, margin, pageWidth, y, item)
                    y += item.height
                }
                is TrailingMeasuredItem.EmptyPaymentsRow -> {
                    val linePaint = Paint().apply {
                        color = Color.parseColor("#CBD5E1")
                        strokeWidth = 0.6f
                    }
                    val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#64748B")
                        textSize = 8.4f
                    }
                    canvas.drawText(item.message, margin + 6f, y + 15f, emptyPaint)
                    canvas.drawLine(margin, y + item.height, pageWidth - margin, y + item.height, linePaint)
                    y += item.height
                }
            }
        }
        return y
    }

    private fun drawAccountSummary(
        canvas: Canvas,
        data: AccountSummaryData,
        margin: Float,
        pageWidth: Int,
        y: Float
    ) {
        val contentW = pageWidth - 2f * margin
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B4F6C")
            textSize = 9.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("Account summary", margin, y + 13f, titlePaint)

        val boxY = y + 19f
        val boxH = 48f
        val gap = 5f
        val boxW = (contentW - gap * 4) / 5f
        val bgPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 7.2f
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val pendingLabel = MoneyUtils.pendingLabelFor(data.overallPendingPaise, "Pending", compact = true)
        val pendingVal = MoneyUtils.formatBalanceCell(data.overallPendingPaise, compact = true)
        val pendingColor = if (data.overallPendingPaise > 0L) Color.parseColor("#B45309") else Color.parseColor("#047857")

        val cards = listOf(
            Triple("Opening", MoneyUtils.formatPaise(data.openingBalancePaise), Color.parseColor("#0F172A")),
            Triple("Commission", MoneyUtils.formatPaise(data.allTimeCommissionPaise), Color.parseColor("#0B4F6C")),
            Triple("Paid (Net)", MoneyUtils.formatPaise(data.allTimePaidNetPaise), Color.parseColor("#047857")),
            Triple(
                "Reversals",
                MoneyUtils.formatPaise(data.allTimeReversalsPaise),
                if (data.allTimeReversalsPaise < 0L) Color.parseColor("#B91C1C") else Color.parseColor("#475569")
            ),
            Triple(pendingLabel, pendingVal, pendingColor)
        )

        cards.forEachIndexed { idx, (label, valText, valColor) ->
            val x = margin + idx * (boxW + gap)
            canvas.drawRoundRect(x, boxY, x + boxW, boxY + boxH, 5f, 5f, bgPaint)
            canvas.drawRoundRect(x, boxY, x + boxW, boxY + boxH, 5f, 5f, borderPaint)
            canvas.drawText(label, x + 6f, boxY + 16f, labelPaint)
            valuePaint.color = valColor
            val fitted = TextUtils.ellipsize(valText, TextPaint(valuePaint), boxW - 10f, TextUtils.TruncateAt.END).toString()
            canvas.drawText(fitted, x + 6f, boxY + 35f, valuePaint)
        }
    }

    private fun drawPaymentsTableHeader(
        canvas: Canvas,
        margin: Float,
        pageWidth: Int,
        y: Float,
        widths: FloatArray,
        showDoctorColumn: Boolean
    ) {
        val h = 22f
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
        canvas.drawRect(margin, y, pageWidth - margin, y + h, bgPaint)
        canvas.drawRect(margin, y, pageWidth - margin, y + h, borderPaint)

        val titles = if (showDoctorColumn) {
            listOf("Date", "Method", "Amount", "Doctor", "Reference", "Type")
        } else {
            listOf("Date", "Method", "Amount", "Reference", "Type")
        }
        var x = margin
        titles.forEachIndexed { idx, title ->
            if (idx == 2) {
                textPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(title, x + widths[idx] - 3f, y + 14.5f, textPaint)
            } else {
                textPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(title, x + 3f, y + 14.5f, textPaint)
            }
            x += widths[idx]
        }
    }

    private fun drawPaymentRow(
        canvas: Canvas,
        margin: Float,
        pageWidth: Int,
        y: Float,
        row: TrailingMeasuredItem.PaymentRow
    ) {
        if (row.zebra) {
            val zebraPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
            canvas.drawRect(margin, y, pageWidth - margin, y + row.height, zebraPaint)
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.6f
        }
        canvas.drawLine(margin, y + row.height, pageWidth - margin, y + row.height, linePaint)

        var x = margin
        row.layouts.forEachIndexed { idx, layout ->
            canvas.save()
            canvas.translate(x + 3f, y + 4f)
            layout.draw(canvas)
            canvas.restore()
            x += row.widths[idx]
        }
    }
}
