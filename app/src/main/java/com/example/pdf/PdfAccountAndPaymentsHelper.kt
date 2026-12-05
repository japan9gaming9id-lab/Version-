package com.example.pdf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.example.domain.AccountSummaryData
import com.example.domain.MoneyUtils

object PdfAccountAndPaymentsHelper {

    sealed class TrailingMeasuredItem {
        abstract val height: Float

        data class AccountSummaryCard(
            val data: AccountSummaryData,
            override val height: Float = 72f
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

    fun <M> appendTrailingSections(
        mainPages: List<DoctorStatementPdfGenerator.PaginatedPage<M>>,
        mainHeightOf: (M) -> Float,
        accountSummary: AccountSummaryData,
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
        val yCursor = lastMainStartY + tableHeaderHeight + emptyMsgReserve +
            lastMainPage.mainItems.sumOf { mainHeightOf(it).toDouble() }.toFloat() + 10f

        var activePage = lastMainPage
        fun advancePage() {
            activePage = MutableCombinedPage(emptyList(), mutableListOf())
            rawPages.add(activePage)
        }

        val summaryCard = TrailingMeasuredItem.AccountSummaryCard(accountSummary)
        if (yCursor + summaryCard.height > maxBodyY) {
            advancePage()
        }
        activePage.trailingItems.add(summaryCard)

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
}
