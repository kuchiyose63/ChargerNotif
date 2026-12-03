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

    /**
     * Mode suara utama:
     * - VOICE_MODE_LOCAL_TTS : TTS Offline Perangkat (Bahasa Indonesia)
     * - VOICE_MODE_ONLINE_AI : Online Neural / AI TTS
     * - VOICE_MODE_CUSTOM_MP3: File MP3/Audio Kustom dari Penyimpanan
     * - VOICE_MODE_OFF       : Tanpa Suara Bicara (Hanya Notif & Getar)
     */
    var voiceMode: String
        get() = prefs.getString("voice_mode", VOICE_MODE_ONLINE_AI) ?: VOICE_MODE_ONLINE_AI
        set(value) = prefs.edit().putString("voice_mode", value).apply()

    /** Gaya bacaan & nada TTS lokal ("normal" atau "anime") */
    var localTtsStyle: String
        get() = prefs.getString("local_tts_style", STYLE_ANIME) ?: STYLE_ANIME
        set(value) = prefs.edit().putString("local_tts_style", value).apply()

    /**
     * Provider Online AI TTS:
     * - AI_PROVIDER_GOOGLE_ID   : Neural Web Indonesia (Gratis, tanpa API Key)
     * - AI_PROVIDER_ELEVENLABS  : ElevenLabs AI Voice (Pakai API Key & Voice ID)
     */
    var onlineAiProvider: String
        get() = prefs.getString("online_ai_provider", AI_PROVIDER_GOOGLE_ID) ?: AI_PROVIDER_GOOGLE_ID
        set(value) = prefs.edit().putString("online_ai_provider", value).apply()

    var elevenLabsApiKey: String
        get() = prefs.getString("elevenlabs_api_key", "") ?: ""
        set(value) = prefs.edit().putString("elevenlabs_api_key", value.trim()).apply()

    /** Default voice ID ekspresif ElevenLabs (Rachel/Bella atau custom ID) */
    var elevenLabsVoiceId: String
        get() = prefs.getString("elevenlabs_voice_id", "21m00Tcm4TlvDq8ikWAM") ?: "21m00Tcm4TlvDq8ikWAM"
        set(value) = prefs.edit().putString("elevenlabs_voice_id", value.trim()).apply()

    /** URI file MP3 kustom untuk tiap kondisi */
    var mp3UriPlug: String
        get() = prefs.getString("mp3_uri_plug", "") ?: ""
        set(value) = prefs.edit().putString("mp3_uri_plug", value).apply()

    var mp3UriSlow: String
        get() = prefs.getString("mp3_uri_slow", "") ?: ""
        set(value) = prefs.edit().putString("mp3_uri_slow", value).apply()

    var mp3UriLow: String
        get() = prefs.getString("mp3_uri_low", "") ?: ""
        set(value) = prefs.edit().putString("mp3_uri_low", value).apply()

    var mp3UriFull: String
        get() = prefs.getString("mp3_uri_full", "") ?: ""
        set(value) = prefs.edit().putString("mp3_uri_full", value).apply()

    /** Jika true, setelah MP3 berbunyi akan disambung suara pembacaan mA & estimasi jam selesai */
    var speakTelemetryAfterMp3: Boolean
        get() = prefs.getBoolean("speak_telemetry_after_mp3", true)
        set(value) = prefs.edit().putBoolean("speak_telemetry_after_mp3", value).apply()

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
        const val VOICE_MODE_LOCAL_TTS = "local_tts"
        const val VOICE_MODE_ONLINE_AI = "online_ai"
        const val VOICE_MODE_CUSTOM_MP3 = "custom_mp3"
        const val VOICE_MODE_OFF = "off"

        const val STYLE_NORMAL = "normal"
        const val STYLE_ANIME = "anime"

        const val AI_PROVIDER_GOOGLE_ID = "google_id"
        const val AI_PROVIDER_ELEVENLABS = "elevenlabs"
    }
}
