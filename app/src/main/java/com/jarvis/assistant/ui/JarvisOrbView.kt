package com.jarvis.assistant.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

enum class OrbState { IDLE, LISTENING, THINKING, SPEAKING }

/** অবস্থা অনুযায়ী অরব/ওয়েভের টার্গেট ভলিউম (০..১)। মিনি-ওয়েভও এটা ব্যবহার করে। */
internal fun orbTargetAmplitude(state: OrbState, t: Float, external: Float): Float {
    return when (state) {
        OrbState.LISTENING -> max(0.12f, external)
        OrbState.SPEAKING -> {
            val s = abs(sin(t * 9.1f)) * 0.5f +
                abs(sin(t * 5.3f + 1f)) * 0.3f +
                abs(sin(t * 13.7f + 2f)) * 0.2f
            val word = 0.65f + 0.35f * sin(t * 1.9f)
            (0.22f + 0.7f * s * word).coerceIn(0f, 1f)
        }
        OrbState.THINKING -> 0.16f + 0.08f * sin(t * 4f)
        OrbState.IDLE -> 0.07f + 0.02f * sin(t * 1.5f)
    }
}

class JarvisOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    // ---------- ব্যাকগ্রাউন্ড ব্লব (জেমিনির মতো ভাসমান রঙ) ----------
    private class BlobSpec(
        val rgb: Int, val alpha: Int,
        val bx: Float, val ax: Float, val fx: Float, val px: Float,
        val by: Float, val ay: Float, val fy: Float, val py: Float,
        val radiusFrac: Float
    )

    private class Blob(val spec: BlobSpec, val radius: Float, val shader: RadialGradient)

    private val blobSpecs = listOf(
        BlobSpec(0xC2409B, 235, 0.10f, 0.20f, 0.31f, 0.0f, 0.10f, 0.08f, 0.43f, 1.0f, 0.80f), // গোলাপি-ম্যাজেন্টা
        BlobSpec(0xF2A03A, 235, 0.92f, 0.16f, 0.27f, 2.0f, 0.12f, 0.09f, 0.37f, 0.5f, 0.85f), // কমলা-সোনালি
        BlobSpec(0x3B64D6, 215, 0.12f, 0.22f, 0.23f, 4.0f, 0.38f, 0.10f, 0.33f, 2.5f, 0.75f), // নীল
        BlobSpec(0x6B2FA8, 225, 0.50f, 0.28f, 0.19f, 1.0f, 0.26f, 0.12f, 0.29f, 3.5f, 0.85f), // বেগুনি
        BlobSpec(0x8A1F4F, 200, 0.62f, 0.22f, 0.35f, 5.0f, 0.44f, 0.08f, 0.41f, 0.2f, 0.65f)  // গাঢ় ম্যারুন
    )
    private val blobs = ArrayList<Blob>()
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fadePaint = Paint()

    // ---------- অরব ----------
    private val rnd = Random(42)
    private val ringCount = 15
    private val ringFrac = FloatArray(ringCount)
    private val ringWidth = FloatArray(ringCount)
    private val ringAlpha = IntArray(ringCount)
    private val ringSpeed = FloatArray(ringCount)
    private val ringSegs = Array(ringCount) { FloatArray(8) }
    private val ringSegCount = IntArray(ringCount)
    private val ringColors = intArrayOf(
        Color.parseColor("#FFC247"), Color.parseColor("#FFB703"), Color.parseColor("#FFE29A")
    )

    private val tickCount = 300
    private val tickAngle = FloatArray(tickCount)
    private val tickR = FloatArray(tickCount)
    private val tickLen = FloatArray(tickCount)
    private val tickSpeed = FloatArray(tickCount)
    private val tickA = FloatArray(tickCount * 4)
    private val tickB = FloatArray(tickCount * 4)

    private val pCount = 170
    private val pAngle = FloatArray(pCount)
    private val pR = FloatArray(pCount)
    private val pSpeed = FloatArray(pCount)
    private val pTier = IntArray(pCount)
    private val pPts = Array(3) { FloatArray(pCount * 2) }

    init {
        for (i in 0 until ringCount) {
            ringFrac[i] = 0.28f + 0.74f * i / (ringCount - 1) + rnd.nextFloat() * 0.02f
            ringWidth[i] = 0.7f + rnd.nextFloat() * 2.4f
            ringAlpha[i] = 70 + rnd.nextInt(160)
            ringSpeed[i] = (if (i % 2 == 0) 1f else -1f) * (5f + rnd.nextFloat() * 30f)
            val n = 3 + rnd.nextInt(2)
            ringSegCount[i] = n
            for (j in 0 until n) {
                ringSegs[i][j * 2] = rnd.nextFloat() * 360f
                ringSegs[i][j * 2 + 1] = 15f + rnd.nextFloat() * 80f
            }
        }
        for (i in 0 until tickCount) {
            tickAngle[i] = rnd.nextFloat() * 360f
            tickR[i] = 0.22f + rnd.nextFloat() * 0.82f
            tickLen[i] = 0.015f + rnd.nextFloat() * 0.075f
            val idx = (((tickR[i] - 0.28f) / 0.74f) * (ringCount - 1)).roundToInt().coerceIn(0, ringCount - 1)
            tickSpeed[i] = ringSpeed[idx]
        }
        for (i in 0 until pCount) {
            pAngle[i] = rnd.nextFloat() * 360f
            val u = rnd.nextFloat()
            pR[i] = 0.2f + 1.3f * u * u
            pSpeed[i] = (if (rnd.nextBoolean()) 1f else -1f) * (2f + rnd.nextFloat() * 13f)
            pTier[i] = rnd.nextInt(3)
        }
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tickPaintA = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#FFE08A")
        alpha = 235
    }
    private val tickPaintB = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#FFB703")
        alpha = 130
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#FFE9B0")
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFFDF2") }
    private val arcRect = RectF()

    // ---------- সাইড ওয়েভ ----------
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FFD27A")
    }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#FFD27A")
    }
    private val wavePath = Path()

    // ---------- অবস্থা ----------
    private var state = OrbState.IDLE
    private var externalLevel = 0f
    private var amp = 0.07f
    private var time = 0.0
    private var spinPhase = 0f
    private var lastFrame = 0L
    private var baseR = 200f

    fun setState(newState: OrbState) {
        state = newState
        if (newState != OrbState.LISTENING) externalLevel = 0f
    }

    /** SpeechRecognizer.onRmsChanged থেকে আসা ভলিউম */
    fun updateVoiceLevel(rmsDb: Float) {
        externalLevel = ((rmsDb + 2f) / 12f).coerceIn(0.05f, 1.0f)
    }

    fun resetVoiceLevel() {
        externalLevel = 0f
    }

    private fun argb(a: Int, rgb: Int): Int = (a.coerceIn(0, 255) shl 24) or (rgb and 0x00FFFFFF)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val wf = w.toFloat()
        val hf = h.toFloat()
        baseR = wf * 0.235f

        blobs.clear()
        for (spec in blobSpecs) {
            val radius = wf * spec.radiusFrac
            val a = spec.alpha
            val shader = RadialGradient(
                0f, 0f, radius,
                intArrayOf(
                    argb(a, spec.rgb),
                    argb((a * 0.55f).toInt(), spec.rgb),
                    argb((a * 0.18f).toInt(), spec.rgb),
                    argb(0, spec.rgb)
                ),
                floatArrayOf(0f, 0.35f, 0.7f, 1f),
                Shader.TileMode.CLAMP
            )
            blobs.add(Blob(spec, radius, shader))
        }

        fadePaint.shader = LinearGradient(
            0f, hf * 0.26f, 0f, hf * 0.62f,
            intArrayOf(Color.TRANSPARENT, Color.BLACK),
            null,
            Shader.TileMode.CLAMP
        )

        glowPaint.shader = RadialGradient(
            0f, 0f, baseR * 1.9f,
            intArrayOf(
                Color.parseColor("#66FFB703"),
                Color.parseColor("#44FB8500"),
                Color.parseColor("#18FB8500"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.35f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )

        corePaint.shader = RadialGradient(
            0f, 0f, baseR * 0.5f,
            intArrayOf(
                Color.parseColor("#FFFFF6DC"),
                Color.parseColor("#FFFFC85A"),
                Color.parseColor("#66FFB703"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.25f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || blobs.isEmpty()) return

        // সময় ও ভলিউম আপডেট
        val now = SystemClock.uptimeMillis()
        if (lastFrame == 0L) lastFrame = now
        val dt = min(0.05f, (now - lastFrame) / 1000f)
        lastFrame = now
        time += dt.toDouble()
        val t = time.toFloat()

        externalLevel = max(0f, externalLevel - dt * 0.6f)
        val target = orbTargetAmplitude(state, t, externalLevel)
        amp += (target - amp) * min(1f, dt * 10f)
        spinPhase += dt * (1f + amp * 2.2f)

        canvas.drawColor(Color.BLACK)
        drawBackground(canvas, w, h, t)

        val cx = w / 2f
        val cy = h * 0.50f
        drawWaves(canvas, w, cx, cy, t)
        drawOrb(canvas, cx, cy, t)

        postInvalidateOnAnimation()
    }

    private fun drawBackground(canvas: Canvas, w: Float, h: Float, t: Float) {
        for (b in blobs) {
            val s = b.spec
            val bx = w * (s.bx + s.ax * sin(t * s.fx + s.px))
            val by = h * (s.by + s.ay * sin(t * s.fy + s.py))
            val sc = 1f + 0.12f * amp + 0.06f * sin(t * 0.7f + s.px)
            canvas.save()
            canvas.translate(bx, by)
            canvas.scale(sc, sc)
            blobPaint.shader = b.shader
            blobPaint.alpha = min(255, (215 + 40 * amp).toInt())
            canvas.drawCircle(0f, 0f, b.radius, blobPaint)
            canvas.restore()
        }
        canvas.drawRect(0f, 0f, w, h, fadePaint)
    }

    private fun drawWaves(canvas: Canvas, w: Float, cx: Float, cy: Float, t: Float) {
        val d = density
        linePaint.strokeWidth = 1.6f * d
        linePaint.alpha = 235
        canvas.drawLine(0f, cy, w, cy, linePaint)

        val off = baseR * 1.55f
        val sigma = baseR * 0.42f
        val hMax = baseR * (0.14f + 0.85f * amp)
        val step = 5f * d
        val layers = 12
        wavePaint.strokeWidth = 1.1f * d

        for (k in 1..layers) {
            val f = k / layers.toFloat()
            val a = hMax * (0.25f + 0.75f * f)
            val widthScale = 0.75f + 0.45f * f
            val freq = 0.035f / d * (1f + 0.06f * k)
            val phase = t * (2.2f + 0.18f * k) + k * 0.5f
            wavePaint.alpha = (40 + 120 * (1f - f) + 60 * amp).toInt().coerceIn(30, 230)

            for (side in 0..1) {
                val sgn = if (side == 0) 1f else -1f
                wavePath.reset()
                var x = 0f
                var first = true
                while (x <= w) {
                    val dist = abs(x - cx)
                    val u = (dist - off) / (sigma * widthScale)
                    val env = exp(-u * u)
                    val y = cy + sgn * a * env * cos((dist - off) * freq - phase)
                    if (first) {
                        wavePath.moveTo(x, y)
                        first = false
                    } else {
                        wavePath.lineTo(x, y)
                    }
                    x += step
                }
                canvas.drawPath(wavePath, wavePaint)
            }
        }
    }

    private fun drawOrb(canvas: Canvas, cx: Float, cy: Float, t: Float) {
        val d = density
        val sc = 1f + amp * 0.10f + 0.012f * sin(t * 1.6f)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(sc, sc)

        // বাইরের আভা
        glowPaint.alpha = (150 + 105 * amp).toInt().coerceIn(0, 255)
        canvas.drawCircle(0f, 0f, baseR * 1.9f, glowPaint)

        // ঘূর্ণায়মান রিং
        for (i in 0 until ringCount) {
            val r = baseR * ringFrac[i]
            ringPaint.strokeWidth = ringWidth[i] * d
            ringPaint.color = ringColors[i % 3]
            ringPaint.alpha = (ringAlpha[i] * (0.75f + 0.25f * amp)).toInt().coerceIn(0, 255)
            arcRect.set(-r, -r, r, r)
            val segs = ringSegs[i]
            var j = 0
            while (j < ringSegCount[i] * 2) {
                canvas.drawArc(arcRect, segs[j] + spinPhase * ringSpeed[i], segs[j + 1], false, ringPaint)
                j += 2
            }
        }

        // রেডিয়াল টিক (সার্কিটের মতো সূক্ষ্ম দাগ)
        var na = 0
        var nb = 0
        for (i in 0 until tickCount) {
            val ang = (tickAngle[i] + spinPhase * tickSpeed[i]) * 0.017453292f
            val ca = cos(ang)
            val sa = sin(ang)
            val r0 = baseR * tickR[i]
            val r1 = r0 + baseR * tickLen[i] * (1f + amp * 1.6f)
            if (i % 2 == 0) {
                tickA[na] = ca * r0
                tickA[na + 1] = sa * r0
                tickA[na + 2] = ca * r1
                tickA[na + 3] = sa * r1
                na += 4
            } else {
                tickB[nb] = ca * r0
                tickB[nb + 1] = sa * r0
                tickB[nb + 2] = ca * r1
                tickB[nb + 3] = sa * r1
                nb += 4
            }
        }
        tickPaintA.strokeWidth = 1.2f * d
        tickPaintB.strokeWidth = 1.0f * d
        canvas.drawLines(tickA, 0, na, tickPaintA)
        canvas.drawLines(tickB, 0, nb, tickPaintB)

        // আলোকচূর্ণ (পার্টিকেল)
        val counts = IntArray(3)
        for (i in 0 until pCount) {
            val ang = (pAngle[i] + spinPhase * pSpeed[i]) * 0.017453292f
            val r = baseR * (pR[i] + 0.04f * sin(t * 0.8f + i))
            val tier = pTier[i]
            val arr = pPts[tier]
            val n = counts[tier]
            arr[n] = cos(ang) * r
            arr[n + 1] = sin(ang) * r
            counts[tier] = n + 2
        }
        for (tier in 0..2) {
            pointPaint.strokeWidth = (1.6f + tier * 1.4f) * d
            pointPaint.alpha = 120 + tier * 55
            canvas.drawPoints(pPts[tier], 0, counts[tier], pointPaint)
        }

        // উজ্জ্বল কোর
        corePaint.alpha = (200 + 55 * amp).toInt().coerceIn(0, 255)
        canvas.drawCircle(0f, 0f, baseR * 0.5f * (1f + 0.25f * amp), corePaint)
        canvas.drawCircle(0f, 0f, baseR * 0.05f * (1f + amp), dotPaint)

        canvas.restore()
    }
}
