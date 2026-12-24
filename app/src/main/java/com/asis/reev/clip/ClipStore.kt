package com.asis.reev.clip

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.MimeTypeMap
import com.asis.reev.KeyVault
import com.asis.reev.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * The clipboard list. Off until the user turns it on; everything stays in app-private storage. The list (all
 * text) is encrypted with a Keystore key. Images are plain files in the same private storage.
 *
 * One instance per process: the keyboard and the settings screen share it. Call from the main thread.
 */
class ClipStore private constructor(private val ctx: Context) {
    private val prefs = Prefs(ctx)
    private val file = File(ctx.filesDir, "clips.bin")
    private val dir = File(ctx.filesDir, "clips")
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var clips: List<Clip> = emptyList()
    private var loaded = false
    /** Goes up when the list is cleared or saving is turned off, so an image still being copied is dropped. */
    private var imageJobs = 0
    private val waiting = ArrayList<() -> Unit>()
    private val purge = Runnable { all(); schedulePurge(); onChange?.invoke() }   // re-arm: the clock may have been set back

    /** Called on the main thread after the list changed. */
    var onChange: (() -> Unit)? = null

    /** Reads the saved list off the main thread, then runs [then]. */
    fun load(then: () -> Unit = {}) {
        if (loaded) { then(); return }
        waiting += then
        if (waiting.size > 1) return
        io.execute {
            val saved = read()
            main.post {
                clips = saved; loaded = true
                all(); schedulePurge()
                val keep = clips.flatMap { listOf(it.image, it.image?.let(::thumbName)) }.toSet()
                io.execute { dir.listFiles()?.forEach { if (it.name !in keep) it.delete() } }
                waiting.toList().also { waiting.clear() }.forEach { it() }
                onChange?.invoke()
            }
        }
    }

    /** Current clips, newest first. Expired ones are removed for good on the way. */
    fun all(): List<Clip> {
        val now = System.currentTimeMillis()
        if (clips.any { Clips.expired(it, now) }) set(Clips.live(clips, now), notify = false)
        return clips
    }

    /** Wakes up when the oldest unpinned clip expires, whether or not anything is showing the list. */
    private fun schedulePurge() {
        main.removeCallbacks(purge)
        val oldest = clips.filter { !it.pinned }.minOfOrNull { it.time } ?: return
        main.postDelayed(purge, (oldest + Clips.TTL_MS - System.currentTimeMillis()).coerceIn(0L, Clips.TTL_MS) + 500)
    }

    fun pin(ids: Set<Long>, pinned: Boolean) = set(Clips.pin(clips, ids, pinned, System.currentTimeMillis()))
    fun delete(ids: Set<Long>) = set(Clips.delete(clips, ids))
    fun clear() { imageJobs++; load { set(emptyList()) } }

    fun imageFile(c: Clip) = File(dir, c.image!!)
    fun thumbnail(c: Clip): Bitmap? = BitmapFactory.decodeFile(File(dir, thumbName(c.image!!)).path)

    /** Turns saving on or off. What was copied while it was off stays out, even if it is still on the system clipboard. */
    fun setEnabled(on: Boolean) {
        if (on && !prefs.clipboard) prefs.clipSeen = runCatching {
            ctx.getSystemService(ClipboardManager::class.java)?.primaryClipDescription?.timestamp
        }.getOrNull() ?: 0L
        if (!on) imageJobs++
        prefs.clipboard = on
    }

    /**
     * Saves what is on the system clipboard now, once per copy. Skips clips the source app marked sensitive
     * (password managers) and anything copied while a private field is focused ([privateField]).
     * [added] gets the new clip.
     */
    fun capture(privateField: Boolean, added: (Clip) -> Unit) {
        if (!prefs.clipboard) return
        if (!loaded) { load { capture(privateField, added) }; return }
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
        val data = runCatching { cm.primaryClip }.getOrNull() ?: return
        val desc = data.description
        val time = desc.timestamp.takeIf { it > 0 } ?: System.currentTimeMillis()
        if (time == prefs.clipSeen) return
        prefs.clipSeen = time
        val now = System.currentTimeMillis()
        if (privateField || now - time >= Clips.TTL_MS) return
        // Reev marks its own dictation copies sensitive to hide the system preview; those the user does expect here.
        val sensitive = Build.VERSION.SDK_INT >= 24 && desc.extras?.getBoolean(EXTRA_SENSITIVE) == true
        if (sensitive && desc.label?.toString() != OWN_LABEL) return

        val items = (0 until data.itemCount).map { data.getItemAt(it) }
        val text = items.mapNotNull { it.text?.toString() }.joinToString("\n")
        if (text.isNotBlank()) {
            if (text.length <= Clips.MAX_TEXT) add(Clip(now, time, text), added)
            return
        }
        items.firstNotNullOfOrNull { it.uri }?.let { captureImage(it, desc, now, time, added) }
    }

