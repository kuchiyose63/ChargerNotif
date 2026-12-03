package com.diy.chargernotif

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class ChargeSpeedTier {
    DISCHARGING,
    SLOW_CHARGING,
    NORMAL_CHARGING,
    FAST_CHARGING
}

data class BatteryTelemetryData(
    val percentage: Int,
    val isCharging: Boolean,
    val signedCurrentMa: Int,
    val absCurrentMa: Int,
    val voltageVolt: Float,
    val powerWatt: Float,
    val temperatureCelsius: Float,
    val healthText: String,
    val technology: String,
    val plugSourceText: String,
    val speedTier: ChargeSpeedTier,
    val speedLabel: String,
    val chargerTypeDetail: String,
    val isSlowCharger: Boolean,
    val durationText: String,
    val finishTimeFormatted: String,
    val finishTimeSpoken: String
)

object BatteryTelemetryHelper {

    fun readTelemetry(context: Context, prefs: PrefsManager): BatteryTelemetryData {
        val batteryIntent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager

        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percentage = if (level >= 0 && scale > 0) {
            (level * 100f / scale.toFloat()).roundToInt().coerceIn(0, 100)
        } else {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged > 0

        val rawNowUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val rawAvgUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        val chosenUa = if (rawNowUa != 0 && rawNowUa != Int.MIN_VALUE) rawNowUa else rawAvgUa

        var absMa = if (chosenUa != 0 && chosenUa != Int.MIN_VALUE) {
            val valAbs = abs(chosenUa)
            if (valAbs > 15000) valAbs / 1000 else valAbs
        } else {
            0
        }

        if (isCharging && absMa == 0) {
            absMa = when (plugged) {
                BatteryManager.BATTERY_PLUGGED_AC -> 1500
                BatteryManager.BATTERY_PLUGGED_USB -> 450
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> 1000
                else -> 800
            }
        } else if (!isCharging && absMa == 0) {
            absMa = 320
        }

        val signedMa = if (isCharging) absMa else -absMa

        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val voltageVolt = if (voltageMv > 0) voltageMv / 1000f else 3.85f
        val powerWatt = (absMa / 1000f) * voltageVolt

        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val temperatureCelsius = tempTenths / 10f

        val healthCode = batteryIntent?.getIntExtra(
            BatteryManager.EXTRA_HEALTH,
            BatteryManager.BATTERY_HEALTH_UNKNOWN
        ) ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val healthText = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Baik (Good)"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Panas Berlebih (Overheat)"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Rusak (Dead)"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Tegangan Berlebih"
            BatteryManager.BATTERY_HEALTH_COLD -> "Terlalu Dingin"
            else -> "Normal"
        }

        val technology = batteryIntent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)
            ?.takeIf { it.isNotBlank() } ?: "Li-ion"

