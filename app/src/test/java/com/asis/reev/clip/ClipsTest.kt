package com.asis.reev.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipsTest {
    private val t0 = 1_000_000_000L
    private fun clip(id: Long, text: String = "c$id", time: Long = t0, pinned: Boolean = false) = Clip(id, time, text, pinned = pinned)

    @Test fun newestFirst() = assertEquals(listOf(2L, 1L), Clips.add(listOf(clip(1)), clip(2), t0).map { it.id })

    @Test fun sameTextMovesToTopAndStaysPinned() {
        val r = Clips.add(listOf(clip(2), clip(1, "x", pinned = true)), clip(3, "x"), t0)
        assertEquals(listOf(3L, 2L), r.map { it.id }); assertTrue(r[0].pinned)
    }

    @Test fun unpinnedExpireAfterAnHour() {
        val all = listOf(clip(1), clip(2, pinned = true))
        assertEquals(2, Clips.live(all, t0 + Clips.TTL_MS - 1).size)
        assertEquals(listOf(2L), Clips.live(all, t0 + Clips.TTL_MS).map { it.id })
    }

    @Test fun unpinningRestartsTheHour() {
        val later = t0 + 5 * Clips.TTL_MS
        val r = Clips.pin(listOf(clip(1, pinned = true)), setOf(1L), false, later)
        assertEquals(1, Clips.live(r, later + 1000).size)
    }

    @Test fun recentIsCappedButPinnedIsNot() {
        var all = listOf(clip(0, pinned = true))
        for (i in 1L..60L) all = Clips.add(all, clip(i), t0)
        assertEquals(Clips.MAX_RECENT, all.count { !it.pinned }); assertTrue(all.any { it.id == 0L }); assertEquals(60L, all[0].id)
    }

    @Test fun imagesAreNotMergedWithEachOther() {
        val a = Clip(1, t0, "", "1.png", "image/png"); val b = Clip(2, t0, "", "2.png", "image/png")
        assertEquals(2, Clips.add(listOf(a), b, t0).size)
    }
}
