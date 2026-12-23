package com.asis.reev.clip

import com.asis.reev.clip.ClipText.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipTextTest {
    @Test fun kinds() {
        for ((s, k) in listOf("7699" to Kind.NUMBER, "40000000439523" to Kind.PHONE, "+91 98765 43210" to Kind.PHONE, "(080) 2345-6789" to Kind.PHONE,
            "https://reev.download/x?y=1" to Kind.LINK, "a.b@c.co.in" to Kind.EMAIL, "23-12-2026" to Kind.TEXT, "hello 7699" to Kind.TEXT, "" to Kind.TEXT))
            assertEquals(s, k, ClipText.kindOf(s))
    }

    @Test fun partsInOrder() = assertEquals(listOf("482913", "https://bank.in/v"), ClipText.parts("Your OTP is 482913. See https://bank.in/v."))
    @Test fun phoneInsideMessage() = assertEquals(listOf("+91 98765 43210"), ClipText.parts("Call me on +91 98765 43210 tonight"))
    @Test fun linkDigitsAreNotOfferedTwice() = assertEquals(listOf("https://x.in/12345678"), ClipText.parts("go https://x.in/12345678"))
    @Test fun datesAndPricesAreIgnored() = assertEquals(emptyList<String>(), ClipText.parts("on 23-12-2026 for 12,500.50 only"))
    @Test fun aLoneNumberHasNoParts() = assertEquals(emptyList<String>(), ClipText.parts("7699"))
}
