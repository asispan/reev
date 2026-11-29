package com.asis.reev.transform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TransformerTest {

    @Test
    fun parsesNormalCompletion() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"Hello world."}}]}"""
        assertEquals("Hello world.", Llm.parseCompletion(raw))
    }

    @Test
    fun throwsOnNullContentAndRefusal() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":null,"refusal":"I cannot help with that."}}]}"""
        val err = assertThrows(IllegalStateException::class.java) { Llm.parseCompletion(raw) }
        assertTrue(err.message.orEmpty().contains("refused"))
    }

    @Test
    fun throwsOnNullContentWithoutRefusal() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":null}}]}"""
        val err = assertThrows(IllegalStateException::class.java) { Llm.parseCompletion(raw) }
        assertTrue(err.message.orEmpty().contains("null content"))
    }

    @Test
    fun throwsOnContentFilterAndLengthTruncation() {
        val filtered = """{"choices":[{"finish_reason":"content_filter","message":{"role":"assistant","content":"partial"}}]}"""
        assertThrows(IllegalStateException::class.java) { Llm.parseCompletion(filtered) }

        val truncated = """{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":"cut off"}}]}"""
        val err = assertThrows(IllegalStateException::class.java) { Llm.parseCompletion(truncated) }
        assertTrue(err.message.orEmpty().contains("truncated"))
    }

    @Test
    fun throwsOnAnthropicStopReasonRefusal() {
        val raw = """{"stop_reason":"refusal","choices":[{"finish_reason":"stop","message":{"content":"I cannot"}}]}"""
        val err = assertThrows(IllegalStateException::class.java) { Llm.parseCompletion(raw) }
        assertTrue(err.message.orEmpty().contains("stop_reason=refusal"))
    }
}
