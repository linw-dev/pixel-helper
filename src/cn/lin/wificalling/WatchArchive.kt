package cn.lin.wificalling

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Append one reduced sample at a time, so an interrupted long session can still be replayed. */
internal class WatchArchive(context: Context) {
    private val directory = File(context.filesDir, "coverage")
    private val words = context.watchText
    private fun files() = directory.listFiles().orEmpty().filter { it.extension == "jsonl" }
        .sortedByDescending { it.name }
    private fun file(at: Long) = File(directory, "$at.jsonl")

    fun start(config: WatchConfig) {
        directory.mkdirs()
        file(config.at).writeText(config.json().toString() + "\n")
        files().drop(8).forEach { it.delete() }
    }

    fun append(config: WatchConfig, point: JSONObject) =
        file(config.at).appendText(point.toString() + "\n")

    fun sessions(): List<WatchConfig> = files().mapNotNull { entry ->
        runCatching { entry.bufferedReader().use { WatchConfig.parse(JSONObject(it.readLine())) } }.getOrNull()
    }

    fun read(config: WatchConfig) = WatchLog(config, words).also { history ->
        file(config.at).useLines { lines ->
            for (line in lines.drop(1)) {
                val point = runCatching { WatchPoint(JSONObject(line)) }.getOrNull() ?: continue
                history.add(point)
            }
        }
    }

    fun delete(config: WatchConfig) {
        check(WatchService.current?.at != config.at) { "请先结束采集。" }
        check(file(config.at).delete()) { "删除失败，请重新打开记录。" }
    }
}
