package com.darko44.launo.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Visage LAUNO composé de 35 316 particules.
 * Animation légère : points déterministes, dessin Canvas et pulsation douce.
 */
class ParticleFaceView(context: Context) : View(context) {
    private data class Dot(val x: Float, val y: Float, val phase: Float, val radius: Float)
    private val dots = ArrayList<Dot>(35_316)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var time = 0f
    private var active = false
    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
        duration = 5200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            time = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        isFocusable = false
        val random = Random(44044)
        repeat(35_316) {
            val a = random.nextFloat() * (Math.PI * 2).toFloat()
            val r = kotlin.math.sqrt(random.nextFloat()) * 0.94f
            dots.add(Dot(0.5f + cos(a) * r * 0.43f, 0.5f + sin(a) * r * 0.47f,
                random.nextFloat() * 6.28f, 0.7f + random.nextFloat() * 1.15f))
        }
        animator.start()
    }

    fun setSpeaking(speaking: Boolean) {
        active = speaking
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val side = minOf(w, h) * 0.92f
        val left = (w - side) / 2f
        val top = (h - side) / 2f
        val centerX = left + side / 2f
        val centerY = top + side / 2f
        val scale = side
        val pulse = if (active) 1.0f + 0.025f * sin(time * 2.5f) else 1.0f
        paint.style = Paint.Style.FILL
        dots.forEachIndexed { index, dot ->
            val wave = sin(time + dot.phase) * if (active) 0.009f else 0.003f
            val x = centerX + (dot.x - 0.5f) * scale * pulse + wave * scale
            val y = centerY + (dot.y - 0.5f) * scale * pulse
            val eyeZone = (dot.y in 0.39f..0.47f) && (dot.x in 0.30f..0.70f)
            val mouthZone = dot.y in 0.59f..0.68f && dot.x in 0.39f..0.61f
            val glow = if (active && mouthZone) 210 else if (eyeZone) 235 else 150
            paint.color = if (index % 3 == 0) 0xFF8A65FF.toInt() else 0xFF35C8FF.toInt()
            paint.alpha = (glow + 35f * sin(time * 1.7f + dot.phase)).toInt().coerceIn(80, 255)
            canvas.drawCircle(x, y, dot.radius * (if (active && mouthZone) 1.35f else 1f), paint)
        }
        // Contour discret pour donner une silhouette lumineuse au visage.
        paint.color = 0x5535C8FF
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        canvas.drawOval(RectF(centerX - side * 0.45f, centerY - side * 0.48f,
            centerX + side * 0.45f, centerY + side * 0.48f), paint)
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }
}
