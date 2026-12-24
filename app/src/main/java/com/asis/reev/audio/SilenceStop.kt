package com.asis.reev.audio

/**
 * Decides when the person dictating has finished. Fed one [WINDOW_MS] window at a time with the speech
 * detector's probability and the window's loudness.
 *
 * A phone delivers one mixed microphone signal, so direction isn't available. Instead a window counts only if it
 * is speech at close to the speaker's own level: someone across the room or a TV is much quieter and is ignored.
 */
class SilenceStop(private val silenceMs: Int = SILENCE_MS, private val noSpeechMs: Int = NO_SPEECH_MS) {
    companion object {
        const val WINDOW = 512              // samples at 16 kHz, the size the detector expects
        const val WINDOW_MS = 32
        const val SILENCE_MS = 3_000
        /** Nobody has spoken yet: allow time to start before giving up. */
        const val NO_SPEECH_MS = 10_000
        private const val SPEECH_PROB = 0.5f
        private const val MAX_BELOW_SPEAKER_DB = 15f
        private const val MIN_SPEECH_WINDOWS = 8   // ~250 ms in total before it counts as having spoken
    }

    private var level = Float.NaN   // the speaker's loudness: rises quickly, falls slowly
    private var run = 0
    private var spoken = 0
    private var quietMs = 0
    private var fired = false

    /** Returns true exactly once, when dictation should stop. */
    fun add(speechProb: Float, db: Float): Boolean {
        if (fired) return false
        val speaker = speechProb >= SPEECH_PROB && (level.isNaN() || db >= level - MAX_BELOW_SPEAKER_DB)
        if (speaker) {
            level = if (level.isNaN()) db else level + (db - level) * (if (db > level) 0.1f else 0.02f)
            run++; spoken++
        } else run = 0
        // One isolated window is a click or a knock, not speech.
        if (run >= 2) quietMs = 0 else quietMs += WINDOW_MS
        fired = quietMs >= if (spoken >= MIN_SPEECH_WINDOWS) silenceMs else noSpeechMs
        return fired
    }
}
