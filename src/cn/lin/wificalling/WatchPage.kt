package cn.lin.wificalling

import android.app.AlertDialog
import android.text.InputType
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.Chronometer
import android.widget.EditText
import android.content.Intent
import android.widget.SeekBar
import android.widget.LinearLayout
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal class WatchPages(activity: MainActivity, var showNetworkDemo: Boolean = false) {
    val archive by lazy { WatchArchive(activity) }
    private val words = activity.watchText
    private val recordings = WatchViewState()
    private val voice by lazy { WatchViewState(watchExample(words)).apply { cursorMs = 300_000 } }
    private val network by lazy { WatchViewState(networkExample(words)).apply { cursorMs = 45_000 } }

    fun state(example: Boolean) = when {
        !example -> recordings
        showNetworkDemo -> network
        else -> voice
    }
}

private val MainActivity.watch get() = watchPages.state(tab == Screen.EXAMPLE)
private typealias ReplaySelection = (Long, IntRange?) -> Unit

internal class WatchViewState(var log: WatchLog? = null) {
    var snapshot = false
    var cursorMs = log?.duration?.toInt() ?: 0
    var zoom: IntRange? = null
    var eventKind: WatchChange? = null
    var part = 0
    var gridRat = "LTE"
}

internal class WatchSim(val slot: Int, val key: String, val name: String, val shizuku: Boolean,
                        val current: () -> Boolean, val gridReady: () -> Boolean)

internal fun MainActivity.renderRecorder(sim: WatchSim? = null, connect: Runnable? = null) {
    if (tab == Screen.EXAMPLE) {
        summaries(checkNotNull(watch.log))
        return
    }
    val simReady = sim != null
    val panel = card(if (simReady) 12 else 0)
    toolSectionHeader(panel, getString(R.string.watch_status), getString(R.string.watch_history)) { watchSessions() }
    val active = WatchService.current
    val saved = WatchService.recorded
    val info = paragraph(panel, WatchService.summary(this), if (active != null) GREEN else INK)
    fun markStatus() = WatchService.markSummary(this) ?: getString(R.string.watch_mark_help)
    val marks = active?.let {
        // The system clock can advance between readings without another network query.
        val clock = object : Chronometer(this) {
            override fun onVisibilityAggregated(isVisible: Boolean) {
                super.onVisibilityAggregated(isVisible)
                if (isVisible) start() else stop()
            }
        }
        clock.base = WatchService.timerBase
        clock.format = getString(R.string.watch_elapsed)
        clock.setTextColor(INK)
        clock.textSize = 18f
        panel.addView(clock, fill(4))
        paragraph(panel, getString(R.string.watch_plan, watchText.label(it), it.interval, it.minutes))
        addFull(panel, button(getString(R.string.watch_mark), true) { WatchService.mark() }.apply { isEnabled = saved == active })
        paragraph(panel, markStatus())
    }
    bindWatch = {
        if (active != WatchService.current || saved != WatchService.recorded) render()
        else {
            info.setIfChanged(WatchService.summary(this))
            marks?.setIfChanged(markStatus())
        }
    }
    if (active != null) {
        val actions = row()
        val progress = if (watch.log?.config == active) getString(R.string.watch_refresh_progress) else getString(R.string.watch_view_progress)
        actions.addView(button(progress, false) { loadWatch(active.at) }.apply { isEnabled = saved == active }, flex())
        actions.addView(button(getString(R.string.watch_stop), false) { WatchService.stop() }, flex(start = 8))
        panel.addView(actions, fill(6))
    } else {
        if (sim != null) {
            if (sim.shizuku) paragraph(panel, getString(R.string.watch_direct_root), WARN)
            addButton(panel, getString(R.string.watch_start_ims), true) { startWatch(sim) }
        }
        paragraph(panel, getString(R.string.watch_purpose))
        addButton(panel, getString(R.string.watch_start_network), !simReady) { startWatch(null) }
        if (!simReady && connect != null) clickableRow(panel, getString(R.string.watch_start_ims), getString(R.string.watch_root_required), connect)
    }
    if (active == null && saved != null) {
        val action = if (watch.log?.config == saved) R.string.watch_refresh_result else R.string.watch_view_result
        clickableRow(panel, getString(action), "${watchText.label(saved)} · ${displayTime(saved.at)}") { loadWatch(saved.at) }
    }
    page.addView(panel)
    val log = watch.log
    if (log == null) {
        val about = card()
        heading(about, getString(R.string.watch_about))
        paragraph(about, getString(R.string.watch_about_network))
        if (connect != null) paragraph(about, getString(R.string.watch_about_ims))
        clickableRow(about, getString(R.string.watch_try_demo), getString(R.string.watch_offline)) { open(Screen.EXAMPLE) }
        page.addView(about)
    } else summaries(log)
}

private fun MainActivity.startWatch(sim: WatchSim?, repeat: WatchConfig? = null) {
    runRead(getString(R.string.watch_reading), { watchPages.archive.nextRemovals(keptWatch) }, { removals ->
        watchSetup(sim, repeat, removals)
    })
}

private fun MainActivity.watchSetup(sim: WatchSim?, repeat: WatchConfig?, removals: List<WatchArchive.Summary>) {
    val body = column()
    heading(body, sim?.name ?: getString(R.string.watch_local))
    if (repeat != null) paragraph(body, getString(R.string.watch_repeat_note, displayTime(repeat.at, true)))
    val intervals = listOf(5, 15, 30, 60)
    val lengths = listOf(5, 30, 120, 480)
    var interval = repeat?.interval ?: if (sim == null) 5 else 15
    var minutes = repeat?.minutes ?: if (sim == null) 5 else 30
    val options = column()
    body.addView(options)
    fun bind() {
        options.removeAllViews()
        paragraph(options, getString(R.string.watch_interval))
        options.addView(segments(intervals.map { getString(R.string.watch_interval_option, it) }, intervals.indexOf(interval)) {
            interval = intervals[it]
            bind()
        })
        paragraph(options, getString(R.string.watch_length))
        val durations = listOf(R.string.watch_five_min, R.string.watch_half_hour,
            R.string.watch_two_hr, R.string.watch_eight_hr).map { getString(it) }
        options.addView(segments(durations, lengths.indexOf(minutes)) {
            minutes = lengths[it]
            bind()
        })
    }
    bind()
    val changes = if (sim == null) toggle(body, getString(R.string.watch_record_changes), false) else null
    val radio = if (sim == null) null else toggle(body, getString(R.string.watch_include_radio), true)
    val grid = if (sim == null) null else toggle(body, getString(R.string.watch_include_grid), false)
    if (radio != null && grid != null) {
        radio.setOnCheckedChangeListener { _, on ->
            if (!on) grid.isChecked = false
            grid.isEnabled = on
        }
        paragraph(body, getString(R.string.watch_grid_note))
    } else {
        val explanation = paragraph(body, getString(R.string.watch_changes_opt_in, WatchUpdate.LIMIT))
        explanation.visibility = android.view.View.GONE
        changes?.setOnCheckedChangeListener { _, enabled ->
            explanation.visibility = if (enabled) android.view.View.VISIBLE else android.view.View.GONE
        }
        paragraph(body, getString(R.string.watch_local_note))
    }
    paragraph(body, getString(R.string.watch_notice), WARN)
    for (removal in removals) {
        val old = removal.config
        paragraph(body, getString(R.string.watch_replace, displayTime(old.at, true), watchText.label(old), removal.marks), DANGER)
    }
    addButton(body, getString(R.string.watch_confirm_start), true) {
        if (sim != null && grid?.isChecked == true && !sim.gridReady()) return@addButton
        if ((sim != null && !sim.current()) || WatchService.current != null) {
            detailPanel?.dismiss()
            showError(getString(R.string.watch_changed))
            return@addButton
        }
        val config = WatchConfig(System.currentTimeMillis(), sim?.slot ?: WatchConfig.NETWORK_ONLY,
            interval, minutes, radio?.isChecked == true, grid?.isChecked == true, changes?.isChecked == true, appVersion)
        detailPanel?.dismiss()
        watch.log = null
        try {
            startForegroundService(Intent(this, WatchService::class.java)
                .putExtra("config", config.json().toString()).putExtra("sim", sim?.key))
        } catch (_: RuntimeException) { showError(getString(R.string.watch_failed)) }
    }
    showPanel(getString(R.string.watch_title), body)
}

