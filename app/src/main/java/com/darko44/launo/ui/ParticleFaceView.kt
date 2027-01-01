package com.darko44.launo.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.*
import kotlin.random.Random

/**
 * Visage holographique de LAUNO : volume du visage, mèches, yeux, lèvres
 * et halo dessinés en particules animées. Aucun asset réseau n'est requis.
 */
class ParticleFaceView(context: Context) : View(context) {
    private data class Dot(
        val x: Float,
        val y: Float,
        val phase: Float,
        val radius: Float,
        val zone: Int
    )

    private val dots = ArrayList<Dot>(12000)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var time = 0f
    private var speaking = false
    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
        duration = 8000L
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
        fun add(x: Float, y: Float, zone: Int, radius: Float = 0.8f) {
            if (x in 0.025f..0.975f && y in 0.025f..0.975f) {
                dots.add(
                    Dot(
                        x, y, random.nextFloat() * (2f * PI.toFloat()),
                        radius * (0.62f + random.nextFloat() * 0.85f), zone
                    )
                )
            }
        }

        // Chevelure volumineuse : masse, mèches latérales et courbes lumineuses.
        repeat(3600) {
            val side = if (random.nextBoolean()) -1f else 1f
            val y = 0.12f + random.nextFloat() * 0.78f
            val x = 0.5f + side * (0.205f + random.nextFloat() * 0.205f)
            add(x, y, 0, 0.88f)
        }
        repeat(420) {
            val a = random.nextFloat() * PI.toFloat()
            val r = 0.84f + random.nextFloat() * 0.22f
            add(0.5f + cos(a) * 0.31f * r, 0.43f + sin(a) * 0.39f * r, 0, 0.9f)
        }
        repeat(900) {
            val side = if (random.nextBoolean()) -1f else 1f
            val y = 0.22f + random.nextFloat() * 0.65f
            val x = 0.5f + side * (0.30f + 0.035f * sin(y * 12f))
            add(x, y, 8, 0.9f)
        }

        // Peau : nuage dense dans une forme ovale, avec un léger resserrement du menton.
        repeat(3200) {
            val a = random.nextFloat() * 2f * PI.toFloat()
            val r = sqrt(random.nextFloat())
            val rawY = sin(a) * 0.345f * r
            val jaw = 1f - 0.23f * max(0f, rawY / 0.345f)
            add(0.5f + cos(a) * 0.245f * r * jaw, 0.475f + rawY, 1, 0.78f)
        }

        // Front et arcades sourcilières.
        for (cx in listOf(0.397f, 0.603f)) {
            repeat(240) {
                val u = (random.nextFloat() - 0.5f) * 0.126f
                val curve = -0.014f * (1f - abs(u) / 0.063f)
                add(cx + u, 0.407f + curve + (random.nextFloat() - 0.5f) * 0.010f, 2, 1.02f)
            }
            // Forme en amande des yeux.
            repeat(280) {
                val t = random.nextFloat() * 2f * PI.toFloat()
                val x = cx + cos(t) * 0.057f
                val y = 0.465f + sin(t) * 0.024f * (0.70f + 0.30f * abs(cos(t)))
                add(x, y, 3, 0.95f)
            }
            // Iris, anneau lumineux et pupille.
            repeat(200) {
                val t = random.nextFloat() * 2f * PI.toFloat()
                val r = sqrt(random.nextFloat())
                add(cx + cos(t) * 0.024f * r, 0.466f + sin(t) * 0.018f * r, 4, 1.2f)
            }
            repeat(90) {
                val t = random.nextFloat() * 2f * PI.toFloat()
                add(cx + cos(t) * 0.009f, 0.466f + sin(t) * 0.010f, 5, 1.28f)
            }
            // Cils supérieurs.
            repeat(60) {
                val u = random.nextFloat() * 0.116f - 0.058f
                val y = 0.450f - 0.015f * (1f - abs(u) / 0.058f)
                add(cx + u, y + random.nextFloat() * 0.006f, 6, 0.88f)
            }
        }

        // Nez : arête douce et ailes du nez.
        repeat(240) {
            val y = 0.482f + random.nextFloat() * 0.122f
            val width = 0.006f + (y - 0.482f) * 0.19f
            add(0.5f + (random.nextFloat() - 0.5f) * width, y, 7, 0.72f)
        }
        repeat(80) {
            val side = if (random.nextBoolean()) -1f else 1f
            add(0.5f + side * (0.018f + random.nextFloat() * 0.014f),
                0.596f + (random.nextFloat() - 0.5f) * 0.014f, 7, 0.95f)
        }

