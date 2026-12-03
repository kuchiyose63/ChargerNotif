package com.diy.chargernotif

import android.content.Context
import java.util.Calendar

class PrefsManager(context: Context) {
    private val prefs = context.getSharedPreferences("charger_notif_prefs", Context.MODE_PRIVATE)

    var isServiceEnabled: Boolean
        get() = prefs.getBoolean("service_enabled", true)
        set(value) = prefs.edit().putBoolean("service_enabled", value).apply()

    var lowBatteryThreshold: Int
        get() = prefs.getInt("low_battery_threshold", 20)
        set(value) = prefs.edit().putInt("low_battery_threshold", value.coerceIn(5, 50)).apply()

    var fullBatteryThreshold: Int
        get() = prefs.getInt("full_battery_threshold", 85)
        set(value) = prefs.edit().putInt("full_battery_threshold", value.coerceIn(50, 100)).apply()

    var notifyPlugUnplug: Boolean
        get() = prefs.getBoolean("notify_plug_unplug", true)
        set(value) = prefs.edit().putBoolean("notify_plug_unplug", value).apply()

    var useTts: Boolean
        get() = prefs.getBoolean("use_tts", true)
        set(value) = prefs.edit().putBoolean("use_tts", value).apply()

    var useBeep: Boolean
        get() = prefs.getBoolean("use_beep", false)
        set(value) = prefs.edit().putBoolean("use_beep", value).apply()

    var showPopupAlert: Boolean
        get() = prefs.getBoolean("show_popup_alert", true)
        set(value) = prefs.edit().putBoolean("show_popup_alert", value).apply()

    /** "normal" atau "anime" */
    var ttsStyle: String
        get() = prefs.getString("tts_style", STYLE_ANIME) ?: STYLE_ANIME
        set(value) = prefs.edit().putString("tts_style", value).apply()

    /** Batas minimal arus normal dalam mA (di bawah ini dianggap charger lemot) */
    var slowChargerThresholdMa: Int
        get() = prefs.getInt("slow_charger_threshold_ma", 1000)
        set(value) = prefs.edit().putInt("slow_charger_threshold_ma", value.coerceIn(200, 5000)).apply()

    /** Kapasitas baterai perangkat dalam mAh untuk fallback estimasi waktu */
    var batteryCapacityMah: Int
        get() = prefs.getInt("battery_capacity_mah", 5000)
        set(value) = prefs.edit().putInt("battery_capacity_mah", value.coerceIn(1000, 15000)).apply()

    var quietStartHour: Int
        get() = prefs.getInt("quiet_start_hour", 22)
        set(value) = prefs.edit().putInt("quiet_start_hour", value.coerceIn(0, 23)).apply()

    var quietEndHour: Int
        get() = prefs.getInt("quiet_end_hour", 6)
        set(value) = prefs.edit().putInt("quiet_end_hour", value.coerceIn(0, 23)).apply()

    fun isQuietHoursNow(): Boolean {
        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (quietStartHour <= quietEndHour) {
            currentHour in quietStartHour until quietEndHour
        } else {
            currentHour >= quietStartHour || currentHour < quietEndHour
        }
    }

    companion object {
        const val STYLE_NORMAL = "normal"
        const val STYLE_ANIME = "anime"
    }
}
