package com.diy.chargernotif

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.max

class LiveCurrentChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val points = ArrayList<Int>(MAX_POINTS)
    private var lineColor: Int = Color.parseColor("#38BDF8")

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        strokeWidth = 2f
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = lineColor
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 26f
    }

    private val linePath = Path()
    private val fillPath = Path()

    fun addSample(absMa: Int, tier: ChargeSpeedTier) {
        if (points.size >= MAX_POINTS) {
            points.removeAt(0)
        }
        points.add(abs(absMa))

        lineColor = when (tier) {
            ChargeSpeedTier.FAST_CHARGING -> Color.parseColor("#22C55E")
            ChargeSpeedTier.NORMAL_CHARGING -> Color.parseColor("#38BDF8")
            ChargeSpeedTier.SLOW_CHARGING -> Color.parseColor("#F97316")
            ChargeSpeedTier.DISCHARGING -> Color.parseColor("#94A3B8")
        }
        linePaint.color = lineColor
        invalidate()
    }

    fun clearHistory() {
        points.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val padLeft = 16f
        val padRight = 16f
        val padTop = 28f
        val padBottom = 16f

        val chartW = width - padLeft - padRight
        val chartH = height - padTop - padBottom
        if (chartW <= 10f || chartH <= 10f) return

        // Garis bantu horizontal (3 tingkat)
        for (i in 0..2) {
            val y = padTop + (chartH * i / 2f)
            canvas.drawLine(padLeft, y, width - padRight, y, gridPaint)
        }

        if (points.isEmpty()) {
            canvas.drawText("Menunggu sampel arus...", padLeft, padTop + chartH / 2f, labelPaint)
            return
        }

        val maxVal = max(500, (points.maxOrNull() ?: 500))
        canvas.drawText("Puncak: $maxVal mA", padLeft, 22f, labelPaint)

        linePath.reset()
        fillPath.reset()

        val stepX = if (points.size > 1) chartW / (MAX_POINTS - 1).toFloat() else chartW
        val startX = width - padRight - (stepX * (points.size - 1))

        var lastX = startX
        var lastY = padTop + chartH

        points.forEachIndexed { idx, value ->
            val ratio = (value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
            val x = startX + (idx * stepX)
            val y = padTop + chartH - (ratio * chartH)

            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, padTop + chartH)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            lastX = x
            lastY = y
        }

        fillPath.lineTo(lastX, padTop + chartH)
        fillPath.close()

        val gradTop = Color.argb(85, Color.red(lineColor), Color.green(lineColor), Color.blue(lineColor))
        val gradBottom = Color.argb(0, Color.red(lineColor), Color.green(lineColor), Color.blue(lineColor))
        fillPaint.shader = LinearGradient(
            0f, padTop, 0f, padTop + chartH,
            gradTop, gradBottom, Shader.TileMode.CLAMP
        )

        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(linePath, linePaint)
        canvas.drawCircle(lastX, lastY, 7f, dotPaint)
    }

    companion object {
        private const val MAX_POINTS = 40
    }
}
