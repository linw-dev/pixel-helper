package cn.lin.wificalling

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Listening is passive. Only the foreground confirmation can change an interface. */
class WifiIpv6Tile : TileService() {
    private val bind = {
        val reading = WifiIpv6Service.reading
        val mode = WifiIpv6Service.mode(this)
        val known = reading.enabled.takeIf { mode != WifiIpv6Mode.SYSTEM }
        val label = getString(R.string.shortcut_ipv6)
        val source = if (mode == WifiIpv6Mode.LINKED) "联动" else "手动"
        val detail = when {
            reading.checking -> "核对中"
            reading.paused -> "已暂停"
            mode == WifiIpv6Mode.SYSTEM -> "跟随系统"
            known == null -> if (reading.warning) "待确认" else "$source · 等待网卡"
            else -> (if (reading.warning) "联动异常" else source) + if (known) " · 已开" else " · 已关"
        }
        qsTile?.apply {
            state = if (known == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = detail
            contentDescription = "$label，$detail"
            stateDescription = detail
            updateTile()
        }
        Unit
    }

    override fun onStartListening() {
        WifiIpv6Service.listeners.add(bind)
        bind()
    }

    override fun onStopListening() {
        WifiIpv6Service.listeners.remove(bind)
    }

    override fun onClick() {
        if (isLocked) unlockAndRun(this::openControl) else openControl()
    }

    @Suppress("DEPRECATION")
    private fun openControl() {
        val intent = Intent(this, MainActivity::class.java).setAction(REQUEST_SWITCH)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        const val REQUEST_SWITCH = "cn.lin.wificalling.CONFIRM_WIFI_SWITCH"
    }
}

internal fun MainActivity.requestWifiTile() {
    val statusBar = getSystemService(StatusBarManager::class.java)
    statusBar.requestAddTileService(ComponentName(this, WifiIpv6Tile::class.java),
        getString(R.string.shortcut_ipv6), Icon.createWithResource(this, R.drawable.ic_wifi), mainExecutor) { result ->
        if (isDestroyed || isFinishing) return@requestAddTileService
        when (result) {
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> message("已添加 Wi-Fi IPv6，长按磁贴可打开控制页。", false)
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> message("Wi-Fi IPv6 已在快捷设置中。", false)
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> message("未添加磁贴，仍可在下拉面板中手动添加。", false)
            else -> showError("系统未完成添加，可在下拉面板点编辑，找到 Wi-Fi IPv6。")
        }
    }
}
