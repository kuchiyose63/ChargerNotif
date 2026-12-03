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
}
