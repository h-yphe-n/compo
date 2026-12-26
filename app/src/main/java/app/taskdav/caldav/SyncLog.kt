package app.taskdav.caldav

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * Short history of the last syncs (time, outcome, plain-language summary and the technical details),
 * kept in a small file on the device so problems can be understood afterwards.
 */
object SyncLog {
    data class Entry(
        val time: Long,
        val mode: String,
        val ok: Boolean,
        val message: String,
        val details: List<String>,
        val durationMs: Long,
    )

    private const val MAX_ENTRIES = 100
    private const val MAX_DETAILS = 20
    private val lock = Any()
    private var file: File? = null

    fun init(context: Context) {
        file = File(context.applicationContext.filesDir, "sync_log.json")
    }

    fun add(entry: Entry) {
        synchronized(lock) {
            val f = file ?: return
            val all = (listOf(entry) + readLocked(f)).take(MAX_ENTRIES)
            runCatching { f.writeText(toJson(all).toString()) }
        }
    }

    /** Newest first. */
    fun load(): List<Entry> = synchronized(lock) { file?.let { readLocked(it) } ?: emptyList() }

    fun clear() {
        synchronized(lock) { runCatching { file?.delete() } }
    }

    /** The whole log as plain text, for copying or sharing. */
    fun asText(): String {
        val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
        return load().joinToString("\n\n") { e ->
            buildString {
                append(fmt.format(Date(e.time))).append("  ").append(e.mode).append("  ")
                append(if (e.ok) "OK" else "PROBLEM").append("  (").append(e.durationMs).append(" ms)\n")
                append(e.message)
                e.details.forEach { append("\n  - ").append(it) }
            }
        }
    }

    private fun readLocked(f: File): List<Entry> = runCatching {
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val d = o.optJSONArray("details")
            Entry(
                time = o.getLong("time"),
                mode = o.optString("mode"),
                ok = o.optBoolean("ok", true),
                message = o.optString("message"),
                details = if (d == null) emptyList() else List(d.length()) { d.getString(it) },
                durationMs = o.optLong("ms"),
            )
        }
    }.getOrDefault(emptyList())

    private fun toJson(list: List<Entry>): JSONArray {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject()
                    .put("time", e.time).put("mode", e.mode).put("ok", e.ok)
                    .put("message", e.message).put("ms", e.durationMs)
                    .put("details", JSONArray(e.details.take(MAX_DETAILS))),
            )
        }
        return arr
    }
}
