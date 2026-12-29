package com.asis.reev.stt

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream

/** The compressed copy of a [ModelFile] that is actually downloaded, pinned the same way. */
class Gz(val path: String, val size: Long, val sha256: String)

/**
 * A pinned model file: exact size and SHA-256, checked before the file is ever handed to the native runtime.
 * With [gz], that archive is downloaded and checked first, then unpacked and checked again.
 */
class ModelFile(val name: String, val size: Long, val sha256: String, val gz: Gz? = null) {
    val path: String get() = gz?.path ?: name
    val downloadSize: Long get() = gz?.size ?: size
    val downloadSha256: String get() = gz?.sha256 ?: sha256
}

/** A language the user picks for a model that has to be told what it will hear. [code] is the model's own. */
class LocalLang(val code: String, val title: String)

private const val TINY_REPO = "TelegramMessenger/TinyASR"
private const val TINY_REV = "7a22af6ecb5b28aab96afb92be6b528b079a4d7d"
private val TINY_VAD = ModelFile(
    "silero_vad.onnx", 2204103, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31",
    Gz("models/silero_vad.onnx.gz", 1936861, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13"),
)

/**
 * On-device models, hosted on Hugging Face: Parakeet (sherpa-onnx int8 transducer bundles) and TinyASR language
 * packs (the model first, then its speech detector). Each is pinned to an immutable repository commit, and every
 * file to its SHA-256, so a changed or tampered upstream file is rejected instead of loaded.
 */
enum class LocalModel(
    val id: String, val title: String, val repo: String, val revision: String, val note: String, val files: List<ModelFile>,
    /** Name in the history list. */
    val short: String = "Parakeet",
    /** Languages to choose from, first one the default. Empty for Parakeet, which isn't told. */
    val langs: List<LocalLang> = emptyList(),
) {
    ULTRA(
        "parakeet-ultra", "Parakeet Ultra (int8)", "mldecode/parakeet-ultra-onnx-int8", "3282a6e32885b431c1543d58c7710e6e3412eac0",
        "25 languages, including English and Russian. By Moondream, CC BY 4.0.",
        listOf(
            ModelFile("encoder.int8.onnx", 611879344, "181382735a719c75076d13658dc4418de4b566aef39935ca0f8f55da16928f4e"),
            ModelFile("decoder.int8.onnx", 12257685, "0ba8ace2de04bb2d9a6b20ed2d67138c23df4a385f268438df0ff200502de77a"),
            ModelFile("joiner.int8.onnx", 5281747, "20ae4350c2484ba607d94f08ef25ae3ead762d8aaf70753758ffcc504e255ebb"),
            ModelFile("tokens.txt", 93939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
        )
    ),
    V2(
        "parakeet-tdt-v2", "NVIDIA Parakeet TDT 0.6B v2 (int8)", "csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8", "1ab9323565ddb038682214b292f588070a538ce2",
        "English only. By NVIDIA, CC BY 4.0.",
        listOf(
            ModelFile("encoder.int8.onnx", 652184296, "a32b12d17bbbc309d0686fbbcc2987b5e9b8333a7da83fa6b089f0a2acd651ab"),
            ModelFile("decoder.int8.onnx", 7257753, "b6bb64963457237b900e496ee9994b59294526439fbcc1fecf705b31a15c6b4e"),
            ModelFile("joiner.int8.onnx", 1739080, "7946164367946e7f9f29a122407c3252b680dbae9a51343eb2488d057c3c43d2"),
            ModelFile("tokens.txt", 9384, "ec182b70dd42113aff6c5372c75cac58c952443eb22322f57bbd7f53977d497d"),
        )
    ),
    TINY_HINDI(
        "tinyasr-hi-mr-ur", "Hindi + English (Hinglish)", TINY_REPO, TINY_REV, "Also includes Marathi and Urdu.",
        listOf(ModelFile("hi-mr-ur.tzf", 42916681, "8b936c34c4aa1857425c016e5e304db87419129d3509835fd539ade5ddd4a133", Gz("models/hi-mr-ur.tzf.gz", 31845582, "e3e961db0dfb0fc7508b70015280a1e7aae97d5a458840ca08b7d475e59a94ed")), TINY_VAD),
        "TinyASR", listOf(LocalLang("hi", "Hindi + English"), LocalLang("mr", "Marathi"), LocalLang("ur", "Urdu")),
    ),
    TINY_BENGALI(
        "tinyasr-gu-bn-pa-si-or-as", "Bengali, Gujarati, Punjabi, Odia, Assamese, Sinhala", TINY_REPO, TINY_REV, "",
        listOf(ModelFile("gu-bn-pa-si-or-as.tzf", 42788832, "51e11a0bd0b8f4d5ca1f5fd30211fb9f5f06e9de6a19a7a14af079e7c96bbab1", Gz("models/gu-bn-pa-si-or-as.tzf.gz", 38290793, "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d")), TINY_VAD),
        "TinyASR", listOf(LocalLang("bn", "Bengali"), LocalLang("gu", "Gujarati"), LocalLang("pa", "Punjabi"), LocalLang("or", "Odia"), LocalLang("as", "Assamese"), LocalLang("si", "Sinhala")),
    ),
    TINY_TAMIL(
        "tinyasr-ta-te-kn-ml", "Tamil, Telugu, Kannada, Malayalam", TINY_REPO, TINY_REV, "",
        listOf(ModelFile("ta-te-kn-ml.tzf", 43324246, "f00f25e36f8c93b2fa5dc013551082da6084efc23154eab9f60aaf35500659e4", Gz("models/ta-te-kn-ml.tzf.gz", 38749394, "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853")), TINY_VAD),
        "TinyASR", listOf(LocalLang("ta", "Tamil"), LocalLang("te", "Telugu"), LocalLang("kn", "Kannada"), LocalLang("ml", "Malayalam")),
    ),
    TINY_RUSSIAN(
        "tinyasr-en-ru-uk", "Russian, Ukrainian, English", TINY_REPO, TINY_REV, "",
        listOf(ModelFile("en-ru-uk.tzf", 38257705, "78ab8bfdf294829dcc804ec9403283bb9ce4e69483ea59812c49ea5934b7ee69", Gz("models/en-ru-uk.tzf.gz", 33400935, "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53")), TINY_VAD),
        "TinyASR", listOf(LocalLang("ru", "Russian"), LocalLang("uk", "Ukrainian"), LocalLang("en", "English")),
    ),
    TINY_SPANISH(
        "tinyasr-en-es-it-pt", "Spanish, Italian, Portuguese, English", TINY_REPO, TINY_REV, "",
        listOf(ModelFile("en-es-it-pt.tzf", 36923569, "93d31b5893148bc52012611ad0075fd84d1b51eee5b32bac8fca39fa1c8afdf3", Gz("models/en-es-it-pt.tzf.gz", 32201841, "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20")), TINY_VAD),
        "TinyASR", listOf(LocalLang("es", "Spanish"), LocalLang("it", "Italian"), LocalLang("pt", "Portuguese"), LocalLang("en", "English")),
    ),
    TINY_FRENCH(
        "tinyasr-fr-de", "French, German", TINY_REPO, TINY_REV, "",
        listOf(ModelFile("fr-de.tzf", 37013290, "18d414e8063fc51930fde88790432d1072043f8a23962c494371471d3cdbb4dc", Gz("models/fr-de.tzf.gz", 32274593, "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226")), TINY_VAD),
        "TinyASR", listOf(LocalLang("fr", "French"), LocalLang("de", "German")),
    );

    // Round decimal MB to match the progress display, including compressed files and the detector.
    val downloadMb: Long get() = (files.sumOf { it.downloadSize } + 500_000) / 1_000_000
    val installedMb: Long get() = (files.sumOf { it.size } + 500_000) / 1_000_000

    companion object { fun from(id: String?) = entries.firstOrNull { it.id == id } ?: ULTRA }
}

object ModelManager {
    /**
     * Models live in app-internal storage, which only Reev can write to. (Older builds used the app's external
     * folder, which other apps could write on Android 8–10; those files are verified and moved on next download.)
     */
    fun dir(ctx: Context, m: LocalModel): File = File(ctx.filesDir, "models/${m.id}")
    private fun legacyDir(ctx: Context, m: LocalModel): File? = ctx.getExternalFilesDir(null)?.let { File(it, "models/${m.id}") }

    /**
     * Installed = every file at its pinned size, with a marker recording the verified SHA-256 for exactly this
     * file (size + modification time). The full hash is computed when the file is written or migrated.
     */
    fun isInstalled(ctx: Context, m: LocalModel): Boolean {
        val d = dir(ctx, m)
        return m.files.all { f -> markerOk(d, f) }
    }

    fun delete(ctx: Context, m: LocalModel) { dir(ctx, m).deleteRecursively(); legacyDir(ctx, m)?.deleteRecursively() }

    private val active = AtomicReference<LocalModel?>(null)
    val downloading: LocalModel? get() = active.get()
    @Volatile private var cancelled = false
    fun cancel() { cancelled = true }

    /** Observers for background downloads (screens add themselves while visible). */
    interface Listener {
        fun onProgress(m: LocalModel, done: Long, total: Long)
        fun onDone(m: LocalModel, error: String?)
    }
    private val listeners = CopyOnWriteArraySet<Listener>()
    fun addListener(l: Listener) { listeners += l }
    fun removeListener(l: Listener) { listeners -= l }
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "reev-model-download") }

    /**
     * Starts a download on the app-scoped worker (holds only the application context). No-op if one is running.
     * On success the model is selected and warmed here, so it doesn't depend on any screen being open.
     */
    fun start(ctx: Context, m: LocalModel) {
        if (!active.compareAndSet(null, m)) return
        cancelled = false
        val app = ctx.applicationContext
        worker.execute {
            val err = try {
                download(app, m) { d, t -> listeners.forEach { l -> runCatching { l.onProgress(m, d, t) } } }
                // Pick the new model, but leave the on-device/cloud switch where the user set it.
                val p = com.asis.reev.Prefs(app)
                Engines.releaseLocal()
                p.localModel = m.id; p.localLang = m.langs.firstOrNull()?.code
                if (p.engine == com.asis.reev.Engine.LOCAL) runCatching { Engines.warm(app, com.asis.reev.Engine.LOCAL) }
                null
            } catch (e: InterruptedException) { "cancelled" } catch (e: Throwable) { e.message ?: e.javaClass.simpleName }
            finally { active.set(null) }
            listeners.forEach { l -> runCatching { l.onDone(m, err) } }
        }
    }

    private fun marker(d: File, f: ModelFile) = File(d, "${f.name}.verified")
    private fun stamp(file: File, f: ModelFile) = "${f.sha256} ${file.length()} ${file.lastModified()}"
    private fun markerOk(d: File, f: ModelFile): Boolean {
        val file = File(d, f.name)
        if (file.length() != f.size) return false
        return runCatching { marker(d, f).readText() == stamp(file, f) }.getOrDefault(false)
    }

    /**
     * Blocking download with resume, from the pinned revision. Each file is SHA-256 checked before it is
     * moved into place; a mismatch deletes it and fails. progress(bytesDone, bytesTotal). Throws on failure.
     */
    private fun download(ctx: Context, m: LocalModel, progress: (Long, Long) -> Unit) {
        val d = dir(ctx, m).apply { mkdirs() }
        val legacy = legacyDir(ctx, m)
        val total = m.files.sumOf { it.downloadSize }
        var doneBefore = 0L
        for (f in m.files) {
            val out = File(d, f.name)
            if (markerOk(d, f)) { doneBefore += f.downloadSize; progress(doneBefore, total); continue }
            marker(d, f).delete()
            val part = File(d, "${f.name}.part")
            // Reuse a complete copy from an older build (internal or legacy external folder) only if it verifies.
            val reuse = listOfNotNull(out, legacy?.let { File(it, f.name) }).firstOrNull { it.length() == f.size && sha256(it) == f.sha256 }
            if (reuse != null) {
                if (reuse !== out) { reuse.copyTo(part, overwrite = true); if (sha256(part) != f.sha256 || !part.renameTo(out)) throw RuntimeException("Couldn't move ${f.name}") }
                marker(d, f).writeText(stamp(out, f))
                doneBefore += f.downloadSize; progress(doneBefore, total); continue
            }
            out.delete()
            var have = if (part.exists()) part.length() else 0L
            if (have > f.downloadSize) { part.delete(); have = 0L }
            if (have < f.downloadSize) {
                val conn = open(url(m, f.path))
                if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
                val code = conn.responseCode
                if (code == 200) have = 0L else if (code != 206) throw RuntimeException("HTTP $code for ${f.name}")
                conn.inputStream.use { inp ->
                    FileOutputStream(part, have > 0).use { o ->
                        val buf = ByteArray(1 shl 16)
                        var last = 0L
                        while (true) {
                            if (cancelled) throw InterruptedException("Cancelled")
                            val n = inp.read(buf); if (n < 0) break
                            o.write(buf, 0, n); have += n
                            if (have > f.downloadSize) throw RuntimeException("${f.name} is larger than expected")
                            val now = System.currentTimeMillis()
                            if (now - last > 250) { progress(doneBefore + have, total); last = now }
                        }
                    }
                }
            }
            if (part.length() != f.downloadSize) throw RuntimeException("Incomplete download of ${f.name}")
            if (sha256(part) != f.downloadSha256) { part.delete(); throw RuntimeException("${f.name} failed its integrity check") }
            if (cancelled) throw InterruptedException("Cancelled")
            out.delete()
            val ready = if (f.gz == null) part else unpack(part, File(d, "${f.name}.unpacked"), f)
            if (!ready.renameTo(out)) throw RuntimeException("Couldn't save ${f.name}")
            if (ready !== part) part.delete()
            marker(d, f).writeText(stamp(out, f))
            doneBefore += f.downloadSize
            progress(doneBefore, total)
        }
        legacy?.deleteRecursively()
    }

    /** Unpacks a verified archive, never writing more than the pinned size, and checks the result. */
    private fun unpack(gz: File, to: File, f: ModelFile): File {
        try {
            GZIPInputStream(gz.inputStream().buffered()).use { inp ->
                FileOutputStream(to).use { o ->
                    val buf = ByteArray(1 shl 16)
                    var n = 0L
                    while (true) {
                        if (cancelled) throw InterruptedException("Cancelled")
                        val k = inp.read(buf); if (k < 0) break
                        n += k
                        if (n > f.size) throw RuntimeException("${f.name} is larger than expected")
                        o.write(buf, 0, k)
                    }
                }
            }
            if (to.length() != f.size || sha256(to) != f.sha256) throw RuntimeException("${f.name} failed its integrity check")
            return to
        } catch (e: Throwable) { to.delete(); throw e }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                if (cancelled) throw InterruptedException("Cancelled")
                val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun url(m: LocalModel, f: String) = "https://huggingface.co/${m.repo}/resolve/${m.revision}/$f"

    private fun open(u: String): HttpURLConnection = (URL(u).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = true
        connectTimeout = 15000; readTimeout = 30000
        setRequestProperty("User-Agent", "Reev/0.1")
        setRequestProperty("Accept-Encoding", "identity")
    }
}
