package com.asis.reev.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.asis.reev.glide.KeyCenter
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln

enum class KbMode { LETTERS, SYMBOLS, MORE }
enum class ShiftState { OFF, ON, LOCKED }

/**
 * Height of one key row in px. [full] (54 dp) in portrait. In landscape the four rows plus 64 dp of fixed
 * chrome (48 top bar + 12 padding + 4 gap) aim for half the screen, so the navigation-bar inset on top
 * still leaves the keyboard at or under about 55 %. Never below 32 dp, never above [full] (tablets unchanged).
 */
internal fun keyRowHeightPx(full: Float, landscape: Boolean, screenH: Float, density: Float): Float =
    if (!landscape) full else ((screenH * 0.5f - 64f * density) / 4f).coerceIn(minOf(32f * density, full), full)

internal fun Context.keyRowHeight(): Float {
    val dm = resources.displayMetrics
    val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    return keyRowHeightPx(dp(54f), land, dm.heightPixels.toFloat(), dm.density)
}

class KeyboardView(ctx: Context, private val pal: Palette) : View(ctx) {

    interface Listener {
        fun onKeyText(text: String)
        fun onDelete()
        fun onDeleteWord()
        fun onEnter()
        fun onEmoji()
        fun onShift()
        fun onModeChange(mode: KbMode)
        fun onCursorMove(steps: Int)
        fun onKeyDownFeedback()
        /** Tap on the globe key: switch to the next keyboard. Long-press: show the picker. */
        fun onSwitchIme(longPress: Boolean)
        /** A glide (swipe) gesture across letter keys finished. Points are in view pixels. */
        fun onGlide(xs: FloatArray, ys: FloatArray, n: Int)
        /** P(next letter a..z | current word prefix), or null if unknown. */
        fun letterPrior(): FloatArray?
    }

    var listener: Listener? = null
    var overlay: OverlayView? = null
    var hapticsOn = true
    var glideEnabled = true

    /** Show the globe (switch keyboard) key in the bottom-left corner. */
    /** Off in password / PIN fields so pressed characters aren't magnified on screen. */
    var previewsEnabled = true
    var showSwitchKey = false
        set(v) { if (field != v) { field = v; rebuildRows() } }

    var mode = KbMode.LETTERS
        set(v) { field = v; rebuildRows() }

    private fun rebuildRows() {
        rows = when (mode) {
            KbMode.LETTERS -> Layouts.letters(showSwitchKey)
            KbMode.SYMBOLS -> Layouts.symbols(showSwitchKey)
            KbMode.MORE -> Layouts.moreSymbols(showSwitchKey)
        }
        layoutKeys(); invalidate(); a11y.invalidateRoot()
    }
    var shift = ShiftState.OFF
        set(v) { if (field != v) { field = v; invalidate(); a11y.invalidateRoot() } }
    /** IME action label: 0 = newline, else one of EditorInfo.IME_ACTION_*. */
    var enterAction = 0
        set(v) { if (field != v) { field = v; invalidate(); a11y.invalidateRoot() } }