private fun MainActivity.watchSessions(current: WatchLog? = null) {
    runRead(getString(R.string.watch_reading), { watchPages.archive.sessions(keptWatch) }, { sessions ->
        val body = column()
        val choices = if (current == null) sessions else sessions.filter { (session, _) ->
            session.networkOnly == current.config.networkOnly && session != current.config && session != WatchService.current
        }
        val note = current?.let { getString(R.string.watch_baseline_note, displayTime(it.config.at, true), watchText.label(it.config)) }
        if (choices.isEmpty()) paragraph(body, if (current == null) getString(R.string.watch_empty) else getString(R.string.watch_no_match))
        else if (note != null) paragraph(body, note)
        fun choose(session: WatchConfig) {
            if (current == null) loadWatch(session.at) else compareWatch(current, session)
        }
        val finished = choices.filter { it.config.networkOnly && it.config != WatchService.current }
        if (finished.size >= 2) {
            clickableRow(body, getString(R.string.watch_overview), getString(R.string.watch_count, finished.size)) {
                networkOverview(finished, note, ::choose)
            }
            separator(body)
        }
        for ((session, marks) in choices) {
            val name = "${displayTime(session.at, true)} · ${watchText.label(session)}"
            val type = when {
                session.networkOnly -> R.string.watch_kind_network
                session.grid -> R.string.watch_kind_grid
                session.radio -> R.string.watch_kind_signal
                else -> R.string.watch_kind_voice
            }
            val detail = buildString {
                if (session.at == keptWatch) append(getString(R.string.watch_kept) + "\n")
                if (current == null) append(getString(type) + " · " + getString(R.string.watch_interval_option, session.interval))
                else append(getString(R.string.watch_interval_info, session.interval))
                if (marks > 0) append("\n" + getString(R.string.watch_marks) + " · " + getString(R.string.watch_count, marks))
            }
            clickableRow(body, name, detail) { choose(session) }
        }
        showPanel(if (current == null) getString(R.string.watch_recent) else getString(R.string.watch_choose_baseline), body)
    })
}

private fun MainActivity.networkOverview(entries: List<WatchArchive.Summary>, baseline: String?, choose: (WatchConfig) -> Unit) {
    runRead(getString(R.string.watch_reading), { watchPages.archive.overviews(entries) }, { sessions ->
        val body = column()
        if (baseline != null) paragraph(body, baseline, INK)
        paragraph(body, getString(R.string.watch_overview_note))
        for (session in sessions) {
            val config = session.config
            val rate = session.rate
            val item = column().apply {
                background = ripple(SURFACE, false)
                isFocusable = true
                setOnClickListener { choose(config) }
            }
            val header = row()
            val interval = getString(R.string.watch_interval_option, config.interval)
            if (config.at == keptWatch) item.addView(bold(getString(R.string.watch_kept), 14, GREEN))
            header.addView(bold("${displayTime(config.at, true)} · $interval", 15), flex())
            header.addView(bold(rate.label))
            header.addView(icon(R.drawable.ic_chevron_right, MUTED), square(18).apply { marginStart = dp(5) })
            item.addView(header)
            item.addView(text(getString(R.string.watch_overview_time, watchText.time(rate.known), watchText.time(rate.duration)), 14, MUTED), fill(3))
            val periods = if (rate.known == 0L) "—" else session.periods.toString()
            item.addView(text(getString(R.string.watch_overview_periods, periods, session.gaps), 14, INK), fill(2))
            item.addView(text(getString(R.string.watch_overview_marks, session.marks,
                session.updates ?: getString(R.string.watch_overview_off)), 14, INK), fill(2))
            if ((session.reviewCount ?: 0) > 0) item.addView(text(getString(R.string.watch_review_count, session.reviewCount), 14, WARN), fill(2))
            if (session.early) item.addView(text(getString(R.string.watch_overview_early, config.minutes), 13, WARN), fill(2))
            separator(body)
            body.addView(item)
        }
        showPanel(getString(R.string.watch_overview), body)
    })
}

private fun WatchLog.networkRates() = networks.mapValues { (_, network) ->
    val metric = if (config.networkOnly) network.validated else network.wifi
    metric.rate(network.duration)
}.filterValues { it.known > 0 }

private fun MainActivity.compareMix(body: LinearLayout, before: ValidationMix, current: ValidationMix) {
    heading(body, getString(R.string.watch_mix_title))
    paragraph(body, getString(R.string.watch_mix_times, watchText.time(before.wifi.known), watchText.time(before.mobile.known)))
    value(body, getString(R.string.watch_baseline), before.observed)
    value(body, getString(R.string.watch_current), current.observed)
    value(body, getString(R.string.watch_mix_estimate), current.atTimesOf(before), SKY)
    paragraph(body, getString(R.string.watch_mix_note))
}

private fun MainActivity.demoMix() {
    val body = column()
    val before = validationExample()
    paragraph(body, getString(R.string.watch_mix_demo_note))
    val options = column()
    body.addView(options)
    val minutes = listOf(2, 5, 8)
    fun choose(index: Int) {
        options.removeAllViews()
        options.addView(segments(minutes.map { getString(R.string.watch_mix_minutes, it) }, index, ::choose), fill(6, 12))
        compareMix(options, before, validationExample(minutes[index]))
    }
    choose(0)
    showPanel(getString(R.string.watch_mix_demo), body)
}

private class WatchComparison(log: WatchLog) {
    val rates = log.rates()
    val networks = log.networkRates()
    val mix = log.validationMix()
    val overview = if (log.config.networkOnly) NetworkOverview(log) else null
}

private fun MainActivity.comparePeriods(body: LinearLayout, before: NetworkOverview, current: NetworkOverview) {
    if (before.periods > 0 || current.periods > 0) {
        fun periods(session: NetworkOverview) = when {
            session.rate.known == 0L -> getString(R.string.watch_no_compare)
            session.periods == 0 -> getString(R.string.watch_no_periods)
            else -> getString(R.string.watch_period_summary, session.periods, watchText.time(session.longest),
                watchText.time(session.rate.known - session.rate.positive))
        }
        separator(body)
        heading(body, getString(R.string.watch_no_validation))
        value(body, getString(R.string.watch_baseline), periods(before))
        value(body, getString(R.string.watch_current), periods(current))
        paragraph(body, getString(R.string.watch_period_summary_note))
    }
    if ((before.reviewCount ?: 0) > 0 || (current.reviewCount ?: 0) > 0) {
        fun updates(session: NetworkOverview) = session.reviewCount?.let { getString(R.string.watch_review_count, it) }
            ?: session.updates ?: getString(R.string.watch_overview_off)
        separator(body)
        heading(body, getString(R.string.watch_change_log))
        value(body, getString(R.string.watch_baseline), updates(before))
        value(body, getString(R.string.watch_current), updates(current))
        paragraph(body, getString(R.string.watch_review_note))
    }
}

