/*
 * Glide (gesture/swipe) typing decoder for Reev.
 *
 * Adapted from FlorisBoard's StatisticalGlideTypingClassifier
 * (https://github.com/florisboard/florisboard)
 * Copyright (C) 2025 The FlorisBoard Contributors
 * which is based on Étienne Desticourt's statistical gesture classifier for AnySoftKeyboard
 * (https://github.com/AnySoftKeyboard/AnySoftKeyboard/pull/1870), following the SHARK2 shape+location approach.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in
 * compliance with the License. You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 * Unless required by applicable law or agreed to in writing, software distributed under the License is
 * distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *
 * Modified for Reev, 2026: Kotlin port; replaced rigid scoring with elastic template matching.
 */
package com.asis.reev.glide

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/** Centre of a letter key in keyboard-view pixels. */
data class KeyCenter(val ch: Char, val x: Float, val y: Float, val w: Float, val h: Float)

class GlideDecoder(keys: List<KeyCenter>, words: List<Pair<String, Long>>, private val net: SwipeNet? = null,
                   private val hidden: (String) -> Boolean = { false },
                   private val beyondEnglish: (String) -> Boolean = { false },
                   private val spelling: (String) -> String = { it },
                   private val follows: (String?, String) -> Double = { _, _ -> 0.0 }) {
    private companion object {
        const val SAMPLES = 32
        const val BAND = 4
        const val FINALISTS = 64
        /** The networks learned from English prompts and undervalue every other word by about this much. */
        const val HINGLISH = 3.0
        const val HINGLISH_AFTER_ENGLISH = 1.0
        /** Weight of the keyboard's own word pairs, which unlike the networks' include Hinglish. */
        const val FOLLOWS = .6
    }

    // Measure errors in key pitches: vertical misses are larger on tall portrait keys.
    private val width = keys.first().w
    private val height = keys.first().h
    private val centers = keys.associate { it.ch to (it.x / width to it.y / height) }
    private val origin = centers['q']
    private class Template(val word: String, val path: FloatArray, val length: Float, val prior: Float, val bonus: Double)
    private val templates = HashMap<String, Template>()
    private val baseFreq = words.toMap()
    /** Prompt counts know no Hinglish, slang or learned words; the keyboard's own frequencies stand in for them. */
    private fun seen(word: String): Long =
        if (net == null) 0L else maxOf(net.counts[word] ?: 0L, (baseFreq[word] ?: 0L) / 490)
    internal var featureSink: ((List<Pair<String, FloatArray>>) -> Unit)? = null
    /** Every finalist with its score and shape cost, for tuning. */
    internal var rankSink: ((List<Triple<String, Double, Float>>) -> Unit)? = null
    private fun bonus(word: String, seen: Long, frequency: Long): Double =
        1.3 * ln(seen + .15) + .35 * ln(frequency.coerceAtLeast(400) / 400.0) +
            1.5 * word.length + if (seen == 0L) 1.0 else 0.0
    private val buckets = Array(26 * 26) { ArrayList<Template>() }

    init {
        val lexicon = words.toMap(LinkedHashMap())
        net?.counts?.keys?.forEach { if (!hidden(it)) lexicon.putIfAbsent(it, 0L) }
        for ((word, frequency) in lexicon) {
            if (word.length < 2 || word.any { it !in 'a'..'z' || it !in centers }) continue
            val path = FloatArray(word.length * 2)
            for ((i, c) in word.withIndex()) {
                val key = centers.getValue(c)
                path[2 * i] = key.first
                path[2 * i + 1] = key.second
            }
            val length = length(path)
            if (length == 0f) continue
            val seen = seen(word)
            val prior = .045f * ln((frequency + 400L * seen).coerceAtLeast(1).toFloat())
            val bonus = bonus(word, seen, frequency)
            val template = Template(word, sample(path, length), length, prior, bonus)
            if (net != null) templates[word] = template
            buckets[(word.first() - 'a') * 26 + (word.last() - 'a')].add(template)
        }
    }

    private class Scored(val template: Template, val cost: Float, val bias: Float)

    /** Soft endpoints, cheap whole-path pruning, then elastic matching of the best shapes. */
    fun decode(xs: FloatArray, ys: FloatArray, n: Int, max: Int = 5, previous: String? = null): List<String> {
        if (n < 2 || max <= 0) return emptyList()
        val points = FloatArray(n * 2)
        for (i in 0 until n) {
            points[2 * i] = xs[i] / width
            points[2 * i + 1] = ys[i] / height
        }
        val length = length(points)
        if (length <= 0f) return emptyList()
        val trace = sample(points, length)
        val shortlist = PriorityQueue<Scored>(compareByDescending { it.cost })
        val limit = maxOf(max, FINALISTS)
        for ((first, start) in centers) {
            val down = distance(trace[0] - start.first, trace[1] - start.second)
            if (down > (if (net == null) 2.25f else 4f)) continue
            for ((last, end) in centers) {
                val up = distance(trace[trace.size - 2] - end.first, trace.last() - end.second)
                if (up > (if (net == null) 2.89f else 5f)) continue
                for (candidate in buckets[(first - 'a') * 26 + (last - 'a')]) {
                    val delta = abs(length - candidate.length)
                    if (delta > 3f + (if (net == null) .55f else .8f) * candidate.length) continue
                    val bias = .29f * down + .17f * up - candidate.prior
                    var error = 0f
                    for (i in trace.indices step 4) error += squaredError(trace, i, candidate.path, i)
                    val cost = error * 2 / SAMPLES + bias
                    if (shortlist.size >= limit) {
                        if (cost >= shortlist.peek().cost) continue
                        shortlist.remove()
                    }
                    shortlist.add(Scored(candidate, cost, bias))
                }
            }
        }
        val row = FloatArray(SAMPLES + 1)
        val geometric = shortlist.map { it.template.word to (it.bias + elastic(trace, it.template.path, row)) }
            .sortedBy { it.second }
        if (net == null || origin == null || n < 5) return spell(geometric.map { it.first }, max)
        for (i in points.indices step 2) {
            points[i] += .5f - origin.first
            points[i+1] += .5f - origin.second
        }
        val p = net.probabilities(points)
        val costs = geometric.toMap(LinkedHashMap())
        val other = net.alternate?.probabilities(points)
        val timed = if (n >= 12) net.timed?.probabilities(points) else null
        val proposals = net.propose(p) + (other?.let { net.propose(it) } ?: emptyList()) +
            (timed?.let { net.propose(it) } ?: emptyList())
        for (word in proposals) {
            if (word in costs || hidden(word)) continue
            val t = templates[word] ?: run {
                val raw = FloatArray(word.length*2)
                for ((i,c) in word.withIndex()) {
                    val key = centers[c] ?: return@run null
                    raw[2*i] = key.first; raw[2*i+1] = key.second
                }
                val len = length(raw)
                Template(word, sample(raw,len), len, .24f, bonus(word, 0, 0))
            } ?: continue
            val down = squaredError(trace, 0, t.path, 0)
            val up = squaredError(trace, trace.size-2, t.path, trace.size-2)
            costs[word] = .29f * down + .17f * up - t.prior + elastic(trace, t.path, row)
        }
        val names = costs.keys.toList()
        val traced = names.map(::traced)
        val scores = net.score(p, traced)
        val secondary = other?.let { net.score(it, traced) }
        val timeScores = timed?.let { net.score(it, traced) }
        val combined = DoubleArray(names.size) {
            val word = names[it]
            val neural = if (secondary == null) scores[it] else .6*scores[it] + .4*secondary[it]
            val blend = if (timeScores == null) neural else .65 * neural + .35 * timeScores[it]
            blend - 3 * minOf(costs.getValue(word), 1.2f) + (templates[word]?.bonus ?: bonus(word, 0, 0)) -
                1.5 * (word.length - traced[it].length)
        }
        val ranked = names.indices.sortedByDescending { combined[it] }.take(14)
        // names starts with the geometric shortlist, best first.
        val top = ranked + (0 until minOf(3, geometric.size)).filter { it !in ranked && beyondEnglish(names[it]) }
        val features = top.map { i ->
            val word = names[i]
            val a = scores[i].toFloat()
            val b = secondary?.get(i)?.toFloat() ?: a
            val temporalScore = timeScores?.get(i)?.toFloat() ?: (a+b)/2
            val freq = ln(1f + (baseFreq[word] ?: 0))
            val count = ln(1f + seen(word))
            val cost = costs.getValue(word)
            val path = traced[i].map { centers.getValue(it) }
            val down = distance(trace[0]-path.first().first,trace[1]-path.first().second)
            val up = distance(trace[trace.size-2]-path.last().first,trace.last()-path.last().second)
            var ideal = 0f; var doubles = 0f; var far = 0f; var sum = 0f
            for ((j,key) in path.withIndex()) {
                if (j > 0) {
                    val d = sqrt(distance(path[j-1].first-key.first,path[j-1].second-key.second))
                    ideal += d
                    if (d == 0f) doubles++
                }
                var best = Float.MAX_VALUE
                for (k in trace.indices step 2) best = minOf(best,distance(trace[k]-key.first,trace[k+1]-key.second))
                sum += best; far = maxOf(far,best)
            }
            val l = path.size.toFloat()
            word to floatArrayOf(a,b,(a+b)/2,combined[i].toFloat(),freq,count,cost,l,down,up,ideal,length,length-ideal,
                length/ideal.coerceAtLeast(.1f),doubles,far,sum/l,n.toFloat(),a/l,b/l,n/l,cost+.045f*ln(1f+(baseFreq[word]?:0)+400f*seen(word)),
                temporalScore,temporalScore/l)
        }
        featureSink?.invoke(features.take(14))
        val final = features.mapIndexed { j, (word, values) ->
            val learned = net.calibration?.score(values, features.first().second) ?: 0f
            word to (learned + .15 * combined[top[j]] + .65 * net.context(previous, word) + hinglish(previous, word))
        }
        rankSink?.invoke(final.map { (w, s) -> Triple(w, s, costs.getValue(w)) })
        return spell(final.sortedByDescending { it.second }.map { it.first }, max)
    }

    private fun hinglish(previous: String?, word: String): Double {
        val pair = if (previous != null && (beyondEnglish(word) || beyondEnglish(previous))) FOLLOWS * follows(previous, word) else 0.0
        if (!beyondEnglish(word)) return pair
        val frequency = .3 * ln(((baseFreq[word] ?: 0L) + 1) / 1e5)
        if (previous != null && !beyondEnglish(previous)) return HINGLISH_AFTER_ENGLISH + frequency + pair
        return HINGLISH + (word.length - traced(word).length) + frequency + pair
    }

    /** English prompts taught the networks to expect a pause on doubled letters. Nobody pauses for the aa in aaj. */
    private fun traced(word: String): String =
        if (beyondEnglish(word)) word.filterIndexed { i, c -> i == 0 || word[i - 1] != c } else word

    /** One spelling per word. The spelling actually matched stays third, so it can still be picked. */
    private fun spell(ranked: List<String>, max: Int): List<String> {
        val out = ranked.mapTo(LinkedHashSet()) { spelling(it) }.toMutableList()
        val matched = ranked.firstOrNull() ?: return out
        if (matched != out[0]) { out.remove(matched); out.add(minOf(2, out.size), matched) }
        return out.take(max)
    }

    // Clipping one corner displaces every later turn in a rigid comparison. Banded dynamic
    // time warping lets turns line up again, with a small cost for stretching either path.
    private fun elastic(a: FloatArray, b: FloatArray, row: FloatArray): Float {
        row.fill(Float.POSITIVE_INFINITY)
        row[0] = 0f
        for (i in 1..SAMPLES) {
            val start = maxOf(1, i - BAND)
            var diagonal = row[start - 1]
            row[start - 1] = Float.POSITIVE_INFINITY
            for (j in start..minOf(SAMPLES, i + BAND)) {
                val above = row[j]
                val prev = minOf(diagonal, .05f + minOf(above, row[j - 1]))
                row[j] = prev + squaredError(a, 2 * i - 2, b, 2 * j - 2)
                diagonal = above
            }
        }
        return row[SAMPLES] / SAMPLES
    }

    private fun distance(dx: Float, dy: Float) = dx * dx + dy * dy
    private fun squaredError(a: FloatArray, i: Int, b: FloatArray, j: Int) =
        distance(a[i] - b[j], a[i + 1] - b[j + 1])

    private fun length(path: FloatArray): Float {
        var total = 0f
        for (i in 2 until path.size step 2) total += sqrt(squaredError(path, i, path, i - 2))
        return total
    }

    /** Equal arc-length samples ignore dwell time and duplicate points on doubled letters. */
    private fun sample(path: FloatArray, length: Float): FloatArray {
        val out = FloatArray(2 * SAMPLES)
        var k = 0
        var travelled = 0f
        for (i in 2 until path.size step 2) {
            val segment = sqrt(squaredError(path, i, path, i - 2))
            if (segment == 0f) continue
            while (k < SAMPLES - 1) {
                val offset = length * k / (SAMPLES - 1) - travelled
                if (offset > segment) break
                val t = offset / segment
                out[2 * k] = path[i - 2] + t * (path[i] - path[i - 2])
                out[2 * k + 1] = path[i - 1] + t * (path[i + 1] - path[i - 1])
                k++
            }
            travelled += segment
        }
        out[out.size - 2] = path[path.size - 2]
        out[out.size - 1] = path.last()
        return out
    }
}
