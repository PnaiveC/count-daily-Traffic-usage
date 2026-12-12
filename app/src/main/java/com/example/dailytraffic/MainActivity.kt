package com.example.dailytraffic

import android.app.Activity
import android.app.AlertDialog
import com.example.dailytraffic.ui.DatePanel
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Toast
import com.example.dailytraffic.data.AndroidNetworkStatsDataSource
import com.example.dailytraffic.data.DailyTrafficRepository
import com.example.dailytraffic.data.PackageResolver
import com.example.dailytraffic.databinding.ActivityMainBinding
import com.example.dailytraffic.domain.DailyTraffic
import com.example.dailytraffic.domain.DailyUsagePoint
import com.example.dailytraffic.domain.ErrorKind
import com.example.dailytraffic.domain.LoadState
import com.example.dailytraffic.domain.NetworkFilter
import com.example.dailytraffic.domain.RangeTraffic
import com.example.dailytraffic.domain.TrafficBytes
import com.example.dailytraffic.domain.TrafficContent
import com.example.dailytraffic.domain.WeeklyUsage
import com.example.dailytraffic.permissions.UsageAccessChecker
import com.example.dailytraffic.time.DayRangeProvider
import com.example.dailytraffic.time.SelectionCodec
import com.example.dailytraffic.time.SelectionState
import com.example.dailytraffic.ui.TrafficListAdapter
import com.example.dailytraffic.ui.TrafficListItem
import com.example.dailytraffic.ui.TrafficListState
import com.example.dailytraffic.ui.TrendState
import com.example.dailytraffic.util.TrafficFormatter
import com.example.dailytraffic.time.DayRange
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