private fun MainActivity.compareWatch(current: WatchLog, before: WatchConfig) {
    runRead(getString(R.string.watch_comparing), {
        val saved = checkNotNull(watchPages.archive.read(before.at)) { getString(R.string.watch_missing_session) }
        WatchComparison(saved) to WatchComparison(current)
    }, { (baseline, result) ->
        val body = column()
        fun describe(config: WatchConfig) = getString(R.string.watch_session_info,
            displayTime(config.at, true), watchText.label(config), config.interval)
        paragraph(body, getString(R.string.watch_compared_sessions, describe(before), describe(current.config)), INK)
        if (watch.snapshot) paragraph(body, getString(R.string.watch_snapshot_note), WARN)
        paragraph(body, getString(R.string.watch_comparison_note))
        if (before.interval != current.config.interval) paragraph(body, getString(R.string.watch_different_intervals), WARN)
        val routes = baseline.networks.keys + result.networks.keys
        val rows = column()
        fun compare(label: String, old: WatchRate, now: WatchRate, overall: Boolean) {
            fun rate(label: String, data: WatchRate) {
                val summary = if (data.known == 0L) "—" else getString(R.string.watch_known_rate, data.label, watchText.time(data.known))
                value(rows, label, summary)
                if (overall) data.rangeLabel?.let { value(rows, getString(R.string.watch_with_unknown), it) }
            }
            separator(rows)
            heading(rows, label)
            rate(getString(R.string.watch_baseline), old)
            rate(getString(R.string.watch_current), now)
            val delta = now.changeFrom(old)
            val change = when {
                delta == null -> getString(R.string.watch_no_compare)
                delta == 0.0 -> getString(R.string.watch_same)
                else -> {
                    val amount = if (abs(delta) < 0.05) "<0.1" else String.format(Locale.ROOT, "%.1f", abs(delta))
                    (if (delta > 0) "↑ " else "↓ ") + getString(R.string.watch_pp, amount)
                }
            }
            value(rows, getString(R.string.watch_difference), change)
            if (overall && delta != null && delta != 0.0 && (now.rangeLabel != null || old.rangeLabel != null) && now.overlaps(old))
                paragraph(rows, getString(R.string.watch_overlap), WARN)
        }
        fun display(grouped: Boolean) {
            rows.removeAllViews()
            if (routes.size > 1) rows.addView(segments(listOf(getString(R.string.watch_overall),
                getString(R.string.watch_by_network)), if (grouped) 1 else 0) { display(it == 1) }, fill(6))
            if (grouped) {
                paragraph(rows, getString(if (current.config.networkOnly) R.string.watch_validation_compare else R.string.watch_voice_compare))
                val absent = WatchRate(0, 0, 0)
                for (route in routes) compare(watchText.route(route), baseline.networks[route] ?: absent,
                    result.networks[route] ?: absent, overall = false)
                if (baseline.mix != null && result.mix != null) {
                    separator(rows)
                    compareMix(rows, baseline.mix, result.mix)
                }
            } else {
                result.rates.forEachIndexed { index, (label, rate) ->
                    compare(label, baseline.rates[index].second, rate, overall = true)
                }
                if (baseline.overview != null && result.overview != null) comparePeriods(rows, baseline.overview, result.overview)
            }
        }
        display(false)
        body.addView(rows)
        addButton(body, getString(R.string.watch_open_baseline), false) { loadWatch(before.at) }
        showPanel(getString(R.string.watch_compare_title), body)
    })
}

// The process that posted a completion notification may no longer exist.
internal fun MainActivity.openWatchResult(intent: Intent) {
    if (intent.action != WatchService.OPEN || tab != Screen.WATCH || WatchService.current != null) return
    val at = intent.identifier?.toLongOrNull() ?: return
    loadWatch(at)
}

private fun MainActivity.loadWatch(at: Long) {
    val snapshot = WatchService.current?.at == at
    runRead(getString(R.string.watch_loading), { watchPages.archive.read(at) }, { log ->
        if (log == null) {
            showError(getString(R.string.watch_missing_session))
            return@runRead
        }
        watch.log = log
        watch.snapshot = snapshot
        watch.cursorMs = log.duration.toInt()
        watch.zoom = null
        watch.eventKind = null
        watch.part = 0
        watch.gridRat = if (log.points.any { p -> p.cells.any { it.rat == "LTE" } }) "LTE" else "NR"
        scroll.scrollTo(0, 0)
    })
}

private fun WatchLog.zoomWindow(center: Long): IntRange? {
    if (!canZoom) return null
    val start = (center - REPLAY_WINDOW / 2).coerceIn(0, duration - REPLAY_WINDOW).toInt()
    return start..start + REPLAY_WINDOW
}

private fun MainActivity.baselineAction(body: LinearLayout, config: WatchConfig) {
    val previous = keptWatch
    val kept = previous == config.at
    val title = getString(if (kept) R.string.watch_unkeep else R.string.watch_keep)
    fun change() {
        keptWatch = if (kept) null else config.at
        render()
    }
    listRow(body, R.drawable.ic_lock, title, getString(if (kept) R.string.watch_kept else R.string.watch_keep_note)) {
        if (previous == null || kept) change()
        else AlertDialog.Builder(this).setTitle(title)
            .setMessage(getString(R.string.watch_swap_kept, displayTime(previous, true), displayTime(config.at, true)))
            .setNegativeButton(getString(R.string.watch_cancel), null)
            .setPositiveButton(title) { _, _ -> change() }.show()
    }
}