        val plugSourceText = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "Adaptor AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "Port USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "Baterai"
        }

        // Prioritas 1: Status langsung dari notifikasi sistem bawaan Samsung/Android
        val (sysNotifFast, sysNotifLabel) = SystemChargeListenerService.getFreshSystemChargeState()

        // Prioritas 2: Negosiasi daya maksimum dari intent baterai Android
        val maxCurrentUa = batteryIntent?.getIntExtra("max_charging_current", -1) ?: -1
        val maxVoltageUv = batteryIntent?.getIntExtra("max_charging_voltage", -1) ?: -1
        val negotiatedWatt = if (maxCurrentUa > 0 && maxVoltageUv > 0) {
            (maxCurrentUa / 1_000_000f) * (maxVoltageUv / 1_000_000f)
        } else {
            0f
        }

        // Prioritas 3: Flag kernel Samsung (hv_charger / charge_type)
        val systemKernelFast = readSystemFastChargeFlag()

        val effectiveWatt = max(powerWatt, negotiatedWatt)
        val isFastConfirmed = sysNotifFast == true ||
            systemKernelFast == true ||
            effectiveWatt >= 13.5f ||
            negotiatedWatt >= 12.0f

        val speedTier: ChargeSpeedTier
        val speedLabel: String
        val chargerTypeDetail: String

        if (!isCharging) {
            speedTier = ChargeSpeedTier.DISCHARGING
            speedLabel = "TIDAK MENGISI"
            chargerTypeDetail = "Menggunakan Daya Baterai"
        } else if (isFastConfirmed) {
            speedTier = ChargeSpeedTier.FAST_CHARGING
            speedLabel = (sysNotifLabel ?: "ISI DAYA CEPAT").uppercase(Locale.US)
            chargerTypeDetail = if (!sysNotifLabel.isNullOrBlank()) {
                "$sysNotifLabel (Sistem Bawaan)"
            } else {
                "Isi Daya Cepat Sistem"
            }
        } else if (plugged == BatteryManager.BATTERY_PLUGGED_USB) {
            speedTier = ChargeSpeedTier.SLOW_CHARGING
            speedLabel = "CAS LAMBAT"
            chargerTypeDetail = "Port USB / Kabel Daya Rendah"
        } else if (sysNotifFast == false && sysNotifLabel?.contains("lambat", ignoreCase = true) == true) {
            speedTier = ChargeSpeedTier.SLOW_CHARGING
            speedLabel = "CAS LAMBAT"
            chargerTypeDetail = sysNotifLabel
        } else {
            // Jangan salah tandai AC sebagai lambat hanya karena baterai >70% menurunkan mA
            speedTier = ChargeSpeedTier.NORMAL_CHARGING
            speedLabel = (sysNotifLabel ?: "MENGISI DAYA").uppercase(Locale.US)
            chargerTypeDetail = sysNotifLabel ?: "Adaptor Standar (AC)"
        }

        val systemRemainingMs = if (isCharging && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            bm.computeChargeTimeRemaining()
        } else {
            -1L
        }

        val fullTarget = prefs.fullBatteryThreshold
        val capacityMah = prefs.batteryCapacityMah

        val totalMinutes: Int = if (isCharging) {
            if (percentage >= fullTarget) {
                0
            } else if (systemRemainingMs > 0L && fullTarget >= 95) {
                (systemRemainingMs / 60_000L).toInt().coerceAtLeast(1)
            } else if (systemRemainingMs > 0L) {
                val remainingTo100 = (100 - percentage).coerceAtLeast(1)
                val remainingToTarget = (fullTarget - percentage).coerceAtLeast(1)
                val scaledMs = (systemRemainingMs * remainingToTarget) / remainingTo100
                (scaledMs / 60_000L).toInt().coerceAtLeast(1)
            } else {
                val neededMah = ((fullTarget - percentage) / 100f) * capacityMah
                val effectiveMa = if (absMa >= 150) absMa else 1000
                ((neededMah / effectiveMa) * 60f).roundToInt().coerceAtLeast(1)
            }
        } else {
            val remainingMah = (percentage / 100f) * capacityMah
            val drainMa = if (absMa >= 120) absMa else 350
            ((remainingMah / drainMa) * 60f).roundToInt().coerceAtLeast(1)
        }

        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        val durationText = when {
            isCharging && percentage >= fullTarget -> "sudah penuh"
            hours > 0 && mins > 0 -> "$hours jam $mins menit"
            hours > 0 -> "$hours jam"
            else -> "$mins menit"
        }

        val finishCal = Calendar.getInstance().apply {
            add(Calendar.MINUTE, totalMinutes)
        }
        val finishTimeFormatted = SimpleDateFormat("HH:mm", Locale.getDefault()).format(finishCal.time)
        val finishHour = finishCal.get(Calendar.HOUR_OF_DAY)
        val finishMin = finishCal.get(Calendar.MINUTE)
        val finishTimeSpoken = if (finishMin == 0) {
            "pukul $finishHour tepat"
        } else {
            "pukul $finishHour lewat $finishMin"
        }

        return BatteryTelemetryData(
            percentage = percentage,
            isCharging = isCharging,
            signedCurrentMa = signedMa,
            absCurrentMa = absMa,
            voltageVolt = voltageVolt,
            powerWatt = powerWatt,
            temperatureCelsius = temperatureCelsius,
            healthText = healthText,
            technology = technology,
            plugSourceText = plugSourceText,
            speedTier = speedTier,
            speedLabel = speedLabel,
            chargerTypeDetail = chargerTypeDetail,
            isSlowCharger = speedTier == ChargeSpeedTier.SLOW_CHARGING,
            durationText = durationText,
            finishTimeFormatted = finishTimeFormatted,
            finishTimeSpoken = finishTimeSpoken
        )
    }

    private fun readSystemFastChargeFlag(): Boolean? {
        return try {
            val hvFile = File("/sys/class/power_supply/battery/hv_charger")
            if (hvFile.exists() && hvFile.canRead()) {
                val value = hvFile.readText().trim()
                if (value == "1") return true
                if (value == "0") return false
            }

            val typeFile = File("/sys/class/power_supply/battery/charge_type")
            if (typeFile.exists() && typeFile.canRead()) {
                val typeText = typeFile.readText().trim().lowercase(Locale.US)
                if (typeText.contains("fast") || typeText.contains("adaptive") || typeText.contains("super")) {
                    return true
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
