package com.asis.reev.clip

/** One copied item: text, or an image kept as a private file named [image]. */
data class Clip(
    val id: Long,
    /** When it was copied (or unpinned); unpinned clips expire [Clips.TTL_MS] later. */
    val time: Long,
    val text: String,
    val image: String? = null,
    val mime: String? = null,
    val pinned: Boolean = false,
)

/** The clipboard rules, on plain lists (newest first), so they can be tested without a phone. */
object Clips {
    const val TTL_MS = 60 * 60 * 1000L
    const val MAX_RECENT = 50
    const val MAX_TEXT = 20_000

    fun expired(c: Clip, now: Long) = !c.pinned && now - c.time >= TTL_MS

    fun live(all: List<Clip>, now: Long) = all.filterNot { expired(it, now) }

    /** Copying the same text again moves it to the top instead of listing it twice; a pinned one stays pinned. */
    fun add(all: List<Clip>, clip: Clip, now: Long): List<Clip> {
        val same = if (clip.image == null) all.firstOrNull { it.image == null && it.text == clip.text } else null
        val merged = listOf(clip.copy(pinned = clip.pinned || same?.pinned == true)) + all.filter { it !== same }
        var recent = 0
        return live(merged, now).filter { it.pinned || ++recent <= MAX_RECENT }
    }

    /** Unpinning restarts the hour, so the clip doesn't vanish under the finger. */
    fun pin(all: List<Clip>, ids: Set<Long>, pinned: Boolean, now: Long) =
        all.map { if (it.id in ids && it.pinned != pinned) it.copy(pinned = pinned, time = if (pinned) it.time else now) else it }

    fun delete(all: List<Clip>, ids: Set<Long>) = all.filterNot { it.id in ids }
}