private fun MainActivity.summaries(log: WatchLog) {
    val example = tab == Screen.EXAMPLE
    val head = if (example) card(0) else card()
    val section = card()
    val config = log.config
    fun selectRange(ms: Long, window: IntRange?) {
        val y = if (detailPanel != null) section.top else minOf(scroll.scrollY, section.top)
        detailPanel?.dismiss()
        watch.cursorMs = ms.toInt()
        watch.zoom = window
        watch.eventKind = null
        watch.part = 1
        render()
        scroll.scrollTo(0, y)
    }
    fun openReplay(ms: Long, zoom: Boolean) = selectRange(ms, if (zoom) log.zoomWindow(ms) else null)
    fun inspectReading(ms: Long) = openReplay(ms, true)
    if (example) {
        head.addView(segments(listOf(getString(R.string.watch_demo_voice), getString(R.string.watch_demo_network)), if (config.networkOnly) 1 else 0) {
            watchPages.showNetworkDemo = it == 1
            render()
            scroll.scrollTo(0, 0)
        }, fill(bottom = 10))
        heading(head, if (config.networkOnly) getString(R.string.watch_demo_network_title) else getString(R.string.watch_demo_voice_title))
        paragraph(head, getString(R.string.watch_demo_note), GREEN)
        if (config.networkOnly) {
            clickableRow(head, getString(R.string.watch_change_demo), getString(R.string.watch_change_log)) {
                showWatchChanges(changesExample(watchText))
            }
            clickableRow(head, getString(R.string.watch_mix_demo), getString(R.string.watch_compare_title)) { demoMix() }
        }
    } else {
        heading(head, "${watchText.label(config)}  ·  ${displayTime(config.at, true)}")
        if (keptWatch == config.at) paragraph(head, getString(R.string.watch_kept), GREEN)
    }
    paragraph(head, getString(R.string.watch_session_size, watchText.time(log.duration), log.points.size, config.interval))
    if (watch.snapshot) paragraph(head, if (WatchService.current == config)
        getString(R.string.watch_preview_open)
        else getString(R.string.watch_preview_ended), WARN)
    else if (!example && log.endsEarly) paragraph(head, getString(R.string.watch_ends_early, config.minutes), WARN)
    if (log.marks.isNotEmpty()) clickableRow(head, getString(if (example) R.string.watch_demo_marks else R.string.watch_marks),
        getString(R.string.watch_count, log.marks.size)) {
        showMarks(log, ::selectRange)
    }
    if (config.changes) clickableRow(head, getString(R.string.watch_change_log), watchText.updateSummary(log)) {
        showWatchChanges(log, ::selectRange)
    }
    val tabs = buildList {
        add(if (config.networkOnly) getString(R.string.watch_tab_network) else getString(R.string.watch_tab_voice))
        add(getString(R.string.watch_tab_replay))
        if (config.radio) add(getString(R.string.watch_tab_signal))
        if (config.grid) add(getString(R.string.watch_tab_coverage))
    }
    head.addView(segments(tabs, watch.part) {
        watch.part = it
        render()
    }, fill(8))
    page.addView(head)
    if (log.points.isEmpty()) paragraph(section, getString(R.string.watch_no_samples))
    else when (watch.part) {
        0 -> {
            fun showInterruption(data: WatchDuration) {
                // Zoom around the first reading only when the whole interruption will still fit.
                openReplay(data.longestStart, data.longestUnavailable <= REPLAY_WINDOW / 2)
            }
            val title = if (config.networkOnly) getString(R.string.watch_validation_title) else getString(R.string.watch_voice_title)
            if (log.networks.isEmpty()) heading(section, title)
            else toolSectionHeader(section, title, getString(R.string.watch_by_network)) { watchNetworks(log, ::showInterruption) }
            for ((key, metric) in log.metrics) {
                value(section, key, metric.label)
                if (metric.known > 0) {
                    val missing = log.duration - metric.known
                    val unknown = if (missing >= 1000) " · " + getString(R.string.watch_unknown_time, watchText.time(missing)) else ""
                    watchBar(section, metric.positive, metric.known, "${watchText.time(metric.positive)} / ${watchText.time(metric.known)}$unknown")
                } else paragraph(section, getString(R.string.watch_no_time))
            }
            paragraph(section, if (config.networkOnly)
                getString(R.string.watch_validation_note)
                else getString(R.string.watch_voice_note))
            if (log.canZoom) watchPeaks(section, log, ::inspectReading)
            if (log.gaps.isNotEmpty()) {
                val gaps = getString(R.string.watch_gap_count, log.gapCount)
                clickableRow(section, gaps, watchText.time(log.unknownGap)) {
                    showPeriods(config, gaps, log.gaps, true, ::openReplay)
                }
            }
            val ranges = log.rates().mapNotNull { (label, rate) -> rate.rangeLabel?.let { label to it } }
            if (ranges.isNotEmpty()) {
                heading(section, getString(R.string.watch_missing_title))
                paragraph(section, getString(R.string.watch_missing_note))
                for ((label, range) in ranges) value(section, label, range)
            }
            fun interruptions(label: Int, kind: String, data: WatchDuration) {
                if (data.longestUnavailable == 0L) return
                val duration = watchText.time(data.longestUnavailable)
                if (data.interruptions.size == 1) {
                    val at = displayTime(config.at + data.longestStart)
                    clickableRow(section, getString(label), "$at · $duration") { showInterruption(data) }
                } else {
                    val title = getString(R.string.watch_periods, kind, data.interruptions.size)
                    clickableRow(section, title, getString(R.string.watch_longest_period, duration)) {
                        showPeriods(config, title, data.interruptions, false, ::openReplay)
                    }
                }
            }
            if (config.networkOnly) {
                interruptions(R.string.watch_longest_offline, watchText.validation(Connection.OFFLINE), log.connected)
                interruptions(R.string.watch_longest_unvalidated, getString(R.string.watch_no_validation), log.validated)
            } else {
                interruptions(R.string.watch_longest_ims, getString(R.string.watch_no_ims), log.ims)
                interruptions(R.string.watch_longest_voice, getString(R.string.watch_no_voice), log.wifi)
            }
            if (log.returns.total > 0) clickableRow(section, log.returns.title, getString(R.string.watch_count, log.returns.total)) {
                showWifiReturns(log) { openReplay(it, watch.zoom != null) }
            }
            paragraph(section, watchText.caption(log.latest!!), INK)
            addButton(section, getString(R.string.watch_replay_count, log.events.size), false) {
                selectRange(watch.cursorMs.toLong(), watch.zoom)
            }
        }
        1 -> replay(section, log, ::selectRange)
        2 -> radioSummary(section, log)
        3 -> heatMap(section, log)
    }
    page.addView(section)
    if (example) return
    val files = card()
    val gaps = if (log.points.size < 2) "—" else getString(R.string.watch_gap_count, log.gapCount)
    listRow(files, R.drawable.ic_clock, getString(R.string.watch_sampling), gaps) { showWatchInfo(log, watch.snapshot) }
    if (log.points.size > 1) listRow(files, R.drawable.ic_history, getString(R.string.watch_compare),
        getString(R.string.watch_choose)) { watchSessions(log) }
    if (!watch.snapshot && log.points.isNotEmpty() && WatchService.current?.at != config.at) baselineAction(files, config)
    if (config.networkOnly && WatchService.current == null) {
        listRow(files, R.drawable.ic_refresh, getString(R.string.watch_repeat),
            getString(R.string.watch_repeat_plan, config.interval, config.minutes)) { startWatch(null, config) }
    }
    val withUpdates = config.networkOnly && log.updates.isNotEmpty()
    val fileTypes = if (withUpdates) R.string.watch_replay_types else R.string.watch_file_types
    listRow(files, R.drawable.ic_save, getString(R.string.watch_export), getString(fileTypes)) {
        val body = column()
        if (watch.snapshot) {
            paragraph(body, getString(R.string.watch_loaded_count, log.points.size), WARN)
            addButton(body, getString(R.string.watch_reload), false) { detailPanel?.dismiss(); loadWatch(config.at) }
        }
        paragraph(body, getString(R.string.watch_share_note))
        if (log.marks.isNotEmpty()) paragraph(body, getString(R.string.watch_marks_private))
        addButton(body, getString(R.string.watch_preview_stats), true) {
            val stats = getString(R.string.watch_stats_header, appVersion) + "\n" + log.feedbackStats()
            reportPreview(stats, getString(R.string.watch_stats), "pixel-helper-watch-stats-")
        }
        separator(body)
        paragraph(body, if (config.networkOnly)
            getString(R.string.watch_network_export)
            else getString(R.string.watch_ims_export), WARN)
        if (withUpdates) paragraph(body, getString(R.string.watch_changes_export), WARN)
        addButton(body, getString(R.string.watch_preview_report), false) {
            runRead(getString(R.string.watch_preparing), { log.report() }, { report ->
                reportPreview(report, getString(R.string.watch_report), "pixel-helper-watch-")
            })
        }
        fun exportSamples(prefix: String, type: ReportType, prepare: () -> String) {
            runRead(getString(R.string.watch_prepare_csv), prepare, { content ->
                taskHandler.post {
                    if (foreground && tab == Screen.WATCH) exportText(content, prefix, type)
                }
            })
        }
        addButton(body, getString(R.string.watch_export_csv), false) {
            exportSamples("pixel-helper-watch-${config.interval}s-", ReportType.CSV, log::csv)
        }
        if (withUpdates) addButton(body, getString(R.string.watch_export_replay), false) {
            exportSamples("pixel-helper-network-", ReportType.JSON, log::networkReplay)
        }
        showPanel(getString(R.string.watch_results), body)
    }
    clickableRow(files, getString(R.string.watch_try_demo), getString(R.string.watch_offline)) { open(Screen.EXAMPLE) }
    val storage = getString(if (config.grid) R.string.watch_relative_grid else R.string.watch_only_local)
    if (WatchService.current?.at != config.at) clickableRow(files, getString(R.string.watch_delete_session), storage) {
        val title = if (keptWatch == config.at) getString(R.string.watch_delete_kept, displayTime(config.at, true))
            else getString(R.string.watch_delete_confirm)
        AlertDialog.Builder(this).setTitle(title).setNegativeButton(getString(R.string.watch_cancel), null)
            .setPositiveButton(getString(R.string.watch_delete)) { _, _ ->
                runTask(getString(R.string.watch_deleting), {
                    watchPages.archive.delete(config)
                    if (keptWatch == config.at) keptWatch = null
                }, {
                    watch.log = null
                    if (WatchService.recorded == config) WatchService.recorded = null
                })
            }.show()
    }
    page.addView(files)
}

