package com.asis.reev.glide

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

internal object SwipeNative {
    val enabled = try {
        System.loadLibrary("reev_swipe")
        true
    } catch (_: UnsatisfiedLinkError) { false }
    external fun forward(input: FloatArray, weights: FloatArray, temporal: Boolean): FloatArray?
}

fun loadSwipeNet(calibrated: Boolean = true, open: (String) -> InputStream): SwipeNet {
    val counts = swipeCounts(open("glide/prior.tsv"))
    val rare = SwipeNet(open("glide/rare.bin"), emptyMap())
    val model = SwipeNet(open("glide/rank.bin"), counts, open("glide/extra.txt"), rare)
    open("glide/pairs.txt").bufferedReader().useLines { lines -> lines.forEach {
        val (prev, word, count) = it.split(' ')
        model.pairs["$prev $word"] = count.toInt()
    } }
    if (calibrated) model.calibration = Calibration(open("glide/calibration.bin"))
    model.timed = SwipeNet(open("glide/temporal.bin"), emptyMap(), temporal = true)
    return model
}

private fun swipeCounts(input: InputStream): Map<String, Long> {
    val counts = HashMap<String, Long>()
    input.bufferedReader().useLines { lines -> lines.forEach {
        val (word, count) = it.split('\t')
        counts[word] = count.toLong()
    } }
    return counts
}

