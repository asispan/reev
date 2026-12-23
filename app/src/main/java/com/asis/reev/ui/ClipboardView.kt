package com.asis.reev.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.asis.reev.clip.Clip
import com.asis.reev.clip.ClipStore
import com.asis.reev.clip.ClipText

/**
 * Clipboard panel, laid out like Gboard's: back, title, on/off switch and edit pencil on top; pinned and recent
 * clips in two columns below. Tap pastes, touch and hold offers paste / pin / delete, the pencil selects several.
 * Replaces the top bar and the keys, so [panelHeight] is the height of both together. Draws only in the keyboard.
 */
@SuppressLint("ViewConstructor")
class ClipboardView(ctx: Context, private val pal: Palette, private val store: ClipStore, private val panelHeight: () -> Int) : LinearLayout(ctx) {

    interface Listener {
        fun onClipPaste(clip: Clip)
        fun onClipBack()
        fun onClipEnabled(on: Boolean)
    }

    var listener: Listener? = null
    var hapticsOn = true

    private var enabledNow = false
    private var locked = false
    private var editing = false
    private val selected = HashSet<Long>()

    private sealed class Item {
        data class Header(val title: String) : Item()
        data class C(val clip: Clip) : Item()
        data class Tip(val text: String) : Item()
    }
    private var items = listOf<Item>()

    private val title = TextView(ctx).apply {
        textSize = 18f; setTextColor(pal.text); gravity = Gravity.CENTER_VERTICAL
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(ctx.dpi(6), 0, 0, 0)
    }
    private val stroke = Icons.stroke(pal.text, ctx.dp(1.8f))
    private val fill = Icons.fill(pal.text)
    private val knob = Icons.fill(pal.bg)
    private val onFill = Icons.fill(pal.accent)
    private val back = IconButton("Back to keyboard", { c, x, y -> Icons.back(c, x, y, context.dp(22f), stroke) }) { onBack() }
    private val switch = IconButton("", { c, x, y -> Icons.switch(c, x, y, context.dp(26f), enabledNow, if (enabledNow) onFill else stroke, if (enabledNow) knob else fill) }) { listener?.onClipEnabled(!enabledNow) }
    private val pencil = IconButton("Select clips", { c, x, y -> Icons.pencil(c, x, y, context.dp(22f), stroke) }) { editing = true; selected.clear(); render() }
    private val pinSel = IconButton("", { c, x, y -> Icons.pin(c, x, y, context.dp(22f), stroke) }) { pinSelected() }
    private val delSel = IconButton("Delete selected clips", { c, x, y -> Icons.trash(c, x, y, context.dp(22f), stroke) }) {
        val ids = selected.toSet(); leaveEdit(); store.delete(ids)
    }

    private val adapter = Adapter()
    private val grid = RecyclerView(ctx).apply {
        layoutManager = StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
        itemAnimator = null; clipToPadding = false
        setPadding(ctx.dpi(6), 0, ctx.dpi(6), ctx.dpi(6))
        adapter = this@ClipboardView.adapter
    }
    /** Dims the list behind the "turn on" card and the touch-and-hold menu. */
    private val scrim = ScrollView(ctx).apply {
        setBackgroundColor((pal.bg and 0xFFFFFF) or (0xB0 shl 24)); isFillViewport = true; visibility = GONE
    }
    private val clearNotice = Runnable { notice = null; renderHeader() }
    private var notice: String? = null

