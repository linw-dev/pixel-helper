package cn.lin.wificalling

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

private val Context.watchPrefs get() = getSharedPreferences("watch-history", Context.MODE_PRIVATE)

internal var Context.keptWatch: Long?
    get() = watchPrefs.getLong("baseline", -1).takeUnless { it == -1L }
    set(at) {
        val editor = watchPrefs.edit()
        if (at == null) editor.remove("baseline") else editor.putLong("baseline", at)
        editor.apply()
    }

/** Append one reduced sample at a time, so an interrupted long session can still be replayed. */
internal class WatchArchive(private val directory: File, private val words: WatchText) {
    constructor(context: Context) : this(File(context.filesDir, "coverage"), context.watchText)

    private val limit = 8
    private fun file(at: Long) = File(directory, "$at.jsonl")

    private fun entries(kept: Long?): List<File> {
        val baseline = kept?.let(::file)
        return directory.listFiles().orEmpty().filter { it.extension == "jsonl" }
            .sortedWith(compareByDescending<File> { it == baseline }.thenByDescending { it.name })
            .also { summaries.keys.retainAll(it) }
    }

    private fun replacements(kept: Long?) = entries(kept).drop(limit - 1)

    fun start(config: WatchConfig, point: JSONObject, kept: Long?) {
        directory.mkdirs()
        // Choose from old sessions only, even if the device clock moved backwards.
        val remove = replacements(kept)
        val pending = File(directory, "first.tmp")
        try {
            pending.writeText("${config.json()}\n$point\n")
            Files.move(pending.toPath(), file(config.at).toPath())
        } finally {
            pending.delete()
        }
        remove.forEach { it.delete() }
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

    fun nextRemovals(kept: Long?) = replacements(kept).mapNotNull(::summary)

    fun sessions(kept: Long?) = entries(kept).mapNotNull(::summary)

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
