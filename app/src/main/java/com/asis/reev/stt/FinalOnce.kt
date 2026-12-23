package com.asis.reev.stt

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lets exactly one outcome through per dictation: the engine's final text, its error, or the caller giving up.
 * An engine can still finish a decode after it was cancelled, and that late result must not be inserted again.
 */
class FinalOnce(private val cb: SttCallback) : SttCallback {
    private val settled = AtomicBoolean(false)

    /** Claims the outcome for the caller. False if the engine's result already got through. */
    fun close(): Boolean = settled.compareAndSet(false, true)

    override fun onPartial(text: String) { if (!settled.get()) cb.onPartial(text) }
    override fun onFinal(text: String) { if (close()) cb.onFinal(text) }
    override fun onError(msg: String) { if (close()) cb.onError(msg) }
}

object DictationLimits {
    /** A forgotten tap-to-lock stops here. Same length as [PcmBuffer] keeps, so no recorded audio is dropped. */
    const val MAX_RECORDING_MS = PcmBuffer.MAX_SAMPLES / 16L

    private const val FINAL_WAIT_MS = 20_000L

    /**
     * How long to wait for the final text after recording stops. On-device decoding takes longer the more was
     * said, and its live text stops updating after 25 s, so giving up early would lose most of a long dictation.
     */
    fun finalWaitMs(onDevice: Boolean, recordedMs: Long): Long =
        FINAL_WAIT_MS + if (onDevice) recordedMs.coerceIn(0L, MAX_RECORDING_MS) else 0L
}
