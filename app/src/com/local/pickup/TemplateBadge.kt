package com.local.pickup

import android.graphics.Canvas
import android.graphics.Paint
import android.text.style.ReplacementSpan
import kotlin.math.ceil

/** Display a short label while keeping the editable template marker intact. */
internal class TemplateBadge(private val label: String, private val foreground: Int,
    private val fill: Int, private val inset: Int) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int,
        fm: Paint.FontMetricsInt?): Int = ceil(paint.measureText(label)).toInt() + inset * 2

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val previous = paint.color
        val width = getSize(paint, text, start, end, null)
        paint.color = fill
        canvas.drawRoundRect(x, y + paint.ascent(), x + width, y + paint.descent(),
            inset.toFloat(), inset.toFloat(), paint)
        paint.color = foreground
        canvas.drawText(label, x + inset, y.toFloat(), paint)
        paint.color = previous
    }
}
