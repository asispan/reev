package com.asis.reev.lm

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** One letter after a very common word has thousands of candidates; ranking them once froze the keyboard mid-typing. */
class SuggestSpeedTest {
    @Test fun firstLetterAfterCommonWordIsFast() {
        val d = listOf("src/main/assets/lexicon", "app/src/main/assets/lexicon").first { File(it, "words.tsv").exists() }
        val lex = Lexicon(File("$d/words.tsv").inputStream(), File("$d/bigrams.bin").inputStream(), File("$d/contractions.tsv").inputStream())
        for (c in 'a'..'z') lex.suggest("$c", "the")   // warm up
        val t = System.nanoTime()
        for (c in 'a'..'z') lex.suggest("$c", "the")
        val ms = (System.nanoTime() - t) / 1_000_000
        // About 30 ms on a laptop; the old ranking took over a second.
        assertTrue("26 suggestions took $ms ms", ms < 400)
    }
}
