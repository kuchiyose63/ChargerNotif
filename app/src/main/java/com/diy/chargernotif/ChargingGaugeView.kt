package com.diy.chargernotif

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min

class ChargingGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var batteryPct: Int = 75
    private var signedMa: Int = 0
    private var speedTier: ChargeSpeedTier = ChargeSpeedTier.DISCHARGING
    private var pulseFraction: Float = 0f

    private val bgTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 18f
        color = Color.parseColor("#1E293B")
    }

    private val progressArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 18f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#38BDF8")
    }

    private val pulseRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.parseColor("#4ADE80")
    }

    private val maTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#F8FAFC")
        isFakeBoldText = true
    }

    private val pctTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#94A3B8")
    }

    private val tierTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#4ADE80")
        isFakeBoldText = true
    }

    private val arcBounds = RectF()

    private val pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            pulseFraction = anim.animatedValue as Float
            invalidate()
        }
    }

    fun updateTelemetry(pct: Int, signedCurrentMa: Int, tier: ChargeSpeedTier) {
        batteryPct = pct.coerceIn(0, 100)
        signedMa = signedCurrentMa
        speedTier = tier

        val activeColor = when (tier) {
            ChargeSpeedTier.FAST_CHARGING -> Color.parseColor("#22C55E")
            ChargeSpeedTier.NORMAL_CHARGING -> Color.parseColor("#38BDF8")
            ChargeSpeedTier.SLOW_CHARGING -> Color.parseColor("#F97316")
            ChargeSpeedTier.DISCHARGING -> Color.parseColor("#64748B")
        }

        progressArcPaint.color = activeColor
        pulseRingPaint.color = activeColor
        tierTextPaint.color = activeColor

        val isCharging = tier != ChargeSpeedTier.DISCHARGING
        if (isCharging) {
            if (!pulseAnimator.isStarted) pulseAnimator.start()
        } else {
            if (pulseAnimator.isRunning) pulseAnimator.cancel()
            pulseFraction = 0f
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val cx = width / 2f
        val cy = height / 2f
        val maxRadius = min(cx, cy) - 24f
        if (maxRadius <= 10f) return

        // Efek gelombang denyut saat charger terhubung
        if (speedTier != ChargeSpeedTier.DISCHARGING && pulseFraction > 0f) {
            val pulseRadius = maxRadius - 14f + (pulseFraction * 22f)
            val alpha = ((1f - pulseFraction) * 140).toInt().coerceIn(0, 255)
            pulseRingPaint.alpha = alpha
            canvas.drawCircle(cx, cy, pulseRadius, pulseRingPaint)
        }

        // Lingkaran latar belakang
        arcBounds.set(cx - maxRadius, cy - maxRadius, cx + maxRadius, cy + maxRadius)
        canvas.drawArc(arcBounds, 0f, 360f, false, bgTrackPaint)

        // Busur persentase baterai
        val sweepAngle = (batteryPct / 100f) * 360f
        canvas.drawArc(arcBounds, -90f, sweepAngle, false, progressArcPaint)

        // Teks utama arus mA
        val prefix = if (signedMa > 0) "+" else ""
        val maLabel = "$prefix$signedMa mA"
        maTextPaint.textSize = maxRadius * 0.28f
        canvas.drawText(maLabel, cx, cy + (maTextPaint.textSize * 0.1f), maTextPaint)

        // Teks persentase baterai di atas angka mA
        pctTextPaint.textSize = maxRadius * 0.15f
        canvas.drawText("Baterai $batteryPct%", cx, cy - (maTextPaint.textSize * 0.85f), pctTextPaint)

        // Label status kecepatan cas di bawah angka mA
        val tierLabel = when (speedTier) {
            ChargeSpeedTier.FAST_CHARGING -> "FAST CHARGING"
            ChargeSpeedTier.NORMAL_CHARGING -> "NORMAL CHARGING"
            ChargeSpeedTier.SLOW_CHARGING -> "CAS LAMBAT"
            ChargeSpeedTier.DISCHARGING -> "DISCHARGING"
        }
        tierTextPaint.textSize = maxRadius * 0.13f
        canvas.drawText(tierLabel, cx, cy + (maTextPaint.textSize * 0.85f), tierTextPaint)
    }
}
