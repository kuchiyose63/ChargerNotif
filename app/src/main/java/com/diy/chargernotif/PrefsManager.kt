package com.diy.chargernotif

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.util.Calendar
import java.util.Locale

class PrefsManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("charger_notif_prefs", Context.MODE_PRIVATE)

    var isServiceEnabled: Boolean
        get() = prefs.getBoolean("service_enabled", true)
        set(value) = prefs.edit().putBoolean("service_enabled", value).apply()

    var notifyPlugUnplug: Boolean
        get() = prefs.getBoolean("notify_plug_unplug", true)
        set(value) = prefs.edit().putBoolean("notify_plug_unplug", value).apply()

    var overrideSilentDnd: Boolean
        get() = prefs.getBoolean("override_silent_dnd", true)
        set(value) = prefs.edit().putBoolean("override_silent_dnd", value).apply()

    var overrideVolumePercent: Int
        get() = prefs.getInt("override_volume_percent", 85)
        set(value) = prefs.edit().putInt("override_volume_percent", value.coerceIn(10, 100)).apply()

    var showPopupAlert: Boolean
        get() = prefs.getBoolean("show_popup_alert", true)
        set(value) = prefs.edit().putBoolean("show_popup_alert", value).apply()

    var useBeep: Boolean
        get() = prefs.getBoolean("use_beep", false)
        set(value) = prefs.edit().putBoolean("use_beep", value).apply()

    var lowBatteryThreshold: Int
        get() = prefs.getInt("low_threshold", 20)
        set(value) = prefs.edit().putInt("low_threshold", value.coerceIn(1, 99)).apply()

    var fullBatteryThreshold: Int
        get() = prefs.getInt("full_threshold", 85)
        set(value) = prefs.edit().putInt("full_threshold", value.coerceIn(10, 100)).apply()

    var batteryCapacityMah: Int
        get() = prefs.getInt("battery_capacity_mah", 5000)
        set(value) = prefs.edit().putInt("battery_capacity_mah", value.coerceIn(500, 20000)).apply()

    // Jumlah pengulangan per slot alert (1 - 30x)
    var repeatPlug: Int
        get() = prefs.getInt("repeat_plug", 1)
        set(value) = prefs.edit().putInt("repeat_plug", value.coerceIn(1, 30)).apply()

    var repeatUnplug: Int
        get() = prefs.getInt("repeat_unplug", 15)
        set(value) = prefs.edit().putInt("repeat_unplug", value.coerceIn(1, 30)).apply()

    var repeatSlow: Int
        get() = prefs.getInt("repeat_slow", 2)
        set(value) = prefs.edit().putInt("repeat_slow", value.coerceIn(1, 30)).apply()

    var repeatLow: Int
        get() = prefs.getInt("repeat_low", 15)
        set(value) = prefs.edit().putInt("repeat_low", value.coerceIn(1, 30)).apply()

    var repeatFull: Int
        get() = prefs.getInt("repeat_full", 15)
        set(value) = prefs.edit().putInt("repeat_full", value.coerceIn(1, 30)).apply()

    // Mode Suara: "online_ai", "local_tts", "custom_mp3", "off"
    var voiceMode: String
        get() = prefs.getString("voice_mode", VOICE_MODE_ONLINE_AI) ?: VOICE_MODE_ONLINE_AI
        set(value) = prefs.edit().putString("voice_mode", value).apply()

    // Bahasa Target TTS: "id", "ja", "en", "ko", "jv", "su"
    var ttsLanguageCode: String
        get() = prefs.getString("tts_language_code", "id") ?: "id"
        set(value) = prefs.edit().putString("tts_language_code", value).apply()

    var autoTranslateTts: Boolean
        get() = prefs.getBoolean("auto_translate_tts", true)
        set(value) = prefs.edit().putBoolean("auto_translate_tts", value).apply()

    var voiceSpeed: Float
        get() = prefs.getFloat("voice_speed", 1.15f)
        set(value) = prefs.edit().putFloat("voice_speed", value.coerceIn(0.7f, 2.0f)).apply()

    var voicePitch: Float
        get() = prefs.getFloat("voice_pitch", 1.10f)
        set(value) = prefs.edit().putFloat("voice_pitch", value.coerceIn(0.7f, 1.6f)).apply()

    // Online AI TTS Provider: "google_id" atau "elevenlabs"
    var onlineAiProvider: String
        get() = prefs.getString("online_ai_provider", AI_PROVIDER_GOOGLE_ID) ?: AI_PROVIDER_GOOGLE_ID
        set(value) = prefs.edit().putString("online_ai_provider", value).apply()

    var elevenLabsApiKey: String
        get() = prefs.getString("elevenlabs_api_key", "") ?: ""
        set(value) = prefs.edit().putString("elevenlabs_api_key", value.trim()).apply()

    var elevenLabsVoiceId: String
        get() = prefs.getString("elevenlabs_voice_id", "21m00Tcm4TlvDq8ikWAM") ?: "21m00Tcm4TlvDq8ikWAM"
        set(value) = prefs.edit().putString("elevenlabs_voice_id", value.trim()).apply()

    // URI File MP3 Custom / Hasil Rekaman per Event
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

    // Template Kalimat Custom
    var customTextPlug: String
        get() = prefs.getString("custom_text_plug", DEFAULT_TEXT_PLUG) ?: DEFAULT_TEXT_PLUG
        set(value) = prefs.edit().putString("custom_text_plug", value).apply()

    var customTextUnplug: String
        get() = prefs.getString("custom_text_unplug", DEFAULT_TEXT_UNPLUG) ?: DEFAULT_TEXT_UNPLUG
        set(value) = prefs.edit().putString("custom_text_unplug", value).apply()

    var customTextSlow: String
        get() = prefs.getString("custom_text_slow", DEFAULT_TEXT_SLOW) ?: DEFAULT_TEXT_SLOW
        set(value) = prefs.edit().putString("custom_text_slow", value).apply()

    var customTextLow: String
        get() = prefs.getString("custom_text_low", DEFAULT_TEXT_LOW) ?: DEFAULT_TEXT_LOW
        set(value) = prefs.edit().putString("custom_text_low", value).apply()

    var customTextFull: String
        get() = prefs.getString("custom_text_full", DEFAULT_TEXT_FULL) ?: DEFAULT_TEXT_FULL
        set(value) = prefs.edit().putString("custom_text_full", value).apply()

    var quietStartHour: Int
        get() = prefs.getInt("quiet_start", 22)
        set(value) = prefs.edit().putInt("quiet_start", value).apply()

    var quietEndHour: Int
        get() = prefs.getInt("quiet_end", 6)
        set(value) = prefs.edit().putInt("quiet_end", value).apply()

    fun formatSpokenTemplate(
        template: String,
        pct: Int,
        ma: Int,
        duration: String,
        finishClockSpoken: String
    ): String {
        val raw = template.trim().ifBlank { DEFAULT_TEXT_PLUG }
        return raw
            .replace("{pct}", pct.toString())
            .replace("{ma}", ma.toString())
            .replace("{durasi}", duration)
            .replace("{jam}", finishClockSpoken)
    }

    fun isQuietHoursNow(): Boolean {
        if (quietStartHour == quietEndHour) return false
        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (quietStartHour < quietEndHour) {
            currentHour in quietStartHour until quietEndHour
        } else {
            currentHour >= quietStartHour || currentHour < quietEndHour
        }
    }

    fun resetAllToDefault() {
        val recDir = File(appContext.filesDir, "recorded_voices")
        if (recDir.exists()) {
            recDir.listFiles()?.forEach { it.delete() }
        }
        val cacheDir = File(appContext.cacheDir, "ai_tts_cache")
        if (cacheDir.exists()) {
            cacheDir.listFiles()?.forEach { it.delete() }
        }
        prefs.edit().clear().apply()
    }

    companion object {
        const val VOICE_MODE_ONLINE_AI = "online_ai"
        const val VOICE_MODE_LOCAL_TTS = "local_tts"
        const val VOICE_MODE_CUSTOM_MP3 = "custom_mp3"
        const val VOICE_MODE_OFF = "off"

        const val AI_PROVIDER_GOOGLE_ID = "google_id"
        const val AI_PROVIDER_ELEVENLABS = "elevenlabs"

        const val DEFAULT_TEXT_PLUG =
            "Asik! Charger terpasang di {pct} persen, arus masuk {ma} miliampere. Estimasi penuh dalam {durasi}, selesai {jam}."

        const val DEFAULT_TEXT_UNPLUG =
            "Woi! Siapa yang nyabut charger nih?! Baterai baru {pct} persen tau!"

        const val DEFAULT_TEXT_SLOW =
            "Heh! Baterai {pct} persen tapi arus cuma {ma} miliampere! Selesai {jam}. Chargerrr lemottt, ganti aja dehh!"

        const val DEFAULT_TEXT_LOW =
            "Woi! Baterai tinggal {pct} persen! Buruan colok charger sekarang juga!"

        const val DEFAULT_TEXT_FULL =
            "Heh! Baterainya udah {pct} persen tuh! Cabut chargernya sekarang, jangan dibiarin kelamaan!"

        fun getLanguageDisplayName(code: String): String {
            return when (code.lowercase(Locale.US)) {
                "ja" -> "Jepang (Anime)"
                "en" -> "Inggris"
                "ko" -> "Korea"
                "jv" -> "Jawa"
                "su" -> "Sunda"
                else -> "Indonesia"
            }
        }
    }
}
