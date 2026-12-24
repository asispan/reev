package com.asis.reev.audio

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Runs the bundled Silero speech detector over the microphone audio, on the phone, and calls [onSilence] once
 * when the speaker has stopped. Call [feed] from the recorder thread only. If the detector can't load, this does
 * nothing and dictation still ends by tap or at the recording limit.
 */
class SpeechWatcher(private val ctx: Context, private val onSilence: () -> Unit) {
    private val stop = SilenceStop()
    private val window = FloatArray(SilenceStop.WINDOW)
    private var filled = 0
    private var ready = false
    private var off = false

    fun feed(chunk: ShortArray) {
        if (off) return
        for (s in chunk) {
            window[filled++] = s / 32768f
            if (filled < window.size) continue
            filled = 0
            val p = probability()
            if (p < 0f) { off = true; return }
            var sum = 0.0
            for (v in window) sum += v * v.toDouble()
            val db = (20 * log10(sqrt(sum / window.size).coerceAtLeast(1.0 / 32768))).toFloat()
            if (stop.add(p, db)) { off = true; onSilence(); return }
        }
    }

    private fun probability(): Float = synchronized(LOCK) {
        try {
            val vad = shared ?: Vad(ctx.applicationContext.assets, VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(model = MODEL, windowSize = SilenceStop.WINDOW),
                sampleRate = MicRecorder.RATE, numThreads = 1)).also { shared = it }
            if (!ready) { vad.reset(); ready = true }
            vad.compute(window)
        } catch (e: Throwable) {   // includes UnsatisfiedLinkError
            Log.w("ReevVad", "speech detector unavailable", e)
            -1f
        }
    }

    private companion object {
        const val MODEL = "silero_vad.int8.onnx"
        val LOCK = Any()
        var shared: Vad? = null
    }
}
