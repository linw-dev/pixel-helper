package cn.lin.wificalling

import android.app.AlertDialog
import android.content.Intent
import android.widget.SeekBar
import android.widget.LinearLayout
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val REPLAY_WINDOW = 300_000

internal class WatchPages(words: WatchText, var showNetworkDemo: Boolean = false) {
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

internal class WatchViewState(var log: WatchLog? = null) {
    var snapshot = false
    var cursorMs = log?.duration?.toInt() ?: 0
    var zoomed = false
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
    bindWatch = {
        if (active != WatchService.current || saved != WatchService.recorded) render()
        else info.setIfChanged(WatchService.summary(this))
    }
    if (active != null) {
        paragraph(panel, getString(R.string.watch_plan, watchText.label(active), active.interval, active.minutes))
        val actions = row()
        val progress = if (watch.log?.config == active) getString(R.string.watch_refresh_progress) else getString(R.string.watch_view_progress)
        actions.addView(button(progress, false) { loadWatch(active) }.apply { isEnabled = saved == active }, flex())
        actions.addView(button(getString(R.string.watch_stop), true) { WatchService.stop() }, flex(start = 8))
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
        clickableRow(panel, getString(action), "${watchText.label(saved)} · ${displayTime(saved.at)}") { loadWatch(saved) }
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

private fun MainActivity.startWatch(sim: WatchSim?) {
    val body = column()
    heading(body, sim?.name ?: getString(R.string.watch_local))
    val intervals = listOf(5, 15, 30, 60)
    val lengths = listOf(5, 30, 120, 480)
    var interval = if (sim == null) 5 else 15
    var minutes = if (sim == null) 5 else 30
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
    runRead(getString(R.string.watch_reading), { WatchArchive(this).sessions() }, { sessions ->
        val body = column()
        val choices = if (current == null) sessions else sessions.filter {
            it.networkOnly == current.config.networkOnly && it != current.config && it != WatchService.current
        }
        if (choices.isEmpty()) paragraph(body, if (current == null) getString(R.string.watch_empty) else getString(R.string.watch_no_match))
        else if (current != null) paragraph(body, getString(R.string.watch_baseline_note,
            displayTime(current.config.at, true), watchText.label(current.config)))
        for (session in choices) {
            val name = "${displayTime(session.at, true)} · ${watchText.label(session)}"
            val type = when {
                session.networkOnly -> R.string.watch_kind_network
                session.grid -> R.string.watch_kind_grid
                session.radio -> R.string.watch_kind_signal
                else -> R.string.watch_kind_voice
            }
            val detail = if (current == null) getString(type) else getString(R.string.watch_interval_info, session.interval)
            clickableRow(body, name, detail) {
                if (current == null) loadWatch(session) else compareWatch(current, session)
            }
        }
        showPanel(if (current == null) getString(R.string.watch_recent) else getString(R.string.watch_choose_baseline), body)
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

private fun MainActivity.compareWatch(current: WatchLog, before: WatchConfig) {
    runRead(getString(R.string.watch_comparing), {
        val saved = WatchArchive(this).read(before)
        Triple(saved.rates(), saved.networkRates(), saved.validationMix())
    }, { (baseline, previousNetworks, previousMix) ->
        val body = column()
        fun describe(config: WatchConfig) = getString(R.string.watch_session_info,
            displayTime(config.at, true), watchText.label(config), config.interval)
        paragraph(body, getString(R.string.watch_compared_sessions, describe(before), describe(current.config)), INK)
        if (watch.snapshot) paragraph(body, getString(R.string.watch_snapshot_note), WARN)
        paragraph(body, getString(R.string.watch_comparison_note))
        if (before.interval != current.config.interval) paragraph(body, getString(R.string.watch_different_intervals), WARN)
        val currentNetworks = current.networkRates()
        val currentMix = current.validationMix()
        val routes = previousNetworks.keys + currentNetworks.keys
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
                for (route in routes) compare(watchText.route(route), previousNetworks[route] ?: absent,
                    currentNetworks[route] ?: absent, overall = false)
                if (previousMix != null && currentMix != null) {
                    separator(rows)
                    compareMix(rows, previousMix, currentMix)
                }
            } else current.rates().forEachIndexed { index, (label, rate) ->
                compare(label, baseline[index].second, rate, overall = true)
            }
        }
        display(false)
        body.addView(rows)
        addButton(body, getString(R.string.watch_open_baseline), false) { loadWatch(before) }
        showPanel(getString(R.string.watch_compare_title), body)
    })
}

private fun MainActivity.loadWatch(session: WatchConfig) {
    val snapshot = WatchService.current == session
    runRead(getString(R.string.watch_loading), { WatchArchive(this).read(session) }, { log ->
        watch.log = log
        watch.snapshot = snapshot
        watch.cursorMs = log.duration.toInt()
        watch.zoomed = false
        watch.eventKind = null
        watch.part = 0
        watch.gridRat = if (log.points.any { p -> p.cells.any { it.rat == "LTE" } }) "LTE" else "NR"
        scroll.scrollTo(0, 0)
    })
}

private fun MainActivity.summaries(log: WatchLog) {
    val example = tab == Screen.EXAMPLE
    val head = if (example) card(0) else card()
    val config = log.config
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
                showWatchChanges(changesExample(watchText), example = true)
            }
            clickableRow(head, getString(R.string.watch_mix_demo), getString(R.string.watch_compare_title)) { demoMix() }
        }
    } else heading(head, "${watchText.label(config)}  ·  ${displayTime(config.at, true)}")
    paragraph(head, getString(R.string.watch_session_size, watchText.time(log.duration), log.points.size, config.interval))
    if (watch.snapshot) paragraph(head, if (WatchService.current == config)
        getString(R.string.watch_preview_open)
        else getString(R.string.watch_preview_ended), WARN)
    else if (!example && log.endsEarly) paragraph(head, getString(R.string.watch_ends_early, config.minutes), WARN)
    if (config.changes) clickableRow(head, getString(R.string.watch_change_log), watchText.updateSummary(log)) {
        showWatchChanges(log)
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
    val section = card()
    if (log.points.isEmpty()) paragraph(section, getString(R.string.watch_no_samples))
    else when (watch.part) {
        0 -> {
            fun openReplay(ms: Long) {
                detailPanel?.dismiss()
                val y = minOf(scroll.scrollY, section.top)
                watch.cursorMs = ms.toInt()
                watch.eventKind = null
                watch.part = 1
                render()
                scroll.scrollTo(0, y)
            }
            fun showInterruption(data: WatchDuration) {
                // Zoom around the first reading only when the whole interruption will still fit.
                watch.zoomed = data.longestUnavailable <= REPLAY_WINDOW / 2
                openReplay(data.longestStart)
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
            if (log.unknownGap > 0) paragraph(section, getString(R.string.watch_gaps, watchText.time(log.unknownGap)), WARN)
            val ranges = log.rates().mapNotNull { (label, rate) -> rate.rangeLabel?.let { label to it } }
            if (ranges.isNotEmpty()) {
                heading(section, getString(R.string.watch_missing_title))
                paragraph(section, getString(R.string.watch_missing_note))
                for ((label, range) in ranges) value(section, label, range)
            }
            fun longest(label: String, data: WatchDuration) {
                if (data.longestUnavailable == 0L) return
                val at = displayTime(config.at + data.longestStart)
                clickableRow(section, label, "$at · ${watchText.time(data.longestUnavailable)}") {
                    showInterruption(data)
                }
            }
            if (config.networkOnly) {
                longest(getString(R.string.watch_longest_offline), log.connected)
                longest(getString(R.string.watch_longest_unvalidated), log.validated)
            } else {
                longest(getString(R.string.watch_longest_ims), log.ims)
                longest(getString(R.string.watch_longest_voice), log.wifi)
            }
            if (log.returns.total > 0) clickableRow(section, log.returns.title, getString(R.string.watch_count, log.returns.total)) {
                showWifiReturns(log, ::openReplay)
            }
            paragraph(section, watchText.caption(log.latest!!), INK)
            addButton(section, getString(R.string.watch_replay_count, log.events.size), false) { openReplay(watch.cursorMs.toLong()) }
        }
        1 -> replay(section, log)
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
    listRow(files, R.drawable.ic_save, getString(R.string.watch_export), getString(R.string.watch_file_types)) {
        val body = column()
        if (watch.snapshot) {
            paragraph(body, getString(R.string.watch_loaded_count, log.points.size), WARN)
            addButton(body, getString(R.string.watch_reload), false) { detailPanel?.dismiss(); loadWatch(config) }
        }
        paragraph(body, getString(R.string.watch_share_note))
        addButton(body, getString(R.string.watch_preview_stats), true) {
            val stats = getString(R.string.watch_stats_header, appVersion) + "\n" + log.feedbackStats()
            reportPreview(stats, getString(R.string.watch_stats), "pixel-helper-watch-stats-")
        }
        separator(body)
        paragraph(body, if (config.networkOnly)
            getString(R.string.watch_network_export)
            else getString(R.string.watch_ims_export), WARN)
        if (config.changes) paragraph(body, getString(R.string.watch_changes_export), WARN)
        addButton(body, getString(R.string.watch_preview_report), false) {
            runRead(getString(R.string.watch_preparing), { log.report() }, { report ->
                reportPreview(report, getString(R.string.watch_report), "pixel-helper-watch-")
            })
        }
        addButton(body, getString(R.string.watch_export_csv), false) {
            runRead(getString(R.string.watch_prepare_csv), { log.csv() }, { csv ->
                taskHandler.post {
                    if (foreground && tab == Screen.WATCH)
                        exportText(csv, "pixel-helper-watch-${config.interval}s-", ReportType.CSV)
                }
            })
        }
        showPanel(getString(R.string.watch_results), body)
    }
    clickableRow(files, getString(R.string.watch_try_demo), getString(R.string.watch_offline)) { open(Screen.EXAMPLE) }
    val storage = getString(if (config.grid) R.string.watch_relative_grid else R.string.watch_only_local)
    if (WatchService.current?.at != config.at) clickableRow(files, getString(R.string.watch_delete_session), storage) {
        AlertDialog.Builder(this).setTitle(getString(R.string.watch_delete_confirm)).setNegativeButton(getString(R.string.watch_cancel), null)
            .setPositiveButton(getString(R.string.watch_delete)) { _, _ ->
                runTask(getString(R.string.watch_deleting), { WatchArchive(this).delete(config) }, {
                    watch.log = null
                    if (WatchService.recorded == config) WatchService.recorded = null
                })
            }.show()
    }
    page.addView(files)
}

private fun MainActivity.showWatchChanges(log: WatchLog, example: Boolean = false) {
    val body = column()
    if (example) paragraph(body, getString(R.string.watch_demo_note), GREEN)
    paragraph(body, getString(R.string.watch_changes_note))
    if (log.updates.isEmpty() || log.updates.size == WatchUpdate.LIMIT)
        paragraph(body, watchText.updateSummary(log), WARN)
    val pages = log.changeWindows().flatMap { window ->
        window.updates.chunked(6).map { window.copy(updates = it) }
    }
    val panel = column()
    body.addView(panel)
    fun show(index: Int) {
        val window = pages[index]
        panel.removeAllViews()
        if (pages.size > 1) {
            val nav = row()
            nav.addView(button(getString(R.string.watch_prev_page), false) { show(index - 1) }.apply { isEnabled = index > 0 }, flex())
            nav.addView(bold("${index + 1} / ${pages.size}", 14).apply { gravity = android.view.Gravity.CENTER }, flex())
            nav.addView(button(getString(R.string.watch_next_page), false) { show(index + 1) }.apply { isEnabled = index < pages.lastIndex }, flex())
            panel.addView(nav, fill(6))
        }
        fun scheduled(point: WatchPoint) {
            heading(panel, getString(R.string.watch_scheduled))
            value(panel, elapsedStamp(point.elapsed), watchText.caption(point))
        }
        if (window.betweenValidations) paragraph(panel, getString(R.string.watch_between_valid), WARN)
        if (window.gap) paragraph(panel, getString(R.string.watch_changes_gap), WARN)
        window.before?.let(::scheduled)
        separator(panel)
        heading(panel, getString(R.string.watch_changes_received))
        for (update in window.updates) {
            val color = when (update.state) {
                Connection.VALID -> GREEN
                Connection.PENDING, Connection.BLOCKED -> MUTED
                else -> WARN
            }
            value(panel, elapsedStamp(update.elapsed), watchText.caption(update.route, update.state), color)
        }
        separator(panel)
        if (window.after != null) scheduled(window.after)
        else paragraph(panel, getString(R.string.watch_no_next))
    }
    if (pages.isNotEmpty()) show(pages.indexOfFirst { it.betweenValidations }.coerceAtLeast(0))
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

private fun MainActivity.replay(body: LinearLayout, log: WatchLog) {
    val duration = log.duration.toInt()
    val networkOnly = log.config.networkOnly
    val title = if (networkOnly) getString(R.string.watch_network_track) else getString(R.string.watch_voice_track)
    val canZoom = duration >= REPLAY_WINDOW + log.config.interval * 1000
    if (canZoom) toolSectionHeader(body, title, if (watch.zoomed) getString(R.string.watch_full) else getString(R.string.watch_zoom)) {
        watch.zoomed = !watch.zoomed
        render()
    } else heading(body, title)
    val window = if (watch.zoomed && canZoom) {
        val start = (watch.cursorMs - REPLAY_WINDOW / 2).coerceIn(0, duration - REPLAY_WINDOW)
        val at = log.config.at + start
        paragraph(body, getString(R.string.watch_window, displayTime(at), displayTime(at + REPLAY_WINDOW)))
        start..start + REPLAY_WINDOW
    } else 0..duration
    val seek = SeekBar(this).apply {
        max = window.last - window.first
        contentDescription = getString(R.string.watch_seek)
    }
    val strip = RegistrationStrip(this, log, window) { seek.progress = it - window.first }
    body.addView(strip, fill(6).apply {
        height = dp(48)
        leftMargin = seek.paddingLeft
        rightMargin = seek.paddingRight
    })
    body.addView(seek, fill(4, 4).apply { height = dp(48) })
    val time = bold("", 16)
    body.addView(time)
    val detail = paragraph(body, "", INK)
    var eventTime = 0L
    fun select(ms: Int) {
        val position = log.locate(ms.toLong())
        val point = log.points[position.index]
        val gap = position.gap
        watch.cursorMs = if (gap != null) ms else point.elapsed.toInt()
        eventTime = if (gap != null) gap.first + (gap.last - gap.first) / 2 else point.elapsed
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
        time.text = "${displayTime(log.config.at + point.elapsed)} · ${watchText.route(point.route)}"
        val state = if (networkOnly) watchText.validation(point) else watchText.caption(point)
        seek.stateDescription = "${time.text} · $state"
        detail.text = buildList {
            add(state)
            for (cell in point.cells) add(cell.label(watchText) + (cell.rsrp?.let { "  $it dBm" } ?: ""))
            point.combination?.let { add(it) }
        }.joinToString("\n")
    }
    seek.progress = watch.cursorMs - window.first
    select(watch.cursorMs)
    if (networkOnly) {
        for (routes in log.networks.keys.chunked(if (stackLabels) 2 else 3)) {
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
            if (!dragging) bindEvents()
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
