package com.asis.reev.stt

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** JNI bridge to tinyasr (app/src/main/cpp/tinyasr_jni.c). Handles are native pointers; 0 means none. */
internal object TinyAsr {
    init { System.loadLibrary("reev_tinyasr") }
    external fun load(model: String, vad: String): Long
    external fun free(model: Long)
    external fun open(model: Long, lang: String): Long
    external fun push(session: Long, pcm: FloatArray): ByteArray?
    external fun finish(session: Long): ByteArray?
    external fun close(session: Long)
}

/**
 * TinyASR on-device: a small streaming recogniser that is told which language to expect. Unlike Parakeet it takes
 * audio as it arrives, so nothing is decoded twice for the live text.
 */
class LocalTiny(private val ctx: Context, private val model: LocalModel, private val lang: String) : SttEngine {

    companion object {
        private const val TAG = "ReevTiny"
        /** It misses speech that starts with the very first sample, so every dictation begins with 0.5 s of silence. */
        private const val LEAD = 8000
        private val worker = Executors.newSingleThreadExecutor { Thread(it, "tinyasr").apply { priority = Thread.MAX_PRIORITY } }

        // Worker thread only, like every native call.
        private var loaded: Pair<LocalModel, Long>? = null
        /** Retired handles with the number of open sessions still using each. */
        private val retiring = HashMap<Long, Int>()
        private val live = HashSet<Session>()

        /** Detaches the cached model; its handle is freed when its last session closes. */
        fun release() { worker.execute { loaded?.let { if (live.isEmpty()) TinyAsr.free(it.second) else retiring[it.second] = live.size }; loaded = null } }

        /** Sessions use the model's memory: close them before it goes. */
        private fun unload() {
            live.toList().forEach { it.closeNative() }
            loaded?.let { TinyAsr.free(it.second) }
            loaded = null
        }
    }

    override fun notReadyReason(): String? =
        if (!ModelManager.isInstalled(ctx, model)) "Download ${model.title} in Reev settings" else null

    private fun handle(): Long {
        loaded?.let { if (it.first == model) return it.second }
        unload()
        val t0 = System.currentTimeMillis()
        val d = ModelManager.dir(ctx, model)
        val h = TinyAsr.load(File(d, model.files[0].name).path, File(d, model.files[1].name).path)
        loaded = model to h
        Log.i(TAG, "loaded ${model.id} in ${System.currentTimeMillis() - t0} ms")
        return h
    }

    override fun warmUp() {
        if (notReadyReason() != null) return
        // Throwable: a missing native library is an Error, and must not take the keyboard down.
        worker.execute { try { handle() } catch (e: Throwable) { Log.e(TAG, "warmup", e) } }
    }

    override fun start(cb: SttCallback): SttSession = Session(cb).also { it.begin() }

    private inner class Session(private val cb: SttCallback) : SttSession {
        private val buf = PcmBuffer()
        private val queued = AtomicBoolean(false)
        @Volatile private var done = false
        @Volatile private var cancelled = false

        // Worker thread only.
        private var native = 0L
        private var modelHandle = 0L
        private var closed = false
        private var fed = 0
        private var error: Throwable? = null
        private val transcript = TinyTranscript()

        fun begin() = worker.execute {
            if (cancelled) return@execute
            guard {
                modelHandle = handle()
                native = TinyAsr.open(modelHandle, lang)
                live += this
                push(FloatArray(LEAD))
            }
        }

        override fun feed(pcm: ShortArray) {
            if (done) return
            buf.add(pcm)
            // One task at a time takes everything that has arrived, so a slow phone falls behind without a growing queue.
            if (queued.compareAndSet(false, true)) worker.execute {
                queued.set(false)
                if (cancelled) return@execute
                guard { if (drain() && !done && transcript.text.isNotEmpty()) cb.onPartial(transcript.text) }
            }
        }

        override fun finish() {
            if (done) return
            done = true
            worker.execute {
                if (cancelled) { closeNative(); return@execute }
                val t0 = System.currentTimeMillis()
                guard { drain(); if (native != 0L) TinyAsr.finish(native)?.let { transcript.apply(String(it)) } }
                val lost = native == 0L
                closeNative()
                Log.i(TAG, "final ${buf.size / 16} ms audio -> ${System.currentTimeMillis() - t0} ms")
                if (cancelled) return@execute
                val text = transcript.text
                val e = error
                // Keep what was heard if something broke midway; only an empty result is reported as an error.
                if (text.isEmpty() && (e != null || lost)) cb.onError("Local model error: ${e?.message ?: "the model was changed"}")
                else cb.onFinal(text)
            }
        }

        override fun cancel() { cancelled = true; done = true; worker.execute { closeNative() } }

        fun closeNative() {
            if (closed) return
            closed = true
            live -= this
            if (native != 0L) TinyAsr.close(native)
            native = 0L
            if (modelHandle in retiring) {
                val left = (retiring[modelHandle] ?: 1) - 1
                if (left <= 0) { retiring.remove(modelHandle); TinyAsr.free(modelHandle) } else retiring[modelHandle] = left
            }
        }

        /** Decodes what has arrived, at most a second per native call so a backlog can still be cancelled. */
        private fun drain(): Boolean {
            if (native == 0L) return false
            val pcm = buf.from(fed)
            var changed = false
            var i = 0
            while (i < pcm.size && !cancelled) {
                val n = minOf(16000, pcm.size - i)
                changed = push(Pcm.toFloats(pcm.copyOfRange(i, i + n))) || changed
                i += n; fed += n
            }
            return changed
        }

        private fun push(pcm: FloatArray): Boolean = TinyAsr.push(native, pcm)?.let { transcript.apply(String(it)) } ?: false

        private inline fun guard(block: () -> Unit) {
            if (error != null) return
            try { block() } catch (e: Throwable) { error = e; Log.e(TAG, "decode", e) }
        }
    }
}
