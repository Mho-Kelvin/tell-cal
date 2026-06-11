package com.tellcal.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.tellcal.app.data.Event
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Month grid that renders events as horizontal bars inside the day cells.
 * Multi-day events span all the days they cover; an event crossing a week
 * boundary gets one bar segment per week row. When a day has more events
 * than fit, the last slot shows "+N".
 */
class MonthView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onDateSelected: ((LocalDate) -> Unit)? = null

    private var month: YearMonth = YearMonth.now()
    private var selectedDate: LocalDate = LocalDate.now()
    private var weekStarts: List<LocalDate> = emptyList()
    private var weekBars: List<List<Bar>> = emptyList()

    private val firstDayOfWeek: DayOfWeek =
        WeekFields.of(Locale.getDefault()).firstDayOfWeek

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    private val headerHeight = dp(26f)
    private val cellHeight = dp(62f)
    private val dayNumberArea = dp(22f)
    private val laneHeight = dp(15f)
    private val barHeight = dp(13f)
    private val barRadius = dp(3f)
    private val barInset = dp(1.5f)
    private val barTextPad = dp(4f)
    private val laneCapacity =
        ((cellHeight - dayNumberArea - dp(2f)) / laneHeight).toInt().coerceAtLeast(1)

    private fun color(res: Int) = ContextCompat.getColor(context, res)

    private val dayTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.month_day_text)
        textSize = sp(12f)
        textAlign = Paint.Align.CENTER
    }
    private val dimDayTextPaint = TextPaint(dayTextPaint).apply {
        color = color(R.color.month_day_dim)
    }
    private val todayTextPaint = TextPaint(dayTextPaint).apply {
        color = color(R.color.month_today_text)
    }
    private val weekdayPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.month_weekday_text)
        textSize = sp(11f)
        textAlign = Paint.Align.CENTER
    }
    private val morePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.month_more_text)
        textSize = sp(10f)
        textAlign = Paint.Align.CENTER
    }
    private val gridPaint = Paint().apply {
        color = color(R.color.month_grid_line)
        strokeWidth = 1f
    }
    private val todayCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.month_today_bg)
    }
    private val selectedPaint = Paint().apply {
        color = color(R.color.month_selected_bg)
    }
    private val multiBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.bar_multi_bg)
    }
    private val multiBarTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.bar_multi_text)
        textSize = sp(10f)
    }
    private val singleBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.bar_single_bg)
    }
    private val singleBarTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.bar_single_text)
        textSize = sp(10f)
    }

    private val barRect = RectF()

    private class Bar(
        val event: Event,
        val startCol: Int,
        val endCol: Int,
        val multiDay: Boolean
    ) {
        var lane = 0
    }

    fun setData(month: YearMonth, selectedDate: LocalDate, events: List<Event>) {
        this.month = month
        this.selectedDate = selectedDate

        val gridStart = month.atDay(1)
            .with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        val gridEnd = month.atEndOfMonth()
            .with(TemporalAdjusters.nextOrSame(firstDayOfWeek.plus(6)))

        val starts = mutableListOf<LocalDate>()
        var w = gridStart
        while (!w.isAfter(gridEnd)) {
            starts.add(w)
            w = w.plusWeeks(1)
        }
        weekStarts = starts

        weekBars = starts.map { weekStart -> buildBars(weekStart, events) }

        requestLayout()
        invalidate()
    }

    private fun buildBars(weekStart: LocalDate, events: List<Event>): List<Bar> {
        val weekEnd = weekStart.plusDays(6)
        val bars = events.mapNotNull { event ->
            val startDate = event.start.toLocalDate()
            val endDate = lastDayOf(event)
            if (endDate.isBefore(weekStart) || startDate.isAfter(weekEnd)) return@mapNotNull null
            val from = if (startDate.isBefore(weekStart)) weekStart else startDate
            val to = if (endDate.isAfter(weekEnd)) weekEnd else endDate
            Bar(
                event,
                startCol = ChronoUnit.DAYS.between(weekStart, from).toInt(),
                endCol = ChronoUnit.DAYS.between(weekStart, to).toInt(),
                multiDay = endDate.isAfter(startDate)
            )
        }.sortedWith(
            compareBy({ it.startCol }, { it.startCol - it.endCol }, { it.event.start })
        )

        // Greedy lane assignment: each bar takes the first lane whose
        // columns are all free.
        val occupancy = mutableListOf<BooleanArray>()
        for (bar in bars) {
            var lane = 0
            while (true) {
                if (lane == occupancy.size) occupancy.add(BooleanArray(7))
                val occ = occupancy[lane]
                if ((bar.startCol..bar.endCol).none { occ[it] }) {
                    for (c in bar.startCol..bar.endCol) occ[c] = true
                    bar.lane = lane
                    break
                }
                lane++
            }
        }
        return bars
    }

    /** Last calendar day an event covers; an end at midnight belongs to the previous day. */
    private fun lastDayOf(event: Event): LocalDate {
        val startDate = event.start.toLocalDate()
        var endDate = event.end.toLocalDate()
        if (endDate.isAfter(startDate) && event.end.toLocalTime() == LocalTime.MIDNIGHT) {
            endDate = endDate.minusDays(1)
        }
        return if (endDate.isBefore(startDate)) startDate else endDate
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val desired = (headerHeight + cellHeight * max(1, weekStarts.size)).toInt()
        setMeasuredDimension(width, resolveSize(desired, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        if (weekStarts.isEmpty()) return
        val cellWidth = width / 7f
        val today = LocalDate.now()

        // Weekday header.
        val headerBaseline = headerHeight / 2f - (weekdayPaint.ascent() + weekdayPaint.descent()) / 2f
        for (col in 0..6) {
            val day = firstDayOfWeek.plus(col.toLong())
            canvas.drawText(
                day.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                cellWidth * col + cellWidth / 2f,
                headerBaseline,
                weekdayPaint
            )
        }

        // Cell backgrounds and day numbers.
        weekStarts.forEachIndexed { row, weekStart ->
            val top = headerHeight + row * cellHeight
            for (col in 0..6) {
                val date = weekStart.plusDays(col.toLong())
                val left = col * cellWidth
                if (date == selectedDate) {
                    canvas.drawRect(left, top, left + cellWidth, top + cellHeight, selectedPaint)
                }
                val cx = left + cellWidth / 2f
                val numCenterY = top + dayNumberArea / 2f
                val paint = when {
                    date == today -> {
                        canvas.drawCircle(cx, numCenterY, dp(9f), todayCirclePaint)
                        todayTextPaint
                    }
                    YearMonth.from(date) == month -> dayTextPaint
                    else -> dimDayTextPaint
                }
                canvas.drawText(
                    date.dayOfMonth.toString(),
                    cx,
                    numCenterY - (paint.ascent() + paint.descent()) / 2f,
                    paint
                )
            }
        }

        // Grid lines.
        for (row in 0..weekStarts.size) {
            val y = headerHeight + row * cellHeight
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
        }
        for (col in 1..6) {
            val x = col * cellWidth
            canvas.drawLine(x, headerHeight, x, headerHeight + weekStarts.size * cellHeight, gridPaint)
        }

        // Event bars.
        weekBars.forEachIndexed { row, bars ->
            val total = IntArray(7)
            for (bar in bars) {
                for (c in bar.startCol..bar.endCol) total[c]++
            }
            val lastLane = laneCapacity - 1

            for (bar in bars) {
                if (bar.lane > lastLane) continue
                if (bar.lane < lastLane) {
                    drawBarRun(canvas, row, bar, bar.startCol, bar.endCol, cellWidth)
                } else {
                    // The last visible slot doubles as the "+N" slot, so the
                    // bar is only drawn through columns without overflow.
                    var c = bar.startCol
                    while (c <= bar.endCol) {
                        if (total[c] > laneCapacity) {
                            c++
                            continue
                        }
                        var runEnd = c
                        while (runEnd + 1 <= bar.endCol && total[runEnd + 1] <= laneCapacity) runEnd++
                        drawBarRun(canvas, row, bar, c, runEnd, cellWidth)
                        c = runEnd + 1
                    }
                }
            }

            for (col in 0..6) {
                if (total[col] > laneCapacity) {
                    val hidden = total[col] - lastLane
                    val laneTop = headerHeight + row * cellHeight + dayNumberArea + lastLane * laneHeight
                    canvas.drawText(
                        "+$hidden",
                        col * cellWidth + cellWidth / 2f,
                        laneTop + barHeight / 2f - (morePaint.ascent() + morePaint.descent()) / 2f,
                        morePaint
                    )
                }
            }
        }
    }

    private fun drawBarRun(
        canvas: Canvas,
        row: Int,
        bar: Bar,
        fromCol: Int,
        toCol: Int,
        cellWidth: Float
    ) {
        val top = headerHeight + row * cellHeight + dayNumberArea + bar.lane * laneHeight
        barRect.set(
            fromCol * cellWidth + barInset,
            top,
            (toCol + 1) * cellWidth - barInset,
            top + barHeight
        )
        val fillPaint = if (bar.multiDay) multiBarPaint else singleBarPaint
        val textPaint = if (bar.multiDay) multiBarTextPaint else singleBarTextPaint
        canvas.drawRoundRect(barRect, barRadius, barRadius, fillPaint)

        val available = barRect.width() - 2 * barTextPad
        if (available <= 0) return
        val label = TextUtils.ellipsize(bar.event.title, textPaint, available, TextUtils.TruncateAt.END)
        if (label.isEmpty()) return
        canvas.drawText(
            label,
            0,
            label.length,
            barRect.left + barTextPad,
            barRect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f,
            textPaint
        )
    }

    // ---------------------------------------------------------------- touch

    private var touchDownDate: LocalDate? = null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownDate = dateAt(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val date = dateAt(event.x, event.y)
                if (date != null && date == touchDownDate) {
                    onDateSelected?.invoke(date)
                }
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun dateAt(x: Float, y: Float): LocalDate? {
        if (y < headerHeight || weekStarts.isEmpty()) return null
        val row = ((y - headerHeight) / cellHeight).toInt()
        if (row !in weekStarts.indices) return null
        val col = min(6, max(0, (x / (width / 7f)).toInt()))
        return weekStarts[row].plusDays(col.toLong())
    }
}
