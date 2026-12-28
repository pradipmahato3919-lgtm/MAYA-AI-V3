package com.maya.ai

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

internal class MayaAvatarView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val s = size / 100f
        canvas.save()
        canvas.scale(s, s, cx, cy)
        paint.color = 0xFF44317D.toInt()
        canvas.drawCircle(cx, cy, 48f, paint)
        paint.color = 0xFF211B51.toInt()
        canvas.drawOval(RectF(cx - 32, cy - 40, cx + 32, cy + 40), paint)
        paint.color = 0xFF8F5BCE.toInt()
        val hair = Path().apply {
            moveTo(cx - 30, cy - 2)
            cubicTo(cx - 40, cy - 42, cx + 13, cy - 54, cx + 33, cy - 18)
            lineTo(cx + 28, cy + 32)
            lineTo(cx + 18, cy + 43)
            lineTo(cx + 10, cy + 4)
            lineTo(cx - 25, cy + 34)
            close()
        }
        canvas.drawPath(hair, paint)
        paint.color = 0xFFFFD6CF.toInt()
        canvas.drawOval(RectF(cx - 22, cy - 25, cx + 22, cy + 29), paint)
        paint.color = 0xFF7144A8.toInt()
        val fringe = Path().apply {
            moveTo(cx - 24, cy - 13)
            cubicTo(cx - 16, cy - 45, cx + 26, cy - 43, cx + 28, cy - 7)
            lineTo(cx + 10, cy - 19)
            lineTo(cx + 1, cy - 7)
            lineTo(cx - 10, cy - 20)
            lineTo(cx - 22, cy - 7)
            close()
        }
        canvas.drawPath(fringe, paint)
        paint.color = 0xFF4A315F.toInt()
        canvas.drawOval(RectF(cx - 13, cy - 2, cx - 6, cy + 8), paint)
        canvas.drawOval(RectF(cx + 6, cy - 2, cx + 13, cy + 8), paint)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(cx - 9, cy + 1, 2f, paint)
        canvas.drawCircle(cx + 10, cy + 1, 2f, paint)
        paint.color = 0xFFD96F92.toInt()
        canvas.drawCircle(cx - 16, cy + 12, 4f, paint)
        canvas.drawCircle(cx + 16, cy + 12, 4f, paint)
        paint.color = 0xFF8E3D63.toInt()
        canvas.drawArc(RectF(cx - 6, cy + 12, cx + 6, cy + 20), 15f, 150f, false, paint)
        canvas.restore()
    }
}
