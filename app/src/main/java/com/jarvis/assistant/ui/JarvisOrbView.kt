package com.jarvis.assistant.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class JarvisOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#FFD166")
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFE599")
    }

    private val argbEvaluator = ArgbEvaluator()
    private val auraColors = intArrayOf(
        Color.parseColor("#4D3314"), // উষ্ণ সোনালি আভা
        Color.parseColor("#2D1645"), // গভীর বেগুনি আভা
        Color.parseColor("#113440"), // নীলচে-সবুজ আভা
        Color.parseColor("#4D3314")
    )

    private var rotationAngle = 0f
    private var colorPhase = 0f
    private var targetAmplitude = 0.08f
    private var currentAmplitude = 0.08f
    private val wavePath = Path()
    private val arcRect = RectF()

    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 6000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            rotationAngle = anim.animatedValue as Float
            colorPhase = (rotationAngle / 360f) * (auraColors.size - 1)
            currentAmplitude += (targetAmplitude - currentAmplitude) * 0.18f
            invalidate()
        }
    }

    init {
        animator.start()
    }

    /**
     * SpeechRecognizer-এর onRmsChanged থেকে পাওয়া সাউন্ড লেভেল এখানে পাঠানো হবে
     */
    fun updateVoiceLevel(rmsDb: Float) {
        val normalized = ((rmsDb + 2f) / 12f).coerceIn(0.05f, 1.0f)
        targetAmplitude = normalized
    }

    fun resetVoiceLevel() {
        targetAmplitude = 0.08f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        // ১. জিমিনির মতো ডাইনামিক রঙ বদলানো ব্যাকগ্রাউন্ড
        val idx = colorPhase.toInt().coerceIn(0, auraColors.size - 2)
        val fraction = colorPhase - idx
        val activeTopColor = argbEvaluator.evaluate(fraction, auraColors[idx], auraColors[idx + 1]) as Int

        bgPaint.shader = RadialGradient(
            w * 0.55f,
            h * 0.12f,
            h * 0.65f,
            intArrayOf(activeTopColor, Color.parseColor("#120E1A"), Color.parseColor("#050507")),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // ২. মাঝখানের গোল্ডেন অরব ও ভয়েস ওয়েভের অবস্থান
        val cx = w / 2f
        val cy = h * 0.50f
        val baseRadius = min(w, h) * 0.21f
        val dynamicRadius = baseRadius * (1f + currentAmplitude * 0.35f)

        // ভেতরের উজ্জ্বল সোনালি আভা (Core Glow)
        corePaint.shader = RadialGradient(
            cx, cy, dynamicRadius * 1.3f,
            intArrayOf(
                Color.parseColor("#88FFB703"),
                Color.parseColor("#33FB8500"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, dynamicRadius * 1.3f, corePaint)

        // দুই পাশের ভয়েস ওয়েভ (কথা বলার সাথে ঢেউ খেলবে)
        drawVoiceWaves(canvas, cx, cy, dynamicRadius)

        // ঘূর্ণায়মান গোল্ডেন পার্টিকেল ও রিং
        for (i in 0 until 5) {
            val layerRadius = dynamicRadius * (0.55f + i * 0.13f)
            val dir = if (i % 2 == 0) 1f else -1f
            val speed = (1.2f + i * 0.4f) * (1f + currentAmplitude * 1.5f)
            val startAngle = (rotationAngle * dir * speed + i * 45f) % 360f

            orbPaint.strokeWidth = (2.5f + (4 - i) * 0.6f)
            orbPaint.color = if (i % 2 == 0) Color.parseColor("#FFB703") else Color.parseColor("#FFE082")
            orbPaint.alpha = (140 + (currentAmplitude * 115)).toInt().coerceIn(120, 255)

            arcRect.set(cx - layerRadius, cy - layerRadius, cx + layerRadius, cy + layerRadius)
            canvas.drawArc(arcRect, startAngle, 110f + currentAmplitude * 60f, false, orbPaint)
            canvas.drawArc(arcRect, startAngle + 180f, 85f + currentAmplitude * 50f, false, orbPaint)

            // রিংয়ের চারপাশে ছোট আলোককণা (Particles)
            val rad = Math.toRadians(startAngle.toDouble())
            val px = cx + (layerRadius * cos(rad)).toFloat()
            val py = cy + (layerRadius * sin(rad)).toFloat()
            particlePaint.alpha = max(130, (currentAmplitude * 255).toInt())
            canvas.drawCircle(px, py, 3.5f + currentAmplitude * 3f, particlePaint)
        }
    }

    private fun drawVoiceWaves(canvas: Canvas, cx: Float, cy: Float, orbRadius: Float) {
        wavePath.reset()
        val maxWaveHeight = orbRadius * (0.12f + currentAmplitude * 0.65f)
        val phaseShift = Math.toRadians((rotationAngle * 4f).toDouble())

        var x = 0f
        while (x <= width) {
            val distFromCenter = kotlin.math.abs(x - cx)
            // অরবের ঠিক ভেতরে ওয়েভ হালকা রেখে দুই পাশে ছড়িয়ে দেওয়া
            val envelope = if (distFromCenter < orbRadius * 0.7f) {
                0.2f
            } else {
                val edgeFade = 1f - ((distFromCenter - orbRadius * 0.7f) / (width * 0.5f)).coerceIn(0f, 1f)
                edgeFade
            }
            val yOffset = (sin(x * 0.045 + phaseShift) * maxWaveHeight * envelope).toFloat()
            if (x == 0f) wavePath.moveTo(x, cy + yOffset) else wavePath.lineTo(x, cy + yOffset)
            x += 6f
        }
        wavePaint.alpha = (90 + currentAmplitude * 165).toInt().coerceIn(90, 255)
        canvas.drawPath(wavePath, wavePaint)
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }
}
