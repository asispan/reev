package com.asis.reev.glide

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp

internal class Calibration(input: InputStream) {
    private val w = DataInputStream(input.buffered()).use { data ->
        FloatArray(96 + 49*64 + 65*32 + 33) { data.readFloat() }.also { check(data.read() == -1) }
    }
    fun score(row: FloatArray, first: FloatArray): Float {
        var x = FloatArray(48) { i ->
            val value = row[i%24].coerceIn(-120f,500f)
            val feature = if (i < 24) value else (value-first[i-24].coerceIn(-120f,500f)).coerceIn(-25f,25f)
            (feature - w[i]) / w[i+48]
        }
        var start = 96
        for (n in intArrayOf(64,32,1)) {
            val bias = start + x.size*n
            x = FloatArray(n) { j ->
                var y = w[bias+j]
                for (i in x.indices) y += x[i]*w[start++]
                if (n == 1) y else y/(1f+exp(-y))
            }
            start = bias+n
        }
        return x[0]
    }
}
