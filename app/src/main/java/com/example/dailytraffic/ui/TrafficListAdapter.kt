package com.example.dailytraffic.ui

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.TextView
import com.example.dailytraffic.R
import com.example.dailytraffic.databinding.ItemAppTrafficBinding
import com.example.dailytraffic.domain.NetworkFilter
import com.example.dailytraffic.domain.RangeDayUsage
import com.example.dailytraffic.domain.TrafficAggregator
import com.example.dailytraffic.domain.WeeklyUsage
import com.example.dailytraffic.util.TrafficFormatter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TrafficListAdapter(
    private val onOpenPackage: (String) -> Unit,
    private val onBlockedIconClick: () -> Unit,
    private val onHistory: (Int, String) -> Unit,
    private val onItemClick: (TrafficListItem) -> Unit
) : BaseAdapter() {
    private var state: TrafficListState? = null
    private var items: List<TrafficListItem> = emptyList()
    private val dayFormat = SimpleDateFormat("MM-dd", Locale.getDefault())

    fun submit(newState: TrafficListState) {
        state = newState
        items = buildItems(newState)
        notifyDataSetChanged()
    }

    fun clear() {
        state = null
        items = emptyList()
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): TrafficListItem = items[position]

    override fun getItemId(position: Int): Long = when (val item = items[position]) {
        is TrafficListItem.AppRow -> item.row.uid.toLong()
        is TrafficListItem.SharedGroupRow -> item.group.uid.toLong()
        is TrafficListItem.OtherRow -> Long.MIN_VALUE
        is TrafficListItem.RangeDaysRow -> Long.MIN_VALUE + 1
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val holder: ViewHolder
        val view: View
        if (convertView == null) {
            val binding = ItemAppTrafficBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            holder = ViewHolder(binding)
            view = binding.root
            view.tag = holder
        } else {
            view = convertView
            holder = view.tag as ViewHolder
        }

        bind(holder.binding, items[position])
        return view
    }

    private fun bind(binding: ItemAppTrafficBinding, item: TrafficListItem) {
        val current = state ?: return
        val context = binding.root.context
        binding.details.removeAllViews()
        binding.details.visibility = View.GONE
        binding.root.isClickable = true
        binding.root.isFocusable = false
        binding.root.setOnClickListener { onItemClick(item) }
        binding.icon.visibility = View.VISIBLE
        binding.icon.setImageDrawable(context.getDrawable(android.R.drawable.sym_def_app_icon))
        binding.icon.contentDescription = context.getString(R.string.app_icon_description)
        binding.icon.isClickable = true
        binding.icon.isFocusable = true
        binding.icon.setOnClickListener { onBlockedIconClick() }
        binding.subtitle.visibility = View.GONE
        binding.expandIndicator.visibility = View.GONE

        when (item) {
            is TrafficListItem.AppRow -> {
                val row = item.row
                binding.icon.setImageDrawable(
                    row.icon ?: context.getDrawable(android.R.drawable.sym_def_app_icon)
                )
                binding.label.text = row.label
                val bytes = row.bytesFor(current.filter)
                binding.bytes.text = TrafficFormatter.format(bytes.total)
                binding.subtitle.visibility = View.VISIBLE
                binding.subtitle.text = context.getString(R.string.directions,
                    TrafficFormatter.format(bytes.rx), TrafficFormatter.format(bytes.tx))
                binding.icon.setOnClickListener {
                    row.openPackage?.let(onOpenPackage) ?: onBlockedIconClick()
                }
                if (current.range != null || (current.showTrends && row.canShowTrend)) {
                    val expanded = current.expandedUid == row.uid
                    binding.expandIndicator.visibility = View.VISIBLE
                    binding.expandIndicator.text = expandSymbol(expanded)
                    if (expanded) showExpandedDetails(binding, current, row.uid, null)
                }
            }

            is TrafficListItem.OtherRow -> {
                binding.label.text = context.getString(R.string.other_title)
                binding.subtitle.visibility = View.VISIBLE
                binding.subtitle.text = context.getString(
                    R.string.other_subtitle,
                    item.groupCount,
                    item.packageCount
                )
                binding.bytes.text = TrafficFormatter.format(item.totalBytes)
                binding.expandIndicator.visibility = View.VISIBLE
                binding.expandIndicator.text = expandSymbol(current.otherExpanded)
            }

            is TrafficListItem.SharedGroupRow -> {
                val group = item.group
                val packageCount = group.packageNames.size
                binding.label.text = context.getString(R.string.shared_uid_title, packageCount)
                binding.subtitle.visibility = View.VISIBLE
                binding.subtitle.text = context.getString(
                    R.string.shared_uid_package_preview,
                    group.packageNames.take(2).joinToString(", "),
                    if (packageCount > 2) "…" else ""
                )
                binding.bytes.text = TrafficFormatter.format(
                    group.bytesFor(current.filter).total
                )
                val expanded = current.expandedUid == group.uid
                if (packageCount > 1 || current.showTrends) {
                    binding.expandIndicator.visibility = View.VISIBLE
                    binding.expandIndicator.text = expandSymbol(expanded)
                }
                if (expanded) {
                    val bytes = group.bytesFor(current.filter)
                    binding.details.addView(textView(context, context.getString(R.string.directions,
                        TrafficFormatter.format(bytes.rx), TrafficFormatter.format(bytes.tx)),
                        13f, R.color.secondary_text))
                    showExpandedDetails(binding, current, group.uid, group.packageNames)
                }
            }

            is TrafficListItem.RangeDaysRow -> {
                binding.icon.visibility = View.INVISIBLE
                binding.label.text = context.getString(R.string.range_daily_title)
                binding.subtitle.visibility = View.VISIBLE
                binding.subtitle.text = if (item.complete) {
                    context.getString(R.string.range_complete_summary, item.days.size)
                } else {
                    context.getString(R.string.range_partial_summary)
                }
                binding.bytes.text = ""
                showRangeDays(binding, current.filter, item.days)
            }
        }
    }

    private fun showExpandedDetails(
        binding: ItemAppTrafficBinding,
        state: TrafficListState,
        uid: Int,
        sharedPackageNames: List<String>?
    ) {
        if (!sharedPackageNames.isNullOrEmpty()) {
            showPackageLinks(binding.details, binding.root.context, sharedPackageNames)
        }
        binding.details.visibility = View.VISIBLE
        val context = binding.root.context
        if (state.range != null) {
            addUsageRows(binding.details, context, state.range.days.map {
                it.dayStartMillis to it.uidBytes(uid, state.filter)?.total
            })
        } else if (state.showTrends) {
            val name = binding.label.text.toString()
            binding.details.addView(android.widget.Button(context).apply {
                setText(R.string.history_app)
                setOnClickListener { onHistory(uid, name) }
            })
            showTrendPanel(binding, state, uid)
        }
    }

    private fun showTrendPanel(
        binding: ItemAppTrafficBinding,
        state: TrafficListState,
        uid: Int
    ) {
        binding.details.visibility = View.VISIBLE
        val context = binding.root.context

        binding.details.addView(
            textView(
                context,
                context.getString(R.string.recent_seven_days),
                13f,
                R.color.secondary_text
            ).apply {
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, 0, 0, dp(context, 6))
            }
        )

        when (val trend = state.trend) {
            TrendState.None -> addMessage(binding.details, context.getString(R.string.weekly_empty))
            TrendState.Loading -> addMessage(binding.details, context.getString(R.string.weekly_loading))
            is TrendState.Failure -> addMessage(binding.details, trend.message)
            is TrendState.Success -> {
                if (trend.usage.uid == uid) {
                    addWeeklyRows(binding.details, context, trend.usage)
                } else {
                    addMessage(binding.details, context.getString(R.string.weekly_empty))
                }
            }
        }
    }

    private fun showPackageLinks(container: LinearLayout, context: Context, packageNames: List<String>) {
        container.visibility = View.VISIBLE
        container.addView(
            textView(
                context,
                context.getString(R.string.shared_packages),
                13f,
                R.color.secondary_text
            ).apply {
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, 0, 0, dp(context, 4))
            }
        )
        for (packageName in packageNames) {
            container.addView(
                textView(
                    context,
                    "• $packageName",
                    13f,
                    R.color.accent
                ).apply {
                    minHeight = dp(context, 36)
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { onOpenPackage(packageName) }
                }
            )
        }
    }

    private fun addWeeklyRows(container: LinearLayout, context: Context, usage: WeeklyUsage) {
        addUsageRows(
            container,
            context,
            usage.points.map { it.dayStartMillis to it.bytes?.total }
        )
    }

    private fun showRangeDays(
        binding: ItemAppTrafficBinding,
        filter: NetworkFilter,
        days: List<RangeDayUsage>
    ) {
        binding.details.visibility = View.VISIBLE
        val context = binding.root.context
        addUsageRows(
            binding.details,
            context,
            days.map { it.dayStartMillis to it.bytesFor(filter)?.total }
        )
    }

    private fun addUsageRows(
        container: LinearLayout,
        context: Context,
        points: List<Pair<Long, Long?>>
    ) {
        val maxBytes = points.mapNotNull { it.second }.maxOrNull() ?: 0L
        for ((dayStartMillis, totalBytes) in points) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            row.addView(
                TextView(context).apply {
                    text = dayFormat.format(Date(dayStartMillis))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(context.getColor(R.color.secondary_text))
                    layoutParams = LinearLayout.LayoutParams(
                        dp(context, 50),
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
            )

            val fraction = if (totalBytes == null || maxBytes <= 0L) {
                0f
            } else {
                totalBytes.toDouble().div(maxBytes.toDouble()).toFloat()
            }
            row.addView(
                UsageBarView(context).apply {
                    this.fraction = fraction
                    layoutParams = LinearLayout.LayoutParams(0, dp(context, 6), 1f).apply {
                        marginStart = dp(context, 8)
                        marginEnd = dp(context, 8)
                    }
                }
            )

            row.addView(
                TextView(context).apply {
                    text = totalBytes?.let(TrafficFormatter::format)
                        ?: context.getString(R.string.unavailable_value)
                    gravity = Gravity.END
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(context.getColor(R.color.secondary_text))
                    layoutParams = LinearLayout.LayoutParams(
                        dp(context, 72),
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
            )

            container.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(context, 4)
                }
            )
        }
    }

    private fun addMessage(container: LinearLayout, message: String) {
        val context = container.context
        container.addView(
            textView(context, message, 13f, R.color.secondary_text)
        )
    }

    private fun textView(
        context: Context,
        textValue: String,
        textSizeSp: Float,
        colorRes: Int
    ) = TextView(context).apply {
        text = textValue
        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
        setTextColor(context.getColor(colorRes))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun buildItems(state: TrafficListState): List<TrafficListItem> {
        val apps = TrafficAggregator.sortRows(state.content.appRows, state.filter)
        val groups = TrafficAggregator.sortSharedGroups(state.content.sharedGroups, state.filter)
        val result = ArrayList<TrafficListItem>(apps.size + groups.size + 2)
        state.range?.let {
            result += TrafficListItem.RangeDaysRow(it.days, it.complete)
        }
        apps.mapTo(result) { TrafficListItem.AppRow(it) }

        if (groups.isNotEmpty()) {
            result += TrafficListItem.OtherRow(
                totalBytes = groups.sumOf { it.bytesFor(state.filter).total },
                groupCount = groups.size,
                packageCount = groups.sumOf { it.packageNames.size }
            )
            if (state.otherExpanded) {
                groups.mapTo(result) { TrafficListItem.SharedGroupRow(it) }
            }
        }
        return result
    }

    private fun expandSymbol(expanded: Boolean): String =
        if (expanded) "▾" else "▸"

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private class ViewHolder(val binding: ItemAppTrafficBinding)
}