    private var rows: List<List<Key>> = Layouts.letters(false)
    private val rowH = ctx.keyRowHeight()
    private val padV = ctx.dp(6f)
    private val gapH = ctx.dp(5f)
    private val gapV = ctx.dp(7f)
    private val radius = ctx.dp(8f)

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.shadow; alpha = 90 }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.text; textAlign = Paint.Align.CENTER; textSize = ctx.dp(23f) }
    private val smallText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.text; textAlign = Paint.Align.CENTER; textSize = ctx.dp(15f); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.subText; textAlign = Paint.Align.RIGHT; textSize = ctx.dp(10.5f) }
    private val iconStroke = Icons.stroke(pal.text, ctx.dp(1.8f))
    private val accentIconStroke = Icons.stroke(pal.accentText, ctx.dp(2f))

    private val handler = Handler(Looper.getMainLooper())

    // --- touch state (single active key + roll-over) ---
    private class Touch(val id: Int, val key: Key, val x0: Float, val y0: Float) {
        var longPressed = false
        var spaceDrag = false
        var lastStepX = x0
        var deleteSwipe = false
        var gliding = false
        var switchLongPressed = false
        /** Long-press popup: the items shown, the finger x when it opened, and whether the finger has slid since. */
        var popupItems: List<String> = emptyList()
        var popupX = 0f
        var popupMoved = false
        var n = 0
        var xs = FloatArray(256); var ys = FloatArray(256)
        fun add(x: Float, y: Float) {
            if (n == xs.size) { xs = xs.copyOf(n * 2); ys = ys.copyOf(n * 2) }
            xs[n] = x; ys[n] = y; n++
        }
    }
    private var active: Touch? = null
    private var lastShiftTap = 0L

    private val trailPath = Path()
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.accent; style = Paint.Style.STROKE; strokeWidth = ctx.dp(5f)
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; alpha = 200
    }

    init { setLayerType(LAYER_TYPE_HARDWARE, null) }

    private fun isLetterKey(k: Key) = k.type == KeyType.CHAR && k.label.length == 1 && k.label[0] in 'a'..'z'

    /** Letter-key centres of the QWERTY layer, for the glide decoder. Empty until laid out. */
    fun letterCenters(): List<KeyCenter> {
        if (width == 0) return emptyList()
        val letters = Layouts.letters(showSwitchKey)
        layoutRows(letters)
        return letters.flatten().filter { isLetterKey(it) }.map {
            KeyCenter(it.label[0], it.cx, it.cy, it.r - it.l, it.b - it.t)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (rowH * 4 + padV * 2).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { layoutKeys(); a11y.invalidateRoot() }

    // --- screen readers ---
    // Every key is a virtual node. Keys are marked as text-entry keys, so TalkBack types the key under
    // the finger when it lifts (or on double-tap, if the user picked that typing method in TalkBack).
    private val a11y = VirtualNodes(this, ::a11yItems, ::a11yClick) { item, alt -> item.alts.getOrNull(alt)?.let { feedback(); listener?.onKeyText(it) } }

    /** Node id = position of the key in the current layout, spacers included. */
    private fun a11yItems(): List<A11yItem> {
        val out = ArrayList<A11yItem>(40)
        var id = 0
        for (row in rows) for (k in row) {
            val i = id++
            if (k.type == KeyType.SPACER) continue
            val alts = if (k.type == KeyType.CHAR) k.popup.map { KeyNames.typed(it, mode, shift) } else emptyList()
            out += A11yItem(i, KeyNames.name(k, mode, shift, enterAction), RectF(k.l, k.t, k.r, k.b), textKey = true, alts = alts)
        }
        return out
    }

    /** Activation from a screen reader. The key announced is the key typed: no tap-resolution prior here. */
    private fun a11yClick(item: A11yItem) {
        val k = rows.flatten().getOrNull(item.id) ?: return
        feedback()
        when (k.type) {
            KeyType.DELETE -> listener?.onDelete()
            // Caps lock is a quick double-tap for touch users; a screen reader can't tap that fast, so cycle.
            KeyType.SHIFT -> shift = when (shift) { ShiftState.OFF -> ShiftState.ON; ShiftState.ON -> ShiftState.LOCKED; ShiftState.LOCKED -> ShiftState.OFF }
            else -> commitKey(k)
        }
        when (k.type) {
            KeyType.SHIFT -> announceForAccessibility(if (shift == ShiftState.OFF) "Shift off" else KeyNames.shiftName(shift))
            KeyType.SYMBOLS, KeyType.LETTERS, KeyType.MORE_SYMBOLS -> announceForAccessibility(KeyNames.modeName(mode))
            else -> {}
        }
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean = a11y.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    private fun layoutKeys() = layoutRows(rows)

    private fun layoutRows(rows: List<List<Key>>) {
        if (width == 0) return
        val unit = width / 10f
        rows.forEachIndexed { ri, row ->
            val total = row.sumOf { it.weight.toDouble() }.toFloat()
            val u = if (total > 10f) width / total else unit
            var x = (width - total * u) / 2f
            val top = padV + ri * rowH
            for (k in row) {
                k.l = x; k.r = x + k.weight * u; k.t = top; k.b = top + rowH
                x = k.r
            }
        }
    }

    private fun isSpecial(k: Key) = k.type != KeyType.CHAR && k.type != KeyType.SPACE

    override fun onDraw(c: Canvas) {
        c.drawColor(pal.bg)
        val pressed = active?.key
        for (row in rows) for (k in row) {
            if (k.type == KeyType.SPACER) continue
            val rect = RectF(k.l + gapH / 2, k.t + gapV / 2, k.r - gapH / 2, k.b - gapV / 2)
            val fill = when {
                k.type == KeyType.ENTER -> pal.accent
                k === pressed -> pal.keyPressed
                k.type == KeyType.SHIFT && shift != ShiftState.OFF -> pal.keyPressed
                isSpecial(k) -> pal.special
                else -> pal.key
            }
            c.drawRoundRect(RectF(rect.left, rect.top + 2, rect.right, rect.bottom + 2), radius, radius, shadowPaint)
            keyPaint.color = fill
            c.drawRoundRect(rect, radius, radius, keyPaint)
            drawLabel(c, k, rect)
        }
        if (active?.gliding == true) c.drawPath(trailPath, trailPaint)
    }

    private fun drawLabel(c: Canvas, k: Key, rect: RectF) {
        val cx = rect.centerX(); val cy = rect.centerY()
        val s = rect.height()
        when (k.type) {
            KeyType.CHAR -> {
                val label = if (mode == KbMode.LETTERS && shift != ShiftState.OFF) k.label.uppercase() else k.label
                val fm = textPaint.fontMetrics
                c.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2, textPaint)
                k.hint?.let { if (mode == KbMode.LETTERS) c.drawText(it, rect.right - context.dp(5f), rect.top + context.dp(13f), hintPaint) }
            }
            KeyType.SHIFT -> Icons.shift(c, cx, cy, s * 0.42f, iconStroke, shift != ShiftState.OFF, shift == ShiftState.LOCKED)
            KeyType.DELETE -> Icons.backspace(c, cx, cy, s * 0.42f, iconStroke)
            KeyType.ENTER -> when (enterAction) {
                3 -> Icons.search(c, cx, cy, s * 0.5f, accentIconStroke)
                2, 4, 5, 6 -> {
                    val label = when (enterAction) { 2 -> "Go"; 4 -> "Send"; 5 -> "Next"; else -> "Done" }
                    val p = Paint(smallText).apply { color = pal.accentText }
                    val fm = p.fontMetrics
                    c.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2, p)
                }
                else -> Icons.enter(c, cx, cy, s * 0.5f, accentIconStroke)
            }
            KeyType.EMOJI -> Icons.smile(c, cx, cy, s * 0.62f, iconStroke)
            KeyType.SWITCH_IME -> Icons.globe(c, cx, cy, s * 0.62f, iconStroke)
            KeyType.SPACE -> {
                val p = Paint(hintPaint).apply { textAlign = Paint.Align.CENTER; textSize = context.dp(12f) }
                val fm = p.fontMetrics
                c.drawText("Reev", cx, cy - (fm.ascent + fm.descent) / 2, p)
            }
            KeyType.SYMBOLS, KeyType.LETTERS, KeyType.MORE_SYMBOLS -> {
                val fm = smallText.fontMetrics
                c.drawText(k.label, cx, cy - (fm.ascent + fm.descent) / 2, smallText)
            }
            KeyType.SPACER -> {}
        }
    }

    /**
     * Tap → key. Exact hit first; for letters, ambiguous taps near a key edge are resolved with a
     * spatial Gaussian around each key centre combined with a language prior for the next letter
     * (the same idea Gboard/SwiftKey use, a.k.a. dynamic hit targets). A tap near the centre of a
     * key always wins: the prior is clamped so it can't overturn a clear hit.
     */
    private fun resolveKey(x: Float, y: Float): Key? {
        val base = keyAt(x, y) ?: return null
        if (mode != KbMode.LETTERS || !isLetterKey(base)) return base
        val prior = listener?.letterPrior()
        val kw = base.r - base.l; val kh = base.b - base.t
        val sx = 0.42f * kw; val sy = 0.42f * kh
        val maxP = prior?.maxOrNull() ?: 0f
        var best = base; var bestScore = Double.NEGATIVE_INFINITY
        for (row in rows) for (k in row) {
            if (!isLetterKey(k)) continue
            val dx = (x - k.cx) / sx; val dy = (y - k.cy) / sy
            if (abs(x - k.cx) > kw * 1.3f || abs(y - k.cy) > kh * 1.3f) continue
            var score = -0.5 * (dx * dx + dy * dy)
            if (prior != null && maxP > 0f) {
                val p = (prior[k.label[0] - 'a'] / maxP).coerceIn(0.1f, 1f)
                score += 0.5 * ln(p.toDouble())
            }
            if (score > bestScore) { bestScore = score; best = k }
        }
        return best
    }

    private fun keyAt(x: Float, y: Float): Key? {
        for (row in rows) for (k in row) if (k.type != KeyType.SPACER && k.contains(x, y)) return k
        // Clamp: nearest key in the row (forgiving edges / spacers)
        val ri = ((y - padV) / rowH).toInt().coerceIn(0, rows.size - 1)
        return rows[ri].filter { it.type != KeyType.SPACER }.minByOrNull { abs(it.cx - x) }
    }

    private fun overlayRect(k: Key): RectF {
        val ov = overlay ?: return RectF()
        val a = IntArray(2); val b = IntArray(2)
        getLocationInWindow(a); ov.getLocationInWindow(b)
        val dx = (a[0] - b[0]).toFloat(); val dy = (a[1] - b[1]).toFloat()
        return RectF(k.l + gapH / 2 + dx, k.t + gapV / 2 + dy, k.r - gapH / 2 + dx, k.b - gapV / 2 + dy)
    }

    private fun overlayX(x: Float): Float {
        val ov = overlay ?: return x
        val a = IntArray(2); val b = IntArray(2)
        getLocationInWindow(a); ov.getLocationInWindow(b)
        return x + a[0] - b[0]
    }

    private fun feedback() {
        if (hapticsOn) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        listener?.onKeyDownFeedback()
    }

    private val longPressRunnable = Runnable { onLongPress() }
    private var repeatDelay = 400L
    private var repeatCount = 0
    private val repeatRunnable = object : Runnable {
        override fun run() {
            val t = active ?: return
            if (t.key.type != KeyType.DELETE || t.deleteSwipe) return
            repeatCount++
            if (repeatCount > 18) listener?.onDeleteWord() else listener?.onDelete()
            if (hapticsOn) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            handler.postDelayed(this, if (repeatCount > 18) 120 else 45)
        }
    }

    private fun onLongPress() {
        val t = active ?: return
        val k = t.key
        if (k.type == KeyType.SWITCH_IME) {
            t.switchLongPressed = true
            if (hapticsOn) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            listener?.onSwitchIme(true)
            return
        }
        if (t.gliding) return
        if (k.type == KeyType.CHAR && k.popup.isNotEmpty()) {
            t.longPressed = true
            val items = if (mode == KbMode.LETTERS && shift != ShiftState.OFF) k.popup.map { it.uppercase() } else k.popup
            t.popupItems = items; t.popupX = if (t.n > 0) t.xs[t.n - 1] else t.x0
            overlay?.showPopup(overlayRect(k), items, (k.r - k.l).coerceAtLeast(context.dp(36f)))
            if (hapticsOn) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    private fun press(id: Int, x: Float, y: Float) {
        val k = resolveKey(x, y) ?: return
        active = Touch(id, k, x, y).also { it.add(x, y) }
        feedback()
        invalidate()
        when (k.type) {
            KeyType.CHAR -> {
                val label = if (mode == KbMode.LETTERS && shift != ShiftState.OFF) k.label.uppercase() else k.label
                if (previewsEnabled) overlay?.showPreview(overlayRect(k), label)
                if (k.popup.isNotEmpty()) handler.postDelayed(longPressRunnable, 300)
            }
            KeyType.DELETE -> {
                listener?.onDelete()
                repeatCount = 0
                handler.postDelayed(repeatRunnable, repeatDelay)
            }
            KeyType.SWITCH_IME -> handler.postDelayed(longPressRunnable, 450)
            else -> {}
        }
    }

    /** What a plain tap on [k] does. Delete isn't here: it acts on touch-down and repeats. */
    private fun commitKey(k: Key) {
        when (k.type) {
            KeyType.CHAR -> listener?.onKeyText(KeyNames.typed(k.label, mode, shift))
            KeyType.SPACE -> listener?.onKeyText(" ")
            KeyType.ENTER -> listener?.onEnter()
            KeyType.EMOJI -> listener?.onEmoji()
            KeyType.SHIFT -> listener?.onShift()
            KeyType.SWITCH_IME -> listener?.onSwitchIme(false)
            KeyType.SYMBOLS -> { mode = KbMode.SYMBOLS; listener?.onModeChange(mode) }
            KeyType.LETTERS -> { mode = KbMode.LETTERS; listener?.onModeChange(mode) }
            KeyType.MORE_SYMBOLS -> { mode = KbMode.MORE; listener?.onModeChange(mode) }
            else -> {}
        }
    }

    private fun release(commit: Boolean) {
        val t = active ?: return
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(repeatRunnable)
        overlay?.hidePreview()
        val k = t.key
        if (commit) {
            if (t.longPressed) {
                // No slide after the popup opened: commit the first item (highlighted on open), not the cell above the finger.
                val v = if (t.popupMoved) overlay?.popupValue() else t.popupItems.firstOrNull()
                v?.let { listener?.onKeyText(it) }
            } else if (t.gliding) {
                listener?.onGlide(t.xs, t.ys, t.n)
            } else if (!t.spaceDrag && !t.deleteSwipe && !t.switchLongPressed) commitKey(k)
            else if (t.deleteSwipe) listener?.onDeleteWord()
        }
        if (t.gliding) { trailPath.reset() }
        overlay?.hidePopup()
        active = null
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> press(e.getPointerId(0), e.x, e.y)
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Fast typing: a second finger lands before the first lifts -> commit first.
                val i = e.actionIndex
                if (active?.gliding == true) return true
                release(true)
                press(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                val t = active ?: return true
                val i = e.findPointerIndex(t.id); if (i < 0) return true
                val x = e.getX(i); val y = e.getY(i)
                if (t.longPressed) {
                    // Until the finger really slides, the default (first) item stays chosen.
                    if (!t.popupMoved && abs(x - t.popupX) > context.dp(8f)) t.popupMoved = true
                    if (t.popupMoved) overlay?.movePopup(overlayX(x))
                    return true
                }
                when (t.key.type) {
                    KeyType.SPACE -> {
                        val step = context.dp(14f)
                        if (!t.spaceDrag && abs(x - t.x0) > context.dp(18f)) { t.spaceDrag = true; t.lastStepX = x }
                        if (t.spaceDrag) {
                            val n = ((x - t.lastStepX) / step).toInt()
                            if (n != 0) { listener?.onCursorMove(n); t.lastStepX += n * step; if (hapticsOn) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                        }
                    }
                    KeyType.DELETE -> if (!t.deleteSwipe && t.x0 - x > context.dp(40f)) { t.deleteSwipe = true; handler.removeCallbacks(repeatRunnable) }
                    KeyType.CHAR -> {
                        // No retargeting on small slides: the key under the finger at touch-down is
                        // the one typed (finger roll used to flip taps onto the neighbouring key).
                        // A long slide from a letter in the QWERTY layer starts glide typing.
                        val wasGliding = t.gliding
                        trackGlide(t, e, i)
                        if (!wasGliding && t.gliding) {
                            handler.removeCallbacks(longPressRunnable)
                            overlay?.hidePreview()
                            trailPath.reset(); trailPath.moveTo(t.xs[0], t.ys[0])
                            for (j in 1 until t.n) trailPath.lineTo(t.xs[j], t.ys[j])
                        } else if (t.gliding) {
                            trailPath.lineTo(x, y)
                        }
                        if (t.gliding) invalidate()
                    }
                    else -> {}
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val t = active ?: return true
                val i = e.actionIndex
                if (e.getPointerId(i) != t.id) return true
                // The last MOVE can be a key or more behind the actual lift on a fast flick.
                if (!t.longPressed) trackGlide(t, e, i)
                release(true)
            }
            MotionEvent.ACTION_CANCEL -> release(false)
        }
        return true
    }

    private fun trackGlide(t: Touch, e: MotionEvent, i: Int) {
        if (!glideEnabled || mode != KbMode.LETTERS || !isLetterKey(t.key)) return
        val first = t.n
        for (h in 0 until e.historySize) t.add(e.getHistoricalX(i, h), e.getHistoricalY(i, h))
        t.add(e.getX(i), e.getY(i))
        // A quick out-and-back may cross the threshold only in a batched sample.
        if (!t.gliding) {
            val threshold = (t.key.r - t.key.l) * .75f
            t.gliding = (first until t.n).any { hypot(t.xs[it] - t.x0, t.ys[it] - t.y0) > threshold }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
    }

    fun shiftTappedAt(now: Long): Boolean {
        val dbl = now - lastShiftTap < 320
        lastShiftTap = now
        return dbl
    }
}
