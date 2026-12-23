package com.asis.reev.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SilenceStopTest {
    /** Feeds (milliseconds, speech probability, dB) spans; returns when it fired, in ms, or null. */
    private fun firedAt(vararg spans: Triple<Int, Float, Float>): Int? {
        val s = SilenceStop(); var t = 0
        for ((ms, p, db) in spans) repeat(ms / SilenceStop.WINDOW_MS) { t += SilenceStop.WINDOW_MS; if (s.add(p, db)) return t }
        return null
    }
    private fun talk(ms: Int, db: Float = -25f) = Triple(ms, 0.95f, db)
    private fun quiet(ms: Int, db: Float = -60f) = Triple(ms, 0.02f, db)

    @Test fun stopsThreeSecondsAfterTheSpeakerFinishes() {
        assertEquals(5_000.0, firedAt(talk(2_000), quiet(6_000))!!.toDouble(), 40.0)
    }

    @Test fun aShorterPauseKeepsRecording() {
        assertNull(firedAt(talk(2_000), quiet(2_800), talk(1_000), quiet(2_800)))
    }

    @Test fun aQuieterVoiceInTheRoomDoesNotKeepItOpen() {
        assertEquals(5_000.0, firedAt(talk(2_000), talk(6_000, db = -45f))!!.toDouble(), 40.0)
    }

    @Test fun theSpeakerGettingSomewhatQuieterStillCounts() {
        assertNull(firedAt(talk(2_000), talk(10_000, db = -35f)))
    }

    @Test fun loudNoiseThatIsNotSpeechCountsAsSilence() {
        assertEquals(5_000.0, firedAt(talk(2_000), quiet(6_000, db = -15f))!!.toDouble(), 40.0)
    }

    @Test fun aSingleClickDoesNotRestartTheWait() {
        assertEquals(5_000.0, firedAt(talk(2_000), quiet(1_500), talk(32), quiet(6_000))!!.toDouble(), 80.0)
    }

    @Test fun waitsLongerBeforeTheFirstWord() {
        assertEquals(10_000.0, firedAt(quiet(20_000))!!.toDouble(), 40.0)
        assertNull(firedAt(quiet(8_000), talk(1_000), quiet(2_800)))
    }

    @Test fun firesOnce() {
        val s = SilenceStop(); var n = 0
        repeat(2_000) { if (s.add(0f, -60f)) n++ }
        assertEquals(1, n)
    }
}
