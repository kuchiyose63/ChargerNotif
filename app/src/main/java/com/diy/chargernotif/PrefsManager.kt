package com.diy.chargernotif

import android.content.Context
import java.io.File
import java.util.Calendar

class PrefsManager(private val context: Context) {
    private val prefs = context.getSharedPreferences("charger_notif_prefs", Context.MODE_PRIVATE)

    var isServiceEnabled: Boolean
        get() = prefs.getBoolean("service_enabled", true)
        set(value) = prefs.edit().putBoolean("service_enabled", value).apply()

    var lowBatteryThreshold: Int
        get() = prefs.getInt("low_battery_threshold", 20)
        set(value) = prefs.edit().putInt("low_battery_threshold", value.coerceIn(1, 99)).apply()

    var fullBatteryThreshold: Int
        get() = prefs.getInt("full_battery_threshold", 85)
        set(value) = prefs.edit().putInt("full_battery_threshold", value.coerceIn(10, 100)).apply()

    var batteryCapacityMah: Int
        get() = prefs.getInt("battery_capacity_mah", 5000)
        set(value) = prefs.edit().putInt("battery_capacity_mah", value.coerceIn(500, 20000)).apply()

    var notifyPlugUnplug: Boolean
        get() = prefs.getBoolean("notify_plug_unplug", true)
        set(value) = prefs.edit().putBoolean("notify_plug_unplug", value).apply()

    var showPopupAlert: Boolean
        get() = prefs.getBoolean("show_popup_alert", true)
        set(value) = prefs.edit().putBoolean("show_popup_alert", value).apply()

    var useBeep: Boolean
        get() = prefs.getBoolean("use_beep", false)
        set(value) = prefs.edit().putBoolean("use_beep", value).apply()

    /** Paksa bunyi via jalur Alarm & naikkan volume sementara meskipun HP Silent / DND */
    var overrideSilentDnd: Boolean
        get() = prefs.getBoolean("override_silent_dnd", true)
        set(value) = prefs.edit().putBoolean("override_silent_dnd", value).apply()

    /** Target persentase volume Alarm saat Override Silent/DND aktif (10% - 100%) */
    var overrideVolumePercent: Int
        get() = prefs.getInt("override_volume_percent", 85).coerceIn(10, 100)
        set(value) = prefs.edit().putInt("override_volume_percent", value.coerceIn(10, 100)).apply()

    var voiceMode: String
        get() = prefs.getString("voice_mode", VOICE_MODE_ONLINE_AI) ?: VOICE_MODE_ONLINE_AI
        set(value) = prefs.edit().putString("voice_mode", value).apply()

    /** Kode bahasa target TTS: "id", "ja", "en", "ko", "jv", "su" */
    var ttsLanguageCode: String
        get() = prefs.getString("tts_language_code", "id") ?: "id"
        set(value) = prefs.edit().putString("tts_language_code", value).apply()

    /** Otomatis terjemahkan kalimat input ke bahasa target sebelum dibacakan */
    var autoTranslateTts: Boolean
        get() = prefs.getBoolean("auto_translate_tts", true)
        set(value) = prefs.edit().putBoolean("auto_translate_tts", value).apply()

    var voiceSpeed: Float
        get() = prefs.getFloat("voice_speed", 1.15f).coerceIn(0.7f, 2.0f)
        set(value) = prefs.edit().putFloat("voice_speed", value.coerceIn(0.7f, 2.0f)).apply()

    var voicePitch: Float
        get() = prefs.getFloat("voice_pitch", 1.10f).coerceIn(0.7f, 1.6f)
        set(value) = prefs.edit().putFloat("voice_pitch", value.coerceIn(0.7f, 1.6f)).apply()

    var onlineAiProvider: String
        get() = prefs.getString("online_ai_provider", AI_PROVIDER_GOOGLE_ID) ?: AI_PROVIDER_GOOGLE_ID
        set(value) = prefs.edit().putString("online_ai_provider", value).apply()

    var elevenLabsApiKey: String
        get() = prefs.getString("elevenlabs_api_key", "") ?: ""
        set(value) = prefs.edit().putString("elevenlabs_api_key", value.trim()).apply()

    var elevenLabsVoiceId: String
        get() = prefs.getString("elevenlabs_voice_id", "21m00Tcm4TlvDq8ikWAM") ?: "21m00Tcm4TlvDq8ikWAM"
        set(value) = prefs.edit().putString("elevenlabs_voice_id", value.trim()).apply()