        // Lèvres dessinées en deux courbes, avec un creux central naturel.
        repeat(380) {
            val u = (random.nextFloat() - 0.5f) * 0.158f
            val x = 0.5f + u
            val shape = abs(u) / 0.079f
            val upper = 0.632f - 0.014f * (1f - shape) +
                0.008f * exp(-((abs(u) - 0.018f) * 150f).pow(2))
            val lower = 0.641f + 0.020f * (1f - shape)
            val y = if (random.nextBoolean()) upper else lower
            add(x, y + (random.nextFloat() - 0.5f) * 0.009f, 9, 0.95f)
        }

        // Pommettes, cou et épaules.
        repeat(300) {
            val side = if (random.nextBoolean()) -1f else 1f
            add(0.5f + side * (0.145f + random.nextFloat() * 0.055f),
                0.555f + (random.nextFloat() - 0.5f) * 0.055f, 10, 0.75f)
        }
        repeat(520) {
            val y = 0.79f + random.nextFloat() * 0.16f
            val x = 0.5f + (random.nextFloat() - 0.5f) * (0.22f + (y - 0.79f) * 2.4f)
            add(x, y, 0, 0.85f)
        }

        animator.start()
    }

    /** Active les pulsations des lèvres et l'intensité lumineuse pendant la parole. */
    fun setSpeaking(value: Boolean) {
        speaking = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Portrait plein cadre : largeur et hauteur sont mises à l'échelle séparément.
        val sideX = w * 0.98f
        val sideY = h * 0.98f
        val left = (w - sideX) / 2f
        val top = (h - sideY) / 2f
        val cx = left + sideX / 2f
        val cy = top + sideY / 2f
        val haloRadius = min(sideX, sideY) * 0.52f

        // Halo profond derrière le visage.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, haloRadius,
            intArrayOf(0x443B62FF, 0x22201965, 0x00080C16),
            floatArrayOf(0f, 0.68f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawOval(RectF(cx - haloRadius, cy - haloRadius * 1.12f, cx + haloRadius, cy + haloRadius * 1.12f), paint)
        paint.shader = null

        val blinkWave = max(
            exp(-((time - 1.75f) * 13f).pow(2)),
            exp(-((time - 5.15f) * 13f).pow(2))
        )
        val eyeScale = 1f - 0.88f * blinkWave
        val mouthPulse = if (speaking) 1f + 0.34f * sin(time * 10f) else 1f

        dots.forEach { dot ->
            val drift = sin(time * 1.25f + dot.phase) * if (speaking) 0.007f else 0.0035f
            var xNorm = dot.x + drift
            var yNorm = dot.y

            if (dot.zone in 2..6) {
                val eyeCenter = if (dot.x < 0.5f) 0.402f else 0.598f
                if (abs(dot.x - eyeCenter) < 0.064f && dot.y in 0.425f..0.49f) {
                    yNorm = 0.465f + (dot.y - 0.465f) * eyeScale
                }
            }
            if (dot.zone == 9) {
                yNorm = 0.638f + (dot.y - 0.638f) * mouthPulse
            }

            val px = left + xNorm * sideX
            val py = top + yNorm * sideY
            val shimmer = 0.5f + 0.5f * sin(time * 2.1f + dot.phase)
            val color = when (dot.zone) {
                2, 3, 6 -> 0xFFFFD5ED.toInt()
                4, 5 -> 0xFF62E9FF.toInt()
                7 -> 0xFFB8E9FF.toInt()
                8 -> 0xFFB88CFF.toInt()
                9 -> 0xFFFF8BCB.toInt()
                10 -> 0xFFFFB4D9.toInt()
                0 -> 0xFFAA8BFF.toInt()
                else -> 0xFF72E6F7.toInt()
            }
            paint.color = color
            paint.alpha = (135 + shimmer * 120f).toInt().coerceIn(100, 255)
            val radius = dot.radius * if (speaking && dot.zone == 9) 1.35f else 1f
            canvas.drawCircle(px, py, radius, paint)
            if (dot.zone == 4 && shimmer > 0.78f) {
                paint.alpha = 85
                canvas.drawCircle(px, py, radius * 2.7f, paint)
            }
        }

        // Deux anneaux fins donnent une profondeur holographique sans masquer le visage.
        paint.color = 0x5545D9E8
        paint.alpha = 105
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawOval(
            RectF(cx - sideX * 0.35f, top + sideY * 0.105f,
                cx + sideX * 0.35f, top + sideY * 0.91f), paint
        )
        paint.color = 0x447F65FF
        paint.strokeWidth = 0.7f
        canvas.drawOval(
            RectF(cx - sideX * 0.39f, top + sideY * 0.08f,
                cx + sideX * 0.39f, top + sideY * 0.94f), paint
        )
        paint.style = Paint.Style.FILL
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }
}
