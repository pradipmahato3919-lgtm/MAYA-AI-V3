package com.maya.ai

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.sin

internal enum class MayaPose {
    IDLE,
    HAPPY,
    LISTENING,
    THINKING,
    SPEAKING,
    WAVING
}

internal class MayaAvatarView(context: Context) : View(context) {
    private val paint = Paint()
    private val bounds = RectF()
    private val path = Path()
    private val glowShader = RadialGradient(
        50f,
        70f,
        52f,
        intArrayOf(0x665E5BFF, 0x0010152F),
        null,
        Shader.TileMode.CLAMP
    )
    private val outfitShader = LinearGradient(
        35f,
        52f,
        68f,
        112f,
        intArrayOf(0xFFB388FF.toInt(), 0xFF5425B8.toInt(), 0xFF10152F.toInt()),
        null,
        Shader.TileMode.CLAMP
    )
    private var pulse = 1f
    private var mouthOpen = 0f
    private var waveOffset = 0f
    private var pulseAnimator: ValueAnimator? = null

    var pose: MayaPose = MayaPose.IDLE
        set(value) {
            if (field != value) {
                field = value
                if (value != MayaPose.SPEAKING) mouthOpen = 0f
                if (value != MayaPose.WAVING) waveOffset = 0f
                invalidate()
            }
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = minOf(width / 100f, height / 140f)
        if (scale <= 0f) return

        canvas.save()
        canvas.translate((width - 100f * scale) / 2f, (height - 140f * scale) / 2f)
        canvas.scale(scale, scale)
        canvas.scale(pulse, pulse, 50f, 70f)

        fill(0xFFFFFFFF.toInt(), glowShader)
        canvas.drawCircle(50f, 70f, 52f, paint)

        drawLegs(canvas)
        drawArms(canvas)
        drawOutfit(canvas)
        drawHairBack(canvas)
        drawFace(canvas)
        drawHairFringe(canvas)
        drawExpression(canvas)
        canvas.restore()
    }

    private fun drawLegs(canvas: Canvas) {
        fill(0xFF211B51.toInt())
        bounds.set(39f, 108f, 48f, 128f)
        canvas.drawRoundRect(bounds, 4f, 4f, paint)
        bounds.set(52f, 108f, 61f, 128f)
        canvas.drawRoundRect(bounds, 4f, 4f, paint)
        fill(0xFF17152D.toInt())
        bounds.set(35f, 123f, 50f, 131f)
        canvas.drawOval(bounds, paint)
        bounds.set(50f, 123f, 65f, 131f)
        canvas.drawOval(bounds, paint)
    }

    private fun drawArms(canvas: Canvas) {
        stroke(0xFFFFD5C2.toInt(), 8f)
        path.rewind()
        path.moveTo(38f, 59f)
        path.lineTo(29f, 76f)
        path.lineTo(33f, 93f)
        canvas.drawPath(path, paint)

        path.rewind()
        path.moveTo(62f, 59f)
        if (pose == MayaPose.WAVING) {
            val handHeight = waveOffset * 0.6f
            path.lineTo(72f, 47f)
            path.lineTo(77f + waveOffset, 34f + handHeight)
        } else {
            path.lineTo(71f, 76f)
            path.lineTo(67f, 93f)
        }
        canvas.drawPath(path, paint)
        if (pose == MayaPose.WAVING) {
            fill(0xFFFFD5C2.toInt())
            val handX = 78f + waveOffset
            val handY = 32f + waveOffset * 0.6f
            canvas.drawCircle(handX, handY, 5f, paint)
            stroke(0xFFFFD5C2.toInt(), 2.5f)
            canvas.drawLine(handX - 1f, handY - 3f, handX - 3f, handY - 8f, paint)
            canvas.drawLine(handX + 2f, handY - 3f, handX + 3f, handY - 8f, paint)
        }
    }

    private fun drawOutfit(canvas: Canvas) {
        path.rewind()
        path.moveTo(39f, 51f)
        path.lineTo(61f, 51f)
        path.cubicTo(71f, 54f, 73f, 66f, 77f, 106f)
        path.lineTo(64f, 112f)
        path.lineTo(36f, 112f)
        path.lineTo(23f, 106f)
        path.cubicTo(27f, 66f, 29f, 54f, 39f, 51f)
        path.close()
        fill(0xFFFFFFFF.toInt(), outfitShader)
        canvas.drawPath(path, paint)

        stroke(0xFFD8C6FF.toInt(), 1.5f)
        canvas.drawLine(50f, 55f, 50f, 107f, paint)

        stroke(0xFFE3D5FF.toInt(), 1.2f)
        path.rewind()
        path.moveTo(42f, 52f)
        path.lineTo(50f, 62f)
        path.lineTo(58f, 52f)
        canvas.drawPath(path, paint)
    }

