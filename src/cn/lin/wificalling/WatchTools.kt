package cn.lin.wificalling

import android.location.LocationManager

internal fun MainActivity.renderWatch() {
    if (tab == Screen.EXAMPLE) return renderRecorder()
    val selected = if (rootReady) sim() else null
    val source = selected?.let {
        val key = it.simKey()
        WatchSim(it.getInt("slot"), key, simName(), root.usesShizuku(),
            current = { sim()?.simKey() == key }, gridReady = ::checkWatchGrid)
    }
    renderRecorder(source, this::showAccess)
    val recovery = card()
    heading(recovery, getString(R.string.watch_troubleshoot))
    paragraph(recovery, getString(R.string.watch_troubleshoot_note))
    listRow(recovery, R.drawable.ic_pulse, getString(R.string.watch_gateway), if (rootReady) simName() else getString(R.string.watch_connect_first)) {
        if (rootReady && sim() != null) readDiagnosis() else showAccess()
    }
    listRow(recovery, R.drawable.ic_phone, getString(R.string.watch_calling), getString(R.string.watch_settings_restore)) { open(Screen.CALLS) }
    listRow(recovery, R.drawable.ic_info, getString(R.string.watch_notifications), getString(R.string.watch_system_settings), this::configureNotifications)
    page.addView(recovery)
}

private fun MainActivity.checkWatchGrid(): Boolean {
    if (!Scenes.canLocate(this)) {
        requestLocation()
        return false
    }
    if (!getSystemService(LocationManager::class.java).isLocationEnabled) {
        showHelp(getString(R.string.watch_location_off), getString(R.string.watch_location_help))
        return false
    }
    return true
}
