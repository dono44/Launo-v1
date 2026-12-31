package com.darko44.launo.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.*
import kotlin.random.Random

/**
 * Avatar féminin de LAUNO, de face, construit en particules lumineuses.
 * Le mouvement est volontairement léger pour rester fluide sur Android.
 */
class ParticleFaceView(context: Context) : View(context) {
    private data class Dot(val x: Float, val y: Float, val phase: Float, val radius: Float, val zone: Int)
    private val dots = ArrayList<Dot>(22000)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var time = 0f
    private var active = false
    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
        duration = 4200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { time = it.animatedValue as Float; invalidate() }
    }

    init {
        isFocusable = false
        val random = Random(44044)
        fun add(x: Float, y: Float, zone: Int, radius: Float = 0.75f) {
            if (x in 0.03f..0.97f && y in 0.03f..0.97f) {
                dots.add(Dot(x, y, random.nextFloat() * 6.28f, radius * (0.65f + random.nextFloat() * 0.8f), zone))
            }
        }
        // Chevelure longue, contours et mèches.
        repeat(6200) {
            val side = if (random.nextBoolean()) -1f else 1f
            val y = 0.18f + random.nextFloat() * 0.72f
            val x = 0.5f + side * (0.20f + random.nextFloat() * 0.18f)
            add(x, y, 0)
        }
        repeat(2600) {
            val a = random.nextFloat() * PI.toFloat()
            val x = 0.5f + cos(a) * (0.25f + random.nextFloat() * 0.08f)
            val y = 0.40f + sin(a) * 0.36f
            add(x, y, 0)
        }
        // Visage ovale, frontal et symétrique.
        repeat(6200) {
            val a = random.nextFloat() * 2f * PI.toFloat()
            val r = sqrt(random.nextFloat())
            add(0.5f + cos(a) * 0.245f * r, 0.47f + sin(a) * 0.335f * r, 1)
        }
        // Sourcils, yeux et iris regardant droit devant.
        for (cx in listOf(0.405f, 0.595f)) {
            repeat(500) {
                val x = cx + (random.nextFloat() - 0.5f) * 0.105f
                val y = 0.425f + (random.nextFloat() - 0.5f) * 0.028f
                add(x, y, 2, 0.95f)
            }
            repeat(420) {
                val a = random.nextFloat() * 2f * PI.toFloat()
                add(cx + cos(a) * 0.035f, 0.465f + sin(a) * 0.018f, 3, 1.1f)
            }
            repeat(150) {
                add(cx + (random.nextFloat() - 0.5f) * 0.018f,
                    0.465f + (random.nextFloat() - 0.5f) * 0.018f, 4, 1.2f)
            }
        }
        // Nez délicat et lèvres.
        repeat(500) {
            val y = 0.48f + random.nextFloat() * 0.105f
            add(0.5f + (random.nextFloat() - 0.5f) * (0.018f + (y - 0.48f) * 0.25f), y, 5)
        }
        repeat(700) {
            val x = (random.nextFloat() - 0.5f) * 0.14f
            val y = 0.625f + abs(x) * 0.20f + (random.nextFloat() - 0.5f) * 0.012f
            add(0.5f + x, y, 6, 1.05f)
        }
        // Pommettes lumineuses.
        repeat(700) {
            val side = if (random.nextBoolean()) -1f else 1f
            add(0.5f + side * (0.14f + random.nextFloat() * 0.055f),
                0.555f + (random.nextFloat() - 0.5f) * 0.055f, 7)
        }
        // Épaules et cou pour une silhouette féminine complète.
        repeat(1500) {
            val y = 0.79f + random.nextFloat() * 0.16f
            val x = 0.5f + (random.nextFloat() - 0.5f) * (0.22f + (y - 0.79f) * 2.4f)
            add(x, y, 0)
        }
        animator.start()
    }

    fun setSpeaking(speaking: Boolean) { active = speaking; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val side = min(w, h) * 0.98f
        val left = (w - side) / 2f
        val top = (h - side) / 2f
        val cx = left + side / 2f
        val cy = top + side / 2f
        paint.style = Paint.Style.FILL
        dots.forEach { dot ->
            val wave = sin(time * 1.3f + dot.phase) * if (active) 0.006f else 0.0025f
            var y = dot.y
            if (active && dot.zone == 6) y += sin(time * 8f) * 0.008f
            val x = cx + (dot.x - 0.5f) * side + wave * side
            val py = top + y * side
            val color = when (dot.zone) {
                2, 3, 4 -> 0xFFFFD6F1.toInt()
                5, 6 -> 0xFFFF72C6.toInt()
                7 -> 0xFFFF9BCF.toInt()
                0 -> 0xFF9A72FF.toInt()
                else -> 0xFF45D9E8.toInt()
            }
            paint.color = color
            val glow = if (active && dot.zone == 6) 255 else (150 + 70 * (0.5f + 0.5f * sin(time * 2f + dot.phase))).toInt()
            paint.alpha = glow.coerceIn(90, 255)
            val radius = dot.radius * if (active && dot.zone == 6) 1.55f else 1f
            canvas.drawCircle(x, py, radius, paint)
        }
        paint.color = 0x6645D9E8
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        canvas.drawOval(RectF(cx - side * 0.34f, top + side * 0.12f, cx + side * 0.34f, top + side * 0.91f), paint)
    }

    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }
}