    private fun drawHairBack(canvas: Canvas) {
        fill(0xFF17152D.toInt())
        path.rewind()
        path.moveTo(33f, 30f)
        path.cubicTo(29f, 8f, 42f, 5f, 51f, 7f)
        path.cubicTo(68f, 8f, 72f, 22f, 67f, 38f)
        path.lineTo(68f, 52f)
        path.cubicTo(64f, 59f, 59f, 53f, 58f, 47f)
        path.lineTo(41f, 50f)
        path.cubicTo(39f, 58f, 33f, 57f, 31f, 51f)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawFace(canvas: Canvas) {
        fill(0xFFFFD5C2.toInt())
        bounds.set(34f, 14f, 66f, 49f)
        canvas.drawOval(bounds, paint)

        when (pose) {
            MayaPose.IDLE -> drawOpenEyes(canvas, 1f, 0f, 0f)
            MayaPose.HAPPY, MayaPose.WAVING -> drawClosedEyes(canvas)
            MayaPose.LISTENING -> {
                drawBrows(canvas, raised = true)
                drawOpenEyes(canvas, 1.15f, 0f, 0f)
            }
            MayaPose.THINKING -> {
                drawBrows(canvas, raised = false)
                drawOpenEyes(canvas, 0.92f, -1.5f, -1.8f)
            }
            MayaPose.SPEAKING -> drawOpenEyes(canvas, 0.96f, 0f, 0f)
        }

        val blush = if (pose == MayaPose.HAPPY || pose == MayaPose.WAVING) {
            0xFFD96F92.toInt()
        } else {
            0xA8D96F92.toInt()
        }
        fill(blush)
        bounds.set(36f, 37f, 43f, 41f)
        canvas.drawOval(bounds, paint)
        bounds.set(57f, 37f, 64f, 41f)
        canvas.drawOval(bounds, paint)
    }

    private fun drawOpenEyes(canvas: Canvas, scale: Float, gazeX: Float, gazeY: Float) {
        drawOpenEye(canvas, 43f, scale, gazeX, gazeY)
        drawOpenEye(canvas, 57f, scale, gazeX, gazeY)
    }

    private fun drawOpenEye(canvas: Canvas, centerX: Float, scale: Float, gazeX: Float, gazeY: Float) {
        fill(0xFFFFF8FF.toInt())
        bounds.set(centerX - 4.2f * scale, 27f, centerX + 4.2f * scale, 36f)
        canvas.drawOval(bounds, paint)

        fill(0xFF6846A5.toInt())
        bounds.set(
            centerX - 2.5f * scale + gazeX,
            29f + gazeY,
            centerX + 2.5f * scale + gazeX,
            36f + gazeY
        )
        canvas.drawOval(bounds, paint)

        fill(0xFF211B51.toInt())
        bounds.set(
            centerX - 1.3f * scale + gazeX,
            30f + gazeY,
            centerX + 1.3f * scale + gazeX,
            36f + gazeY
        )
        canvas.drawOval(bounds, paint)

        fill(0xFFFFFFFF.toInt())
        canvas.drawCircle(centerX - 1f + gazeX, 31f + gazeY, 1.1f, paint)
    }

    private fun drawClosedEyes(canvas: Canvas) {
        stroke(0xFF4A315F.toInt(), 2.2f)
        path.rewind()
        path.moveTo(39f, 32f)
        path.quadTo(43f, 27f, 47f, 32f)
        canvas.drawPath(path, paint)
        path.rewind()
        path.moveTo(53f, 32f)
        path.quadTo(57f, 27f, 61f, 32f)
        canvas.drawPath(path, paint)
    }

    private fun drawBrows(canvas: Canvas, raised: Boolean) {
        stroke(0xFF302044.toInt(), 1.8f)
        path.rewind()
        path.moveTo(39f, if (raised) 25f else 27f)
        path.quadTo(43f, if (raised) 22f else 25f, 47f, 26f)
        canvas.drawPath(path, paint)
        path.rewind()
        path.moveTo(53f, 26f)
        path.quadTo(57f, if (raised) 22f else 24f, 61f, if (raised) 25f else 27f)
        canvas.drawPath(path, paint)
    }

    private fun drawHairFringe(canvas: Canvas) {
        fill(0xFF302044.toInt())
        path.rewind()
        path.moveTo(34f, 27f)
        path.cubicTo(34f, 11f, 44f, 8f, 53f, 10f)
        path.cubicTo(64f, 11f, 68f, 18f, 66f, 29f)
        path.lineTo(59f, 22f)
        path.lineTo(53f, 29f)
        path.lineTo(47f, 21f)
        path.lineTo(40f, 29f)
        path.close()
        canvas.drawPath(path, paint)

        stroke(0xFF8F5BCE.toInt(), 1.3f)
        path.rewind()
        path.moveTo(43f, 13f)
        path.quadTo(49f, 10f, 55f, 13f)
        path.moveTo(38f, 20f)
        path.quadTo(40f, 16f, 44f, 14f)
        canvas.drawPath(path, paint)
    }

    private fun drawExpression(canvas: Canvas) {
        when (pose) {
            MayaPose.IDLE -> {
                stroke(0xFF8E3D63.toInt(), 1.8f)
                bounds.set(46f, 37f, 54f, 43f)
                canvas.drawArc(bounds, 15f, 150f, false, paint)
            }
            MayaPose.HAPPY, MayaPose.WAVING -> {
                stroke(0xFF8E3D63.toInt(), 2f)
                bounds.set(43f, 35f, 57f, 45f)
                canvas.drawArc(bounds, 15f, 150f, false, paint)
            }
            MayaPose.LISTENING -> {
                fill(0xFF8E3D63.toInt())
                bounds.set(48f, 38f, 52f, 42f)
                canvas.drawOval(bounds, paint)
                stroke(0xFFB388FF.toInt(), 1.8f)
                bounds.set(63f, 27f, 70f, 40f)
                canvas.drawArc(bounds, -60f, 120f, false, paint)
                bounds.set(64f, 24f, 74f, 43f)
                canvas.drawArc(bounds, -60f, 120f, false, paint)
            }
            MayaPose.THINKING -> {
                stroke(0xFF8E3D63.toInt(), 1.8f)
                path.rewind()
                path.moveTo(47f, 40f)
                path.quadTo(50f, 38f, 53f, 40f)
                canvas.drawPath(path, paint)
                fill(0xFF5425B8.toInt())
                paint.textSize = 14f
                canvas.drawText("?", 63f, 18f, paint)
            }
            MayaPose.SPEAKING -> {
                fill(0xFF8E3D63.toInt())
                val mouthHeight = 2f + 7f * mouthOpen
                bounds.set(47f, 39f - mouthHeight / 2f, 53f, 39f + mouthHeight / 2f)
                canvas.drawOval(bounds, paint)
            }
        }
    }

    private fun fill(color: Int, shader: Shader? = null) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.shader = shader
    }

    private fun stroke(color: Int, width: Float) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = width
        paint.color = color
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimationState()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateAnimationState()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateAnimationState()
    }

    private fun updateAnimationState() {
        if (isAttachedToWindow && isShown && !isInEditMode) {
            if (pulseAnimator != null) return
            pulseAnimator = ValueAnimator.ofFloat(0.97f, 1.03f).apply {
                duration = 1400L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { animator ->
                    pulse = animator.animatedValue as Float
                    val elapsed = animator.currentPlayTime.toDouble()
                    mouthOpen = if (pose == MayaPose.SPEAKING) {
                        ((sin(elapsed / 90.0) + 1.0) / 2.0).toFloat()
                    } else {
                        0f
                    }
                    waveOffset = if (pose == MayaPose.WAVING) {
                        sin(elapsed / 230.0).toFloat()
                    } else {
                        0f
                    }
                    invalidate()
                }
                start()
            }
        } else {
            pulseAnimator?.cancel()
            pulseAnimator = null
            pulse = 1f
            mouthOpen = 0f
            waveOffset = 0f
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        pulse = 1f
        mouthOpen = 0f
        waveOffset = 0f
        super.onDetachedFromWindow()
    }
}