    init {
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        setBackgroundColor(pal.bg)
        val s = ctx.dpi(48)
        addView(LinearLayout(ctx).apply {
            addView(back, LayoutParams(s, s))
            addView(title, LayoutParams(0, s, 1f))
            for (b in listOf(switch, pencil, pinSel, delSel)) addView(b, LayoutParams(s, s))
        })
        addView(FrameLayout(ctx).apply { addView(grid); addView(scrim) }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(panelHeight(), MeasureSpec.EXACTLY))

    /** Opening the panel starts fresh: no selection, no menu, scrolled to the top. */
    fun open(on: Boolean, deviceLocked: Boolean) {
        editing = false; selected.clear(); notice = null
        update(on, deviceLocked)
        grid.scrollToPosition(0)
    }

    fun update(on: Boolean, deviceLocked: Boolean) { enabledNow = on; locked = deviceLocked; render() }

    fun refresh() = render()

    /** A short message in the title: there are no toasts in Reev. */
    fun notify(msg: String) {
        notice = msg; renderHeader(); announceForAccessibility(msg)
        removeCallbacks(clearNotice); postDelayed(clearNotice, 2_500)
    }

    private fun onBack() { if (editing) leaveEdit() else listener?.onClipBack() }
    private fun leaveEdit() { editing = false; selected.clear(); render() }
    private fun pinSelected() {
        val ids = selected.toSet(); val pin = !allSelectedPinned()
        leaveEdit(); store.pin(ids, pin)
    }
    private fun allSelectedPinned() = store.all().filter { it.id in selected }.let { l -> l.isNotEmpty() && l.all { it.pinned } }

    private fun render() {
        val clips = if (locked) emptyList() else store.all()
        selected.retainAll(clips.map { it.id }.toSet())
        if (clips.isEmpty()) editing = false
        val list = ArrayList<Item>()
        val (pinned, recent) = clips.partition { it.pinned }
        if (recent.isNotEmpty()) { list += Item.Header("Recent"); recent.mapTo(list) { Item.C(it) } }
        if (pinned.isNotEmpty()) { list += Item.Header("Pinned"); pinned.mapTo(list) { Item.C(it) } }
        if (locked) list += Item.Header("Unlock your phone to see your clipboard")
        else if (clips.size < 4 && !editing) { list += Item.Header("Tips"); TIPS.mapTo(list) { Item.Tip(it) } }
        items = list
        adapter.notifyDataSetChanged()
        hideCard()
        if (!enabledNow && !locked) showTurnOn()
        renderHeader()
    }

    private fun renderHeader() {
        title.text = notice ?: if (!editing) "Clipboard" else if (selected.isEmpty()) "Select clips" else "${selected.size} selected"
        back.contentDescription = if (editing) "Cancel selection" else "Back to keyboard"
        switch.contentDescription = if (enabledNow) "Turn off clipboard" else "Turn on clipboard"
        pinSel.contentDescription = if (allSelectedPinned()) "Unpin selected clips" else "Pin selected clips"
        val hasClips = items.any { it is Item.C }
        switch.visibility = if (editing || locked) GONE else VISIBLE
        pencil.visibility = if (editing || locked) GONE else VISIBLE
        pencil.usable = hasClips && enabledNow
        pinSel.visibility = if (editing) VISIBLE else GONE; pinSel.usable = selected.isNotEmpty()
        delSel.visibility = if (editing) VISIBLE else GONE; delSel.usable = selected.isNotEmpty()
        switch.invalidate()
    }

    // --- cards over the list ---

    private fun hideCard() { scrim.visibility = GONE; scrim.removeAllViews(); grid.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO }

    private fun showCard(fillCard: LinearLayout.() -> Unit) {
        scrim.removeAllViews()
        val card = LinearLayout(context).apply {
            orientation = VERTICAL; background = rounded(pal.popup, 20f); isClickable = true
            setPadding(context.dpi(18), context.dpi(14), context.dpi(18), context.dpi(12)); fillCard()
        }
        scrim.addView(FrameLayout(context).apply {
            setPadding(context.dpi(10), context.dpi(4), context.dpi(10), context.dpi(8))
            addView(card, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP))
            setOnClickListener { if (enabledNow) hideCard() }
        })
        scrim.visibility = VISIBLE
        grid.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    private fun showTurnOn() = showCard {
        addView(label("Copy more for faster pasting", 16f, pal.text, bold = true))
        addView(label("Reev's clipboard keeps the text and images you copy for one hour, so you can paste several things at once. They stay on this phone.", 14f, pal.text)
            .also { it.setPadding(0, context.dpi(6), 0, context.dpi(8)) })
        addView(pill("Turn on clipboard", pal.accent, pal.accentText) { listener?.onClipEnabled(true) },
            LayoutParams(LayoutParams.WRAP_CONTENT, context.dpi(48)).apply { gravity = Gravity.END })
    }

    private fun showMenu(clip: Clip) = showCard {
        addView(label(if (clip.image != null) "Image" else clip.text.trim(), 14.5f, pal.text).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        addView(LinearLayout(context).apply {
            setPadding(0, context.dpi(6), 0, 0)
            fun act(s: String, run: () -> Unit) = addView(pill(s, pal.special, pal.text) { hideCard(); run() },
                LayoutParams(0, context.dpi(48), 1f).apply { marginStart = context.dpi(3); marginEnd = context.dpi(3) })
            act("Paste") { listener?.onClipPaste(clip) }
            act(if (clip.pinned) "Unpin" else "Pin") { store.pin(setOf(clip.id), !clip.pinned) }
            act("Delete") { store.delete(setOf(clip.id)) }
        })
    }

    private fun label(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun pill(s: String, bg: Int, fg: Int, tap: () -> Unit) = label(s, 14.5f, fg, bold = true).apply {
        gravity = Gravity.CENTER; maxLines = 1
        // 48 dp touch target around a 38 dp pill.
        background = android.graphics.drawable.InsetDrawable(rounded(bg, 19f), 0, context.dpi(5), 0, context.dpi(5))
        setPadding(context.dpi(18), 0, context.dpi(18), 0)   // after the background, which brings its own padding
        setOnClickListener { buzz(); tap() }
    }

    private fun rounded(color: Int, r: Float) = GradientDrawable().apply { setColor(color); cornerRadius = context.dp(r) }
    private fun buzz(c: Int = HapticFeedbackConstants.KEYBOARD_TAP) { if (hapticsOn) performHapticFeedback(c) }

    // --- list ---

    private inner class Cell(val box: LinearLayout, val icon: IconView, val image: ImageView, val text: TextView) : RecyclerView.ViewHolder(box)

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position] is Item.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            if (viewType == 0) return object : RecyclerView.ViewHolder(label("", 12.5f, pal.subText).apply {
                setPadding(context.dpi(6), context.dpi(6), 0, context.dpi(4))
                layoutParams = StaggeredGridLayoutManager.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { isFullSpan = true }
            }) {}
            val icon = IconView()
            val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = rounded(pal.special, 8f) }
            val text = label("", 14.5f, pal.text).apply { maxLines = 4; ellipsize = TextUtils.TruncateAt.END }
            val box = LinearLayout(context).apply {
                orientation = VERTICAL; minimumHeight = context.dpi(56)
                setPadding(context.dpi(12), context.dpi(10), context.dpi(12), context.dpi(10))
                addView(icon, LayoutParams(context.dpi(18), context.dpi(18)).apply { bottomMargin = context.dpi(4) })
                addView(image, LayoutParams(LayoutParams.MATCH_PARENT, context.dpi(84)))
                addView(text)
                val m = context.dpi(4)
                layoutParams = StaggeredGridLayoutManager.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { setMargins(m, m, m, m) }
            }
            return Cell(box, icon, image, text)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val it = items[position]) {
                is Item.Header -> (holder.itemView as TextView).text = it.title
                is Item.Tip -> bind(holder as Cell, it.text, null)
                is Item.C -> bind(holder as Cell, it.clip.text.trim(), it.clip)
            }
        }

        private fun bind(h: Cell, s: String, clip: Clip?) {
            val sel = clip != null && clip.id in selected
            val shape = rounded(if (clip == null) pal.special else pal.key, 12f).apply { if (sel) setStroke(context.dpi(2), pal.accent) }
            h.box.background = if (clip == null) shape else RippleDrawable(ColorStateList.valueOf(pal.keyPressed), shape, null)
            // Plain text needs no icon, as in Gboard; numbers, links and tips are marked.
            val kind = clip?.takeIf { it.image == null }?.let { ClipText.kindOf(it.text) }
            h.icon.kind = kind; h.icon.visibility = if (clip == null || (kind != null && kind != ClipText.Kind.TEXT)) VISIBLE else GONE
            h.icon.invalidate()
            h.text.text = s; h.text.visibility = if (clip?.image != null) GONE else VISIBLE
            h.image.visibility = if (clip?.image != null) VISIBLE else GONE
            h.image.setImageBitmap(if (clip?.image != null) store.thumbnail(clip) else null)
            h.box.isSelected = sel
            h.box.contentDescription = if (clip == null) s else
                (if (clip.pinned) "Pinned. " else "") + if (clip.image != null) "Image" else (if (kind == ClipText.Kind.TEXT) "" else kind!!.label + ", ") + s.take(200)
            if (clip == null) { h.box.setOnClickListener(null); h.box.setOnLongClickListener(null); h.box.isClickable = false; h.box.isLongClickable = false; return }
            h.box.setOnClickListener {
                buzz()
                if (!editing) listener?.onClipPaste(clip)
                else {
                    if (!selected.add(clip.id)) selected.remove(clip.id)
                    notifyItemChanged(h.bindingAdapterPosition); renderHeader()
                }
            }
            h.box.setOnLongClickListener { if (!editing) { buzz(HapticFeedbackConstants.LONG_PRESS); showMenu(clip) }; true }
        }
    }

    /** Small type marker on a card; [kind] null means a tip. */
    private inner class IconView : View(context) {
        var kind: ClipText.Kind? = null
        private val p = Icons.stroke(pal.subText, context.dp(1.6f))
        private val num = Icons.fill(pal.subText).apply { textSize = context.dp(11f); typeface = Typeface.DEFAULT_BOLD; textAlign = android.graphics.Paint.Align.CENTER }
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            val x = width / 2f; val y = height / 2f; val s = width.toFloat()
            when (kind) {
                null -> Icons.clipboard(c, x, y, s, Icons.stroke(pal.accent, context.dp(1.6f)))
                ClipText.Kind.PHONE -> Icons.phone(c, x, y, s, p)
                ClipText.Kind.LINK -> Icons.link(c, x, y, s, p)
                ClipText.Kind.EMAIL -> Icons.mail(c, x, y, s, p)
                else -> c.drawText("12", x, y - (num.ascent() + num.descent()) / 2, num)
            }
        }
    }

    private inner class IconButton(desc: String, private val icon: (Canvas, Float, Float) -> Unit, private val tap: () -> Unit) : View(context) {
        var usable = true
            set(v) { field = v; isEnabled = v; alpha = if (v) 1f else 0.35f }
        init {
            contentDescription = desc
            background = RippleDrawable(ColorStateList.valueOf(pal.keyPressed), null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
            setOnClickListener { buzz(); tap() }
        }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun onDraw(c: Canvas) = icon(c, width / 2f, height / 2f)
    }

    private companion object {
        val TIPS = listOf(
            "Text and images you copy are saved here.",
            "Tap a clip to paste it in the text box.",
            "Touch and hold a clip to pin it. Unpinned clips are deleted after 1 hour.",
            "Use the pencil to pin or delete several clips.",
        )
    }
}
