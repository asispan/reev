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

class GlideDecoder(keys: List<KeyCenter>, words: List<Pair<String, Long>>) {
    private companion object {
        const val SAMPLES = 32
        const val BAND = 4
        const val FINALISTS = 64
    }

    // Measure errors in key pitches: vertical misses are larger on tall portrait keys.
    private val width = keys.first().w
    private val height = keys.first().h
    private val centers = keys.associate { it.ch to (it.x / width to it.y / height) }
    private class Template(val word: String, val path: FloatArray, val length: Float, val prior: Float)
    private val buckets = Array(26 * 26) { ArrayList<Template>() }

    init {
        for ((word, frequency) in words) {
            if (word.length < 2 || word.any { it !in 'a'..'z' || it !in centers }) continue
            val path = FloatArray(word.length * 2)
            for ((i, c) in word.withIndex()) {
                val key = centers.getValue(c)
                path[2 * i] = key.first
                path[2 * i + 1] = key.second
            }
            val length = length(path)
            if (length == 0f) continue
            val prior = .045f * ln(frequency.coerceAtLeast(1).toFloat())
            buckets[(word.first() - 'a') * 26 + (word.last() - 'a')].add(
                Template(word, sample(path, length), length, prior))
        }
    }

    private class Scored(val template: Template, val cost: Float, val bias: Float)

    /** Soft endpoints, cheap whole-path pruning, then elastic matching of the best shapes. */
    fun decode(xs: FloatArray, ys: FloatArray, n: Int, max: Int = 5): List<String> {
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
            if (down > 2.25f) continue
            for ((last, end) in centers) {
                val up = distance(trace[trace.size - 2] - end.first, trace.last() - end.second)
                if (up > 2.89f) continue
                for (candidate in buckets[(first - 'a') * 26 + (last - 'a')]) {
                    val delta = abs(length - candidate.length)
                    if (delta > 3f + .55f * candidate.length) continue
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
        return shortlist.map { it.template.word to (it.bias + elastic(trace, it.template.path, row)) }
            .sortedBy { it.second }.take(max).map { it.first }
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
