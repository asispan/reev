package com.asis.reev.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.LinearLayout

/** The four pages of the Reev app, in bar order. */
enum class Tab(val title: String) { HOME("Home"), LOCAL("Local"), CLOUD("Cloud"), SETTINGS("Settings") }

/** Bottom bar of the Reev app: four equal cells, icons only, each named for screen readers. */
class NavBar(ctx: Context, private val accent: Int, private val idle: Int, line: Int, private val onPick: (Tab) -> Unit) : LinearLayout(ctx) {
    private val cells = Tab.entries.map { Cell(it) }

    var tab: Tab = Tab.HOME
        set(v) { field = v; cells.forEach { it.isSelected = it.tab == v } }

    init {
        orientation = VERTICAL
        addView(View(ctx).apply { setBackgroundColor(line) }, LayoutParams(LayoutParams.MATCH_PARENT, ctx.dpi(1)))
        val row = LinearLayout(ctx)
        cells.forEach { row.addView(it, LayoutParams(0, ctx.dpi(56), 1f)) }
        addView(row)
        tab = Tab.HOME
    }

    private inner class Cell(val tab: Tab) : View(context) {
        init {
            contentDescription = tab.title
            isFocusable = true
            val mask = InsetDrawable(GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = context.dp(16f) }, context.dpi(10), context.dpi(6), context.dpi(10), context.dpi(6))
            background = RippleDrawable(android.content.res.ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), null, mask)
            setOnClickListener { onPick(tab) }
        }

        // Announced as a tab ("selected, Local, tab") rather than a nameless view.
        override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = "android.widget.Button"
            info.isSelected = isSelected
            if (android.os.Build.VERSION.SDK_INT >= 28) info.tooltipText = tab.title
        }

        override fun setSelected(selected: Boolean) { super.setSelected(selected); invalidate() }

        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f; val s = context.dp(26f)
            if (isSelected) c.drawRoundRect(cx - context.dp(30f), cy - context.dp(18f), cx + context.dp(30f), cy + context.dp(18f),
                context.dp(18f), context.dp(18f), Icons.fill((accent and 0xFFFFFF) or (0x2E shl 24)))
            val color = if (isSelected) accent else idle
            tab.drawIcon(c, cx, cy, s, color, context.dp(2f))
        }
    }
}

/** Home's engine selector uses the exact same marks as the navigation cells. */
internal fun Tab.drawIcon(c: Canvas, cx: Float, cy: Float, size: Float, color: Int, stroke: Float) {
    val p = Icons.stroke(color, stroke)
    when (this) {
        Tab.HOME -> Icons.home(c, cx, cy, size, p)
        Tab.LOCAL -> Icons.download(c, cx, cy, size, p)
        Tab.CLOUD -> Icons.cloud(c, cx, cy, size, p)
        Tab.SETTINGS -> Icons.gear(c, cx, cy, size, Icons.fill(color))
    }
}
