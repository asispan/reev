package com.asis.reev

import android.content.Context
import android.content.SharedPreferences
import com.asis.reev.stt.LocalLang
import com.asis.reev.stt.LocalModel

/** Engine ids. LOCAL runs the on-device model picked in [Prefs.localModel]. */
enum class Engine(val id: String, val title: String, val short: String) {
    LOCAL("local", "On-device model", "On-device"),
    ELEVENLABS("elevenlabs", "ElevenLabs Scribe", "ElevenLabs"),
    SARVAM("sarvam", "Sarvam", "Sarvam"),
    SMALLEST("smallest", "Smallest AI Pulse", "Smallest"),
    CARTESIA("cartesia", "Cartesia Ink", "Cartesia");

    companion object {
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: LOCAL
    }
}

class Prefs(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences("reev", Context.MODE_PRIVATE)

    var engine: Engine
        get() = Engine.from(sp.getString("engine", Engine.LOCAL.id))
        set(v) {
            val ed = sp.edit().putString("engine", v.id)
            if (v != Engine.LOCAL) ed.putString("cloud_engine", v.id)
            ed.apply()
        }

    /**
     * The cloud provider used when dictation is switched to "API keys": the last one picked, else the first
     * with a key saved, else Sarvam. Switching between on-device and cloud only changes [engine]; the
     * downloaded model and the saved keys are left alone.
     */
    val cloudEngine: Engine
        get() = Engine.from(sp.getString("cloud_engine", null)).takeIf { it != Engine.LOCAL }
            ?: Engine.entries.firstOrNull { it != Engine.LOCAL && apiKey(it).isNotEmpty() }
            ?: Engine.SARVAM

    /**
     * API keys are stored encrypted (see [KeyVault]) under "ekey_<engine>". A plaintext "key_<engine>" left by
     * an older build or by tools/inject_keys.py is encrypted on first read and the plaintext removed.
     */
    fun apiKey(e: Engine): String = synchronized(KEY_LOCK) {
        val field = "ekey_${e.id}"
        sp.getString(field, null)?.let { blob ->
            val k = KeyVault.decrypt(blob, field)
            if (k == null) sp.edit().remove(field).commit()   // unrecoverable: drop it, the user re-enters the key
            return@synchronized k?.trim() ?: ""
        }
        val legacy = sp.getString("key_${e.id}", null)?.trim()
        if (legacy.isNullOrEmpty()) return@synchronized ""
        // Migrate in one transaction: encrypted copy in, plaintext out.
        val ok = sp.edit().putString(field, KeyVault.encrypt(legacy, field)).remove("key_${e.id}").commit()
        if (ok) legacy else ""
    }

    fun setApiKey(e: Engine, v: String): Unit = synchronized(KEY_LOCK) {
        val t = v.trim()
        val field = "ekey_${e.id}"
        val ed = sp.edit().remove("key_${e.id}")
        if (t.isEmpty()) ed.remove(field) else ed.putString(field, KeyVault.encrypt(t, field))
        ed.commit()
    }

    companion object {
        /** Process-wide: the IME and the settings screen each hold their own Prefs instance. */
        private val KEY_LOCK = Any()
        const val AI_FIELD = "ekey_ai"
    }

    var haptics: Boolean
        get() = sp.getBoolean("haptics", true)
        set(v) = sp.edit().putBoolean("haptics", v).apply()

    var sound: Boolean
        get() = sp.getBoolean("sound", false)
        set(v) = sp.edit().putBoolean("sound", v).apply()

    var autoCap: Boolean
        get() = sp.getBoolean("autocap", true)
        set(v) = sp.edit().putBoolean("autocap", v).apply()

    var doubleSpacePeriod: Boolean
        get() = sp.getBoolean("dsp", true)
        set(v) = sp.edit().putBoolean("dsp", v).apply()

    /** Tap mic -> start recording right away (hands-free latch) instead of waiting for a hold. On unless turned off. */
    var autoStartVoice: Boolean
        get() = sp.getBoolean("autostart_voice", true)
        set(v) = sp.edit().putBoolean("autostart_voice", v).apply()

    /** End hands-free dictation by itself after 1–5 seconds of silence, set automatically from the total speech detected so far. */
    var autoStopSilence: Boolean
        get() = sp.getBoolean("autostop_silence", true)
        set(v) = sp.edit().putBoolean("autostop_silence", v).apply()

    var removeFillers: Boolean
        get() = sp.getBoolean("remove_fillers", true)
        set(v) = sp.edit().putBoolean("remove_fillers", v).apply()

    var autocorrect: Boolean
        get() = sp.getBoolean("autocorrect", true)
        set(v) = sp.edit().putBoolean("autocorrect", v).apply()

    var localModel: String
        get() = sp.getString("local_model", "parakeet-ultra") ?: "parakeet-ultra"
        set(v) = sp.edit().putString("local_model", v).apply()

    /** Language spoken to the on-device model; only for models that need to be told (see [LocalModel.langs]). */
    var localLang: String?
        get() = sp.getString("local_lang", null)
        set(v) = sp.edit().putString("local_lang", v).apply()

    /** The on-device model in use, with its language. The language is null for models that work it out themselves. */
    val localChoice: Pair<LocalModel, LocalLang?>
        get() = LocalModel.from(localModel).let { m -> m to (m.langs.firstOrNull { it.code == localLang } ?: m.langs.firstOrNull()) }

    /** Short name of the engine in use, for the history list. */
    val engineShort: String get() = if (engine == Engine.LOCAL) LocalModel.from(localModel).short else engine.short

    /** "system" | "light" | "dark" */
    var theme: String
        get() = sp.getString("theme", "system") ?: "system"
        set(v) = sp.edit().putString("theme", v).apply()

    var glideTyping: Boolean
        get() = sp.getBoolean("glide", true)
        set(v) = sp.edit().putBoolean("glide", v).apply()

    /** Hinglish (romanised Hindi) words in suggestions, autocorrect and glide. */
    var hinglish: Boolean
        get() = sp.getBoolean("hinglish", true)
        set(v) = sp.edit().putBoolean("hinglish", v).apply()

    /** Fix the previous word once the next one is typed ("well see" -> "we'll see"). */
    var contextFix: Boolean
        get() = sp.getBoolean("context_fix", true)
        set(v) = sp.edit().putBoolean("context_fix", v).apply()

    /** True once the user has chosen [autoStartVoice] either way. */
    val autoStartVoiceChosen: Boolean get() = sp.contains("autostart_voice")

    /** Keep copied text and images for an hour. Off (the default) means the clipboard is never read. */
    var clipboard: Boolean
        get() = sp.getBoolean("clipboard", false)
        set(v) = sp.edit().putBoolean("clipboard", v).apply()

    /** Offer a fresh copy above the keys. Only matters while [clipboard] is on. */
    var clipSuggest: Boolean
        get() = sp.getBoolean("clip_suggest", true)
        set(v) = sp.edit().putBoolean("clip_suggest", v).apply()

    /** Copy time of the last system clip looked at, so each copy is saved (or skipped) once. */
    var clipSeen: Long
        get() = sp.getLong("clip_seen", 0L)
        set(v) = sp.edit().putLong("clip_seen", v).apply()

    var recentEmoji: String
        get() = sp.getString("recent_emoji", "😂 ❤️ 👍 🙏 😊 🔥 😍 🎉") ?: ""
        set(v) = sp.edit().putString("recent_emoji", v).apply()

    /** Space before a dictation that starts mid-sentence, and the mirror of smart capitalisation. */
    var smartSpacing: Boolean
        get() = sp.getBoolean("smart_spacing", true)
        set(v) = sp.edit().putBoolean("smart_spacing", v).apply()

    /** First successful dictation already happened; the practice hint is not shown again. */
    var practiced: Boolean
        get() = sp.getBoolean("practiced", false)
        set(v) = sp.edit().putBoolean("practiced", v).apply()

    /** Keep transcripts in the history list. Off (the default) means nothing is written. */
    var historyEnabled: Boolean
        get() = sp.getBoolean("history", false)
        set(v) = sp.edit().putBoolean("history", v).apply()

    /** Sticky mode chosen from the voice panel; null means "pick by app". */
    var modeOverride: String?
        get() = sp.getString("mode_override", null)
        set(v) = sp.edit().putString("mode_override", v).apply()

    /** OpenAI-compatible endpoint used by modes with a prompt. Empty model or key means local only. */
    var aiBase: String
        get() = sp.getString("ai_base", "https://api.openai.com/v1") ?: ""
        set(v) = sp.edit().putString("ai_base", v.trim()).apply()

    var aiModel: String
        get() = sp.getString("ai_model", "") ?: ""
        set(v) = sp.edit().putString("ai_model", v.trim()).apply()

    /** Encrypted like the STT keys, under one shared "ekey_ai" slot. */
    var aiKey: String
        get() = synchronized(KEY_LOCK) {
            val blob = sp.getString(AI_FIELD, null) ?: return ""
            KeyVault.decrypt(blob, AI_FIELD)?.trim() ?: ""
        }
        set(v) {
            synchronized(KEY_LOCK) {
                val t = v.trim()
                val ed = sp.edit()
                if (t.isEmpty()) ed.remove(AI_FIELD) else ed.putString(AI_FIELD, KeyVault.encrypt(t, AI_FIELD))
                ed.apply()
            }
        }
}
