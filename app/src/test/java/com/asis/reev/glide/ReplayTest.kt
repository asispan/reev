package com.asis.reev.glide

import java.io.File
import org.junit.Test
import org.junit.Assume.assumeTrue

/** External replay fixture: one lowercase target followed by x,y pairs in key pitches. */
class ReplayTest {
    @Test fun replay() {
        val input = System.getenv("REEV_REPLAY")
        assumeTrue(input != null)
        if (System.getenv("REEV_JNI") != null) check(SwipeNative.enabled)
        val keys = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").flatMapIndexed { row, chars ->
            chars.mapIndexed { i, ch -> KeyCenter(ch, (10 - chars.length) / 2f + i + .5f, row + .5f, 1f, 1f) }
        }
        val words = File("src/main/assets/lexicon/words.tsv").readLines().mapNotNull {
            val t = it.split('\t')
            if (t.size > 1 && t[0].length >= 2 && t[0].all { c -> c in 'a'..'z' }) t[0] to t[1].toLong() else null
        }.take(30000)
        val t0 = System.nanoTime()
        val net = loadSwipeNet(System.getenv("FIT_GLIDE") == null) { File("src/main/assets", it).inputStream() }
        // Hinglish on, the harder setting for English.
        val lex = com.asis.reev.lm.Lexicon(File("src/main/assets/lexicon/words.tsv").inputStream(),
            File("src/main/assets/lexicon/bigrams.bin").inputStream(), File("src/main/assets/lexicon/contractions.tsv").inputStream())
        System.getenv("REEV_SPELL")?.split(',')?.forEach { lex.chosenSpellings[com.asis.reev.lm.Lexicon.spellingKey(it)] = it }
        val shapeOnly = System.getenv("REEV_SHAPE_ONLY") != null   // the 0.3.9 decoder, for before/after comparisons
        val decoder = GlideDecoder(keys, words, net.takeUnless { shapeOnly }, beyondEnglish = lex::beyondEnglish,
            spelling = lex::spelling, follows = lex::follows)
        System.getenv("FIT_GLIDE")?.let { dir ->
            val training = ThreadLocal<List<Pair<String,FloatArray>>>()
            decoder.featureSink = { training.set(it) }
            val pool = java.util.concurrent.ForkJoinPool(9)
            for (split in listOf("dev", "ranktrain")) {
                val lines = File(dir,"$split.txt").readLines()
                File(dir,"$split.features").bufferedWriter().use { out ->
                    pool.submit {
                        lines.parallelStream().forEach { line ->
                            val tokens = line.split(' ')
                            val n = (tokens.size-1)/2
                            training.remove()
                            decoder.decode(FloatArray(n) { tokens[2*it+1].toFloat() },FloatArray(n) { tokens[2*it+2].toFloat() },n)
                            val f = training.get()
                            if (f != null && f.size == 14) {
                                val row = f.joinToString(" ") { (word, values) -> (if (word == tokens[0]) "1 " else "0 ") + values.joinToString(" ") }
                                synchronized(out) { out.appendLine(row) }
                            }
                        }
                    }.get()
                }
            }
            pool.shutdown()
            return
        }
        val dump = System.getenv("REEV_DUMP")?.let { File(it).printWriter() }
        val ranks = ThreadLocal<List<Triple<String, Double, Float>>>()
        if (dump != null) decoder.rankSink = { ranks.set(it) }
        val startup = (System.nanoTime() - t0) / 1e6
        val times = mutableListOf<Long>()
        val hits = IntArray(5)
        val flags = System.getenv("REEV_FLAGS")?.let { File(it).readText() }
        val lines = File(input!!).readLines()
        check(flags == null || flags.length == lines.size)
        val starts = lines.indices.filter { it == 0 || flags?.get(it) != '1' } + lines.size
        val pool = java.util.concurrent.ForkJoinPool(if (lines.size > 10000) 8 else 1)
        pool.submit {
          starts.zipWithNext().parallelStream().forEach { (startIndex, endIndex) ->
           var last: String? = System.getenv("REEV_PREV")   // a fixed previous word for single-word recordings
           for (index in startIndex until endIndex) {
            val line = lines[index]
            val tokens = line.split(' ')
            val n = (tokens.size - 1) / 2
            val x = FloatArray(n) { tokens[2 * it + 1].toFloat() }
            val y = FloatArray(n) { tokens[2 * it + 2].toFloat() }
            val start = System.nanoTime()
            val result = decoder.decode(x, y, n, 5, last)
            last = result.firstOrNull()
            dump?.let { out -> synchronized(out) { out.appendLine("${tokens[0]}\t${result.joinToString(",")}\t" + ranks.get().orEmpty().joinToString(" ") { (w, s, c) -> "$w:$s:$c:${lex.unigram(w)}:${if (lex.beyondEnglish(w)) 1 else 0}" }) } }
            synchronized(times) {
                times.add(System.nanoTime() - start)
                for (i in hits.indices) if (lex.spelling(tokens.first()) in result.take(i + 1)) hits[i]++
            }
           }
          }
        }.get()
        pool.shutdown()
        dump?.close()
        check(times.size == lines.size)
        val warm = times.drop(minOf(50, times.size / 2)).sorted()
        println("REPLAY n=${times.size} hits=${hits.toList()} initMs=$startup medianMs=${warm[warm.size/2]/1e6} p95Ms=${warm[warm.size*95/100]/1e6}")
        check(shapeOnly || times.size < 700 || hits[0] * 100 > times.size * 92) { "First-choice accuracy fell below 92%: ${hits[0]}/${times.size}" }
    }
}
