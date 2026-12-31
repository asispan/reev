package com.asis.reev

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.asis.reev.stt.Engines
import com.asis.reev.stt.LocalModel
import com.asis.reev.stt.ModelManager
import com.asis.reev.ui.NavBar
import com.asis.reev.ui.Tab
import com.asis.reev.ui.dp
import com.asis.reev.ui.dpi
import com.asis.reev.ui.drawIcon

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private val main = Handler(Looper.getMainLooper())

    private class ModelViews(val bar: ProgressBar, val status: TextView, val btn: Button)
    private val modelViews = HashMap<LocalModel, ModelViews>()
    private var visible = false

    /** Downloads run in ModelManager (app scope); this screen only observes, so rotation or leaving can't leak it. */
    private val downloadListener = object : ModelManager.Listener {
        override fun onProgress(m: LocalModel, done: Long, total: Long) = main.post {
            if (!visible) return@post
            modelViews[m]?.let { v ->
                v.bar.visibility = View.VISIBLE; v.status.visibility = View.VISIBLE; v.btn.text = "Cancel"
                v.bar.progress = (done * 1000 / total).toInt()
                v.status.text = "%.0f / %.0f MB".format(done / 1e6, total / 1e6)
            }
        }.let {}
        override fun onDone(m: LocalModel, error: String?) = main.post {
            if (!visible) return@post
            if (error == null) render()   // ModelManager already selected and warmed the model
            else { render(); if (error != "cancelled") modelViews[m]?.let { v -> v.status.visibility = View.VISIBLE; v.status.text = "Download failed: $error"; v.btn.text = "Retry" } }
        }.let {}
    }
    private lateinit var col: LinearLayout
    // Brand palette: rani #E2336B, peacock #0E8C8C, ink #121826, muted #8B8F9C.
    private val fg = Color.parseColor("#FAF8F4")
    private val sub = Color.parseColor("#8B8F9C")
    private val accent = Color.parseColor("#E2336B")
    private val card = Color.parseColor("#1B1C20")
    private val raised = Color.parseColor("#1B1C20")
    private val link = Color.parseColor("#FF9DB8")
    private val doneColor = Color.parseColor("#8FE0D6")
    private val unselected = Color.parseColor("#475066")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // API keys are on this screen: keep it out of screenshots, screen recordings and the recents preview.
        // Debug builds skip it so QA runs and bug reports can capture the screen; release builds always set it.
        if (!BuildConfig.DEBUG) window.setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE)
        prefs = Prefs(this)
        tab = Tab.entries.firstOrNull { it.name == savedInstanceState?.getString(STATE_TAB) } ?: Tab.HOME
        tryText = savedInstanceState?.getString(STATE_TRY).orEmpty()
        buildShell()
    }

    override fun onResume() {
        super.onResume(); visible = true; ModelManager.addListener(downloadListener); render()
        if (intent?.getBooleanExtra(EXTRA_JUMP_ENGINE, false) == true) { intent.removeExtra(EXTRA_JUMP_ENGINE); jumpToEngine() }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent) }
    override fun onPause() { visible = false; ModelManager.removeListener(downloadListener); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) refreshSetup() }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString(STATE_TAB, tab.name); out.putString(STATE_TRY, tryText) }

    private var setupBox: LinearLayout? = null
    private lateinit var scroller: ScrollView
    private lateinit var nav: NavBar
    private var tab = Tab.HOME
    private var tryText = ""
    /** Space kept free under the page: breathing room, plus the keyboard while it is open. */
    private var bottomPad = 0

    companion object {
        const val EXTRA_JUMP_ENGINE = "jump_engine"
        private const val STATE_TAB = "tab"
        private const val STATE_TRY = "try"
    }

    /** Opens the page where a dictation engine is obtained: model downloads, or the API keys in cloud mode. */
    private fun jumpToEngine() = open(if (prefs.engine == Engine.LOCAL) Tab.LOCAL else Tab.CLOUD)

    private var restoringScroll = false
    private fun open(t: Tab) {
        if (t == tab) { scroller.smoothScrollTo(0, 0); return }
        currentFocus?.let { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
        tab = t
        restoringScroll = false
        render()
        scroller.scrollTo(0, 0)
    }

    // Back goes to Home first, then leaves. Android 13+ asks for this up front, and 16 no longer calls onBackPressed.
    private var backCallback: Any? = null
    private fun syncBack() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val want = tab != Tab.HOME
        if (want == (backCallback != null)) return
        if (want) backCallback = android.window.OnBackInvokedCallback { open(Tab.HOME) }
            .also { onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
        else { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback as android.window.OnBackInvokedCallback); backCallback = null }
    }
    @android.annotation.SuppressLint("GestureBackNavigation")   // Android 13+ goes through syncBack
    @Deprecated("Only called before Android 13; see syncBack")
    override fun onBackPressed() { if (tab != Tab.HOME) open(Tab.HOME) else @Suppress("DEPRECATION") super.onBackPressed() }

    /** Scrolls the focused field into the part of the page that the keyboard ([bottomInset]) leaves visible. */
    private fun revealFocused(sv: ScrollView, bottomInset: Int) {
        val f = sv.findFocus() ?: return
        if (f === sv) return
        val r = android.graphics.Rect(0, 0, f.width, f.height)
        sv.offsetDescendantRectToMyCoords(f, r)
        val top = sv.scrollY + sv.paddingTop
        val bottom = sv.scrollY + sv.height - bottomInset
        val dy = if (r.bottom > bottom) r.bottom - bottom else if (r.top < top) r.top - top else 0
        if (dy != 0) sv.scrollBy(0, dy)
    }

    /** The frame that stays put: the scrolling page and the bar under it. */
    private fun buildShell() {
        bottomPad = dpi(28)
        // Reev's screens are English-only: keep them left-to-right under RTL locales instead of half-mirroring.
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR }
        scroller = ScrollView(this)
        nav = NavBar(this, accent, sub, raised) { open(it) }
        root.addView(scroller, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(nav)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int; val bars: Int; val keyboard: Int
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                // Bars + keyboard, asked for explicitly (edge-to-edge is forced on 35+).
                val b = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                v.setPadding(b.left, 0, b.right, 0)
                top = b.top; bars = b.bottom; keyboard = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
            } else @Suppress("DEPRECATION") {
                top = insets.systemWindowInsetTop
                val b = insets.systemWindowInsetBottom
                keyboard = if (b > dpi(120)) b else 0; bars = if (keyboard > 0) 0 else b
            }
            scroller.setPadding(0, top, 0, 0)
            // The bar gives its room to the page while typing.
            val typing = keyboard > bars
            nav.visibility = if (typing) View.GONE else View.VISIBLE
            nav.setPadding(0, 0, 0, bars)
            // Keyboard inset as extra padding on the content, not a margin on the ScrollView: a late or stale
            // inset after a rotation can only add scroll room, never cut the page short. Reveal the field by hand.
            val pad = dpi(28) + if (typing) keyboard else 0
            if (bottomPad != pad) {
                bottomPad = pad
                scroller.getChildAt(0)?.let { it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, pad) }
                v.post { revealFocused(scroller, if (typing) keyboard else 0) }
            }
            insets
        }
    }

    /** Rebuilds the current page, keeping its scroll position. */
    private fun render() {
        val y = if (restoringScroll) scroller.scrollY else 0
        restoringScroll = true
        modelViews.clear(); setupBox = null
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(18), dpi(20), dpi(18), bottomPad) }
        when (tab) { Tab.HOME -> home(); Tab.LOCAL -> local(); Tab.CLOUD -> cloud(); Tab.SETTINGS -> settings() }
        scroller.removeAllViews()
        scroller.addView(col)
        scroller.post { scroller.scrollTo(0, y) }
        nav.tab = tab
        syncBack()
    }

    private fun heading(title: String, note: String? = null) {
        col.addView(text(title, 30f, fg, bold = true).also { if (android.os.Build.VERSION.SDK_INT >= 28) it.isAccessibilityHeading = true })
        if (note != null) col.addView(text(note, 14f, sub).also { it.setPadding(0, dpi(4), 0, 0) })
    }

    private fun home() {
        heading("Reev", "Keyboard with push-to-talk dictation.")
        val test = section("Try it")
        test.addView(EditText(this).apply {
            setText(tryText)
            hint = "Tap here, then tap the mic"; setTextColor(fg); setHintTextColor(sub); minLines = 3
            gravity = Gravity.TOP; background = rounded(raised, 12)
            setPadding(dpi(12), dpi(12), dpi(12), dpi(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { tryText = s.toString() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        })
        setupBox = section("Setup")
        refreshSetup()

        val eng = section("Dictation engine")
        // Manual switch: on-device model or cloud API keys. It only changes which engine dictation uses;
        // the downloaded model and the saved keys both stay on the phone.
        val segLocal = segment(Tab.LOCAL)
        val segCloud = segment(Tab.CLOUD)
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; background = rounded(raised, 12)
            setPadding(dpi(3), 0, dpi(3), 0); isBaselineAligned = false
            // The row wraps its content; MATCH_PARENT children all take the height of the tallest one, so the pill fills it.
            addView(segLocal, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)); addView(segCloud, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        val providers = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dpi(10), 0, 0) }
        providers.addView(text("Provider", 13.5f, fg, bold = true))
        val rg = RadioGroup(this)
        val cloud = prefs.cloudEngine
        Engine.entries.filter { it != Engine.LOCAL }.forEach { e ->
            val rb = RadioButton(this).apply {
                text = e.title; setTextColor(fg); textSize = 15f; id = View.generateViewId(); tag = e
                buttonTintList = android.content.res.ColorStateList.valueOf(accent)
            }
            rg.addView(rb)
            if (cloud == e) rb.isChecked = true
        }
        rg.setOnCheckedChangeListener { g, id -> (g.findViewById<View>(id).tag as Engine).let { prefs.engine = it; Engines.warm(this, it) }; refreshSetup() }
        providers.addView(rg)
        val modeNote = text("", 12.5f, sub).also { it.setPadding(0, dpi(10), 0, 0) }
        fun showMode() {
            val local = prefs.engine == Engine.LOCAL
            styleSegment(segLocal, local)
            styleSegment(segCloud, !local)
            providers.visibility = if (local) View.GONE else View.VISIBLE
            modeNote.text = if (local) "Dictation runs offline on this phone with ${localName()}. Your API keys stay saved."
                else "Audio is streamed to the provider above. The downloaded model stays on the phone; switch back any time."
        }
        segLocal.setOnClickListener { prefs.engine = Engine.LOCAL; Engines.warm(this, Engine.LOCAL); showMode(); refreshSetup() }
        segCloud.setOnClickListener { prefs.cloudEngine.let { prefs.engine = it; Engines.warm(this, it) }; showMode(); refreshSetup() }
        showMode()
        eng.addView(seg); eng.addView(providers); eng.addView(modeNote)
    }

    /** The model dictation uses, as shown to the user: "Parakeet Ultra", "TinyASR Marathi". */
    private fun localName() = prefs.localChoice.let { (m, lang) -> if (lang == null) m.title else "${m.short} ${lang.title}" }

    private fun local() {
        heading("Local", "Models that run on this phone. Your voice never leaves it.")
        val models = section("Models")
        if (prefs.engine != Engine.LOCAL) models.addView(text("Dictation is set to ${prefs.engine.title} (cloud) right now. Switch it on Home.", 13f, sub))
        val (packs, defaults) = LocalModel.entries.partition { it.langs.isNotEmpty() }
        defaults.forEach { modelRow(models, it) }

        models.addView(View(this).apply { setBackgroundColor(0xFF26282E.toInt()) },
            LinearLayout.LayoutParams(-1, dpi(1)).apply { topMargin = dpi(16); bottomMargin = dpi(10) })
        models.addView(text("More models", 15f, fg, bold = true).apply {
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        models.addView(text("Download once, then use offline.", 13f, sub))
        // Keep the pack order stable through downloads, language changes and deletion.
        packs.sortedBy { when (it) {
            LocalModel.TINY_HINDI -> 0
            LocalModel.TINY_RUSSIAN -> 1
            else -> 2
        } }.forEach { modelRow(models, it) }
    }

    private fun cloud() {
        heading("Cloud", "Use your own account with a speech provider.")
        val keys = section("API keys")
        keys.addView(text("Encrypted and stored only on this phone. Audio goes to the provider picked on Home, and only when dictation is set to cloud. Clear a field to delete its key.", 13f, sub))
        keyField(keys, Engine.ELEVENLABS, R.drawable.provider_elevenlabs)
        keyField(keys, Engine.SARVAM, R.drawable.provider_sarvam)
        keyField(keys, Engine.SMALLEST, R.drawable.provider_smallest)
        keyField(keys, Engine.CARTESIA, R.drawable.provider_cartesia)

        // These are suggestions only, deliberately separate from Engine and key storage.
        val more = section("More providers")
        more.addView(text("Not in Reev yet. Request opens an email draft with the provider name. You decide whether to send it.", 13f, sub))
        listOf(
            "Deepgram" to R.drawable.provider_deepgram,
            "AssemblyAI" to R.drawable.provider_assemblyai,
            "OpenAI" to R.drawable.provider_openai,
            "Groq" to R.drawable.provider_groq,
            "Speechmatics" to R.drawable.provider_speechmatics
        ).forEach { (name, logo) ->
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dpi(56) }
            row.addView(providerLabel(name, logo, requestOnly = true), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(button("Request") { requestProvider(name) }.apply {
                contentDescription = "Request $name by email"
                background = android.graphics.drawable.InsetDrawable(rounded(raised, 20), 0, dpi(5), 0, dpi(5))
                setPadding(dpi(12), 0, dpi(12), 0); minimumWidth = dpi(88); setTextColor(fg)
            })
            more.addView(row)
        }
    }

    private fun providerLabel(name: String, logo: Int, requestOnly: Boolean) =
        text(name, if (requestOnly) 15f else 13.5f, fg, bold = !requestOnly).apply {
            setCompoundDrawablesWithIntrinsicBounds(logo, 0, 0, 0)
            compoundDrawablePadding = dpi(if (requestOnly) 14 else 8)
            gravity = Gravity.CENTER_VERTICAL
            if (requestOnly) setPadding(0, 0, dpi(8), 0) else setPadding(0, dpi(10), 0, dpi(4))
        }

    private fun requestProvider(name: String) {
        // Public support contact on Reev's Play listing. Never attach keys, logs or device data.
        val address = "asis.panda.23@gmail.com"
        val subject = Uri.encode("Reev provider request: $name")
        try {
            startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$address?subject=$subject")))
        } catch (_: ActivityNotFoundException) {
            android.app.AlertDialog.Builder(this).setTitle("No email app available")
                .setMessage("To request $name, email $address. Nothing was sent.")
                .setPositiveButton("OK", null).show()
        }
    }

    private fun settings() {
        heading("Settings")
        val th = section("Keyboard theme")
        th.addView(text("Changes the keyboard only. Reev's own screens stay dark.", 12.5f, sub))
        val tg = RadioGroup(this)
        listOf("system" to "Follow system", "light" to "Light", "dark" to "Dark").forEach { (id, label) ->
            val rb = RadioButton(this).apply {
                text = label; setTextColor(fg); textSize = 15f; this.id = View.generateViewId(); tag = id
                buttonTintList = android.content.res.ColorStateList.valueOf(accent)
                minHeight = dpi(48); gravity = Gravity.CENTER_VERTICAL
            }
            tg.addView(rb, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (prefs.theme == id) tg.check(rb.id)
        }
        tg.setOnCheckedChangeListener { g, cid -> prefs.theme = g.findViewById<View>(cid).tag as String }
        th.addView(tg)

        learnedWords()

        val typ = section("Typing")
        toggle(typ, "Autocorrect on space", prefs.autocorrect) { prefs.autocorrect = it }
        toggle(typ, "Auto-capitalisation", prefs.autoCap) { prefs.autoCap = it }
        toggle(typ, "Double-space for period", prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it }
        toggle(typ, "Glide typing (swipe across letters)", prefs.glideTyping) { prefs.glideTyping = it }
        toggle(typ, "Hinglish suggestions (kya, nahi, yaar…)", prefs.hinglish) { prefs.hinglish = it }
        toggle(typ, "Fix previous word from context (well see → we'll see)", prefs.contextFix) { prefs.contextFix = it }
        toggle(typ, "Haptic feedback", prefs.haptics) { prefs.haptics = it }

        val dic = section("Dictation")
        toggle(dic, "Mic button starts listening immediately", prefs.autoStartVoice) { prefs.autoStartVoice = it }
        toggle(dic, "Hands-free dictation stops after a pause (1–5 seconds, automatic)", prefs.autoStopSilence) { prefs.autoStopSilence = it }
        toggle(dic, "Remove filler words (um, uh) from dictation", prefs.removeFillers) { prefs.removeFillers = it }
        toggle(dic, "Add a space when dictating mid-sentence", prefs.smartSpacing) { prefs.smartSpacing = it }
        val history = button("Open history") { startActivity(Intent(this, HistoryActivity::class.java)) }
        history.visibility = if (prefs.historyEnabled) View.VISIBLE else View.GONE
        toggle(dic, "Keep a dictation history", prefs.historyEnabled) { enabled ->
            prefs.historyEnabled = enabled
            history.visibility = if (enabled) View.VISIBLE else View.GONE
        }
        dic.addView(history, spaced())

        val clip = section("Clipboard")
        toggle(clip, "Clipboard: keep copied text and images for 1 hour", prefs.clipboard) { com.asis.reev.clip.ClipStore.get(this).setEnabled(it) }
        toggle(clip, "Offer recently copied text above the keys", prefs.clipSuggest) { prefs.clipSuggest = it }
        clip.addView(button("Clear clipboard") {
            com.asis.reev.clip.ClipStore.get(this).clear()
            android.app.AlertDialog.Builder(this).setMessage("Reev's saved clips, including pinned ones, are deleted from this phone.").setPositiveButton("OK", null).show()
        }, spaced())

        val about = section("About")
        fun link(label: String, size: Float = 15f, action: () -> Unit) {
            about.addView(text(label, size, link).apply {
                minHeight = dpi(48); gravity = Gravity.CENTER_VERTICAL; isFocusable = true
                setOnClickListener { action() }
            })
        }
        link("reev.download") { openWebsite("https://reev.download") }
        about.addView(text("Developed by Asis Panda", 15f, fg))
        link("asispanda.com") { openWebsite("https://asispanda.com") }
        about.addView(text("Version v${BuildConfig.VERSION_NAME}", 14f, sub).apply {
            minHeight = dpi(32); gravity = Gravity.CENTER_VERTICAL
        })
        link("Open-source licences", 14f) {
            val txt = runCatching { assets.open("licenses.txt").bufferedReader().use { it.readText() } }
                .getOrDefault("Could not open the licences.")
            android.app.AlertDialog.Builder(this).setTitle("Open-source licences").setMessage(txt).setPositiveButton("Close", null).show()
        }
    }

    private fun openWebsite(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            android.app.AlertDialog.Builder(this).setMessage("No browser available to open $url.").setPositiveButton("OK", null).show()
        }
    }

    private fun learnedWords() {
        val box = section("Learned words")
        val words = Suggest.learnedWords(this)
        val list = text("", 14f, if (words.isEmpty()) sub else fg).apply {
            background = rounded(raised, 12); setPadding(dpi(12), dpi(12), dpi(12), dpi(12)); setLineSpacing(dpi(4).toFloat(), 1f)
        }
        val short = 40
        fun show(all: Boolean) {
            list.text = when {
                words.isEmpty() -> "No words yet. Type a new word and press space, or tap its suggestion to save it."
                all || words.size <= short -> words.joinToString(", ")
                else -> words.take(short).joinToString(", ") + ", and ${words.size - short} more"
            }
        }
        show(false)
        if (words.size > short) { list.minHeight = dpi(48); list.setOnClickListener { show(true); list.setOnClickListener(null); list.isClickable = false } }
        box.addView(list)
        box.addView(text("On this phone only. Does not train speech recognition.", 12.5f, sub).also { it.setPadding(0, dpi(8), 0, 0) })
        // Chosen spellings can exist without any learned words, and must be just as deletable.
        if (words.isNotEmpty() || Suggest.hasSpellings(this)) box.addView(button("Forget all") {
            android.app.AlertDialog.Builder(this).setMessage("Forget all learned words and preferred spellings?")
                .setPositiveButton("Forget") { _, _ -> Suggest.forgetAll(this); render() }.setNegativeButton("Cancel", null).show()
        }, spaced())
    }

    private fun refreshSetup() {
        val box = setupBox ?: return
        box.removeViews(1, box.childCount - 1)
        val imm = getSystemService(InputMethodManager::class.java)
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(packageName) == true
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        step(box, "1. Enable Reev", enabled, "Enable") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        // Always shown, worded for before and after: removing it once enabled moved "Switch" up under the finger.
        box.addView(text("Android shows up to two warnings for any keyboard: tap OK on each (Back cancels).", 12.5f, sub)
            .also { it.setPadding(0, 0, 0, dpi(6)) })
        step(box, "2. Switch to Reev", current, "Switch") { imm.showInputMethodPicker() }
        step(box, "3. Allow microphone", mic, "Allow", "✓ Allowed") { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2) }
        // Same check the voice panel uses, so Setup and the keyboard never disagree.
        val engineReady = Engines.create(this, prefs.engine).notReadyReason() == null
        step(box, "4. Get a dictation engine", engineReady, "Get") { jumpToEngine() }
        if (!engineReady) {
            // Size and Wi-Fi advice up front, so "Get" doesn't surprise anyone with a 600 MB list.
            val mb = LocalModel.from(prefs.localModel).downloadMb
            val local = if (prefs.engine == Engine.LOCAL) " The on-device model is about $mb MB: use Wi-Fi." else ""
            box.addView(text("Dictation needs the on-device model (a one-time download) or a cloud API key. Typing works without it.$local", 12.5f, sub)
                .also { it.setPadding(0, 0, 0, dpi(6)) })
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults); refreshSetup()
    }

    private fun step(box: LinearLayout, label: String, done: Boolean, action: String, doneLabel: String = "✓ Done", onClick: () -> Unit) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(1), 0, dpi(1)); minimumHeight = dpi(50) }
        row.addView(text(label, 15f, fg), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dpi(12) })
        if (done) row.addView(text(doneLabel, 14f, doneColor, bold = true).apply {
            minWidth = dpi(92); gravity = Gravity.START or Gravity.CENTER_VERTICAL
        })
        else row.addView(button(action, onClick))
        box.addView(row)
    }

    /** One download: a radio button per language it offers (Parakeet has just itself), its size, and one action. */
    private fun localLanguages(labels: List<String>): String = when (labels.size) {
        0 -> ""
        1 -> labels.first()
        else -> labels.dropLast(1).joinToString(", ") + " and " + labels.last()
    }

    private fun modelRow(parent: LinearLayout, m: LocalModel) {
        val installed = ModelManager.isInstalled(this, m)
        val busy = ModelManager.downloading
        val pack = m.langs.isNotEmpty()
        val stack = resources.configuration.run { screenWidthDp < 330 + 50 * fontScale || fontScale >= 1.15f }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply {
            orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = if (pack && !installed) Gravity.CENTER_VERTICAL else Gravity.TOP
        }
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val (chosen, chosenLang) = prefs.localChoice
        if (!pack) {
            val radio = choice(m.title.removeSuffix(" (int8)"), chosen == m) { pick(m, null) }
            if (m == LocalModel.ULTRA) {
                val line = LinearLayout(this).apply {
                    orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isBaselineAligned = false
                }
                line.addView(radio)
                line.addView(text("Default", 12f, fg).apply {
                    background = rounded(0xFF26282E.toInt(), 10)
                    setPadding(dpi(8), dpi(2), dpi(8), dpi(2))
                }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dpi(if (stack) 32 else 5) })
                names.addView(line)
            } else names.addView(radio)
        } else if (installed) {
            m.langs.forEach { lang ->
                names.addView(choice("${m.short} ${lang.title}", chosen == m && chosenLang == lang) { pick(m, lang.code) })
            }
        } else {
            names.addView(text("${m.short} ${m.langs.first().title}", 15f, fg))
            if (m.langs.size > 1) names.addView(text("Also " + localLanguages(m.langs.drop(1).map { it.title }), 12.5f, sub))
        }
        top.addView(names, if (stack) LinearLayout.LayoutParams(-1, -2)
            else LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dpi(8) })

        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; visibility = if (busy == m) View.VISIBLE else View.GONE; progressTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        val status = text(when {
            busy == m -> "Starting…"
            installed -> "Installed · ${m.installedMb} MB"
            pack -> ""
            else -> m.note
        }, 12.5f, sub).apply {
            if (!pack || installed) setPaddingRelative(dpi(32), 0, 0, 0)
            if (text.isEmpty()) visibility = View.GONE
        }
        val btn = button(when { busy == m -> "Cancel"; installed -> "Delete"; else -> "↓ ${m.downloadMb} MB" }) {
            when {
                ModelManager.downloading == m -> ModelManager.cancel()
                ModelManager.isInstalled(this, m) -> confirmDelete(m)
                ModelManager.downloading == null -> { ModelManager.start(this, m); render() }
            }
        }.apply {
            if (pack || installed) background = android.graphics.drawable.InsetDrawable(rounded(0xFF26282E.toInt(), 20), 0, dpi(5), 0, dpi(5))
            minWidth = dpi(88); minimumWidth = dpi(88)
            setPadding(dpi(8), 0, dpi(8), 0)
        }
        btn.contentDescription = when { busy == m -> "Cancel download"; installed -> "Delete ${m.title}"; else -> "Download ${m.title}, ${m.downloadMb} megabytes" }
        if (busy != null && busy != m && !installed) { btn.isEnabled = false; btn.alpha = 0.4f }
        modelViews[m] = ModelViews(bar, status, btn)
        top.addView(btn, LinearLayout.LayoutParams(-2, -2))
        box.addView(top); box.addView(status); box.addView(bar)
        parent.addView(box, LinearLayout.LayoutParams(-1, -2).apply { if (m != LocalModel.ULTRA) topMargin = dpi(12) })
    }

    // Not in a RadioGroup: the buttons sit in separate rows, and picking one redraws the page.
    private fun choice(label: String, on: Boolean, onPick: () -> Unit) = RadioButton(this).apply {
        text = label; setTextColor(fg); textSize = 15f; minHeight = dpi(48); gravity = Gravity.CENTER_VERTICAL
        buttonTintList = android.content.res.ColorStateList.valueOf(accent)
        isChecked = on
        setOnClickListener { onPick() }
    }

    private fun pick(m: LocalModel, lang: String?) {
        if (prefs.localModel != m.id) Engines.releaseLocal()
        prefs.localModel = m.id; prefs.localLang = lang
        if (prefs.engine == Engine.LOCAL) Engines.warm(this, Engine.LOCAL)
        render()
    }

    private fun confirmDelete(m: LocalModel) {
        val name = if (m.langs.isEmpty()) m.title else "${m.short} pack (${localLanguages(m.langs.map { it.title })})"
        android.app.AlertDialog.Builder(this).setMessage("Delete $name from this phone? You can download it again later.")
            .setPositiveButton("Delete") { _, _ ->
                Engines.releaseLocal(); ModelManager.delete(this, m)
                // Dictation moves to another model that is still here, if there is one.
                if (prefs.localModel == m.id) {
                    val next = LocalModel.entries.firstOrNull { ModelManager.isInstalled(this, it) } ?: LocalModel.ULTRA
                    prefs.localModel = next.id; prefs.localLang = next.langs.firstOrNull()?.code
                }
                render()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun keyField(parent: LinearLayout, e: Engine, logo: Int) {
        val label = providerLabel(e.title, logo, requestOnly = false)
        parent.addView(label)
        val et = EditText(this).apply {
            id = View.generateViewId(); label.labelFor = id
            isSaveEnabled = false; importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setText(prefs.apiKey(e)); hint = "API key"; setTextColor(fg); setHintTextColor(sub); textSize = 14f
            isSingleLine = true
            // After isSingleLine: setSingleLine() calls setLines(1), which overwrites TextView.minHeight.
            // View.minimumHeight is separate and survives it.
            minHeight = dpi(48); minimumHeight = dpi(48)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
            background = rounded(raised, 10)
            setPadding(dpi(12), dpi(10), dpi(12), dpi(10))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { prefs.setApiKey(e, s.toString()) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        parent.addView(et)
    }

    private fun toggle(parent: LinearLayout, label: String, v: Boolean, set: (Boolean) -> Unit) {
        parent.addView(Switch(this).apply {
            text = label; isChecked = v; setTextColor(fg); textSize = 15f; setPadding(0, dpi(8), 0, dpi(8)); minHeight = dpi(48); gravity = Gravity.CENTER_VERTICAL
            switchPadding = dpi(16)   // gap between the label and the switch, on whichever side the switch is
            thumbTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, Color.GRAY))
            setOnCheckedChangeListener { _, c -> set(c) }
        })
    }

    private fun section(title: String): LinearLayout {
        col.addView(text(title.uppercase(), 12f, accent, bold = true).also {
            it.letterSpacing = 0.08f; it.setPadding(dpi(4), dpi(18), 0, dpi(8)); if (android.os.Build.VERSION.SDK_INT >= 28) it.isAccessibilityHeading = true
        })
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = rounded(card, 16); setPadding(dpi(16), dpi(12), dpi(16), dpi(14))
        }
        box.addView(View(this), LinearLayout.LayoutParams(0, 0))
        col.addView(box)
        return box
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun segment(engine: Tab) = LinearLayout(this).apply {
        gravity = Gravity.CENTER; minimumHeight = dpi(48); isFocusable = true; contentDescription = engine.title
        addView(object : View(context) {
            override fun onDraw(canvas: android.graphics.Canvas) {
                engine.drawIcon(canvas, width / 2f, height / 2f, context.dp(26f),
                    if (isSelected) Color.WHITE else unselected, context.dp(2f))
            }
        }, dpi(26), dpi(26))
        addView(text(engine.title, 14.5f, fg, bold = true).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(dpi(8), 0, 0, 0)
        })
    }

    private fun styleSegment(segment: LinearLayout, selected: Boolean) {
        segment.background = if (selected) segPill() else null
        // InsetDrawable replaces padding, so apply this after the background.
        segment.setPadding(dpi(6), dpi(8), dpi(6), dpi(8))
        segment.isSelected = selected
        (segment.getChildAt(1) as TextView).setTextColor(if (selected) Color.WHITE else unselected)
    }

    /** Selected-segment pill, inset 3 dp top and bottom so the segment itself can be 48 dp tall. */
    private fun segPill() = android.graphics.drawable.InsetDrawable(rounded(accent, 10), 0, dpi(3), 0, dpi(3))

    private fun spaced() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(5) }

    private fun button(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; setTextColor(Color.WHITE); textSize = 14f
        // 48 dp touch target; the pill is still drawn 38 dp tall (5 dp transparent inset above and below).
        background = android.graphics.drawable.InsetDrawable(rounded(accent, 20), 0, dpi(5), 0, dpi(5))
        setPadding(dpi(16), 0, dpi(16), 0); minHeight = dpi(48); minimumHeight = dpi(48)
        stateListAnimator = null
        setOnClickListener { onClick() }
    }

    private fun rounded(c: Int, r: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dpi(r).toFloat() }
}
