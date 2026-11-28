package com.wificontrol.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** מד עוצמת אות בן 4 פסים */
class SignalView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var bars: Int = 0
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val gap = w * 0.09f
        val bw = (w - gap * 3) / 4f
        val active = when {
            bars >= 3 -> 0xFF22D3EE.toInt()
            bars == 2 -> 0xFFF59E0B.toInt()
            else -> 0xFFF87171.toInt()
        }
        for (i in 0..3) {
            val bh = h * (0.32f + 0.68f * i / 3f)
            val left = i * (bw + gap)
            paint.color = if (i < bars) active else 0x33FFFFFF
            canvas.drawRoundRect(left, h - bh, left + bw, h, bw / 3f, bw / 3f, paint)
        }
    }
}