private fun MainActivity.watchPager(panel: LinearLayout, index: Int, size: Int, show: (Int) -> Unit) {
    if (size <= 1) return
    val nav = row()
    nav.addView(button(getString(R.string.watch_prev_page), false) { show(index - 1) }.apply { isEnabled = index > 0 }, flex())
    nav.addView(bold("${index + 1} / $size", 14).apply { gravity = android.view.Gravity.CENTER }, flex())
    nav.addView(button(getString(R.string.watch_next_page), false) { show(index + 1) }.apply { isEnabled = index < size - 1 }, flex())
    panel.addView(nav, fill(6))
}

private fun MainActivity.watchPeaks(section: LinearLayout, log: WatchLog, replay: (Long) -> Unit) {
    data class Choice(val label: String, val total: String, val center: Long)
    val choices = mutableListOf<Choice>()
    fun periods(label: String, periods: List<WatchPeriod>) {
        val peak = peakTime(periods) ?: return
        choices.add(Choice(label, watchText.time(peak.duration), peak.center))
    }
    fun instants(label: Int, times: List<Long>) {
        val group = log.busiestTimes(times)
        if (group.isNotEmpty()) choices.add(Choice(getString(label), getString(R.string.watch_count, group.size),
            (group.first() + group.last()) / 2))
    }
    if (log.config.networkOnly) {
        periods(watchText.validation(Connection.OFFLINE), log.connected.interruptions)
        periods(getString(R.string.watch_no_validation), log.validated.interruptions)
    } else {
        periods(getString(R.string.watch_no_ims), log.ims.interruptions)
        periods(getString(R.string.watch_no_voice), log.wifi.interruptions)
    }
    periods(watchText(WatchChange.GAP.title, WatchChange.GAP.english), log.gaps)
    instants(R.string.watch_change_log, log.updates.map { it.elapsed })
    instants(R.string.watch_marks, log.marks)
    if (choices.isEmpty()) return
    val title = getString(R.string.watch_peaks)
    clickableRow(section, title, getString(R.string.watch_view)) {
        val body = column()
        for ((label, total, center) in choices) {
            val start = log.config.at + checkNotNull(log.zoomWindow(center)).first
            val range = "${displayTime(start)} → ${displayTime(start + REPLAY_WINDOW)}"
            clickableRow(body, "$label\n$range", total) { replay(center) }
        }
        paragraph(body, getString(R.string.watch_peaks_note))
        showPanel(title, body)
    }
}

private fun MainActivity.showPeriods(config: WatchConfig, title: String, periods: List<WatchPeriod>,
                                     gaps: Boolean, replay: (Long, Boolean) -> Unit) {
    val body = column()
    val pages = periods.chunked(6)
    val longest = periods.maxBy { it.duration }
    fun show(index: Int) {
        body.removeAllViews()
        watchPager(body, index, pages.size, ::show)
        for (period in pages[index]) {
            val from = displayTime(config.at + period.start)
            val to = displayTime(config.at + period.end)
            val duration = watchText.time(period.duration)
            val detail = if (period == longest && periods.size > 1) getString(R.string.watch_longest_period, duration) else duration
            clickableRow(body, "$from → $to", detail) {
                val zoom = period.duration <= if (gaps) REPLAY_WINDOW else REPLAY_WINDOW / 2
                replay(if (gaps) period.start + period.duration / 2 else period.start, zoom)
            }
        }
        if (gaps) paragraph(body, getString(R.string.watch_gaps, watchText.time(periods.sumOf { it.duration })), WARN)
        else paragraph(body, getString(R.string.watch_period_note))
    }
    show(0)
    showPanel(title, body)
}

private fun MainActivity.showMarks(log: WatchLog, replay: ReplaySelection, first: Int = log.marks.lastIndex) {
    val body = column()
    val example = tab == Screen.EXAMPLE
    fun show(index: Int) {
        body.removeAllViews()
        watchPager(body, index, log.marks.size, ::show)
        watchMoment(body, log, log.marks[index], true, replay)
        paragraph(body, getString(if (example) R.string.watch_demo_note else R.string.watch_marks_private))
    }
    show(first)
    showPanel(getString(if (example) R.string.watch_demo_marks else R.string.watch_marks), body)
}

private fun MainActivity.findWatchTime(log: WatchLog, replay: ReplaySelection) {
    val body = column()
    val title = getString(R.string.watch_find_time)
    val start = log.config.at
    paragraph(body, "${displayTime(start, true)} → ${displayTime(start + log.duration, true)}", INK)
    paragraph(body, getString(R.string.watch_clock_help))
    val result = column()
    fun clockInput(label: String) = EditText(this).apply {
        inputStyle(this)
        inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME
        imeOptions = imeOptions or EditorInfo.IME_ACTION_SEARCH
        isSingleLine = true
        contentDescription = label
        setSelectAllOnFocus(true)
        onTextChanged { result.removeAllViews() }
    }
    val input = clockInput(getString(R.string.watch_range_start)).apply { setText(displayTime(start + watch.cursorMs)) }
    val end = clockInput(getString(R.string.watch_range_end))
    val find = button(getString(R.string.watch_search), true) {
        result.removeAllViews()
        val time = input.text.toString()
        if (end.text.isNotBlank()) {
            val range = log.findRange(time, end.text.toString())
            if (range == null) paragraph(result, getString(R.string.watch_range_invalid), WARN)
            else replay(range.first.toLong(), range)
            return@button
        }
        val at = log.findTime(time)
        if (at == null) paragraph(result, getString(R.string.watch_clock_invalid), WARN)
        else {
            input.windowInsetsController?.hide(WindowInsets.Type.ime())
            watchMoment(result, log, at, false, replay)
        }
    }
    val fields = if (stackLabels) column() else row()
    for (field in listOf(input, end)) {
        field.setOnEditorActionListener { _, action, _ -> action == EditorInfo.IME_ACTION_SEARCH && find.performClick() }
        val group = column()
        group.addView(text(field.contentDescription.toString(), 13, MUTED))
        group.addView(field, fill(4, 2))
        fields.addView(group, if (stackLabels) fill(4) else flex(start = if (field == end) 10 else 0))
    }
    body.addView(fields, fill(6))
    paragraph(body, getString(R.string.watch_range_help))
    body.addView(find, fill(4, 6))
    body.addView(result)
    showPanel(title, body)
}

