package com.asis.reev.stt

import org.json.JSONArray
import org.json.JSONObject

/** Builds the text of one dictation from tinyasr's session events (see include/tinyasr.h, "Live audio"). */
class TinyTranscript {
    private val committed = StringBuilder()
    private var open = ""

    /** Everything heard so far: the final words, then the ones that can still change. */
    val text: String get() = StringBuilder(committed).also { join(it, open) }.toString().trim()

    /** Applies a JSON array of events. Returns true if [text] may have changed. */
    fun apply(json: String): Boolean {
        val events = JSONArray(json)
        var changed = false
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            when (e.optString("type")) {
                "commit" -> { append(committed, e.optJSONArray("words")); open = ""; changed = true }
                "replace" -> { committed.setLength(0); append(committed, e.optJSONArray("words")); open = ""; changed = true }
                "partial" -> {
                    open = StringBuilder().also { append(it, e.optJSONArray("open")); append(it, e.optJSONArray("tail")) }.toString()
                    changed = true
                }
            }
        }
        return changed
    }

    private fun append(out: StringBuilder, words: JSONArray?) {
        for (i in 0 until (words?.length() ?: 0)) {
            val w: JSONObject = words!!.getJSONObject(i)
            // "join": written without a space before it.
            if (w.optBoolean("join")) out.append(w.optString("text")) else join(out, w.optString("text"))
        }
    }

    private fun join(out: StringBuilder, s: String) {
        if (s.isEmpty()) return
        if (out.isNotEmpty() && !out.last().isWhitespace()) out.append(' ')
        out.append(s)
    }
}
