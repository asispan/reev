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

    @Test fun pauseGrowsWithSpeechAndCapsAtFiveSeconds() {
        for ((speech, pause) in listOf(256 to 1000, 1984 to 1000, 2016 to 2000,
                4992 to 2000, 5024 to 3000, 9984 to 3000, 10016 to 4000,
                19968 to 4000, 20000 to 5000, 120000 to 5000)) {
            val window = SilenceStop.WINDOW_MS
            val expected = speech + (pause + window - 1) / window * window
            assertEquals("speech=$speech", expected, firedAt(talk(speech), quiet(6000)))
        }
    }

    @Test fun countsSpeechAcrossPausesButNotThePausesThemselves() {
        assertEquals(1600 + 800 + 1600 + 2016, firedAt(talk(1600), quiet(800), talk(1600), quiet(6000)))
        assertEquals(1600 + 800 + 320 + 1024, firedAt(talk(1600), quiet(800), talk(320), quiet(6000)))
    }

    @Test fun aQuieterVoiceInTheRoomDoesNotKeepItOpen() {
        assertEquals(1984 + 1024, firedAt(talk(1984), talk(6000, db = -45f)))
    }

    @Test fun theSpeakerGettingSomewhatQuieterStillCounts() {
        assertNull(firedAt(talk(2_000), talk(10_000, db = -35f)))
    }

    @Test fun loudNoiseThatIsNotSpeechCountsAsSilence() {
        assertEquals(1984 + 1024, firedAt(talk(1984), quiet(6000, db = -15f)))
    }

    @Test fun aSingleClickDoesNotRestartTheWait() {
        assertEquals(1984 + 1024, firedAt(talk(1984), quiet(512), talk(32), quiet(6000)))
    }

    @Test fun waitsLongerBeforeTheFirstWord() {
        assertEquals(10_000.0, firedAt(quiet(20_000))!!.toDouble(), 40.0)
        assertNull(firedAt(quiet(8_000), talk(1_000), quiet(960)))
    }

    @Test fun firesOnce() {
        val s = SilenceStop(); var n = 0
        repeat(2_000) { if (s.add(0f, -60f)) n++ }
        assertEquals(1, n)
    }
}
