package com.example.dailytraffic.ui

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.dailytraffic.R
import com.example.dailytraffic.time.DayRangeProvider
import java.util.Calendar

class DatePanel(private val context: Context, private val days: DayRangeProvider) {
    fun show(day: Long, start: Long?, end: Long?, select: (Long, Long?, Boolean) -> Unit) {
        val today = days.startOfDay(days.now())
        val labels = arrayOf(
            context.getString(R.string.recent), context.getString(R.string.today),
            context.getString(R.string.yesterday), context.getString(R.string.recent_days, 7),
            context.getString(R.string.recent_days, 15), context.getString(R.string.date_mode_day),
            context.getString(R.string.date_mode_range, DayRangeProvider.MAX_RANGE_DAYS)
        )
        AlertDialog.Builder(context)
            .setTitle(R.string.date_mode_title)
            .setItems(labels) { _, index ->
                when (index) {
                    0 -> select(today, null, true)
                    1 -> select(today, null, false)
                    2 -> select(days.addDays(today, -1), null, false)
                    3, 4 -> select(days.addDays(today, if (index == 3) -6 else -14), today, false)
                    5 -> pick(R.string.date_mode_day, day, null, today) { select(it, null, false) }
                    else -> range(start ?: day, end ?: day) { first, last -> select(first, last, false) }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun range(initialStart: Long, initialEnd: Long, select: (Long, Long) -> Unit) {
        var first = initialStart
        var last: Long? = initialEnd
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val startButton = Button(context)
        val endButton = Button(context)
        val count = TextView(context).apply { gravity = Gravity.CENTER }
        layout.addView(startButton)
        layout.addView(endButton)
        layout.addView(count)
        val dialog = AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.date_mode_range, DayRangeProvider.MAX_RANGE_DAYS))
            .setView(ScrollView(context).apply { addView(layout) })
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.query) { _, _ -> last?.let { select(first, it) } }
            .show()

        fun update() {
            val size = last?.let { days.daysInRange(first, it)?.size }
            startButton.text = context.getString(R.string.range_start, days.formatDay(first))
            endButton.text = context.getString(R.string.range_end, last?.let(days::formatDay) ?: "—")
            count.text = if (size == null) context.getString(R.string.range_missing)
                else context.getString(R.string.range_count, size, DayRangeProvider.MAX_RANGE_DAYS)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = size != null
        }
        startButton.setOnClickListener {
            pick(R.string.range_start_title, first, null, days.now()) {
                first = it
                last = last?.takeIf { value -> value in first..days.latestEnd(first) }
                update()
            }
        }
        endButton.setOnClickListener {
            pick(R.string.range_end_title, last ?: first, first, days.latestEnd(first)) {
                last = it
                update()
            }
        }
        update()
    }

    private fun pick(title: Int, initial: Long, min: Long?, max: Long, applyDate: (Long) -> Unit) {
        val date = days.calendarFor(initial)
        DatePickerDialog(context, { _, y, m, d ->
            applyDate(days.startOfDay(days.millisForDate(y, m, d)))
        }, date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH)).apply {
            setTitle(title)
            if (min != null) datePicker.minDate = min
            datePicker.maxDate = max
            show()
            getButton(AlertDialog.BUTTON_POSITIVE).setText(title)
        }
    }
}
