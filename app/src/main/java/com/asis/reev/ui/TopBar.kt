package com.asis.reev.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * The strip above the keys.
 *  - Typing mode: [⚙] [clipboard] [suggestion | suggestion | suggestion] [🎤]; right after a copy the middle
 *    offers the copied text instead.
 *  - Voice mode : live transcript text, status line; at right [🎤] to stop while listening, else [⌨] to go back.
 */
class TopBar(ctx: Context, private val pal: Palette) : View(ctx) {

    interface Listener {
        fun onSettings()
        fun onMic()
        fun onSuggestion(word: String)
        fun onBackToKeys()
        /** The mic was tapped again while listening: stop and insert. */
        fun onMicStop()
        fun onClipboard()
        /** One of [clips] was tapped. */
        fun onClipChip(index: Int)
    }

    var listener: Listener? = null
    var hapticsOn = true

    var voiceMode = false
        set(v) { field = v; invalidate(); a11y.invalidateRoot() }
    var suggestions: List<String> = emptyList()
        set(v) { if (field != v) a11y.invalidateRoot(); field = v; invalidate() }
    /** Fresh copies offered for pasting (the clip, then numbers or links inside it); shown instead of suggestions. */
    var clips: List<String> = emptyList()
        set(v) { if (field != v) { field = v; a11y.invalidateRoot(); invalidate() } }
    /** Voice mode with the microphone open: the corner is the mic, lit, and a tap stops it. */
    var listening = false
        set(v) { if (field != v) { field = v; a11y.invalidateRoot(); invalidate() } }
    /** Index of the suggestion that equals what was typed verbatim (rendered bold / center). */
    var transcript: String = ""
        set(v) { if (field != v) a11y.invalidateRoot(); field = v; invalidate() }
    var status: String = ""
        set(v) { if (field != v) a11y.invalidateRoot(); field = v; invalidate() }
    var transcriptPending = false
        set(v) { field = v; invalidate() }
    /** False in password / PIN / incognito fields: the mic is hidden and taps on it are ignored. */
    var micEnabled = true
        set(v) { if (field != v) a11y.invalidateRoot(); field = v; invalidate() }

    // --- screen readers: one node per control, activated by double-tap ---
    // The transcript is readable on demand but is not a live region: speech from the screen reader
    // while the mic is open would be transcribed.
    private val a11y = VirtualNodes(this, ::a11yItems, { activate(it.id) })

    private fun a11yItems(): List<A11yItem> {
        val w = width.toFloat(); val hh = height.toFloat()
        if (voiceMode) return listOfNotNull(
            transcript.ifEmpty { status }.takeIf { it.isNotEmpty() }?.let { A11yItem(Z_TEXT, it, RectF(0f, 0f, w - iconW, hh), clickable = false) },
            A11yItem(corner(), if (listening) "Stop dictation" else "Back to keyboard", RectF(w - iconW, 0f, w, hh)),
        )
        val out = ArrayList<A11yItem>(6)
        out += A11yItem(Z_SETTINGS, "Reev settings", RectF(0f, 0f, iconW, hh))
        out += A11yItem(Z_CLIPBOARD, "Clipboard", RectF(iconW, 0f, left, hh))
        val cell = cellW()
        if (clips.isNotEmpty()) clips.forEachIndexed { i, s ->
            out += A11yItem(i, "Paste, ${s.take(200)}", RectF(left + i * cell, 0f, left + (i + 1) * cell, hh))
        } else arrangeSuggestions().forEachIndexed { i, s ->
            if (s != null) out += A11yItem(i, "Suggestion, $s", RectF(left + i * cell, 0f, left + (i + 1) * cell, hh))
        }
        if (micEnabled) out += A11yItem(Z_MIC, "Voice typing", RectF(w - iconW, 0f, w, hh))
        else out += A11yItem(Z_MIC, "Voice typing is off in password and private fields", RectF(w - iconW, 0f, w, hh), clickable = false)
        return out
    }

    private fun activate(zone: Int) {
        // The mic gets its own feel: a heavy click going on, a lighter one going off. Before the listener, so it
        // lands with the tap rather than after the recorder has opened.
        // These two obey the phone's touch-feedback setting; if that is off, use the keyboard's own tick instead.
        if (hapticsOn && zone >= 0) performHapticFeedback(when {
            zone == Z_MIC && touchFeedbackOn() -> HapticFeedbackConstants.LONG_PRESS
            zone == Z_STOP && touchFeedbackOn() -> HapticFeedbackConstants.VIRTUAL_KEY
            else -> HapticFeedbackConstants.KEYBOARD_TAP
        })
        when (zone) {
            Z_SETTINGS -> listener?.onSettings()
            Z_MIC -> listener?.onMic()
            Z_BACK -> listener?.onBackToKeys()
            Z_STOP -> listener?.onMicStop()
            Z_CLIPBOARD -> listener?.onClipboard()
            in 0..2 -> if (clips.isNotEmpty()) { if (zone < clips.size) listener?.onClipChip(zone) } else arrangeSuggestions().getOrNull(zone)?.let { listener?.onSuggestion(it) }
        }
    }