    var mp3UriPlug: String
        get() = prefs.getString("mp3_uri_plug", "") ?: ""
        set(value) = prefs.edit().putString("mp3_uri_plug", value).apply()

    var mp3UriUnplug: String
        get() = prefs.getString("mp3_uri_unplug", "") ?: ""
        set(value) = prefs.edit().putString("mp3_uri_unplug", value).apply()

    var mp3UriSlow: String
        get() = prefs.getString("mp3_uri_slow", "") ?: ""
        set(value) = prefs.edit().putString("mp3_uri_slow", value).apply()

    var mp3UriLow: String
        get() = prefs.getString("mp3_uri_low", "") ?: ""
        set(value) = prefs.edit().putString("mp3_uri_low", value).apply()

    var mp3UriFull: String
        get() = prefs.getString("mp3_uri_full", "") ?: ""
        set(value) = prefs.edit().putString("mp3_uri_full", value).apply()

    var speakTelemetryAfterMp3: Boolean
        get() = prefs.getBoolean("speak_telemetry_after_mp3", true)
        set(value) = prefs.edit().putBoolean("speak_telemetry_after_mp3", value).apply()

    var customTextPlug: String
        get() = prefs.getString("custom_text_plug", DEFAULT_TEXT_PLUG) ?: DEFAULT_TEXT_PLUG
        set(value) = prefs.edit().putString("custom_text_plug", value.ifBlank { DEFAULT_TEXT_PLUG }).apply()

    var customTextUnplug: String
        get() = prefs.getString("custom_text_unplug", DEFAULT_TEXT_UNPLUG) ?: DEFAULT_TEXT_UNPLUG
        set(value) = prefs.edit().putString("custom_text_unplug", value.ifBlank { DEFAULT_TEXT_UNPLUG }).apply()

    var customTextSlow: String
        get() = prefs.getString("custom_text_slow", DEFAULT_TEXT_SLOW) ?: DEFAULT_TEXT_SLOW
        set(value) = prefs.edit().putString("custom_text_slow", value.ifBlank { DEFAULT_TEXT_SLOW }).apply()

    var customTextLow: String
        get() = prefs.getString("custom_text_low", DEFAULT_TEXT_LOW) ?: DEFAULT_TEXT_LOW
        set(value) = prefs.edit().putString("custom_text_low", value.ifBlank { DEFAULT_TEXT_LOW }).apply()

    var customTextFull: String
        get() = prefs.getString("custom_text_full", DEFAULT_TEXT_FULL) ?: DEFAULT_TEXT_FULL
        set(value) = prefs.edit().putString("custom_text_full", value.ifBlank { DEFAULT_TEXT_FULL }).apply()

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

    fun formatSpokenTemplate(
        template: String,
        pct: Int,
        ma: Int,
        duration: String,
        finishClockSpoken: String
    ): String {
        return template
            .replace("{pct}", pct.toString())
            .replace("{ma}", ma.toString())
            .replace("{durasi}", duration)
            .replace("{jam}", finishClockSpoken)
    }

    fun resetAllToDefault() {
        prefs.edit().clear().apply()
        try {
            File(context.filesDir, "recorded_voices").listFiles()?.forEach { it.delete() }
            File(context.filesDir, "tts_cache").listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    companion object {
        const val VOICE_MODE_LOCAL_TTS = "local_tts"
        const val VOICE_MODE_ONLINE_AI = "online_ai"
        const val VOICE_MODE_CUSTOM_MP3 = "custom_mp3"
        const val VOICE_MODE_OFF = "off"

        const val AI_PROVIDER_GOOGLE_ID = "google_id"
        const val AI_PROVIDER_ELEVENLABS = "elevenlabs"

        const val DEFAULT_TEXT_PLUG =
            "Charger terhubung! Baterai {pct} persen, arus masuk {ma} miliampere. Estimasi penuh dalam {durasi}, selesai {jam}."
        const val DEFAULT_TEXT_UNPLUG =
            "Woi! Siapa yang nyabut charger nih?! Baterai baru {pct} persen tau!"
        const val DEFAULT_TEXT_SLOW =
            "Heh! Baterai {pct} persen tapi arus cuma {ma} miliampere! Selesai {jam}. Chargerrr lemottt, ganti aja dehh!"
        const val DEFAULT_TEXT_LOW =
            "Woi! Baterai tinggal {pct} persen! Buruan colok charger sekarang juga!"
        const val DEFAULT_TEXT_FULL =
            "Heh! Baterainya udah {pct} persen tuh! Cabut chargernya sekarang, jangan dibiarin kelamaan!"
    }
}
