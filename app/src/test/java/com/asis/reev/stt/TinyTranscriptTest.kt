package com.asis.reev.stt

import org.junit.Assert.assertEquals
import org.junit.Test

class TinyTranscriptTest {
    private fun words(vararg w: String) = w.joinToString(",", "[", "]") { """{"text":"$it","start":0.0,"end":0.1}""" }

    @Test fun partialIsReplacedAndCommitIsKept() {
        val t = TinyTranscript()
        t.apply("""[{"type":"partial","open":${words("ये", "मेरे")},"tail":${words("fav")}}]""")
        assertEquals("ये मेरे fav", t.text)
        t.apply("""[{"type":"partial","open":${words("ये", "मेरे", "favorite")},"tail":[]}]""")
        assertEquals("ये मेरे favorite", t.text)
        t.apply("""[{"type":"commit","words":${words("ये", "मेरे", "favorite", "foods", "हैं.")}},{"type":"eou","at":3.1,"p":0.93}]""")
        assertEquals("ये मेरे favorite foods हैं.", t.text)
        t.apply("""[{"type":"partial","open":${words("And")},"tail":[]}]""")
        assertEquals("ये मेरे favorite foods हैं. And", t.text)
    }

    @Test fun joinedWordsGetNoSpace() {
        val t = TinyTranscript()
        t.apply("""[{"type":"commit","words":[{"text":"wi"},{"text":"-fi","join":true},{"text":"on"}]}]""")
        assertEquals("wi-fi on", t.text)
    }

    @Test fun replaceDropsWhatWasCommitted() {
        val t = TinyTranscript()
        t.apply("""[{"type":"commit","words":${words("old")}}]""")
        t.apply("""[{"type":"replace","words":${words("new", "text")}}]""")
        assertEquals("new text", t.text)
    }

    @Test fun nothingHeard() { assertEquals(false, TinyTranscript().apply("[]")); assertEquals("", TinyTranscript().text) }
}
