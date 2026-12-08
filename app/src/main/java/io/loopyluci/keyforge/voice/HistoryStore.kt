package io.loopyluci.keyforge.voice

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object HistoryStore {
    data class Entry(val text: String, val timestampMs: Long)
    private fun file(context: Context) = File(context.filesDir, "history.json")
    @Synchronized fun load(context: Context): List<Entry> {
        val f = file(context); if (!f.isFile) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i -> val o = arr.getJSONObject(i); Entry(o.optString("text"), o.optLong("ts")) }.sortedByDescending { it.timestampMs }
        } catch (e: Exception) { emptyList() }
    }
    @Synchronized fun append(context: Context, text: String) {
        val trimmed = text.trim(); if (trimmed.isEmpty()) return
        val entries = (listOf(Entry(trimmed, System.currentTimeMillis())) + load(context)).take(200)
        val arr = JSONArray()
        entries.forEach { e -> arr.put(JSONObject().put("text", e.text).put("ts", e.timestampMs)) }
        file(context).writeText(arr.toString())
    }
    @Synchronized fun clear(context: Context) { file(context).delete() }
    fun count(context: Context): Int = load(context).size
}
