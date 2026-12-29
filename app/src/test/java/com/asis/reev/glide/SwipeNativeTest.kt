package com.asis.reev.glide

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Phones run app/src/main/cpp/swipe.c. With a host build of it on REEV_JNI, check it matches the Kotlin code. */
class SwipeNativeTest {
    @Test fun nativeMatchesKotlin() {
        if (System.getenv("REEV_JNI") != null) check(SwipeNative.enabled) { "libreev_swipe did not load from REEV_JNI" }
        assumeTrue(SwipeNative.enabled)
        val net = loadSwipeNet { File("src/main/assets", it).inputStream() }
        val rnd = Random(3)
        for (model in listOf(net, net.alternate!!, net.timed!!)) repeat(20) {
            val points = FloatArray(2 * (5 + rnd.nextInt(80))) { i -> rnd.nextFloat() * if (i % 2 == 0) 10f else 3f }
            assertArrayEquals(model.predict(points, native = false), model.predict(points, native = true), 2e-2f)
        }
    }
}