private fun MainActivity.watchMoment(body: LinearLayout, log: WatchLog, ms: Long, marked: Boolean, replay: ReplaySelection) {
    val moment = log.moment(ms)
    if (moment.gap) paragraph(body, getString(R.string.watch_mark_gap), WARN)
    if (moment.before == null) paragraph(body, getString(R.string.watch_before_first))
    fun scheduled(point: WatchPoint) {
        val title = "${getString(R.string.watch_scheduled)} · ${elapsedStamp(point.elapsed)}\n${watchText.caption(point)}"
        clickableRow(body, title, displayTime(log.config.at + point.elapsed)) { replay(point.elapsed, log.zoomWindow(point.elapsed)) }
    }
    fun reported(update: WatchUpdate) {
        paragraph(body, getString(R.string.watch_mark_update, elapsedStamp(update.elapsed)) +
            "\n" + watchText.caption(update.route, update.state))
    }
    moment.before?.let(::scheduled)
    moment.previousUpdate?.let(::reported)
    val label = if (marked) R.string.watch_mark_time else R.string.watch_lookup_time
    body.addView(bold(getString(label, displayTime(log.config.at + ms), elapsedStamp(ms)), 15, GREEN).apply {
        background = surface(TINT, false, 12)
        pad(this, 12, 12, 12, 12)
    }, fill(6, 6))
    moment.nextUpdate?.let(::reported)
    if (moment.after == null) paragraph(body, getString(R.string.watch_no_next))
    else if (moment.after != moment.before) scheduled(moment.after)
    if (marked && ms <= log.duration && log.duration > 0) {
        val window = maxOf(0, ms.toInt() - 60_000)..minOf(log.duration.toInt(), ms.toInt() + 60_000)
        addButton(body, getString(R.string.watch_around_mark), false) { replay(ms, window) }
    }
    separator(body)
    paragraph(body, getString(if (marked) R.string.watch_mark_note else R.string.watch_lookup_note))
    if (moment.previousUpdate != null || moment.nextUpdate != null)
        paragraph(body, getString(R.string.watch_mark_updates_note))
}

private fun MainActivity.showWatchChanges(log: WatchLog, replay: ReplaySelection? = null, selected: WatchUpdate? = null) {
    val body = column()
    if (tab == Screen.EXAMPLE) paragraph(body, getString(R.string.watch_demo_note), GREEN)
    paragraph(body, getString(R.string.watch_changes_note))
    if (log.updates.isEmpty() || log.updates.size == WatchUpdate.LIMIT)
        paragraph(body, watchText.updateSummary(log), WARN)
    // Count whole intervals. A busy interval may need more than one page of updates.
    val windows = log.changeWindows()
    val reviewCount = windows.count { it.betweenValidations }
    val all = windows.flatMap { window -> window.updates.chunked(6).map { window to it } }
    val review = all.filter { it.first.betweenValidations }
    val panel = column()
    body.addView(panel)
    fun show(index: Int, filtered: Boolean) {
        val pages = if (filtered) review else all
        val (window, entries) = pages[index]
        panel.removeAllViews()
        if (reviewCount > 0) {
            val labels = listOf(getString(R.string.watch_all), getString(R.string.watch_review_count, reviewCount))
            panel.addView(segments(labels, if (filtered) 1 else 0) {
                val next = if (it == 1) review else all
                show(next.indexOf(pages[index]).coerceAtLeast(0), it == 1)
            })
        }
        watchPager(panel, index, pages.size) { show(it, filtered) }
        fun scheduled(point: WatchPoint) {
            heading(panel, getString(R.string.watch_scheduled))
            value(panel, elapsedStamp(point.elapsed), watchText.caption(point))
        }
        val focus = window.reviewUpdate
        if (focus != null) {
            paragraph(panel, getString(R.string.watch_between_valid), WARN)
            if (replay != null && window.before != null && window.after != null) {
                val start = window.before.elapsed
                val end = window.after.elapsed
                val range = "${displayTime(log.config.at + start)} — ${displayTime(log.config.at + end)}"
                clickableRow(panel, getString(R.string.watch_review_replay), range) {
                    replay(focus.elapsed, start.toInt()..end.toInt())
                }
            }
        }
        if (window.gap) paragraph(panel, getString(R.string.watch_changes_gap), WARN)
        window.before?.let(::scheduled)
        separator(panel)
        heading(panel, getString(R.string.watch_changes_received))
        for (update in entries) {
            val color = when (update.state) {
                Connection.VALID -> GREEN
                Connection.PENDING, Connection.BLOCKED -> MUTED
                else -> WARN
            }
            val time = elapsedStamp(update.elapsed)
            value(panel, if (update === selected) "› $time" else time, watchText.caption(update.route, update.state), color)
        }
        separator(panel)
        if (window.after != null) scheduled(window.after)
        else paragraph(panel, getString(R.string.watch_no_next))
    }
    if (all.isNotEmpty()) show(all.indexOfFirst { (window, entries) ->
        entries.any { it === (selected ?: window.reviewUpdate) }
    }.coerceAtLeast(0), false)
    showPanel(getString(R.string.watch_change_log), body)
}

private fun MainActivity.showWifiReturns(log: WatchLog, replay: (Long) -> Unit) {
    val body = column()
    val data = log.returns
    paragraph(body, getString(R.string.watch_transitions, data.total))
    value(body, data.firstLabel, getString(R.string.watch_count, data.immediate))
    value(body, data.laterLabel, getString(R.string.watch_count, data.delayed))
    value(body, getString(R.string.watch_unconfirmed), getString(R.string.watch_count, data.unresolved))
    if (data.longest > 0) {
        separator(body)
        heading(body, getString(R.string.watch_longest_wait, watchText.time(data.longest)))
        fun moment(label: String, elapsed: Long) {
            clickableRow(body, label, displayTime(log.config.at + elapsed)) { replay(elapsed) }
        }
        moment(getString(R.string.watch_joined), data.longestStart)
        moment(getString(R.string.watch_observed, data.readyLabel), data.longestStart + data.longest)
    }
    paragraph(body, getString(R.string.watch_wait_note))
    showPanel(data.title, body)
}

