package com.asis.reev.glide

import com.asis.reev.lm.Lexicon
import java.io.File
import kotlin.math.hypot
import kotlin.random.Random
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The swipe model learned from English prompts only. Synthetic, noisy, corner-cutting swipes check that Hinglish
 * is not traded away for English. This compares decoders; it does not estimate accuracy on real Hinglish swipes.
 */
class HinglishGlideTest {
    private val assets = File("src/main/assets")
    private val keys = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").flatMapIndexed { row, chars ->
        chars.mapIndexed { i, ch -> KeyCenter(ch, (10 - chars.length) / 2f + i + .5f, row + .5f, 1f, 1f) }
    }
    private val byChar = keys.associateBy { it.ch }
    private val net by lazy { loadSwipeNet { File(assets, it).inputStream() } }

    private fun lexicon() = Lexicon(File(assets, "lexicon/words.tsv").inputStream(),
        File(assets, "lexicon/bigrams.bin").inputStream(), File(assets, "lexicon/contractions.tsv").inputStream())

    private fun words(tag: String, n: Int) = File(assets, "lexicon/words.tsv").readLines().map { it.split('\t') }
        .filter { it.size > 2 && it[2] == tag && it[0].length >= 3 && it[0].all { c -> c in 'a'..'z' } }.take(n).map { it[0] }

    private fun swipe(word: String, rnd: Random): Pair<FloatArray, FloatArray> {
        fun noise() = (rnd.nextFloat() + rnd.nextFloat() - 1f) * .45f
        val pts = word.map { val k = byChar.getValue(it); (k.x + noise()) to (k.y + noise() * .8f) }
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        for (i in 1 until pts.size) {
            val (x0, y0) = pts[i - 1]; val (x1, y1) = pts[i]
            val steps = (hypot(x1 - x0, y1 - y0) / .15f).toInt().coerceAtLeast(2)
            for (s in 0 until steps) { xs += x0 + (x1 - x0) * s / steps; ys += y0 + (y1 - y0) * s / steps }
        }
        xs += pts.last().first; ys += pts.last().second
        // A moving average rounds the turns; the first and last samples stay put.
        fun smooth(v: List<Float>) = FloatArray(v.size) { i ->
            val r = minOf(2, i, v.size - 1 - i); (i - r..i + r).map { v[it] }.average().toFloat()
        }
        return smooth(xs) to smooth(ys)
    }

    private fun score(decoder: GlideDecoder, words: List<String>, previous: String? = null, spelling: (String) -> String): Pair<Int, Int> {
        val rnd = Random(5); var top1 = 0; var top3 = 0
        for (w in words) repeat(3) {
            val (x, y) = swipe(w, rnd)
            val r = decoder.decode(x, y, x.size, 3, previous).map(spelling)
            if (r.firstOrNull() == spelling(w)) top1++
            if (spelling(w) in r) top3++
        }
        return top1 to top3
    }

    @Test fun hinglishIsNotTradedForEnglish() {
        val lex = lexicon(); val vocab = lex.glideVocab()
        val old = GlideDecoder(keys, vocab); val new = GlideDecoder(keys, vocab, net, lex::hidden, lex::beyondEnglish, lex::spelling, lex::follows)
        val report = listOf("h", "e", "eh").associateWith { tag ->
            val w = words(tag, 250); Triple(score(old, w, null, lex::spelling), score(new, w, null, lex::spelling), w.size * 3)
        }
        val following = score(new, words("h", 250), "mujhe", lex::spelling)
        println("HINGLISH shape-only/network (top1, top3)/n: $report after a Hinglish word: $following")
        val (before, after, _) = report.getValue("h")
        assertTrue("Hinglish top-1 fell: $before -> $after", after.first >= before.first * .97)
        assertTrue("Hinglish top-3 fell: $before -> $after", after.second >= before.second * .97)
        assertTrue("Hinglish after Hinglish fell: $before -> $following", following.first >= before.first * .97)
    }

    @Test fun hinglishToggleHidesWordsFromTheSwipeLists() {
        val lex = lexicon().apply { hinglish = false }
        val decoder = GlideDecoder(keys, lex.glideVocab(), net, lex::hidden)
        val rnd = Random(9)
        for (w in words("h", 300)) {
            val (x, y) = swipe(w, rnd)
            for (r in decoder.decode(x, y, x.size, 5)) assertFalse("$r is hidden", lex.hidden(r))
        }
    }

    /** The networks expect a pause on doubled letters, which nobody makes for these. */
    @Test fun everydayDoubledLetterWordsAreRead() {
        val lex = lexicon()
        val decoder = GlideDecoder(keys, lex.glideVocab(), net, lex::hidden, lex::beyondEnglish, lex::spelling, lex::follows)
        for (w in "aaj aap baat haan haath jaana kaam naam paas raat saal".split(' ')) {
            val rnd = Random(5)
            val right = (1..5).count { val (x, y) = swipe(w, rnd); decoder.decode(x, y, x.size, 3).first() == w }
            assertTrue("$w was read $right times in 5", right >= 3)
        }
    }
}
