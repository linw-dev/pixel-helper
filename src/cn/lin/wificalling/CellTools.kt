package cn.lin.wificalling

import android.app.AlertDialog
import android.provider.Settings

internal fun MainActivity.showCellTools() {
    val body = column()
    listRow(body, R.drawable.ic_nav_cells, "长期采集", "回放与覆盖图") { open(Screen.WATCH) }
    heading(body, "单次采集时长")
    val picker = column()
    body.addView(picker)
    val durations = listOf(15, 30, 60)
    fun bind() {
        picker.removeAllViews()
        picker.addView(segments(durations.map { "$it 秒" }, durations.indexOf(cellOptions.sampleSeconds)) {
            sampleDuration(durations[it])
            bind()
        })
    }
    bind()
    val start = if (comparison.recording()) "下次采集使用新时长。" else "在趋势图下点「采集」开始。"
    paragraph(body, start + "有新测量的读取达到 60 次、离开小区页或进入后台会提前停止。")
    listRow(body, R.drawable.ic_clock, "刷新间隔", "${cellRefreshMs / 1000} 秒") {
        detailPanel?.dismiss()
        chooseCellInterval()
    }
    paragraph(body, "会记住你选择的间隔、采集时长、手动暂停状态、趋势指标和排序。暂停时也可以只读取一次。")
    separator(body)
    listRow(body, R.drawable.ic_calculator, "频点查询", "LTE / NR") { open(Screen.CALCULATOR) }
    listRow(body, R.drawable.ic_info, "监测说明", "数据口径") {
        showHelp("小区监测", "离页或进入后台会停止读取。系统可能返回缓存，时间标注为读取时的数据年龄。\n\n曲线只保留最近 60 秒的主服务 LTE 和 5G NR，超过 5 秒的旧测量和重复缓存不计入。NR 采用 SS 测量，LTE 的 SINR 取系统 RSSNR。\n\n服务信号属于所选 SIM。载波配置没有测量时间戳，列出的载波未必同时传输。\n\n点开小区可查看本次快照。质量分级只参考 RSRQ 和信噪比，不能推断实际网速。")
    }
    listRow(body, R.drawable.ic_settings, "位置设置", "系统设置") { openSystem(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }
    listRow(body, R.drawable.ic_tune, "恢复自动选择", "Android 扫描") {
        detailPanel?.dismiss()
        resetRadio()
    }
    addButton(body, "清空本次信号记录", false) {
        AlertDialog.Builder(this).setTitle("清空信号记录？")
            .setMessage("将清除本次趋势、采样和对比基准。自动监测开启时会从下一次读取重新开始。")
            .setNegativeButton("取消", null).setPositiveButton("清空") { _, _ ->
                detailPanel?.dismiss()
                clearMeasurements()
            }.show()
    }
    showPanel("小区工具", body)
}