private fun MainActivity.watchNetworks(log: WatchLog, replay: (WatchDuration) -> Unit) {
    val body = column()
    val source = if (log.config.networkOnly) R.string.watch_validation_source else R.string.watch_ims_source
    paragraph(body, getString(R.string.watch_group_note) + " " + getString(source))
    for ((route, data) in log.networks) {
        separator(body)
        heading(body, "${watchText.route(route)}  ·  ${watchText.time(data.duration)}")
        val metrics = if (log.config.networkOnly) listOf(getString(R.string.watch_validated) to data.validated)
            else listOf(getString(R.string.watch_registered) to data.ims, getString(R.string.watch_wifi_voice) to data.wifi)
        for ((label, metric) in metrics) {
            value(body, label, metric.label)
            if (metric.known > 0) watchBar(body, metric.positive, metric.known,
                getString(R.string.watch_known, watchText.time(metric.positive), watchText.time(metric.known)))
        }
        if (data.paths.isNotEmpty()) paragraph(body, getString(R.string.watch_paths, data.pathSummary(watchText)), INK)
        if (data.validated.longestUnavailable > 0) {
            for ((state, ms) in data.unvalidated) {
                if (state != Connection.OFFLINE) value(body, watchText.validation(state), watchText.time(ms))
            }
            clickableRow(body, getString(R.string.watch_longest_unvalidated), watchText.time(data.validated.longestUnavailable)) {
                replay(data.validated)
            }
        }
        if (route == "Wi-Fi" && data.wifi.longestUnavailable > 0) {
            clickableRow(body, getString(R.string.watch_longest_voice), watchText.time(data.wifi.longestUnavailable)) {
                replay(data.wifi)
            }
        }
        if (data.ims.longestUnavailable > 0) {
            clickableRow(body, getString(R.string.watch_longest_ims), watchText.time(data.ims.longestUnavailable)) {
                replay(data.ims)
            }
        }
    }
    showPanel(getString(R.string.watch_network_groups), body)
}

private fun MainActivity.watchBar(body: LinearLayout, part: Long, total: Long, description: String) {
    val track = android.widget.FrameLayout(this)
    track.background = surface(SOFT, false, 4)
    val fill = android.view.View(this)
    fill.background = surface(GREEN, false, 4)
    track.addView(fill)
    track.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
        val size = ((right - left) * part.toFloat() / total).roundToInt()
        if (fill.layoutParams.width != size) fill.layoutParams = android.widget.FrameLayout.LayoutParams(size, -1)
    }
    body.addView(track, fill(0, 5).apply { height = dp(8) })
    body.addView(text(description, 12, MUTED), fill(1, 8))
}

private fun MainActivity.windowStats(body: LinearLayout, log: WatchLog, window: IntRange) {
    val (rate, gap, wait, estimateFrom) = log.windowStats(window)
    val metric = if (log.config.networkOnly) R.string.watch_range_validation else R.string.watch_range_voice
    val negative = if (log.config.networkOnly) R.string.watch_no_validation else R.string.watch_no_voice
    if (estimateFrom != null) paragraph(body, getString(R.string.watch_range_estimate, displayTime(log.config.at + estimateFrom)), WARN)
    value(body, getString(metric), rate.label)
    fun time(ms: Long) = if (ms in 1..999L) watchText("$ms 毫秒", "$ms ms") else watchText.time(ms)
    val down = if (rate.known == 0L) "—" else time(rate.known - rate.positive)
    paragraph(body, getString(R.string.watch_range_summary, getString(negative) + " " + down, time(rate.known), time(gap)))
    if (wait > 0) paragraph(body, getString(R.string.watch_range_wait, time(wait)))
    val unknown = rate.missing - wait - gap
    if (unknown > 0) paragraph(body, getString(R.string.watch_range_unknown, time(unknown)))
}

private fun MainActivity.replay(body: LinearLayout, log: WatchLog, inspect: ReplaySelection) {
    val duration = log.duration.toInt()
    val networkOnly = log.config.networkOnly
    val title = if (networkOnly) getString(R.string.watch_network_track) else getString(R.string.watch_voice_track)
    if (log.canZoom || watch.zoom != null) toolSectionHeader(body, title, if (watch.zoom != null) getString(R.string.watch_full) else getString(R.string.watch_zoom)) {
        watch.zoom = if (watch.zoom == null) log.zoomWindow(watch.cursorMs.toLong()) else null
        render()
    } else heading(body, title)
    // Reading selection must not move the selected time range on redraw.
    val window = watch.zoom ?: 0..duration
    if (watch.zoom != null) {
        paragraph(body, getString(R.string.watch_window, displayTime(log.config.at + window.first), displayTime(log.config.at + window.last)))
        windowStats(body, log, window)
    }
    val seek = SeekBar(this).apply {
        max = window.last - window.first
        contentDescription = getString(R.string.watch_seek)
    }
    fun stripLayout() = fill(6).apply {
        height = dp(48)
        leftMargin = seek.paddingLeft
        rightMargin = seek.paddingRight
    }
    val strip = RegistrationStrip(this, log, window) { seek.progress = it - window.first }
    body.addView(strip, stripLayout())
    fun track(times: List<Long>, marks: Boolean, open: (Int) -> Unit) {
        if (times.isEmpty()) return
        val lane = MomentStrip(this, window, times, marks, open)
        if (lane.count == 0) return
        body.addView(lane, stripLayout())
        body.addView(text(lane.contentDescription.toString(), 13, MUTED).apply {
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
    }
    track(log.marks, true) { showMarks(log, inspect, it) }
    track(log.updates.map { it.elapsed }, false) { showWatchChanges(log, inspect, log.updates[it]) }
    body.addView(seek, fill(4, 4).apply { height = dp(48) })
    val time = bold("", 16)
    val clock = row()
    clock.addView(time, flex())
    clock.addView(toolAction(getString(R.string.watch_find_time)) { findWatchTime(log, inspect) })
    body.addView(clock)
    val detail = paragraph(body, "", INK)
    var eventTime = 0L
    fun select(ms: Int) {
        val position = log.locate(ms.toLong())
        val point = log.points[position.index]
        val gap = position.gap
        // An interval opened from the change log should land on the update, not the previous reading.
        val received = gap == null && point.elapsed < ms && log.updates.binarySearchBy(ms.toLong()) { it.elapsed } >= 0
        watch.cursorMs = if (gap != null || received) ms else maxOf(window.first, point.elapsed.toInt())
        eventTime = when {
            gap != null -> gap.first + (gap.last - gap.first) / 2
            received -> ms.toLong()
            else -> point.elapsed
        }
        strip.cursorMs = watch.cursorMs
        if (ms < point.elapsed) {
            time.text = getString(R.string.watch_before_first)
            detail.text = getString(R.string.watch_first_delay, point.elapsed)
            seek.stateDescription = "${time.text} · ${detail.text}"
            return
        }
        if (gap != null) {
            val from = displayTime(log.config.at + gap.first)
            val to = displayTime(log.config.at + gap.last)
            time.text = getString(R.string.watch_gap_time, displayTime(log.config.at + ms))
            seek.stateDescription = getString(R.string.watch_gap_state, time.text, from, to)
            detail.text = getString(R.string.watch_gap_detail, from, to, watchText.time(gap.last - gap.first))
            return
        }
        if (received) {
            time.text = getString(R.string.watch_mark_update, displayTime(log.config.at + ms))
            detail.text = log.updates.filter { it.elapsed == ms.toLong() }
                .joinToString("\n") { watchText.caption(it.route, it.state) }
            seek.stateDescription = "${time.text} · ${detail.text}"
            return
        }
        val stamp = displayTime(log.config.at + point.elapsed)
        time.text = if (point.elapsed < window.first) getString(R.string.watch_range_prior, stamp) else "$stamp · ${watchText.route(point.route)}"
        val state = if (networkOnly) watchText.validation(point) else watchText.caption(point)
        seek.stateDescription = "${time.text} · $state"
        detail.text = buildList {
            add(state)
            for (cell in point.cells) add(cell.label(watchText) + (cell.rsrp?.let { "  $it dBm" } ?: ""))
            point.combination?.let { add(it) }
        }.joinToString("\n")
    }
    select(watch.cursorMs)
    seek.progress = watch.cursorMs - window.first
    if (networkOnly) {
        for (routes in strip.visibleRoutes.chunked(if (stackLabels) 2 else 3)) {
            val legend = row()
            for (route in routes) {
                legend.addView(android.view.View(this).apply { background = surface(routeColor(route), false, 4) }, square(12))
                legend.addView(text(watchText.route(route), 13, MUTED), flex(start = 6))
            }
            body.addView(legend, fill(4, 4))
        }
        paragraph(body, getString(R.string.watch_network_legend))
    } else paragraph(body, getString(R.string.watch_voice_legend))
    val options = WatchChange.entries.filter { kind -> log.events.any { kind in it.kinds } }
    val filters = column()
    val nearby = column()
    body.addView(filters)
    body.addView(nearby)
    var events: List<WatchEvent> = log.events
    fun bindEvents() {
        nearby.removeAllViews()
        renderNearby(nearby, events, eventTime, log.config.at) { event ->
            val y = minOf(scroll.scrollY, body.top)
            val target = event.target.toInt()
            if (target in window) seek.progress = target - window.first
            else {
                watch.cursorMs = target
                watch.zoom = log.zoomWindow(event.target)
                render()
            }
            scroll.smoothScrollTo(0, y)
        }
    }
    fun filter(index: Int) {
        filters.removeAllViews()
        filters.addView(segments(listOf(getString(R.string.watch_all)) + options.map { watchText(it.title, it.english) }, index, ::filter))
        watch.eventKind = options.getOrNull(index - 1)
        events = if (index == 0) log.events else log.events.filter { options[index - 1] in it.kinds }
        bindEvents()
    }
    if (options.size > 1) filter(options.indexOfFirst { it == watch.eventKind } + 1) else bindEvents()
    seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        private var dragging = false
        override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
            val at = window.first + value
            if (at != watch.cursorMs) select(at)
            if (!dragging) {
                val snapped = (watch.cursorMs - window.first).coerceIn(0, bar.max)
                if (value == snapped) bindEvents() else bar.progress = snapped
            }
        }
        override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
        override fun onStopTrackingTouch(bar: SeekBar) {
            bar.progress = watch.cursorMs - window.first
            dragging = false
            bindEvents()
        }
    })
}