    @Suppress("DEPRECATION")
    private fun touchFeedbackOn() =
        android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0

    override fun dispatchHoverEvent(event: MotionEvent): Boolean = a11y.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    private val h = ctx.dp(48f)
    private val iconW = ctx.dp(48f)
    /** Where the suggestions start, after the settings and clipboard icons. */
    private val left = iconW * 2
    private fun cellW() = (width - left - iconW) / (if (clips.isNotEmpty()) clips.size else 3)
    private fun corner() = if (listening) Z_STOP else Z_BACK
    private val iconFill = Icons.fill(pal.text)
    private val chipFill = Icons.fill(pal.key)
    private val stroke = Icons.stroke(pal.text, ctx.dp(1.8f))
    private val accentStroke = Icons.stroke(pal.accentText, ctx.dp(1.8f))
    private val accentFill = Icons.fill(pal.accent)
    private val micFill = Icons.fill(pal.accentText)
    private val sugg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.text; textSize = ctx.dp(16.5f); textAlign = Paint.Align.CENTER }
    private val divider = Paint().apply { color = pal.subText; alpha = 70; strokeWidth = ctx.dp(1f) }
    private val tPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.text; textSize = ctx.dp(16f) }
    private val sPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.subText; textSize = ctx.dp(11.5f); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); letterSpacing = 0.06f }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.keyPressed }
    private var pressedZone = -10

    /** Touch zones (also the screen-reader node ids). 0..2 are the suggestion cells. */
    private companion object {
        const val Z_SETTINGS = 4
        const val Z_MIC = 3
        const val Z_BACK = 9
        const val Z_TEXT = 10
        const val Z_CLIPBOARD = 5
        const val Z_STOP = 6
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h.toInt())
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(pal.bar)
        val cy = height / 2f
        if (voiceMode) { drawVoice(c); return }
        // settings icon
        if (pressedZone == Z_SETTINGS) c.drawCircle(iconW / 2, cy, h * 0.4f, pressPaint)
        Icons.gear(c, iconW / 2, cy, h * 0.5f, iconFill)
        if (pressedZone == Z_CLIPBOARD) c.drawCircle(iconW * 1.5f, cy, h * 0.4f, pressPaint)
        Icons.clipboard(c, iconW * 1.5f, cy, h * 0.46f, stroke)
        // mic (accent pill)
        val mx = width - iconW / 2
        if (micEnabled) {
            drawMic(c, mx, cy)
        } else if (suggestions.isEmpty()) {
            // Password / PIN / incognito field: say why the mic is gone.
            val note = "Mic off in private fields"
            val fm = sPaint.fontMetrics
            c.drawText(note, left + (width - iconW - left - sPaint.measureText(note)) / 2, cy - (fm.ascent + fm.descent) / 2, sPaint)
        }
        // suggestions
        if (clips.isNotEmpty()) { drawClips(c, cy); return }
        val l = left
        val n = 3
        val cell = cellW()
        val order = arrangeSuggestions()
        for (i in 0 until n) {
            val s = order.getOrNull(i) ?: continue
            val x0 = l + i * cell
            if (pressedZone == i) c.drawRoundRect(RectF(x0 + 4, 6f, x0 + cell - 4, height - 6f), h * 0.2f, h * 0.2f, pressPaint)
            sugg.typeface = if (i == 1) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
            // Long words shrink a little before they are cut.
            sugg.textSize = context.dp(16.5f)
            sugg.textSize *= ((cell - 16) / sugg.measureText(s)).coerceIn(0.8f, 1f)
            val text = TextUtils.ellipsize(s, TextPaint(sugg), cell - 16, TextUtils.TruncateAt.END).toString()
            val fm = sugg.fontMetrics
            c.drawText(text, x0 + cell / 2, cy - (fm.ascent + fm.descent) / 2, sugg)
            if (i > 0) c.drawLine(x0, h * 0.3f, x0, h * 0.7f, divider)
        }
    }

    private fun drawMic(c: Canvas, x: Float, y: Float) {
        c.drawCircle(x, y, h * 0.36f, accentFill)
        Icons.mic(c, x, y, h * 0.52f, micFill, accentStroke)
    }

    private fun drawClips(c: Canvas, cy: Float) {
        val cell = cellW(); val gap = context.dp(3f)
        sugg.typeface = Typeface.DEFAULT; sugg.textSize = context.dp(14.5f)
        val fm = sugg.fontMetrics
        clips.forEachIndexed { i, s ->
            val r = RectF(left + i * cell + gap, h * 0.14f, left + (i + 1) * cell - gap, h * 0.86f)
            c.drawRoundRect(r, r.height() / 2, r.height() / 2, if (pressedZone == i) pressPaint else chipFill)
            val icon = if (i == 0) context.dp(20f) else 0f   // the first chip is the whole clip
            val text = TextUtils.ellipsize(s.take(200).replace('\n', ' ').trim(), TextPaint(sugg), r.width() - icon - context.dp(20f), TextUtils.TruncateAt.END).toString()
            val tw = sugg.measureText(text)
            val x0 = r.centerX() - (tw + icon) / 2
            if (i == 0) Icons.clipboard(c, x0 + context.dp(7f), cy, context.dp(16f), stroke)
            c.drawText(text, x0 + icon + tw / 2, cy - (fm.ascent + fm.descent) / 2, sugg)
        }
    }

    /** Best suggestion in the middle like Gboard. */
    private fun arrangeSuggestions(): List<String?> = when (suggestions.size) {
        0 -> emptyList()
        1 -> listOf(null, suggestions[0], null)
        2 -> listOf(suggestions[1], suggestions[0], null)
        else -> listOf(suggestions[1], suggestions[0], suggestions[2])
    }

    private fun drawVoice(c: Canvas) {
        val pad = context.dp(14f)
        val right = width - iconW
        // back-to-keyboard
        if (pressedZone == Z_BACK || pressedZone == Z_STOP) c.drawCircle(width - iconW / 2, height / 2f, h * 0.46f, pressPaint)
        if (listening) drawMic(c, width - iconW / 2, height / 2f)
        else Icons.keyboard(c, width - iconW / 2, height / 2f, h * 0.55f, stroke)
        val text = transcript.ifEmpty { status }
        tPaint.color = if (transcript.isEmpty()) pal.subText else pal.text
        tPaint.alpha = if (transcriptPending && transcript.isNotEmpty()) 200 else 255
        val sl = layoutFor(text, (right - pad * 1.5f).toInt().coerceAtLeast(10))
        val lineH = sl.height.toFloat() / sl.lineCount
        // Up to two lines sit in the middle. Longer text keeps its newest line at the bottom and rolls up, fading out at the top.
        val target = if (sl.lineCount <= 2) (height - sl.height) / 2f else height - context.dp(5f) - sl.height
        scrollTo(target, animate = transcript.isNotEmpty())
        val fade = ((context.dp(5f) - textY) / lineH).coerceIn(0f, 1f)
        if (fade == 0f) {
            c.save(); c.clipRect(0f, 0f, right, height.toFloat()); c.translate(pad, textY); sl.draw(c); c.restore()
            return
        }
        c.saveLayer(0f, 0f, right, height.toFloat(), null)
        c.save(); c.translate(pad, textY); sl.draw(c); c.restore()
        val clear = ((1f - fade) * 255).toInt()
        val mid = (clear + 255) * 2 / 5
        fadePaint.shader = LinearGradient(0f, 0f, 0f, height - context.dp(5f) - lineH, intArrayOf(clear shl 24, maxOf(clear, mid) shl 24, 0xFF shl 24), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, right, height.toFloat(), fadePaint)
        c.restore()
    }

    /** Masks the transcript: opaque keeps it, transparent hides it. */
    private val fadePaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private var textLayout: StaticLayout? = null
    private var textY = Float.NaN
    private var targetY = Float.NaN
    private var roll: ValueAnimator? = null

    private fun layoutFor(text: String, w: Int): StaticLayout {
        textLayout?.let { if (it.width == w && it.text.toString() == text) return it }
        return StaticLayout.Builder.obtain(text, 0, text.length, tPaint, w).setAlignment(Layout.Alignment.ALIGN_NORMAL).build().also { textLayout = it }
    }

    /** Rolls the transcript to [y] when a line is added; jumps when a new text starts. */
    private fun scrollTo(y: Float, animate: Boolean) {
        if (y == targetY) return
        roll?.cancel(); roll = null
        targetY = y
        if (!animate || textY.isNaN()) { textY = y; return }
        roll = ValueAnimator.ofFloat(textY, y).apply {
            duration = 180; interpolator = DecelerateInterpolator()
            addUpdateListener { textY = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); roll?.cancel(); roll = null; textY = Float.NaN; targetY = Float.NaN }

    private fun zoneAt(x: Float): Int {
        if (voiceMode) return if (x > width - iconW) corner() else -10
        if (x < iconW) return Z_SETTINGS
        if (x < left) return Z_CLIPBOARD
        if (x > width - iconW) return Z_MIC
        return ((x - left) / cellW()).toInt().coerceIn(0, 2)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressedZone = zoneAt(e.x); invalidate() }
            MotionEvent.ACTION_UP -> {
                val z = zoneAt(e.x)
                if (z == pressedZone) activate(z)
                pressedZone = -10; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressedZone = -10; invalidate() }
        }
        return true
    }
}
