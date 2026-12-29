package com.asis.reev.lm

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which spelling a swiped Hinglish word is written in. */
class SpellingTest {
    private val assets = File("src/main/assets/lexicon")
    private val lex = Lexicon(File(assets, "words.tsv").inputStream(), File(assets, "bigrams.bin").inputStream(),
        File(assets, "contractions.tsv").inputStream())

    @Test fun shortestHinglishSpellingWins() {
        for ((long, short) in listOf("jaayega" to "jayega", "achha" to "acha", "accha" to "acha", "bekaar" to "bekar",
            "dhyaan" to "dhyan", "aasaan" to "asan", "chhota" to "chota", "paani" to "pani", "shaanti" to "shanti")) {
            assertEquals(short, lex.spelling(long)); assertEquals(short, lex.spelling(short))
        }
    }

    @Test fun differentWordsAreLeftAlone() {
        // The shorter form is another word, in English or in Hinglish.
        for (w in listOf("aap", "kaam", "baat", "naam", "saal", "raat", "paas", "good", "too", "feel", "all", "are", "usse", "jisse", "meethi", "zzz"))
            assertEquals(w, lex.spelling(w))
    }

    @Test fun pickedSpellingSticks() {
        assertEquals("nahi", lex.spelling("nahi")); assertEquals("nahin", lex.spelling("nahin"))
        assertEquals("nahin", lex.otherSpelling("nahi", listOf("nahi"))); assertNull(lex.otherSpelling("kaam", listOf("kaam")))
        assertEquals("nahi", lex.respelled("nahi", "nahin"))
        assertNull(lex.respelled("nahi", "nahi")); assertNull(lex.respelled("kaam", "karna")); assertNull(lex.respelled("to", "too"))
        lex.chosenSpellings["nahi"] = "nahin"
        assertEquals("nahin", lex.spelling("nahi")); assertEquals("nahin", lex.spelling("nahin"))
        assertEquals("acha", lex.respelled("acha", "achha"))
        lex.chosenSpellings["acha"] = "achha"
        assertEquals("achha", lex.spelling("acha")); assertEquals("achha", lex.spelling("accha"))
    }

    @Test fun anotherSpellingIsAlwaysOffered() {
        assertEquals("jaayega", lex.otherSpelling("jayega", listOf("jayega", "jayenge")))
        assertEquals("jayega", lex.otherSpelling("jaayega", listOf("jaayega")))   // the way back from a longer choice
        assertNull(lex.otherSpelling("jayega", listOf("jayega", "jayenge", "jaayega")))
    }

    @Test fun hinglishOffHidesChosenSpellings() {
        lex.chosenSpellings["pani"] = "paani"
        assertEquals("paani", lex.spelling("pani"))
        lex.hinglish = false
        assertEquals("pani", lex.spelling("pani")); assertNull(lex.otherSpelling("pani", listOf("pani")))
        lex.hinglish = true; lex.chosenSpellings.clear()
    }

    @Test fun wordPairsFavourWhatFollows() {
        assertTrue(lex.follows("mujhe", "lagta") > 1)
        assertTrue(lex.follows("kya", "tumne") > lex.follows("kya", "time"))
        assertEquals(0.0, lex.follows(null, "lagta"), 0.0); assertEquals(0.0, lex.follows("zzz", "lagta"), 0.0)
    }
}