    private fun add(c: Clip, added: (Clip) -> Unit) {
        set(Clips.add(clips, c, System.currentTimeMillis()))
        clips.firstOrNull { it.id == c.id }?.let(added)
    }

    private fun captureImage(uri: Uri, desc: ClipDescription, id: Long, time: Long, added: (Clip) -> Unit) {
        val job = imageJobs
        io.execute { saveImage(uri, desc, id, time, job, added) }
    }

    private fun saveImage(uri: Uri, desc: ClipDescription, id: Long, time: Long, job: Int, added: (Clip) -> Unit) {
        val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
            ?: (0 until desc.mimeTypeCount).map { desc.getMimeType(it) }.firstOrNull { it.startsWith("image/") } ?: return
        if (!mime.startsWith("image/")) return
        val name = "$id." + (MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "img")
        val out = File(dir, name)
        val ok = runCatching {
            dir.mkdirs()
            ctx.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024); var total = 0
                while (true) { val n = i.read(buf); if (n < 0) break; total += n; require(total <= MAX_IMAGE_BYTES); o.write(buf, 0, n) }
            } }
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(out.path, b)
            require(b.outWidth > 0)
            val o = BitmapFactory.Options().apply { inSampleSize = 1; while (maxOf(b.outWidth, b.outHeight) / (inSampleSize * 2) >= 400) inSampleSize *= 2 }
            File(dir, thumbName(name)).outputStream().use { BitmapFactory.decodeFile(out.path, o)!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.isSuccess
        fun discard() { out.delete(); File(dir, thumbName(name)).delete() }
        if (!ok) { discard(); return }
        main.post { if (job == imageJobs) add(Clip(id, time, "", name, mime), added) else io.execute { discard() } }
    }

    private fun set(next: List<Clip>, notify: Boolean = true) {
        val gone = clips.mapNotNull { it.image } - next.mapNotNull { it.image }.toSet()
        clips = next
        schedulePurge()
        io.execute {
            gone.forEach { File(dir, it).delete(); File(dir, thumbName(it)).delete() }
            write(next)
        }
        if (notify) onChange?.invoke()
    }

    private fun write(list: List<Clip>) {
        runCatching {
            if (list.isEmpty()) { file.delete(); return }
            val arr = JSONArray()
            for (c in list) arr.put(JSONObject().put("id", c.id).put("ts", c.time).put("text", c.text).put("pin", c.pinned).also {
                if (c.image != null) it.put("img", c.image).put("mime", c.mime)
            })
            val tmp = File(ctx.filesDir, "clips.bin.tmp")
            tmp.writeText(KeyVault.encrypt(arr.toString(), FIELD))
            if (!tmp.renameTo(file)) { file.delete(); check(tmp.renameTo(file)) }
        }.onFailure { Log.w("ReevClips", "save failed: ${it.javaClass.simpleName}") }
    }

    private fun read(): List<Clip> = runCatching {
        if (!file.exists()) return emptyList()
        val arr = JSONArray(KeyVault.decrypt(file.readText(), FIELD) ?: return emptyList())
        (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            Clip(o.getLong("id"), o.getLong("ts"), o.getString("text"),
                if (o.has("img")) o.getString("img") else null, if (o.has("mime")) o.getString("mime") else null, o.getBoolean("pin"))
        }.filter { it.image == null || File(dir, it.image).exists() }
    }.getOrDefault(emptyList())

    companion object {
        const val OWN_LABEL = "Reev dictation"
        private const val FIELD = "clips"
        private const val MAX_IMAGE_BYTES = 10 * 1024 * 1024
        /** ClipDescription.EXTRA_IS_SENSITIVE; apps set the same key below Android 13. */
        private const val EXTRA_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        private fun thumbName(image: String) = "$image.thumb"

        @Volatile private var instance: ClipStore? = null
        fun get(ctx: Context): ClipStore = instance ?: synchronized(this) {
            instance ?: ClipStore(ctx.applicationContext).also { instance = it }
        }
    }
}
