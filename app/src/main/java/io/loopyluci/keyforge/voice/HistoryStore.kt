package io.loopyluci.keyforge.voice

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object HistoryStore {
    data class Entry(val id: String, val text: String, val timestampMs: Long)
    private fun file(context: Context) = File(context.filesDir, "history.json")

    @Synchronized
    fun load(context: Context): List<Entry> {
        val f = file(context); if (!f.isFile) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            val parsed = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val ts = o.optLong("ts")
                val text = o.optString("text")
                val id = o.optString("id").ifEmpty { UUID.randomUUID().toString() }
                Entry(id, text, ts)
            }
            // Migrate entries that predate the id field.
            val needsWrite = arr.length() > 0 && (0 until arr.length()).any {
                !arr.getJSONObject(it).has("id")
            }
            if (needsWrite) persist(context, parsed)
            parsed.sortedByDescending { it.timestampMs }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    fun append(context: Context, text: String) {
        val trimmed = text.trim(); if (trimmed.isEmpty()) return
        persist(context, listOf(Entry(UUID.randomUUID().toString(), trimmed, System.currentTimeMillis())) + load(context))
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        persist(context, load(context).filterNot { it.id == id })
    }

    @Synchronized
    fun clear(context: Context) { file(context).delete() }

    fun count(context: Context): Int = load(context).size

    private fun persist(context: Context, entries: List<Entry>) {
        val arr = JSONArray()
        entries.take(200).forEach { e ->
            arr.put(JSONObject().put("id", e.id).put("text", e.text).put("ts", e.timestampMs))
        }
        file(context).writeText(arr.toString())
    }
}