class MainActivity : Activity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var accessChecker: UsageAccessChecker
    private lateinit var repository: DailyTrafficRepository
    private lateinit var adapter: TrafficListAdapter
    private lateinit var executor: ExecutorService

    private val mainHandler = Handler(Looper.getMainLooper())
    private val dayRangeProvider = DayRangeProvider()
    private val trendCache = HashMap<TrendKey, WeeklyUsage>()

    private var selectedDayStart = 0L
    private var recentMode = false
    private var followToday = true
    private var rangeStartDayStart: Long? = null
    private var rangeEndDayStart: Long? = null
    private var networkFilter = NetworkFilter.ALL
    private var currentTraffic: DailyTraffic? = null
    private var currentRange: RangeTraffic? = null
    private var otherExpanded = false
    private var expandedUid: Int? = null
    private var trendState: TrendState = TrendState.None
    private var requestId = 0
    private var trendRequestId = 0
    private var isLoading = false
    private var destroyed = false
    private var historyDialog: AlertDialog? = null
    private var loadTask: Future<*>? = null
    private var trendTask: Future<*>? = null

    private val isRangeMode: Boolean
        get() = rangeStartDayStart != null && rangeEndDayStart != null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.root)

        accessChecker = UsageAccessChecker(this)
        repository = DailyTrafficRepository(
            AndroidNetworkStatsDataSource(this),
            PackageResolver(this),
            dayRangeProvider
        )
        adapter = TrafficListAdapter(
            onOpenPackage = ::openApplicationDetails,
            onBlockedIconClick = ::showBlockedIconMessage,
            onHistory = ::showHistory,
            onItemClick = ::handleListItemClick
        )
        executor = Executors.newSingleThreadExecutor()

        restoreState(savedInstanceState)
        binding.appList.adapter = adapter
        installListeners()
        updateDateUi()
        updateFilterUi()
        showLoading()
    }

    override fun onResume() {
        super.onResume()
        val previousDay = selectedDayStart
        if (followToday) {
            selectedDayStart = dayRangeProvider.startOfDay(dayRangeProvider.now())
        }
        if (selectedDayStart != previousDay) resetExpansion(true)
        updateDateUi()

        if (!accessChecker.hasUsageAccess()) {
            invalidateLoad()
            showPermission(getString(R.string.permission_explanation))
        } else if (!isLoading) {
            loadCurrent(preserveExpansion = true)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("recentMode", recentMode)
        outState.putString(
            KEY_SELECTION,
            SelectionCodec.encode(
                SelectionState(
                    selectedDayStartMillis = selectedDayStart,
                    followToday = followToday,
                    rangeStartDayStartMillis = rangeStartDayStart,
                    rangeEndDayStartMillis = rangeEndDayStart
                )
            )
        )
        outState.putString(KEY_NETWORK_FILTER, networkFilter.name)
        outState.putBoolean(KEY_OTHER_EXPANDED, otherExpanded)
        expandedUid?.let { outState.putInt(KEY_EXPANDED_UID, it) }
        outState.putParcelableArrayList(KEY_TREND_CACHE, savedTrendCache())
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        destroyed = true
        invalidateLoad()
        clearExpandedTrend()
        executor.shutdownNow()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun installListeners() {
        binding.previousDay.setOnClickListener {
            selectedDayStart = dayRangeProvider.addDays(selectedDayStart, -1)
            followToday = false
            updateDateUi()
            loadCurrent(preserveExpansion = false)
        }
        binding.nextDay.setOnClickListener {
            val today = dayRangeProvider.startOfDay(dayRangeProvider.now())
            if (selectedDayStart >= today) return@setOnClickListener
            selectedDayStart = dayRangeProvider.addDays(selectedDayStart, 1)
            followToday = selectedDayStart == today
            updateDateUi()
            loadCurrent(preserveExpansion = false)
        }
        binding.history.setOnClickListener { showHistory(null, getString(R.string.history_all)) }
        binding.date.setOnClickListener { showDateModeDialog() }
        binding.refresh.setOnClickListener {
            if (!isLoading) loadCurrent(preserveExpansion = false)
        }
        binding.permissionAction.setOnClickListener { openUsageAccessSettings() }
        binding.filterIcon.setOnClickListener { showNetworkFilterDialog() }
        binding.helpIcon.setOnClickListener { showHelpDialog() }
    }

    private fun handleListItemClick(item: TrafficListItem) {
        when (item) {
            is TrafficListItem.AppRow -> {
                if (isRangeMode) {
                    expandedUid = if (expandedUid == item.row.uid) null else item.row.uid
                    renderList()
                } else if (!recentMode && item.row.canShowTrend) toggleTrend(item.row.uid)
            }

            is TrafficListItem.SharedGroupRow -> {
                if (recentMode || isRangeMode) {
                    expandedUid = if (expandedUid == item.group.uid) null else item.group.uid
                    renderList()
                } else {
                    toggleTrend(item.group.uid)
                }
            }

            is TrafficListItem.OtherRow -> {
                otherExpanded = !otherExpanded
                if (!otherExpanded) clearExpandedTrend()
                renderList()
            }

            is TrafficListItem.RangeDaysRow -> Unit
        }
    }

    private fun toggleTrend(uid: Int) {
        if (expandedUid == uid) {
            clearExpandedTrend()
            renderList()
            return
        }

        expandedUid = uid
        val key = currentTrendKey(uid)
        val cached = trendCache[key]
        if (cached != null) {
            trendState = TrendState.Success(cached)
            renderList()
            return
        }

        trendState = TrendState.Loading
        renderList()
        loadTrend(uid, key)
    }

    private fun ensureExpandedTrend() {
        val uid = expandedUid
        if (recentMode || isRangeMode || uid == null) {
            trendState = TrendState.None
            return
        }
        val key = currentTrendKey(uid)
        val cached = trendCache[key]
        if (cached != null) {
            trendState = TrendState.Success(cached)
        } else {
            trendState = TrendState.Loading
            loadTrend(uid, key)
        }
    }

    private fun currentTrendKey(uid: Int) = TrendKey(uid, selectedDayStart, networkFilter)

    private fun loadTrend(uid: Int, key: TrendKey) {
        val currentRequest = ++trendRequestId
        trendTask?.cancel(true)
        trendTask = executor.submit {
            val result = repository.loadWeekly(uid, key.endDayStart, key.filter)
            mainHandler.post {
                if (destroyed || currentRequest != trendRequestId || expandedUid != uid) {
                    return@post
                }
                trendTask = null
                when (result) {
                    LoadState.Loading -> trendState = TrendState.Loading
                    LoadState.PermissionDenied -> {
                        expandedUid = null
                        trendState = TrendState.None
                        showPermission(getString(R.string.weekly_permission))
                        return@post
                    }

                    is LoadState.Failure -> {
                        trendState = TrendState.Failure(getString(R.string.weekly_failed))
                    }

                    is LoadState.Success -> {
                        trendCache[key] = result.value
                        trendState = TrendState.Success(result.value)
                    }
                }
                renderList()
            }
        }
    }

    private fun clearExpandedTrend() {
        expandedUid = null
        trendState = TrendState.None
        trendRequestId++
        trendTask?.cancel(true)
        trendTask = null
    }

    private fun resetExpansion(clearCache: Boolean) {
        otherExpanded = false
        clearExpandedTrend()
        if (clearCache) trendCache.clear()
    }

    private fun showDateModeDialog() {
        DatePanel(this, dayRangeProvider).show(
            selectedDayStart, rangeStartDayStart, rangeEndDayStart
        ) { start, end, recent ->
            recentMode = recent
            selectedDayStart = end ?: start
            followToday = end == null && dayRangeProvider.isToday(start)
            rangeStartDayStart = if (end == null) null else start
            rangeEndDayStart = end
            updateDateUi()
            loadCurrent(preserveExpansion = false)
        }
    }

    private fun showNetworkFilterDialog() {
        val labels = arrayOf(
            getString(R.string.filter_all),
            getString(R.string.filter_mobile),
            getString(R.string.filter_wifi)
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.filter_title)
            .setSingleChoiceItems(labels, networkFilter.ordinal) { dialog, which ->
                dialog.dismiss()
                val chosen = NetworkFilter.entries[which]
                if (chosen != networkFilter) {
                    networkFilter = chosen
                    resetExpansion(true)
                    updateFilterUi()
                    renderList()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showHistory(uid: Int?, name: String) {
        val day = currentTraffic ?: return
        val range = DayRange(day.dayStartMillis, day.dayEndMillis)
        val filter = networkFilter
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.history_title, name, dayRangeProvider.formatDay(day.dayStartMillis)))
            .setMessage(R.string.loading)
            .setPositiveButton(R.string.ok, null)
            .show()
        historyDialog = dialog
        val job = executor.submit {
            val sections = repository.history(range, uid, filter)
            val message = buildString {
                append(getString(R.string.history_scope))
                for ((network, periods) in sections) {
                    append("\n\n")
                    append(getString(if (network == NetworkFilter.MOBILE) R.string.filter_mobile else R.string.filter_wifi))
                    append('\n')
                    when {
                        periods == null -> append(getString(R.string.history_failed))
                        periods.isEmpty() -> append(getString(R.string.history_missing))
                        else -> for (period in periods) {
                            append(dayRangeProvider.formatWindow(DayRange(period.start, period.end)))
                            append("    ").append(TrafficFormatter.format(period.bytes.total)).append('\n')
                        }
                    }
                }
            }
            mainHandler.post {
                if (!destroyed && historyDialog === dialog && dialog.isShowing) dialog.setMessage(message)
            }
        }
        dialog.setOnDismissListener {
            job.cancel(true)
            if (historyDialog === dialog) historyDialog = null
        }
    }

    private fun showHelpDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.help_title)
            .setMessage(R.string.help_message)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun updateDateUi() {
        if (recentMode) {
            binding.date.setText(R.string.recent)
            binding.previousDay.visibility = View.GONE
            binding.nextDay.visibility = View.GONE
            return
        }
        if (rangeStartDayStart != null && rangeEndDayStart != null) {
            binding.date.text = dayRangeProvider.formatRange(
                rangeStartDayStart!!,
                rangeEndDayStart!!
            )
            binding.previousDay.visibility = View.GONE
            binding.nextDay.visibility = View.GONE
            return
        }

        binding.date.text = dayRangeProvider.formatDay(selectedDayStart)
        binding.previousDay.visibility = View.VISIBLE
        binding.nextDay.visibility = View.VISIBLE
        val isToday = dayRangeProvider.isToday(selectedDayStart)
        binding.nextDay.isEnabled = !isToday
        binding.nextDay.alpha = if (isToday) 0.35f else 1f
    }

    private fun updateFilterUi() {
        val label = when (networkFilter) {
            NetworkFilter.ALL -> getString(R.string.filter_all)
            NetworkFilter.MOBILE -> getString(R.string.filter_mobile)
            NetworkFilter.WIFI -> getString(R.string.filter_wifi)
        }
        binding.deviceTotalLabel.text = getString(
            if (isRangeMode) R.string.range_device_total_filtered
            else R.string.device_total_filtered,
            label
        )
        val tint = if (networkFilter == NetworkFilter.ALL) {
            getColor(R.color.secondary_text)
        } else {
            getColor(R.color.accent)
        }
        binding.filterIcon.imageTintList = ColorStateList.valueOf(tint)
        updateTotal()
    }

    private fun updateTotal() {
        binding.history.visibility = if (!recentMode && currentTraffic != null) View.VISIBLE else View.GONE
        val bytes = currentTraffic?.deviceBytes(networkFilter) ?: currentRange?.deviceBytes(networkFilter)
        binding.directions.text = bytes?.let {
            getString(R.string.directions, TrafficFormatter.format(it.rx), TrafficFormatter.format(it.tx))
        }
        binding.directions.visibility = if (bytes == null) View.GONE else View.VISIBLE
        binding.total.text = bytes?.total?.let(TrafficFormatter::format)
            ?: getString(R.string.value_placeholder)
    }

    private fun loadCurrent(preserveExpansion: Boolean) {
        historyDialog?.dismiss()
        if (destroyed) return
        if (!accessChecker.hasUsageAccess()) {
            invalidateLoad()
            showPermission(getString(R.string.permission_explanation))
            return
        }

        if (!preserveExpansion) resetExpansion(true)
        currentTraffic = null
        currentRange = null
        val currentRequest = ++requestId
        loadTask?.cancel(true)
        isLoading = true
        showLoading()

        if (isRangeMode) {
            val start = requireNotNull(rangeStartDayStart)
            val end = requireNotNull(rangeEndDayStart)
            loadTask = executor.submit {
                val result = repository.loadRange(start, end) { loadedDays, totalDays ->
                    mainHandler.post {
                        if (!destroyed && currentRequest == requestId) {
                            binding.stateText.text = getString(
                                R.string.range_progress,
                                loadedDays,
                                totalDays
                            )
                        }
                    }
                }
                mainHandler.post {
                    if (destroyed || currentRequest != requestId) return@post
                    loadTask = null
                    isLoading = false
                    when (result) {
                        LoadState.Loading -> showLoading()
                        LoadState.PermissionDenied -> {
                            showPermission(getString(R.string.permission_lost))
                        }

                        is LoadState.Failure -> showFailure(result.kind)
                        is LoadState.Success -> showRange(result.value)
                    }
                }
            }
            return
        }

        val range = if (recentMode) dayRangeProvider.recentWindow() else dayRangeProvider.rangeFor(selectedDayStart)
        if (range == null) {
            invalidateLoad()
            showFailure(ErrorKind.INVALID_RANGE)
            return
        }
        loadTask = executor.submit {
            val result = repository.load(range)
            mainHandler.post {
                if (destroyed || currentRequest != requestId) return@post
                loadTask = null
                isLoading = false
                render(result)
            }
        }
    }

    private fun render(state: LoadState<DailyTraffic>) {
        when (state) {
            LoadState.Loading -> showLoading()
            LoadState.PermissionDenied -> showPermission(getString(R.string.permission_lost))
            is LoadState.Failure -> showFailure(state.kind)
            is LoadState.Success -> showTraffic(state.value)
        }
    }

    private fun showTraffic(traffic: DailyTraffic) {
        finishLoading()
        currentRange = null
        currentTraffic = traffic
        if (recentMode) {
            binding.windowLabel.text = getString(R.string.recent_label,
                dayRangeProvider.formatWindow(DayRange(traffic.dayStartMillis, traffic.dayEndMillis)))
            binding.windowLabel.visibility = View.VISIBLE
        }
        binding.permissionAction.visibility = View.GONE
        updateFilterUi()
        ensureExpandedTrend()
        renderList()
    }

    private fun showRange(traffic: RangeTraffic) {
        finishLoading()
        currentTraffic = null
        currentRange = traffic
        binding.permissionAction.visibility = View.GONE
        updateFilterUi()
        renderList()
    }

    private fun renderList() {
        val content: TrafficContent = currentTraffic ?: currentRange ?: return
        val listWasVisible = binding.appList.visibility == View.VISIBLE
        val firstVisible = binding.appList.firstVisiblePosition
        val firstOffset = binding.appList.getChildAt(0)?.top ?: 0
        adapter.submit(
            TrafficListState(
                content = content,
                filter = networkFilter,
                otherExpanded = otherExpanded,
                expandedUid = expandedUid,
                trend = trendState,
                showTrends = !recentMode && !isRangeMode,
                range = currentRange
            )
        )
        updateTotal()
        if (adapter.count == 0) {
            binding.appList.visibility = View.GONE
            binding.progress.visibility = View.GONE
            binding.stateText.text = when {
                isRangeMode -> getString(R.string.no_range_data)
                networkFilter == NetworkFilter.ALL -> getString(R.string.no_data)
                else -> getString(R.string.no_data_network)
            }
            binding.permissionAction.visibility = View.GONE
            binding.statePanel.visibility = View.VISIBLE
        } else {
            binding.appList.visibility = View.VISIBLE
            binding.statePanel.visibility = View.GONE
            if (listWasVisible) {
                binding.appList.post {
                    if (!destroyed) {
                        binding.appList.setSelectionFromTop(firstVisible, firstOffset)
                    }
                }
            }
        }
    }

    private fun showLoading() {
        binding.refresh.isEnabled = false
        binding.refresh.alpha = 0.35f
        binding.windowLabel.visibility = View.GONE
        updateFilterUi()
        binding.appList.visibility = View.GONE
        adapter.clear()
        binding.permissionAction.visibility = View.GONE
        binding.progress.visibility = View.VISIBLE
        binding.stateText.text = getString(R.string.loading)
        binding.statePanel.visibility = View.VISIBLE
    }

    private fun showPermission(message: String) {
        finishLoading()
        currentTraffic = null
        currentRange = null
        resetExpansion(true)
        binding.windowLabel.visibility = View.GONE
        updateFilterUi()
        binding.appList.visibility = View.GONE
        adapter.clear()
        binding.progress.visibility = View.GONE
        binding.stateText.text = message
        binding.permissionAction.visibility = View.VISIBLE
        binding.statePanel.visibility = View.VISIBLE
    }

    private fun showFailure(kind: ErrorKind) {
        if (kind == ErrorKind.SECURITY) {
            showPermission(getString(R.string.permission_lost))
            return
        }
        finishLoading()
        currentTraffic = null
        currentRange = null
        resetExpansion(true)
        binding.windowLabel.visibility = View.GONE
        updateFilterUi()
        binding.appList.visibility = View.GONE
        adapter.clear()
        binding.progress.visibility = View.GONE
        binding.stateText.text = when (kind) {
            ErrorKind.REMOTE_SERVICE -> getString(R.string.remote_unavailable)
            ErrorKind.INVALID_RANGE -> getString(R.string.invalid_date)
            ErrorKind.SECURITY -> getString(R.string.permission_lost)
            ErrorKind.UNKNOWN -> getString(R.string.read_failed)
        }
        binding.permissionAction.visibility = View.GONE
        binding.statePanel.visibility = View.VISIBLE
    }

    private fun finishLoading() {
        isLoading = false
        binding.refresh.isEnabled = true
        binding.refresh.alpha = 1f
    }

    private fun invalidateLoad() {
        historyDialog?.dismiss()
        requestId++
        loadTask?.cancel(true)
        loadTask = null
        isLoading = false
    }

    private fun openApplicationDetails(packageName: String) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )
        if (!startActivitySafely(intent)) {
            Toast.makeText(this, R.string.open_app_settings_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBlockedIconMessage() {
        Toast.makeText(this, R.string.app_details_unavailable, Toast.LENGTH_SHORT).show()
    }

    private fun openUsageAccessSettings() {
        if (startActivitySafely(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))) return

        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )
        if (!startActivitySafely(fallback)) {
            showPermission(getString(R.string.open_settings_failed))
        }
    }

    private fun startActivitySafely(intent: Intent): Boolean =
        try {
            startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }

    private fun restoreState(saved: Bundle?) {
        val today = dayRangeProvider.startOfDay(dayRangeProvider.now())
        recentMode = saved?.getBoolean("recentMode") == true
        val selection = SelectionCodec.decode(saved?.getString(KEY_SELECTION))
        selectedDayStart = selection?.selectedDayStartMillis ?: today
        followToday = selection?.followToday ?: true
        rangeStartDayStart = selection?.rangeStartDayStartMillis
        rangeEndDayStart = selection?.rangeEndDayStartMillis
        if (rangeStartDayStart == null ||
            rangeEndDayStart == null ||
            dayRangeProvider.daysInRange(rangeStartDayStart!!, rangeEndDayStart!!) == null
        ) {
            rangeStartDayStart = null
            rangeEndDayStart = null
        }
        if (followToday) selectedDayStart = today

        networkFilter = saved?.getString(KEY_NETWORK_FILTER)
            ?.let { name -> NetworkFilter.entries.firstOrNull { it.name == name } }
            ?: NetworkFilter.ALL
        otherExpanded = saved?.getBoolean(KEY_OTHER_EXPANDED, false) ?: false
        if (saved?.containsKey(KEY_EXPANDED_UID) == true) {
            expandedUid = saved.getInt(KEY_EXPANDED_UID)
        }
        restoreTrendCache(saved)
        val uid = expandedUid
        if (!isRangeMode && uid != null) {
            trendCache[currentTrendKey(uid)]?.let {
                trendState = TrendState.Success(it)
            }
        }
    }

    private fun savedTrendCache(): ArrayList<Bundle> =
        ArrayList<Bundle>(trendCache.size).apply {
            for ((key, usage) in trendCache) {
                val dayStarts = LongArray(usage.points.size)
                val byteTotals = LongArray(usage.points.size)
                for ((index, point) in usage.points.withIndex()) {
                    dayStarts[index] = point.dayStartMillis
                    byteTotals[index] = point.bytes?.total ?: NO_VALUE
                }
                add(
                    Bundle().apply {
                        putInt(KEY_UID, key.uid)
                        putLong(KEY_END_DAY, key.endDayStart)
                        putString(KEY_TREND_FILTER, key.filter.name)
                        putLongArray(KEY_DAY_STARTS, dayStarts)
                        putLongArray(KEY_BYTE_TOTALS, byteTotals)
                    }
                )
            }
        }

    @Suppress("DEPRECATION")
    private fun restoreTrendCache(saved: Bundle?) {
        val entries = saved?.getParcelableArrayList<Bundle>(KEY_TREND_CACHE).orEmpty()
        for (entry in entries) {
            val filter = entry.getString(KEY_TREND_FILTER)
                ?.let { name -> NetworkFilter.entries.firstOrNull { it.name == name } }
                ?: continue
            val dayStarts = entry.getLongArray(KEY_DAY_STARTS) ?: continue
            val byteTotals = entry.getLongArray(KEY_BYTE_TOTALS) ?: continue
            if (dayStarts.size != byteTotals.size) continue
            val uid = entry.getInt(KEY_UID)
            val endDay = entry.getLong(KEY_END_DAY)
            val points = dayStarts.indices.map { index ->
                val bytes = byteTotals[index]
                DailyUsagePoint(
                    dayStartMillis = dayStarts[index],
                    bytes = if (bytes == NO_VALUE) null else TrafficBytes(bytes, 0L)
                )
            }
            trendCache[TrendKey(uid, endDay, filter)] = WeeklyUsage(
                uid = uid,
                endDayStartMillis = endDay,
                filter = filter,
                points = points
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun applySystemBarInsets(root: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return

        val left = root.paddingLeft
        val top = root.paddingTop
        val right = root.paddingRight
        val bottom = root.paddingBottom
        window.setDecorFitsSystemWindows(false)
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            view.setPadding(
                left + bars.left,
                top + bars.top,
                right + bars.right,
                bottom + bars.bottom
            )
            insets
        }
        root.requestApplyInsets()
    }

    private data class TrendKey(
        val uid: Int,
        val endDayStart: Long,
        val filter: NetworkFilter
    )

    private companion object {
        const val KEY_SELECTION = "selection"
        const val KEY_NETWORK_FILTER = "network_filter"
        const val KEY_OTHER_EXPANDED = "other_expanded"
        const val KEY_EXPANDED_UID = "expanded_uid"
        const val KEY_TREND_CACHE = "trend_cache"
        const val KEY_UID = "uid"
        const val KEY_END_DAY = "end_day"
        const val KEY_TREND_FILTER = "trend_filter"
        const val KEY_DAY_STARTS = "day_starts"
        const val KEY_BYTE_TOTALS = "byte_totals"
        const val NO_VALUE = Long.MIN_VALUE
    }
}
