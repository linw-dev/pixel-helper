package cn.lin.wificalling

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Append one reduced sample at a time, so an interrupted long session can still be replayed. */
internal class WatchArchive(context: Context) {
    private val limit = 8
    private val directory = File(context.filesDir, "coverage")
    private val words = context.watchText
    private fun files() = directory.listFiles().orEmpty().filter { it.extension == "jsonl" }
        .sortedByDescending { it.name }
    private fun file(at: Long) = File(directory, "$at.jsonl")

    fun start(config: WatchConfig) {
        directory.mkdirs()
        file(config.at).writeText(config.json().toString() + "\n")
        files().drop(limit).forEach { it.delete() }
    }

    fun append(config: WatchConfig, point: JSONObject) =
        file(config.at).appendText(point.toString() + "\n")

    data class Summary(val config: WatchConfig, val marks: Int, val size: Long) {
        var overview: NetworkOverview? = null
    }
    private val summaries = mutableMapOf<File, Summary>()

    // Archives are append-only. Reuse unchanged summaries for History and Compare in this activity.
    private fun summary(entry: File): Summary? {
        val size = entry.length()
        return summaries[entry]?.takeIf { it.size == size } ?: runCatching {
            entry.bufferedReader().use { reader ->
                val config = WatchConfig.parse(JSONObject(reader.readLine()))
                // Only parse candidate marks. An interrupted line is ignored as in read().
                val marks = reader.lineSequence().count { line ->
                    line.contains("\"marked_ms\"") && runCatching { JSONObject(line).getLong("marked_ms") }.isSuccess
                }
                Summary(config, marks, size).also { summaries[entry] = it }
            }
        }.getOrNull()
    }

    private fun entries() = files().also { summaries.keys.retainAll(it) }

    fun nextRemoval() = entries().getOrNull(limit - 1)?.let(::summary)

    fun sessions() = entries().mapNotNull(::summary)

    fun overviews(entries: List<Summary>) = entries.mapNotNull { entry ->
        entry.overview ?: read(entry.config.at)?.let { NetworkOverview(it) }?.also { entry.overview = it }
    }

    fun read(at: Long): WatchLog? {
        val entry = file(at)
        if (!entry.isFile) return null
        return entry.bufferedReader().use { reader ->
            val history = WatchLog(WatchConfig.parse(JSONObject(reader.readLine())), words)
            for (line in reader.lineSequence()) {
                runCatching { history.readRecord(JSONObject(line)) }
            }
            history
        }
    }

    fun delete(config: WatchConfig) {
        check(WatchService.current?.at != config.at) { "请先结束采集。" }
        check(file(config.at).delete()) { "删除失败，请重新打开记录。" }
        summaries.remove(file(config.at))
    }
}
