package com.diy.chargernotif

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class BatteryTelemetry(
    val percentage: Int,
    val isCharging: Boolean,
    val currentMa: Int,
    val isSlowCharger: Boolean,
    val estimatedMinutes: Int,
    val finishTimeFormatted: String,
    val finishTimeSpoken: String,
    val durationText: String
)

object BatteryTelemetryHelper {

    fun readTelemetry(context: Context, prefs: PrefsManager): BatteryTelemetry {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val statusIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val level = statusIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = statusIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) {
            (level * 100f / scale.toFloat()).toInt().coerceIn(0, 100)
        } else {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }

        val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val normalizedMa = normalizeCurrentToMa(rawCurrent)
        val isSlow = isCharging && normalizedMa in 1 until prefs.slowChargerThresholdMa

        val targetPct = prefs.fullBatteryThreshold.coerceAtLeast(pct)
        val estMinutes = if (isCharging) {
            estimateRemainingMinutes(bm, pct, targetPct, normalizedMa, prefs.batteryCapacityMah)
        } else {
            0
        }

        val (finishFormatted, finishSpoken) = computeFinishTime(estMinutes)
        val durationText = formatDuration(estMinutes)

        return BatteryTelemetry(
            percentage = pct,
            isCharging = isCharging,
            currentMa = normalizedMa,
            isSlowCharger = isSlow,
            estimatedMinutes = estMinutes,
            finishTimeFormatted = finishFormatted,
            finishTimeSpoken = finishSpoken,
            durationText = durationText
        )
    }

    private fun normalizeCurrentToMa(rawValue: Int): Int {
        if (rawValue == Int.MIN_VALUE || rawValue == 0) return 0
        val absVal = abs(rawValue)
        // Sebagian besar perangkat Android mengembalikan mikroampere (µA), sebagian langsung mA
        return if (absVal >= 10_000) {
            (absVal / 1000.0).roundToInt()
        } else {
            absVal
        }
    }

    private fun estimateRemainingMinutes(
        bm: BatteryManager,
        currentPct: Int,
        targetPct: Int,
        currentMa: Int,
        capacityMah: Int
    ): Int {
        if (currentPct >= targetPct) return 0

        // 1. Coba pakai API sistem Android 9+ (computeChargeTimeRemaining -> untuk 100%, diskalakan ke targetPct)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val sysMillis = bm.computeChargeTimeRemaining()
            if (sysMillis > 0 && currentPct < 100) {
                val totalMinutesTo100 = sysMillis / 60_000.0
                val ratio = (targetPct - currentPct).toDouble() / (100 - currentPct).toDouble()
                val scaled = (totalMinutesTo100 * ratio).roundToInt()
                if (scaled > 0) return scaled
            }
        }

        // 2. Fallback perhitungan berbasis sisa kapasitas mAh & arus masuk mA (dengan faktor efisiensi ~1.15)
        val effectiveMa = if (currentMa >= 100) currentMa else 1000
        val remainingMah = capacityMah * ((targetPct - currentPct) / 100.0)
        val hours = (remainingMah / effectiveMa) * 1.15
        return (hours * 60).roundToInt().coerceAtLeast(1)
    }

    private fun computeFinishTime(estimatedMinutes: Int): Pair<String, String> {
        if (estimatedMinutes <= 0) return Pair("Sekarang", "sekarang")

        val cal = Calendar.getInstance().apply {
            add(Calendar.MINUTE, estimatedMinutes)
        }
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        val formatted = sdf.format(cal.time)

        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val spoken = if (minute == 0) {
            "pukul $hour tepat"
        } else {
            "pukul $hour lewat $minute"
        }
        return Pair(formatted, spoken)
    }

    private fun formatDuration(totalMinutes: Int): String {
        if (totalMinutes <= 0) return "Sudah tercapai"
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "$hours jam $mins menit"
            hours > 0 -> "$hours jam"
            else -> "$mins menit"
        }
    }
}