/** QWERTY temporal convolutions, exported with batch normalization folded into the weights. */
class SwipeNet(input: InputStream, val counts: Map<String, Long>, extra: InputStream? = null,
               val alternate: SwipeNet? = null, private val temporal: Boolean = false) {
    internal var timed: SwipeNet? = null
    internal val pairs = HashMap<String, Int>()
    internal var calibration: Calibration? = null

    internal fun context(prev: String?, word: String): Double {
        if (prev == null) return 0.0
        val count = pairs["$prev $word"] ?: return 0.0
        val expected = ((counts[prev] ?: 0L) + 200.0) * ((counts[word] ?: 0L) + 1.0) / 786974.0
        return 1.6 * ln(1 + count / expected).coerceAtMost(5.0)
    }
    private companion object {
        const val T = 48
        const val C = 27
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    }
    private val H = if (temporal) 128 else 96
    private val dilation = intArrayOf(1,1,2,4,1,2,4,1,2,4,1,1).copyOf(if (temporal) 12 else 8)
    private val weights = input.buffered().let { stream ->
        DataInputStream(stream).use { data ->
            FloatArray(3 * H * (32 + (dilation.size-1) * H) + dilation.size * H + (H + 1) * C) { data.readFloat() }
                .also { require(data.read() == -1) }
        }
    }

    private fun features(points: FloatArray): FloatArray {
        val n = points.size / 2
        val arcs = FloatArray(n)
        for (i in 1 until n) {
            val p = 2 * i
            arcs[i] = arcs[i-1] + hypot(points[p] - points[p-2], points[p+1] - points[p-1])
        }
        val step = .35f * arcs.last() / (n - 1) + 1e-5f
        for (i in arcs.indices) arcs[i] = if (temporal) i.toFloat() else arcs[i] + i * step
        val f = FloatArray(32 * T)
        var j = 1
        var lastX = 0f
        var lastY = 0f
        for (t in 0 until T) {
            val s = arcs.last() * t / (T - 1)
            while (j < n - 1 && arcs[j] < s) j++
            val a = (s - arcs[j-1]) / (arcs[j] - arcs[j-1])
            val x = (1-a) * points[2*j-2] + a * points[2*j]
            val y = (1-a) * points[2*j-1] + a * points[2*j+1]
            var k = 32*t
            for ((r, row) in rows.withIndex()) {
                val dy = y - r - .5f
                for (i in row.indices) {
                    val dx = x - (10 - row.length) * .5f - i - .5f
                    f[k++] = exp(-1.6f * (dx*dx + dy*dy))
                }
            }
            f[k++] = (x-5f)*.4f
            f[k++] = (y-1.5f)*.4f
            if (t > 0) {
                f[k] = x-lastX; f[k+1] = y-lastY
                f[k-30] = x-lastX; f[k-29] = y-lastY
            }
            lastX = x; lastY = y
        }
        return f
    }

    internal fun predict(points: FloatArray, native: Boolean = SwipeNative.enabled): FloatArray {
        var x = features(points)
        if (native) SwipeNative.forward(x, weights, temporal)?.let { return it }
        val buffers = Array(2) { FloatArray(T * H) }
        var offset = 0
        for (b in 0..dilation.size) {
            val last = b == dilation.size
            val channels = if (b == 0) 32 else H
            val out = if (last) C else H
            val d = if (last) 0 else dilation[b]
            val y = if (last) FloatArray(T*C) else buffers[b%2]
            val bias = offset + (if (last) 1 else 3) * channels * out
            for (t in 0 until T) {
                val pos = t*out
                weights.copyInto(y,pos,bias,bias+out)
                var w = offset
                for (p in t-d..t+d step maxOf(1,d)) {
                    if (p !in 0 until T) { w += channels*out; continue }
                    for (i in p*channels until (p+1)*channels) {
                        val v = x[i]
                        for (k in pos until pos+out) y[k] += v * weights[w++]
                    }
                }
                if (!last) for (k in pos until pos+out) {
                    val v = y[k]
                    y[k] = v / (1f + exp(-v)) + if (b == 0) 0f else x[k]
                }
            }
            offset = bias + out
            x = y
        }
        return x
    }

    // The denominator is constant across candidates, so subtract only the frame maximum.
    internal fun probabilities(points: FloatArray): DoubleArray {
        val logits = predict(points)
        val p = DoubleArray(logits.size)
        for (t in 0 until T) {
            val start = t*C
            var peak = logits[start]
            for (i in 1 until C) peak = maxOf(peak,logits[start+i])
            for (i in 0 until C) p[start+i] = exp((logits[start+i]-peak).toDouble())
        }
        return p
    }

    private class Node(val key: Int, val sibling: Node? = null) {
        var child: Node? = null
        var word: String? = null
        fun add(k: Int): Node {
            var c = child
            while (c != null) {
                if (c.key == k) return c
                c = c.sibling
            }
            return Node(k, child).also { child = it }
        }
    }
    private val root = Node(0).also { start ->
        fun insert(word: String) {
            var n = start
            for (ch in word) n = n.add(1 + (ch-'a'))
            n.word = word
        }
        counts.keys.forEach(::insert)
        extra?.bufferedReader()?.useLines { it.forEach(::insert) }
    }
    private class State(val node: Node, var blank: Double = 0.0, var letter: Double = 0.0) {
        val total get() = blank + letter
    }

    /** Independent prefix search recovers candidates lost at the geometric endpoint gates. */
    internal fun propose(p: DoubleArray): List<String> {
        var beam = listOf(State(root, 1.0))
        for (t in 0 until T) {
            val base = t*C
            val next = HashMap<Node,State>()
            for (s in beam) {
                val node = s.node
                val stay = next.getOrPut(node) { State(node) }
                stay.blank = s.total * p[base]
                stay.letter += s.letter * p[base+node.key]
                var c = node.child
                while (c != null) {
                    val k = c
                    val value = p[base+k.key] * if (k.key == node.key) s.blank else s.total
                    if (value > 1e-10) next.getOrPut(k) { State(k) }.letter += value
                    c = k.sibling
                }
            }
            beam = next.values.sortedByDescending { it.total }.take(32)
            val norm = beam.first().total
            if (norm <= 0.0) return emptyList()
            for (s in beam) { s.blank /= norm; s.letter /= norm }
        }
        return beam.mapNotNull { it.node.word }
    }

    /** Sum all CTC alignments, requiring a blank between repeated letters. */
    internal fun score(p: DoubleArray, words: List<String>): List<Double> {
        return words.map { word ->
            val n = word.length * 2
            val state = DoubleArray(n + 1)
            state[0] = 1.0
            for (t in 0 until T) {
                val base = t*C
                for (j in n downTo 2 step 2) {
                    val i = j/2 - 1
                    state[j] = (state[j]+state[j-1])*p[base]
                    val skip = if (i > 0 && word[i] != word[i-1]) state[j-3] else 0.0
                    state[j-1] = (state[j-1]+state[j-2]+skip)*p[base+1+(word[i]-'a')]
                }
                state[0] *= p[base]
            }
            ln(state[n]+state[n-1])
        }
    }
}
