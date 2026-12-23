package com.asis.reev.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinalOnceTest {
    private class Log : SttCallback {
        val events = ArrayList<String>()
        override fun onPartial(text: String) { events += "partial:$text" }
        override fun onFinal(text: String) { events += "final:$text" }
        override fun onError(msg: String) { events += "error:$msg" }
    }

    @Test fun lateFinalAfterGivingUpIsDropped() {
        val log = Log(); val once = FinalOnce(log)
        once.onPartial("hello")
        assertTrue(once.close())
        once.onFinal("hello world"); once.onPartial("hello wor"); once.onError("late")
        assertEquals(listOf("partial:hello"), log.events)
    }

    @Test fun givingUpFailsOnceTheFinalGotThrough() {
        val log = Log(); val once = FinalOnce(log)
        once.onFinal("hello world")
        assertFalse(once.close())
        once.onFinal("again")
        assertEquals(listOf("final:hello world"), log.events)
    }

    @Test fun onlyTheFirstOutcomeCounts() {
        val log = Log(); val once = FinalOnce(log)
        once.onError("offline"); once.onFinal("text")
        assertEquals(listOf("error:offline"), log.events)
    }

    @Test fun recordingLimitMatchesTheAudioBuffer() {
        assertEquals(5 * 60_000L, DictationLimits.MAX_RECORDING_MS)
        assertEquals(PcmBuffer.MAX_SAMPLES.toLong(), DictationLimits.MAX_RECORDING_MS * 16)
    }

    @Test fun onDeviceWaitGrowsWithTheRecording() {
        assertEquals(20_000L, DictationLimits.finalWaitMs(onDevice = true, recordedMs = 0))
        assertEquals(80_000L, DictationLimits.finalWaitMs(onDevice = true, recordedMs = 60_000))
        assertEquals(320_000L, DictationLimits.finalWaitMs(onDevice = true, recordedMs = 900_000))
        assertEquals(20_000L, DictationLimits.finalWaitMs(onDevice = false, recordedMs = 60_000))
    }
}
