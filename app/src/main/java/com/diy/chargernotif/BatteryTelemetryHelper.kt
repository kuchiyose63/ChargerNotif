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

enum class ChargeSpeedTier {
    DISCHARGING,
    SLOW_CHARGING,
    NORMAL_CHARGING,
    FAST_CHARGING
}

data class BatteryTelemetry(
    val percentage: Int,
    val isCharging: Boolean,
    val signedCurrentMa: Int,
    val absCurrentMa: Int,
    val voltageVolt: Double,
    val powerWatt: Double,
    val temperatureCelsius: Double,
    val healthText: String,
    val technology: String,
    val plugSourceText: String,
    val speedTier: ChargeSpeedTier,
    val speedLabel: String,
    val isSlowCharger: Boolean,
    val estimatedMinutes: Int,
    val durationText: String,
    val finishTimeFormatted: String,
    val finishTimeSpoken: String
)

object BatteryTelemetryHelper {

    fun readTelemetry(context: Context, prefs: PrefsManager): BatteryTelemetry {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) {
            (level * 100f / scale.toFloat()).toInt().coerceIn(0, 100)
        } else {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val absMa = normalizeCurrentToMa(rawCurrent)
        val signedMa = if (isCharging) absMa else -absMa

        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val voltageVolt = if (voltageMv > 100) voltageMv / 1000.0 else voltageMv.toDouble()
        val powerWatt = (absMa * voltageVolt) / 1000.0

        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempCelsius = tempTenths / 10.0

        val healthCode = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
            ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val healthText = mapHealthStatus(healthCode)

        val tech = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() } ?: "Li-ion"

        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val plugSourceText = mapPlugSource(plugged, isCharging)

        val speedTier = classifyChargeSpeed(isCharging, plugged, absMa, powerWatt)
        val speedLabel = when (speedTier) {
            ChargeSpeedTier.FAST_CHARGING -> "FAST CHARGING"
            ChargeSpeedTier.NORMAL_CHARGING -> "NORMAL CHARGING"
            ChargeSpeedTier.SLOW_CHARGING -> "CAS LAMBAT"
            ChargeSpeedTier.DISCHARGING -> "DIGUNAKAN"
        }

        val isSlow = speedTier == ChargeSpeedTier.SLOW_CHARGING
        val targetPct = prefs.fullBatteryThreshold.coerceAtLeast(pct)

        val estMinutes = if (isCharging) {
            estimateChargeMinutes(bm, pct, targetPct, absMa, prefs.batteryCapacityMah)
        } else {
            estimateDischargeMinutes(pct, absMa, prefs.batteryCapacityMah)
        }

        val durationText = formatDuration(estMinutes, isCharging)
        val (finishFormatted, finishSpoken) = computeFinishTime(estMinutes)

        return BatteryTelemetry(
            percentage = pct,
            isCharging = isCharging,
            signedCurrentMa = signedMa,
            absCurrentMa = absMa,
            voltageVolt = voltageVolt,
            powerWatt = powerWatt,
            temperatureCelsius = tempCelsius,
            healthText = healthText,
            technology = tech,
            plugSourceText = plugSourceText,
            speedTier = speedTier,
            speedLabel = speedLabel,
            isSlowCharger = isSlow,
            estimatedMinutes = estMinutes,
            durationText = durationText,
            finishTimeFormatted = finishFormatted,
            finishTimeSpoken = finishSpoken
        )
    }

    private fun normalizeCurrentToMa(rawValue: Int): Int {
        if (rawValue == Int.MIN_VALUE || rawValue == 0) return 0
        val absVal = abs(rawValue)
        return if (absVal >= 10_000) {
            (absVal / 1000.0).roundToInt()
        } else {
            absVal
        }
    }

    /**
     * Deteksi otomatis standar sistem Android & daya charger:
     * - USB PC / arus < 900 mA (atau daya < 4.5W) -> Cas Lambat
     * - Daya >= 15W atau arus >= 2400 mA -> Fast Charging
     * - Sisanya -> Normal Charging
     */
    private fun classifyChargeSpeed(
        isCharging: Boolean,
        plugged: Int,
        absMa: Int,
        powerWatt: Double
    ): ChargeSpeedTier {
        if (!isCharging) return ChargeSpeedTier.DISCHARGING
        if (plugged == BatteryManager.BATTERY_PLUGGED_USB) return ChargeSpeedTier.SLOW_CHARGING
        if (absMa > 0 && (absMa < 900 || powerWatt < 4.5)) return ChargeSpeedTier.SLOW_CHARGING
        if (powerWatt >= 14.5 || absMa >= 2400) return ChargeSpeedTier.FAST_CHARGING
        return ChargeSpeedTier.NORMAL_CHARGING
    }

    private fun estimateChargeMinutes(
        bm: BatteryManager,
        currentPct: Int,
        targetPct: Int,
        currentMa: Int,
        capacityMah: Int
    ): Int {
        if (currentPct >= targetPct) return 0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val sysMillis = bm.computeChargeTimeRemaining()
            if (sysMillis > 0 && currentPct < 100) {
                val totalTo100 = sysMillis / 60_000.0
                val ratio = (targetPct - currentPct).toDouble() / (100 - currentPct).toDouble()
                val scaled = (totalTo100 * ratio).roundToInt()
                if (scaled > 0) return scaled
            }
        }

        val effectiveMa = if (currentMa >= 100) currentMa else 1000
        val remainingMah = capacityMah * ((targetPct - currentPct) / 100.0)
        val hours = (remainingMah / effectiveMa) * 1.15
        return (hours * 60).roundToInt().coerceAtLeast(1)
    }

    private fun estimateDischargeMinutes(
        currentPct: Int,
        dischargeMa: Int,
        capacityMah: Int
    ): Int {
        if (currentPct <= 0) return 0
        val effectiveMa = if (dischargeMa >= 80) dischargeMa else 320
        val remainingMah = capacityMah * (currentPct / 100.0)
        val hours = remainingMah / effectiveMa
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

    private fun formatDuration(totalMinutes: Int, isCharging: Boolean): String {
        if (totalMinutes <= 0) return if (isCharging) "Target tercapai" else "Habis"
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "$hours jam $mins menit"
            hours > 0 -> "$hours jam"
            else -> "$mins menit"
        }
    }

    private fun mapHealthStatus(health: Int): String = when (health) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Baik (Good)"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Panas Berlebih (Overheat)"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Rusak (Dead)"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Tegangan Berlebih"
        BatteryManager.BATTERY_HEALTH_COLD -> "Terlalu Dingin"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Gangguan Baterai"
        else -> "Normal"
    }

    private fun mapPlugSource(plugged: Int, isCharging: Boolean): String = when (plugged) {
        BatteryManager.BATTERY_PLUGGED_AC -> "Adaptor AC"
        BatteryManager.BATTERY_PLUGGED_USB -> "Port USB"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
        else -> if (isCharging) "Charger" else "Baterai"
    }
}