private fun MainActivity.renderNearby(body: LinearLayout, events: List<WatchEvent>, cursor: Long, start: Long,
                                      jump: (WatchEvent) -> Unit) {
    if (events.isEmpty()) {
        paragraph(body, getString(R.string.watch_no_events))
        return
    }
    val match = events.binarySearchBy(cursor) { it.target }
    val position = if (match >= 0) match else -match - 1
    val previous = events.getOrNull(position - 1)
    val next = events.getOrNull(if (match >= 0) match + 1 else position)
    val nav = row()
    nav.addView(button(getString(R.string.watch_previous), false) { previous?.let(jump) }.apply { isEnabled = previous != null }, flex())
    nav.addView(button(getString(R.string.watch_next), false) { next?.let(jump) }.apply { isEnabled = next != null }, flex(start = 8))
    body.addView(nav, fill(4, 10))
    val from = (position - 3).coerceIn(0, maxOf(0, events.size - 7))
    val to = minOf(from + 7, events.size)
    heading(body, if (events.size > 7) getString(R.string.watch_nearby, from + 1, to, events.size) else getString(R.string.watch_events, to))
    for (event in events.subList(from, to)) {
        val stamp = displayTime(start + event.at)
        val row = clickableRow(body, event.text, stamp) { jump(event) }
        if (event.target == cursor) {
            row.isSelected = true
            row.background = ripple(TINT, false)
            pad(row, 8, 7, 8, 7)
        }
    }
}

private fun MainActivity.radioSummary(body: LinearLayout, log: WatchLog) {
    heading(body, getString(R.string.watch_primary_bands))
    value(body, getString(R.string.watch_handovers), getString(R.string.watch_count, log.handovers))
    log.bandNotice?.let { paragraph(body, it, WARN) }
    for ((key, ms) in log.bands.toList().sortedByDescending { it.second }) {
        val total = log.bands.filterKeys { it.first() == key.first() }.values.sum()
        value(body, key, percentage(ms, total))
        watchBar(body, ms, total, getString(R.string.watch_band_share, watchText.time(ms)))
    }
    if (log.bands.isEmpty()) paragraph(body, getString(R.string.watch_no_bands))
    paragraph(body, getString(R.string.watch_band_note))
    separator(body)
    heading(body, getString(R.string.watch_carriers))
    value(body, getString(R.string.watch_multiple_carriers), log.multiple.label)
    for ((key, count) in log.combinations.toList().sortedByDescending { it.second }.take(10)) value(body, key, getString(R.string.watch_count, count))
    paragraph(body, getString(R.string.watch_carrier_note))
    separator(body)
    heading(body, getString(R.string.watch_cells))
    val cells = log.points.flatMap { it.cells }.filter { it.alias != null }.groupBy { it.alias }
    if (cells.isEmpty()) paragraph(body, getString(R.string.watch_no_cells))
    for ((alias, seen) in cells.entries.sortedByDescending { it.value.size }.take(12)) {
        val levels = seen.mapNotNull { it.rsrp }
        val signal = if (levels.isEmpty()) "—" else "${levels.average().roundToInt()} dBm"
        value(body, getString(R.string.watch_cell, alias, seen.first().rat), getString(R.string.watch_mean, signal, seen.size))
    }
    paragraph(body, getString(R.string.watch_cell_note))
}

private fun MainActivity.heatMap(body: LinearLayout, log: WatchLog) {
    val radios = listOf("LTE", "NR")
    body.addView(segments(radios, radios.indexOf(watch.gridRat)) {
        watch.gridRat = radios[it]
        render()
    })
    val points = log.heat(watch.gridRat)
    if (points.isEmpty()) {
        paragraph(body, getString(R.string.watch_no_grid))
        return
    }
    val description = paragraph(body, "", INK)
    body.addView(CoverageMap(this, points) { description.text = it }, fill(8, 10).apply { height = dp(276) })
    val rows = listOf("≥ −90 dBm" to GREEN, getString(R.string.watch_mid_signal) to SKY, getString(R.string.watch_weak_signal) to WARN, "< −115" to DANGER)
    for (group in rows.chunked(2)) {
        val line = row()
        for ((label, color) in group) {
            line.addView(android.view.View(this).apply { background = surface(color, false, 4) }, square(13))
            line.addView(text(label, 13, MUTED), flex(start = 6))
        }
        body.addView(line, fill(8))
    }
    paragraph(body, getString(R.string.watch_coverage_note))
}
