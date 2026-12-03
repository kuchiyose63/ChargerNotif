package com.diy.chargernotif

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import java.util.Locale

class BatteryMonitorService : Service(), TextToSpeech.OnInitListener {

    private lateinit var prefs: PrefsManager
    private lateinit var onlineAudioPlayer: OnlineAiTtsPlayer
    private var localTts: TextToSpeech? = null
    private var localTtsReady = false
    private var pendingLocalText: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var lowBatAlerted = false
    private var fullBatAlerted = false
    private var isReceiverRegistered = false

    private enum class AlertEvent {
        PLUG_NORMAL,
        SLOW_CHARGER,
        LOW_BATTERY,
        FULL_BATTERY,
        UNPLUGGED
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    lowBatAlerted = false
                    mainHandler.postDelayed({
                        handleChargerConnected()
                    }, 1800L)
                }

                Intent.ACTION_POWER_DISCONNECTED -> {
                    fullBatAlerted = false
                    if (prefs.notifyPlugUnplug) {
                        triggerAlert(
                            event = AlertEvent.UNPLUGGED,
                            badge = "CHARGER TERPUTUS",
                            title = "Charger Dilepas",
                            message = "Pengisian daya dihentikan.",
                            telemetryLine = null,
                            spokenText = "Charger dilepas.",
                            telemetryOnlySpoken = "",
                            openPopup = false
                        )
                    }
                }

                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level < 0 || scale <= 0) return

                    val batteryPct = (level * 100f / scale.toFloat()).toInt()
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL

                    val lowThreshold = prefs.lowBatteryThreshold
                    val fullThreshold = prefs.fullBatteryThreshold

                    if (!isCharging && batteryPct <= lowThreshold && !lowBatAlerted) {
                        lowBatAlerted = true
                        triggerAlert(
                            event = AlertEvent.LOW_BATTERY,
                            badge = "BATERAI LEMAH",
                            title = "Baterai Lemah ($batteryPct%)",
                            message = "Batas lowbat $lowThreshold% tercapai. Segera hubungkan charger.",
                            telemetryLine = "Sisa Baterai: $batteryPct% • Batas Lowbat: $lowThreshold%",
                            spokenText = "Perhatian, baterai tinggal $batteryPct persen. Segera colok charger sekarang!",
                            telemetryOnlySpoken = "Baterai tinggal $batteryPct persen.",
                            openPopup = prefs.showPopupAlert
                        )
                    }

                    if (isCharging && batteryPct >= fullThreshold && !fullBatAlerted) {
                        fullBatAlerted = true
                        val telemetry = BatteryTelemetryHelper.readTelemetry(this@BatteryMonitorService, prefs)
                        triggerAlert(
                            event = AlertEvent.FULL_BATTERY,
                            badge = "TARGET PENUH TERCAPAI",
                            title = "Baterai Penuh ($batteryPct%)",
                            message = "Target pengisian $fullThreshold% sudah tercapai. Silakan cabut charger.",
                            telemetryLine = "Arus: ${telemetry.absCurrentMa} mA (${String.format(Locale.US, "%.1f", telemetry.powerWatt)} W)",
                            spokenText = "Baterai sudah $batteryPct persen. Cabut chargernya sekarang!",
                            telemetryOnlySpoken = "Baterai sudah mencapai $batteryPct persen.",
                            openPopup = prefs.showPopupAlert
                        )
                    }
                }
            }
        }
    }

    private fun handleChargerConnected() {
        val telemetry = BatteryTelemetryHelper.readTelemetry(this, prefs)
        val pct = telemetry.percentage
        val ma = telemetry.absCurrentMa
        val wattFormatted = String.format(Locale.US, "%.1f", telemetry.powerWatt)
        val duration = telemetry.durationText
        val finishFormatted = telemetry.finishTimeFormatted
        val finishSpoken = telemetry.finishTimeSpoken
        val lowThreshold = prefs.lowBatteryThreshold
        val fullThreshold = prefs.fullBatteryThreshold

        // Kondisi 1: Dicolok saat baterai sudah berada di atas batas FULL
        if (pct >= fullThreshold) {
            fullBatAlerted = true
            triggerAlert(
                event = AlertEvent.FULL_BATTERY,
                badge = "BATERAI SUDAH PENUH",
                title = "Baterai Sudah $pct%",
                message = "Baterai sudah berada di atas batas penuh ($fullThreshold%).",
                telemetryLine = "Arus: $ma mA ($wattFormatted W) • Target: $fullThreshold%",
                spokenText = "Baterai sudah $pct persen. Cabut chargernya sekarang!",
                telemetryOnlySpoken = "Baterai sudah $pct persen.",
                openPopup = prefs.showPopupAlert
            )
            return
        }

        // Kondisi 2: Dicolok normal atau saat LOWBAT
        val isLowCondition = pct <= lowThreshold
        if (!prefs.notifyPlugUnplug && !isLowCondition) return

        val maText = if (ma > 0) "Arus masuk $ma miliampere." else ""
        val estimateText = "Estimasi penuh $fullThreshold persen dalam $duration, selesai $finishSpoken."
        val telemetryOnly = "$maText $estimateText".trim()

        val spokenText = if (telemetry.isSlowCharger) {
            "Charger terhubung, baterai $pct persen. $maText $estimateText Chargerrr lemottt, ganti aja dehh!"
        } else if (isLowCondition) {
            "Akhirnya dicas! Baterai kritis $pct persen. $maText $estimateText"
        } else {
            "Charger terhubung. Baterai $pct persen. $maText $estimateText"
        }

        val eventType = if (telemetry.isSlowCharger) AlertEvent.SLOW_CHARGER else AlertEvent.PLUG_NORMAL
        val badgeText = when {
            telemetry.isSlowCharger -> "CAS LAMBAT TERDETEKSI"
            isLowCondition -> "MENGISI DARI KONDISI LOWBAT"
            else -> telemetry.speedLabel
        }

        val titleText = if (telemetry.isSlowCharger) {
            "Cas Lambat ($ma mA • $wattFormatted W) • $pct%"
        } else {
            "${telemetry.speedLabel} ($pct%) • $ma mA"
        }

        val messageText = buildString {
            append("Estimasi penuh ($fullThreshold%) dalam $duration (selesai jam $finishFormatted).")
            if (telemetry.isSlowCharger) {
                append("\nChargerrr lemottt, ganti aja dehh!")
            }
        }

        val telemetrySummary = "Arus: $ma mA ($wattFormatted W) • Selesai: $finishFormatted"

        triggerAlert(
            event = eventType,
            badge = badgeText,
            title = titleText,
            message = messageText,
            telemetryLine = telemetrySummary,
            spokenText = spokenText,
            telemetryOnlySpoken = telemetryOnly,
            openPopup = prefs.showPopupAlert && (isLowCondition || telemetry.isSlowCharger)
        )
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        onlineAudioPlayer = OnlineAiTtsPlayer(this)
        initLocalTts()

        createNotificationChannels()
        startForeground(SERVICE_NOTIF_ID, buildPersistentNotification())

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        registerReceiver(batteryReceiver, filter)
        isReceiverRegistered = true
    }

    private fun initLocalTts() {
        localTtsReady = false
        localTts?.shutdown()
        localTts = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        prefs = PrefsManager(this)

        when (intent?.action) {
            ACTION_TEST_VOICE -> {
                val telemetry = BatteryTelemetryHelper.readTelemetry(this, prefs)
                val maSample = if (telemetry.absCurrentMa > 0) telemetry.absCurrentMa else 650
                val spoken = "Charger terhubung, baterai ${telemetry.percentage} persen. " +
                    "Arus masuk $maSample miliampere. Estimasi penuh dalam ${telemetry.durationText}, " +
                    "selesai ${telemetry.finishTimeSpoken}. Chargerrr lemottt, ganti aja dehh!"
                val telemetryOnly = "Arus masuk $maSample miliampere. Estimasi selesai ${telemetry.finishTimeSpoken}."

                triggerAlert(
                    event = AlertEvent.SLOW_CHARGER,
                    badge = "TES AUDIO & TELEMETRI",
                    title = "Tes Mode Suara (${prefs.voiceMode.uppercase()})",
                    message = "Menguji output suara sesuai pengaturan aktif.",
                    telemetryLine = "Baterai: ${telemetry.percentage}% • Selesai: ${telemetry.finishTimeFormatted}",
                    spokenText = spoken,
                    telemetryOnlySpoken = telemetryOnly,
                    openPopup = prefs.showPopupAlert,
                    bypassQuietHours = true
                )
                return START_STICKY
            }
        }

        lowBatAlerted = false
        fullBatAlerted = false
        startForeground(SERVICE_NOTIF_ID, buildPersistentNotification())
        return START_STICKY
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val idLocale = Locale("id", "ID")
            val langResult = localTts?.setLanguage(idLocale)
            // Pilih voice Bahasa Indonesia terbaik yang terpasang tanpa fallback ke English
            if (langResult != TextToSpeech.LANG_MISSING_DATA &&
                langResult != TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                val bestIdVoice = localTts?.voices
                    ?.filter { it.locale.language.equals("id", ignoreCase = true) && !it.isNetworkConnectionRequired }
                    ?.maxByOrNull { it.quality }
                if (bestIdVoice != null) {
                    localTts?.voice = bestIdVoice
                }
            }

            localTts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            localTtsReady = true
            pendingLocalText?.let { text ->
                pendingLocalText = null
                speakWithLocalTts(text)
            }
        }
    }

    private fun speakWithLocalTts(text: String) {
        if (prefs.localTtsStyle == PrefsManager.STYLE_ANIME) {
            localTts?.setPitch(1.32f)
            localTts?.setSpeechRate(1.16f)
        } else {
            localTts?.setPitch(1.0f)
            localTts?.setSpeechRate(1.0f)
        }

        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        localTts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "local_${System.currentTimeMillis()}")
    }

    private fun dispatchVoiceOutput(
        event: AlertEvent,
        fullSpokenText: String,
        telemetryOnlySpoken: String
    ) {
        when (prefs.voiceMode) {
            PrefsManager.VOICE_MODE_OFF -> Unit

            PrefsManager.VOICE_MODE_CUSTOM_MP3 -> {
                val selectedUri = when (event) {
                    AlertEvent.SLOW_CHARGER -> prefs.mp3UriSlow.ifBlank { prefs.mp3UriPlug }
                    AlertEvent.PLUG_NORMAL, AlertEvent.UNPLUGGED -> prefs.mp3UriPlug
                    AlertEvent.LOW_BATTERY -> prefs.mp3UriLow
                    AlertEvent.FULL_BATTERY -> prefs.mp3UriFull
                }

                onlineAudioPlayer.playCustomUri(
                    uriString = selectedUri,
                    onComplete = {
                        if (prefs.speakTelemetryAfterMp3 && telemetryOnlySpoken.isNotBlank()) {
                            speakOnlineWithLocalFallback(telemetryOnlySpoken)
                        }
                    },
                    onError = {
                        // Jika MP3 belum dipilih atau gagal dibuka, gunakan suara AI / TTS
                        speakOnlineWithLocalFallback(fullSpokenText)
                    }
                )
            }

            PrefsManager.VOICE_MODE_ONLINE_AI -> {
                speakOnlineWithLocalFallback(fullSpokenText)
            }

            PrefsManager.VOICE_MODE_LOCAL_TTS -> {
                if (localTtsReady) {
                    speakWithLocalTts(fullSpokenText)
                } else {
                    pendingLocalText = fullSpokenText
                    initLocalTts()
                }
            }
        }
    }

    private fun speakOnlineWithLocalFallback(text: String) {
        onlineAudioPlayer.speakOnlineAi(
            text = text,
            prefs = prefs,
            onComplete = { /* Selesai */ },
            onFallbackLocal = {
                if (localTtsReady) {
                    speakWithLocalTts(text)
                } else {
                    pendingLocalText = text
                    initLocalTts()
                }
            }
        )
    }

    private fun playOptionalBeep() {
        if (!prefs.useBeep) return
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, 95)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 250)
            mainHandler.postDelayed({ toneGen.release() }, 350)
        } catch (_: Exception) {
        }
    }

    private fun triggerAlert(
        event: AlertEvent,
        badge: String,
        title: String,
        message: String,
        telemetryLine: String?,
        spokenText: String,
        telemetryOnlySpoken: String,
        openPopup: Boolean,
        bypassQuietHours: Boolean = false
    ) {
        val quiet = !bypassQuietHours && prefs.isQuietHoursNow()

        if (!quiet) {
            vibrateOnce()
            playOptionalBeep()
            val delayMs = if (prefs.useBeep) 360L else 0L
            mainHandler.postDelayed({
                dispatchVoiceOutput(event, spokenText, telemetryOnlySpoken)
            }, delayMs)
        }

        val popupIntent = Intent(this, AlertPopupActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(AlertPopupActivity.EXTRA_BADGE, badge)
            putExtra(AlertPopupActivity.EXTRA_TITLE, title)
            putExtra(AlertPopupActivity.EXTRA_MESSAGE, message)
            putExtra(AlertPopupActivity.EXTRA_TELEMETRY, telemetryLine)
        }

        val fullScreenPending = PendingIntent.getActivity(
            this,
            (System.currentTimeMillis() % 10000).toInt(),
            popupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notifBuilder = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_battery_bolt)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(fullScreenPending)
            .setAutoCancel(true)

        if (openPopup) {
            notifBuilder.setFullScreenIntent(fullScreenPending, true)
            try {
                startActivity(popupIntent)
            } catch (_: Exception) {
            }
        }

        val manager = getSystemService(NotificationManager::class.java)
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notifBuilder.build())
    }

    private fun vibrateOnce() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.vibrate(
                VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        } else {
            @Suppress("DEPRECATION")
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(
                    VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(400)
            }
        }
    }

    private fun buildPersistentNotification(): Notification {
        val low = prefs.lowBatteryThreshold
        val full = prefs.fullBatteryThreshold
        return NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_battery_bolt)
            .setContentTitle("Charger Notif Aktif")
            .setContentText("Lowbat: $low% • Target Penuh: $full%")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)

            val serviceChannel = NotificationChannel(
                SERVICE_CHANNEL_ID,
                "Status Pemantauan Baterai",
                NotificationManager.IMPORTANCE_LOW
            )
            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "Notifikasi Charger & Telemetri v4",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(null, null)
                enableVibration(false)
            }

            manager.createNotificationChannel(serviceChannel)
            manager.createNotificationChannel(alertChannel)
        }
    }

    override fun onDestroy() {
        if (isReceiverRegistered) {
            unregisterReceiver(batteryReceiver)
            isReceiverRegistered = false
        }
        onlineAudioPlayer.shutdown()
        localTts?.stop()
        localTts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_TEST_VOICE = "com.diy.chargernotif.ACTION_TEST_VOICE"
        private const val SERVICE_NOTIF_ID = 101
        private const val SERVICE_CHANNEL_ID = "charger_notif_service"
        private const val ALERT_CHANNEL_ID = "charger_notif_alert_v4"
    }
}
