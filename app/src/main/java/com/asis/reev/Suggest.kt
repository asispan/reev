package com.asis.reev

import android.content.Context
import com.asis.reev.lm.Lexicon
import java.util.concurrent.Executor

/**
 * Android wrapper around [Lexicon]: loads the language assets off the main thread and persists the
 * words the user teaches it. All language logic lives in Lexicon (unit-tested on the JVM).
 */
class Suggest(ctx: Context, loader: Executor) {
    @Volatile private var lex: Lexicon? = null
    private val sp = ctx.getSharedPreferences("reev_words", Context.MODE_PRIVATE)
    private val prefs = Prefs(ctx)
    // Settings → "Forget learned words" clears the store; drop the in-memory counts with it.
    private val clearListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key == null || p.all.isEmpty()) lex?.learned?.clear()
    }
    private val spellings = ctx.getSharedPreferences(SPELLINGS, Context.MODE_PRIVATE)
    private val spellingsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, _ ->
        if (p.all.isEmpty()) lex?.chosenSpellings?.clear()
    }

    init {
        sp.registerOnSharedPreferenceChangeListener(clearListener)
        spellings.registerOnSharedPreferenceChangeListener(spellingsListener)
        // Share the serial glide queue: the first swipe waits behind loading, never on the UI thread.
        loader.execute {
            val a = ctx.assets
            val l = Lexicon(a.open("lexicon/words.tsv"), a.open("lexicon/bigrams.bin"), a.open("lexicon/contractions.tsv"))
            sp.all.forEach { (k, v) -> (v as? Int)?.let { l.learned[k] = it.toLong() } }
            spellings.all.forEach { (k, v) -> (v as? String)?.let { l.chosenSpellings[k] = it } }
            l.hinglish = prefs.hinglish
            lex = l
            ready = true
        }
    }

    fun close() {
        sp.unregisterOnSharedPreferenceChangeListener(clearListener)
        spellings.unregisterOnSharedPreferenceChangeListener(spellingsListener)
    }

    @Volatile var ready = false
        private set

    fun setHinglish(on: Boolean) { lex?.hinglish = on }

    fun suggest(typed: String, prev: String?): List<String> = lex?.suggest(typed, prev) ?: emptyList()
    fun nextWords(prev: String): List<String> = lex?.nextWords(prev) ?: emptyList()
    fun autocorrect(typed: String, prev: String?): String? = lex?.autocorrect(typed, prev)
    fun retroCorrect(w1: String, w2: String): String? = lex?.retroCorrect(w1, w2)
    fun contractionsOf(plain: String): List<String> = lex?.contractionsOf(plain)?.map { it.form } ?: emptyList()
    fun isKnown(w: String) = lex?.isKnown(w) ?: false
    fun letterPrior(prefix: String): FloatArray? = lex?.letterPrior(prefix)
    fun glideVocab(limit: Int = 30000): List<Pair<String, Long>> = lex?.glideVocab(limit) ?: emptyList()
    fun hidden(w: String): Boolean = lex?.hidden(w) ?: false
    fun beyondEnglish(w: String): Boolean = lex?.beyondEnglish(w) ?: false
    fun spelling(w: String): String = lex?.spelling(w) ?: w
    fun otherSpelling(w: String, shown: List<String>): String? = lex?.otherSpelling(w, shown)
    fun follows(prev: String?, w: String): Double = lex?.follows(prev, w) ?: 0.0

    /** The user swapped a swiped word for another spelling of it: write it that way from now on. */
    fun respell(shown: String, picked: String) {
        val l = lex ?: return
        val word = l.norm(picked)
        val key = l.respelled(l.norm(shown), word) ?: return
        l.chosenSpellings[key] = word
        spellings.edit().putString(key, word).apply()
    }

    fun display(word: String, capFirst: Boolean, allCaps: Boolean): String =
        lex?.display(word, capFirst, allCaps) ?: word

    fun learn(word: String) {
        val l = lex ?: return
        val w = l.norm(word).trim { !it.isLetter() && it != '\'' }
        // Only plain words: no digits, symbols, emails or URLs, nothing long enough to be a token or ID.
        if (w.length < 2 || w.length > MAX_WORD || w.any { !it.isLetter() && it != '\'' }) return
        val n = (l.learned[w] ?: 0L) + 1
        l.learned[w] = n
        if (l.inDictionary(w)) return   // dictionary words are counted in memory only
        val ed = sp.edit().putInt(w, n.toInt())
        // Bounded store: evict the least-used words beyond MAX_STORED.
        val all = sp.all
        if (all.size >= MAX_STORED) all.entries.sortedBy { (it.value as? Int) ?: 0 }.take(all.size - MAX_STORED + 1).forEach { ed.remove(it.key) }
        ed.apply()
    }

    companion object {
        const val MAX_WORD = 24
        private const val SPELLINGS = "reev_spellings"
        const val MAX_STORED = 2000
        /** Words Reev has learned that aren't in its dictionary, most used first. */
        fun learnedWords(ctx: Context): List<String> = ctx.getSharedPreferences("reev_words", Context.MODE_PRIVATE).all.entries
            .map { it.key to ((it.value as? Int) ?: 0) }.sortedWith(compareBy({ -it.second }, { it.first })).map { it.first }

        /** Whether the user has picked a spelling over Reev's. */
        fun hasSpellings(ctx: Context): Boolean = ctx.getSharedPreferences(SPELLINGS, Context.MODE_PRIVATE).all.isNotEmpty()

        /** Deletes every word and spelling Reev has learned on this phone. */
        fun forgetAll(ctx: Context) {
            // Remove key by key: before Android 11, clear() doesn't notify the running keyboard, which would keep using them.
            for (name in listOf("reev_words", SPELLINGS)) ctx.getSharedPreferences(name, Context.MODE_PRIVATE).let { p ->
                p.edit().apply { p.all.keys.forEach { remove(it) } }.apply()
            }
        }
    }
}
