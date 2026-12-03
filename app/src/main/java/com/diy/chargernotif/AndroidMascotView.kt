package com.diy.chargernotif

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import kotlin.math.sin

enum class MascotState {
    LOW_BATTERY,
    UNPLUGGED,
    SLOW_CHARGER,
    FULL_BATTERY,
    CHARGING
}

class AndroidMascotView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var state: MascotState = MascotState.LOW_BATTERY
    private var animProgress: Float = 0f
    private var loopAnimator: ValueAnimator? = null

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val eyeWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val eyeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val accentTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        isFakeBoldText = true
    }

    private val headRect = RectF()
    private val bodyRect = RectF()
    private val armRect = RectF()
    private val legRect = RectF()
    private val boltPath = Path()

    fun setMascotState(newState: MascotState) {
        state = newState
        startStateAnimation()
    }

    private fun startStateAnimation() {
        loopAnimator?.cancel()

        when (state) {
            MascotState.LOW_BATTERY -> {
                // Animasi tumbang 1x dari 0 -> 1
                loopAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 550L
                    interpolator = DecelerateInterpolator(1.6f)
                    addUpdateListener {
                        animProgress = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }

            MascotState.UNPLUGGED -> {
                // Getar kaget berulang cepat
                loopAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 520L
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.RESTART
                    addUpdateListener {
                        animProgress = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }

            MascotState.SLOW_CHARGER -> {
                // Goyang mengantuk pelan
                loopAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 2200L
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.RESTART
                    interpolator = AccelerateDecelerateInterpolator()
                    addUpdateListener {
                        animProgress = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }

            MascotState.FULL_BATTERY -> {
                // Melompat gembira
                loopAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 850L
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.REVERSE
                    interpolator = AccelerateDecelerateInterpolator()
                    addUpdateListener {
                        animProgress = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }

            MascotState.CHARGING -> {
                // Melayang lembut
                loopAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 1400L
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.REVERSE
                    interpolator = AccelerateDecelerateInterpolator()
                    addUpdateListener {
                        animProgress = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val mainColor = when (state) {
            MascotState.LOW_BATTERY -> Color.parseColor("#EF4444")
            MascotState.UNPLUGGED -> Color.parseColor("#F97316")
            MascotState.SLOW_CHARGER -> Color.parseColor("#F59E0B")
            MascotState.FULL_BATTERY -> Color.parseColor("#22C55E")
            MascotState.CHARGING -> Color.parseColor("#38BDF8")
        }
        bodyPaint.color = mainColor

        val cx = w * 0.5f
        val groundY = h * 0.88f
        val unit = minOf(w, h) * 0.0052f

        // 1. Bayangan di lantai
        val shadowWidth = when (state) {
            MascotState.LOW_BATTERY -> (36f + animProgress * 22f) * unit
            MascotState.FULL_BATTERY -> (38f - animProgress * 12f) * unit
            else -> 38f * unit
        }
        val shadowOffsetX = if (state == MascotState.LOW_BATTERY) animProgress * 18f * unit else 0f
        canvas.drawOval(
            cx - shadowWidth + shadowOffsetX,
            groundY - 4f * unit,
            cx + shadowWidth + shadowOffsetX,
            groundY + 4f * unit,
            shadowPaint
        )

        canvas.save()

        // 2. Transformasi pose robot berdasarkan state
        when (state) {
            MascotState.LOW_BATTERY -> {
                // Pivot di kaki kanan bawah lalu tumbang 78 derajat
                val pivotX = cx + 14f * unit
                val pivotY = groundY - 4f * unit
                canvas.rotate(78f * animProgress, pivotX, pivotY)
                canvas.translate(0f, 6f * unit * animProgress)
            }

            MascotState.UNPLUGGED -> {
                val shake = sin(animProgress * Math.PI * 6).toFloat() * 6f * unit
                canvas.translate(shake, -4f * unit)
                canvas.rotate(sin(animProgress * Math.PI * 6).toFloat() * 4f, cx, groundY)
            }

            MascotState.SLOW_CHARGER -> {
                val sway = sin(animProgress * Math.PI * 2).toFloat() * 6f
                canvas.rotate(sway, cx, groundY)
            }

            MascotState.FULL_BATTERY -> {
                val jumpY = -18f * unit * animProgress
                canvas.translate(0f, jumpY)
            }

            MascotState.CHARGING -> {
                val floatY = -8f * unit * animProgress
                canvas.translate(0f, floatY)
            }
        }

        // 3. Gambar Antena
        val headCenterY = groundY - 64f * unit
        val headRadius = 25f * unit
        bodyPaint.strokeWidth = 3.2f * unit
        bodyPaint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(
            cx - 11f * unit,
            headCenterY - headRadius + 4f * unit,
            cx - 19f * unit,
            headCenterY - headRadius - 10f * unit,
            bodyPaint
        )
        canvas.drawLine(
            cx + 11f * unit,
            headCenterY - headRadius + 4f * unit,
            cx + 19f * unit,
            headCenterY - headRadius - 10f * unit,
            bodyPaint
        )

        // 4. Gambar Kepala (Setengah Lingkaran)
        headRect.set(
            cx - headRadius,
            headCenterY - headRadius,
            cx + headRadius,
            headCenterY + headRadius
        )
        canvas.drawArc(headRect, 180f, 180f, true, bodyPaint)

        // 5. Gambar Mata Sesuai Ekspresi
        val eyeY = headCenterY - 9f * unit
        val leftEyeX = cx - 10.5f * unit
        val rightEyeX = cx + 10.5f * unit
        eyeStrokePaint.strokeWidth = 2.6f * unit

        when (state) {
            MascotState.LOW_BATTERY -> {
                // Mata X_X tumbang
                val r = 3.5f * unit
                canvas.drawLine(leftEyeX - r, eyeY - r, leftEyeX + r, eyeY + r, eyeStrokePaint)
                canvas.drawLine(leftEyeX + r, eyeY - r, leftEyeX - r, eyeY + r, eyeStrokePaint)
                canvas.drawLine(rightEyeX - r, eyeY - r, rightEyeX + r, eyeY + r, eyeStrokePaint)
                canvas.drawLine(rightEyeX + r, eyeY - r, rightEyeX - r, eyeY + r, eyeStrokePaint)
            }

            MascotState.UNPLUGGED -> {
                // Mata kaget besar
                canvas.drawCircle(leftEyeX, eyeY, 4.2f * unit, eyeWhitePaint)
                canvas.drawCircle(rightEyeX, eyeY, 4.2f * unit, eyeWhitePaint)
            }

            MascotState.SLOW_CHARGER -> {
                // Mata mengantuk (garis datar)
                canvas.drawLine(leftEyeX - 4f * unit, eyeY, leftEyeX + 4f * unit, eyeY, eyeStrokePaint)
                canvas.drawLine(rightEyeX - 4f * unit, eyeY, rightEyeX + 4f * unit, eyeY, eyeStrokePaint)
            }

            MascotState.FULL_BATTERY -> {
                // Mata tersenyum melengkung ^_^
                val smileRectL = RectF(leftEyeX - 4f * unit, eyeY - 3f * unit, leftEyeX + 4f * unit, eyeY + 4f * unit)
                val smileRectR = RectF(rightEyeX - 4f * unit, eyeY - 3f * unit, rightEyeX + 4f * unit, eyeY + 4f * unit)
                canvas.drawArc(smileRectL, 190f, 160f, false, eyeStrokePaint)
                canvas.drawArc(smileRectR, 190f, 160f, false, eyeStrokePaint)
            }

            MascotState.CHARGING -> {
                // Mata bulat normal
                canvas.drawCircle(leftEyeX, eyeY, 3f * unit, eyeWhitePaint)
                canvas.drawCircle(rightEyeX, eyeY, 3f * unit, eyeWhitePaint)
            }
        }

        // 6. Gambar Badan
        val bodyTop = headCenterY + 3f * unit
        val bodyBottom = bodyTop + 40f * unit
        bodyRect.set(cx - headRadius, bodyTop, cx + headRadius, bodyBottom)
        canvas.drawRoundRect(bodyRect, 6f * unit, 6f * unit, bodyPaint)

        // Ikon petir di dada saat Charging / Full
        if (state == MascotState.CHARGING || state == MascotState.FULL_BATTERY) {
            val midY = (bodyTop + bodyBottom) * 0.5f
            boltPath.reset()
            boltPath.moveTo(cx + 2f * unit, midY - 10f * unit)
            boltPath.lineTo(cx - 6f * unit, midY + 1f * unit)
            boltPath.lineTo(cx - 1f * unit, midY + 1f * unit)
            boltPath.lineTo(cx - 3f * unit, midY + 10f * unit)
            boltPath.lineTo(cx + 6f * unit, midY - 1f * unit)
            boltPath.lineTo(cx + 1f * unit, midY - 1f * unit)
            boltPath.close()
            canvas.drawPath(boltPath, eyeWhitePaint)
        }

        // 7. Gambar Tangan Kiri & Kanan
        val armW = 9f * unit
        val armH = 29f * unit
        val armOffsetY = if (state == MascotState.FULL_BATTERY) -10f * unit * animProgress else 0f
        armRect.set(
            cx - headRadius - armW - 3f * unit,
            bodyTop + 2f * unit + armOffsetY,
            cx - headRadius - 3f * unit,
            bodyTop + 2f * unit + armH + armOffsetY
        )
        canvas.drawRoundRect(armRect, armW * 0.5f, armW * 0.5f, bodyPaint)

        armRect.set(
            cx + headRadius + 3f * unit,
            bodyTop + 2f * unit + armOffsetY,
            cx + headRadius + armW + 3f * unit,
            bodyTop + 2f * unit + armH + armOffsetY
        )
        canvas.drawRoundRect(armRect, armW * 0.5f, armW * 0.5f, bodyPaint)

        // 8. Gambar Kaki Kiri & Kanan
        val legW = 9.5f * unit
        val legH = 18f * unit
        legRect.set(
            cx - 14f * unit,
            bodyBottom - 3f * unit,
            cx - 14f * unit + legW,
            bodyBottom - 3f * unit + legH
        )
        canvas.drawRoundRect(legRect, legW * 0.5f, legW * 0.5f, bodyPaint)

        legRect.set(
            cx + 14f * unit - legW,
            bodyBottom - 3f * unit,
            cx + 14f * unit,
            bodyBottom - 3f * unit + legH
        )
        canvas.drawRoundRect(legRect, legW * 0.5f, legW * 0.5f, bodyPaint)

        canvas.restore()

        // 9. Efek Simbol Melayang (zZz / !)
        if (state == MascotState.SLOW_CHARGER) {
            accentTextPaint.color = mainColor
            accentTextPaint.textSize = 14f * unit
            val floatOffset = animProgress * 12f * unit
            canvas.drawText("zZz", cx + 26f * unit, headCenterY - 22f * unit - floatOffset, accentTextPaint)
        } else if (state == MascotState.UNPLUGGED) {
            accentTextPaint.color = mainColor
            accentTextPaint.textSize = 18f * unit
            canvas.drawText("!", cx + 30f * unit, headCenterY - 22f * unit, accentTextPaint)
        }
    }

    override fun onDetachedFromWindow() {
        loopAnimator?.cancel()
        loopAnimator = null
        super.onDetachedFromWindow()
    }
}
