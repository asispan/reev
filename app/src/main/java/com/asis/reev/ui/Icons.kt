package com.asis.reev.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/** Tiny hand-drawn vector icons so we don't depend on font glyph coverage. */
object Icons {
    private val path = Path()

    fun stroke(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = w
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

    /** Shift arrow. filled=true for shift on, bar=true for caps lock. */
    fun shift(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint, filled: Boolean, bar: Boolean) {
        path.reset()
        val h = s * 0.5f
        path.moveTo(cx, cy - h)
        path.lineTo(cx + h, cy)
        path.lineTo(cx + h * 0.45f, cy)
        path.lineTo(cx + h * 0.45f, cy + h * 0.6f)
        path.lineTo(cx - h * 0.45f, cy + h * 0.6f)
        path.lineTo(cx - h * 0.45f, cy)
        path.lineTo(cx - h, cy)
        path.close()
        val old = p.style
        p.style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        c.drawPath(path, p)
        p.style = old
        if (bar) c.drawLine(cx - h * 0.45f, cy + h * 0.95f, cx + h * 0.45f, cy + h * 0.95f, p)
    }

    fun backspace(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        path.reset()
        val w = s * 0.62f; val h = s * 0.4f
        path.moveTo(cx - w, cy)
        path.lineTo(cx - w * 0.45f, cy - h)
        path.lineTo(cx + w, cy - h)
        path.lineTo(cx + w, cy + h)
        path.lineTo(cx - w * 0.45f, cy + h)
        path.close()
        c.drawPath(path, p)
        val x = cx + w * 0.28f; val d = h * 0.45f
        c.drawLine(x - d, cy - d, x + d, cy + d, p)
        c.drawLine(x - d, cy + d, x + d, cy - d, p)
    }

    fun enter(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val w = s * 0.5f; val h = s * 0.35f
        path.reset()
        path.moveTo(cx + w, cy - h)
        path.lineTo(cx + w, cy + h * 0.3f)
        path.lineTo(cx - w, cy + h * 0.3f)
        c.drawPath(path, p)
        path.reset()
        path.moveTo(cx - w + h * 0.6f, cy + h * 0.3f - h * 0.6f)
        path.lineTo(cx - w, cy + h * 0.3f)
        path.lineTo(cx - w + h * 0.6f, cy + h * 0.3f + h * 0.6f)
        c.drawPath(path, p)
    }

    fun search(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val r = s * 0.28f
        c.drawCircle(cx - r * 0.3f, cy - r * 0.3f, r, p)
        c.drawLine(cx + r * 0.45f, cy + r * 0.45f, cx + r * 1.3f, cy + r * 1.3f, p)
    }

    fun mic(c: Canvas, cx: Float, cy: Float, s: Float, fill: Paint, stroke: Paint) {
        val w = s * 0.2f; val h = s * 0.32f
        c.drawRoundRect(RectF(cx - w, cy - h - s * 0.08f, cx + w, cy + h * 0.55f), w, w, fill)
        val r = RectF(cx - w * 1.7f, cy - h * 0.9f, cx + w * 1.7f, cy + h * 0.95f)
        c.drawArc(r, 20f, 140f, false, stroke)
        c.drawLine(cx, cy + h * 0.95f, cx, cy + h * 1.35f, stroke)
        c.drawLine(cx - w * 0.9f, cy + h * 1.35f, cx + w * 0.9f, cy + h * 1.35f, stroke)
    }

    fun keyboard(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val w = s * 0.55f; val h = s * 0.36f
        c.drawRoundRect(RectF(cx - w, cy - h, cx + w, cy + h), s * 0.08f, s * 0.08f, p)
        val dot = Paint(p).apply { style = Paint.Style.FILL }
        val r = s * 0.035f
        for (row in 0..1) for (i in 0..4) {
            c.drawCircle(cx - w * 0.68f + i * w * 0.34f, cy - h * 0.45f + row * h * 0.5f, r, dot)
        }
        c.drawLine(cx - w * 0.45f, cy + h * 0.5f, cx + w * 0.45f, cy + h * 0.5f, p)
    }

    fun smile(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val r = s * 0.38f
        c.drawCircle(cx, cy, r, p)
        val dot = Paint(p).apply { style = Paint.Style.FILL }
        c.drawCircle(cx - r * 0.38f, cy - r * 0.25f, r * 0.11f, dot)
        c.drawCircle(cx + r * 0.38f, cy - r * 0.25f, r * 0.11f, dot)
        c.drawArc(RectF(cx - r * 0.55f, cy - r * 0.4f, cx + r * 0.55f, cy + r * 0.55f), 25f, 130f, false, p)
    }

    /** The usual solid cog: eight teeth with a round hole. */
    fun gear(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val outer = s * 0.44f; val root = s * 0.335f; val hole = s * 0.15f
        path.reset(); path.fillType = Path.FillType.EVEN_ODD
        for (i in 0 until 8) {
            // Each tooth: up from the root circle, across a narrower tip, back down.
            for ((deg, r) in listOf(-14.5 to root, -9.0 to outer, 9.0 to outer, 14.5 to root)) {
                val a = Math.toRadians(i * 45.0 + deg)
                val x = cx + r * Math.cos(a).toFloat(); val y = cy + r * Math.sin(a).toFloat()
                if (i == 0 && deg < -14) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.arcTo(RectF(cx - root, cy - root, cx + root, cy + root), i * 45f + 14.5f, 16f)
        }
        path.close()
        path.addCircle(cx, cy, hole, Path.Direction.CW)
        c.drawPath(path, p)
        path.fillType = Path.FillType.WINDING
    }

    fun home(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val w = s * 0.42f; val h = s * 0.4f
        path.reset()
        path.moveTo(cx - w, cy - h * 0.05f); path.lineTo(cx, cy - h); path.lineTo(cx + w, cy - h * 0.05f)
        path.moveTo(cx - w * 0.72f, cy - h * 0.25f); path.lineTo(cx - w * 0.72f, cy + h); path.lineTo(cx + w * 0.72f, cy + h); path.lineTo(cx + w * 0.72f, cy - h * 0.25f)
        path.moveTo(cx - w * 0.22f, cy + h); path.lineTo(cx - w * 0.22f, cy + h * 0.4f); path.lineTo(cx + w * 0.22f, cy + h * 0.4f); path.lineTo(cx + w * 0.22f, cy + h)
        c.drawPath(path, p)
    }

    /** Down arrow onto a line: models downloaded to the phone. */
    fun download(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val h = s * 0.4f; val d = s * 0.22f
        path.reset()
        path.moveTo(cx, cy - h); path.lineTo(cx, cy + h * 0.45f)
        path.moveTo(cx - d, cy + h * 0.45f - d); path.lineTo(cx, cy + h * 0.45f); path.lineTo(cx + d, cy + h * 0.45f - d)
        path.moveTo(cx - s * 0.36f, cy + h); path.lineTo(cx + s * 0.36f, cy + h)
        c.drawPath(path, p)
    }

    fun cloud(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val base = cy + s * 0.28f
        path.reset()
        path.moveTo(cx - s * 0.28f, base)
        path.arcTo(RectF(cx - s * 0.48f, base - s * 0.38f, cx - s * 0.1f, base), 90f, 165f, false)
        path.arcTo(RectF(cx - s * 0.27f, base - s * 0.62f, cx + s * 0.23f, base - s * 0.12f), 190f, 145f, false)
        path.arcTo(RectF(cx + s * 0.06f, base - s * 0.4f, cx + s * 0.46f, base), 280f, 170f, false)
        path.close()
        c.drawPath(path, p)
    }

    fun clipboard(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val w = s * 0.33f; val h = s * 0.4f
        c.drawRoundRect(RectF(cx - w, cy - h * 0.8f, cx + w, cy + h), s * 0.06f, s * 0.06f, p)
        val old = p.style; p.style = Paint.Style.FILL_AND_STROKE
        c.drawRoundRect(RectF(cx - w * 0.42f, cy - h, cx + w * 0.42f, cy - h * 0.68f), s * 0.03f, s * 0.03f, p)
        p.style = old
        for ((y, r) in listOf(-0.2f to 0.5f, 0.2f to 0.5f, 0.6f to 0.1f)) c.drawLine(cx - w * 0.5f, cy + h * y, cx + w * r, cy + h * y, p)
    }

    fun back(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val w = s * 0.38f
        c.drawLine(cx - w, cy, cx + w, cy, p)
        c.drawLine(cx - w, cy, cx - w * 0.1f, cy - w * 0.9f, p); c.drawLine(cx - w, cy, cx - w * 0.1f, cy + w * 0.9f, p)
    }

    fun switch(c: Canvas, cx: Float, cy: Float, s: Float, on: Boolean, track: Paint, knob: Paint) {
        val w = s * 0.46f; val h = s * 0.27f
        c.drawRoundRect(RectF(cx - w, cy - h, cx + w, cy + h), h, h, track)
        c.drawCircle(if (on) cx + w - h else cx - w + h, cy, h * 0.58f, knob)
    }

    fun pencil(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        c.save(); c.rotate(45f, cx, cy)
        val w = s * 0.12f; val h = s * 0.46f
        path.reset()
        path.moveTo(cx - w, cy - h); path.lineTo(cx + w, cy - h); path.lineTo(cx + w, cy + h * 0.6f)
        path.lineTo(cx, cy + h); path.lineTo(cx - w, cy + h * 0.6f); path.close()
        c.drawPath(path, p)
        c.drawLine(cx - w, cy - h * 0.6f, cx + w, cy - h * 0.6f, p)
        c.restore()
    }

    fun pin(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val w = s * 0.17f
        path.reset()
        path.moveTo(cx - w, cy - s * 0.42f); path.lineTo(cx - w, cy - s * 0.08f); path.lineTo(cx - w * 1.8f, cy + s * 0.1f)
        path.lineTo(cx + w * 1.8f, cy + s * 0.1f); path.lineTo(cx + w, cy - s * 0.08f); path.lineTo(cx + w, cy - s * 0.42f)
        c.drawPath(path, p)
        c.drawLine(cx - w * 1.5f, cy - s * 0.42f, cx + w * 1.5f, cy - s * 0.42f, p)
        c.drawLine(cx, cy + s * 0.1f, cx, cy + s * 0.44f, p)
    }

    fun trash(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val w = s * 0.28f; val h = s * 0.4f
        c.drawLine(cx - w * 1.3f, cy - h * 0.7f, cx + w * 1.3f, cy - h * 0.7f, p)
        c.drawLine(cx - w * 0.45f, cy - h, cx + w * 0.45f, cy - h, p)
        path.reset(); path.moveTo(cx - w, cy - h * 0.7f); path.lineTo(cx - w * 0.85f, cy + h); path.lineTo(cx + w * 0.85f, cy + h); path.lineTo(cx + w, cy - h * 0.7f)
        c.drawPath(path, p)
        for (d in floatArrayOf(-0.35f, 0.35f)) c.drawLine(cx + w * d, cy - h * 0.25f, cx + w * d, cy + h * 0.55f, p)
    }

    fun phone(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val w = s * 0.25f; val h = s * 0.42f
        c.drawRoundRect(RectF(cx - w, cy - h, cx + w, cy + h), s * 0.07f, s * 0.07f, p)
        c.drawLine(cx - w * 0.3f, cy + h * 0.65f, cx + w * 0.3f, cy + h * 0.65f, p)
    }

    fun link(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val h = s * 0.19f; val w = s * 0.44f
        c.drawArc(RectF(cx - w, cy - h, cx - w + 2 * h, cy + h), 90f, 180f, false, p)
        c.drawArc(RectF(cx + w - 2 * h, cy - h, cx + w, cy + h), 270f, 180f, false, p)
        for (y in floatArrayOf(-h, h)) {
            c.drawLine(cx - w + h, cy + y, cx - s * 0.09f, cy + y, p); c.drawLine(cx + s * 0.09f, cy + y, cx + w - h, cy + y, p)
        }
        c.drawLine(cx - w * 0.4f, cy, cx + w * 0.4f, cy, p)
    }

    fun mail(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val w = s * 0.43f; val h = s * 0.32f
        c.drawRoundRect(RectF(cx - w, cy - h, cx + w, cy + h), s * 0.06f, s * 0.06f, p)
        path.reset(); path.moveTo(cx - w, cy - h * 0.7f); path.lineTo(cx, cy + h * 0.15f); path.lineTo(cx + w, cy - h * 0.7f)
        c.drawPath(path, p)
    }

    fun close(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val d = s * 0.25f
        c.drawLine(cx - d, cy - d, cx + d, cy + d, p); c.drawLine(cx - d, cy + d, cx + d, cy - d, p)
    }

    /** Globe: switch to the next keyboard. */
    fun globe(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val r = s * 0.36f
        c.drawCircle(cx, cy, r, p)
        c.drawOval(RectF(cx - r * 0.45f, cy - r, cx + r * 0.45f, cy + r), p)
        c.drawLine(cx - r, cy, cx + r, cy, p)
        c.drawLine(cx, cy - r, cx, cy + r, p)
        val dy = r * 0.5f; val dx = r * 0.86f
        c.drawLine(cx - dx, cy - dy, cx + dx, cy - dy, p)
        c.drawLine(cx - dx, cy + dy, cx + dx, cy + dy, p)
    }

    fun check(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        val d = s * 0.3f
        path.reset(); path.moveTo(cx - d, cy); path.lineTo(cx - d * 0.25f, cy + d * 0.7f); path.lineTo(cx + d, cy - d * 0.6f)
        c.drawPath(path, p)
    }
}
