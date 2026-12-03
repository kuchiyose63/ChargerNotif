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
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpokenText: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var lowBatAlerted = false
    private var fullBatAlerted = false
    private var isReceiverRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    lowBatAlerted = false
                    // Beri jeda 1.8 detik agar arus mA dari charger mulai stabil terbaca
                    mainHandler.postDelayed({
                        handleChargerConnected()
                    }, 1800L)
                }

                Intent.ACTION_POWER_DISCONNECTED -> {
                    fullBatAlerted = false
                    if (prefs.notifyPlugUnplug) {
                        val isAnime = prefs.ttsStyle == PrefsManager.STYLE_ANIME
                        val spoken = if (isAnime) {
                            "Heh! Kabel chargernya udah dicabut tuh!"
                        } else {
                            "Charger terputus."
                        }
                        triggerAlert(
                            badge = "CHARGER TERPUTUS",
                            title = "Charger Dilepas",
                            message = "Pengisian daya dihentikan.",
                            telemetryLine = null,
                            spokenText = spoken,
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

                    // Peringatan baterai lemah (saat tidak sedang dicas)
                    if (!isCharging && batteryPct <= lowThreshold && !lowBatAlerted) {
                        lowBatAlerted = true
                        val isAnime = prefs.ttsStyle == PrefsManager.STYLE_ANIME
                        val spoken = if (isAnime) {
                            "Woi! Baterai tinggal $batteryPct persen! Buruan colok charger sekarang juga, jangan sampai mati!"
                        } else {
                            "Perhatian, baterai lemah $batteryPct persen. Segera hubungkan charger."
                        }
                        triggerAlert(
                            badge = "BATERAI LEMAH",
                            title = "Baterai Lemah ($batteryPct%)",
                            message = "Batas lowbat $lowThreshold% tercapai. Segera hubungkan charger.",
                            telemetryLine = "Sisa Baterai: $batteryPct% • Batas Lowbat: $lowThreshold%",
                            spokenText = spoken,
                            openPopup = prefs.showPopupAlert
                        )
                    }

                    // Peringatan baterai penuh (saat sedang dicas)
                    if (isCharging && batteryPct >= fullThreshold && !fullBatAlerted) {
                        fullBatAlerted = true
                        val telemetry = BatteryTelemetryHelper.readTelemetry(this@BatteryMonitorService, prefs)
                        val isAnime = prefs.ttsStyle == PrefsManager.STYLE_ANIME
                        val spoken = if (isAnime) {
                            "Heh! Baterainya udah $batteryPct persen tuh! Cabut chargernya sekarang, jangan dibiarin kelamaan!"
                        } else {
                            "Baterai sudah mencapai $batteryPct persen. Silakan cabut charger."
                        }
                        triggerAlert(
                            badge = "TARGET PENUH TERCAPAI",
                            title = "Baterai Penuh ($batteryPct%)",
                            message = "Target pengisian $fullThreshold% sudah tercapai. Silakan cabut charger.",
                            telemetryLine = "Arus saat ini: ${telemetry.currentMa} mA • Target: $fullThreshold%",
                            spokenText = spoken,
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
        val ma = telemetry.currentMa
        val duration = telemetry.durationText
        val finishFormatted = telemetry.finishTimeFormatted
        val finishSpoken = telemetry.finishTimeSpoken
        val lowThreshold = prefs.lowBatteryThreshold
        val fullThreshold = prefs.fullBatteryThreshold
        val isAnime = prefs.ttsStyle == PrefsManager.STYLE_ANIME

        // Kondisi 1: Dicolok saat baterai sudah mencapai atau melewati batas FULL
        if (pct >= fullThreshold) {
            fullBatAlerted = true
            val spoken = if (isAnime) {
                "Ngapain dicolok lagi sih?! Baterainya udah $pct persen! Cabut aja chargernya!"
            } else {
                "Charger terhubung, namun baterai sudah mencapai $pct persen. Silakan cabut charger."
            }
            triggerAlert(
                badge = "BATERAI SUDAH PENUH",
                title = "Baterai Sudah $pct%",
                message = "Baterai sudah berada di atas batas penuh ($fullThreshold%).",
                telemetryLine = "Arus masuk: $ma mA • Target: $fullThreshold%",
                spokenText = spoken,
                openPopup = prefs.showPopupAlert
            )
            return
        }

        // Kondisi 2: Dicolok normal atau saat kondisi LOWBAT (tetap muncul notif, pop-up jika low, & baca telemetri lengkap)
        val isLowCondition = pct <= lowThreshold
        if (!prefs.notifyPlugUnplug && !isLowCondition) return

        val statusPrefixSpoken = when {
            isLowCondition && isAnime -> "Akhirnya dicolok juga! Baterai kritis $pct persen!"
            isLowCondition && !isAnime -> "Charger terhubung pada kondisi baterai lemah $pct persen."
            isAnime -> "Oke, charger terhubung! Baterai $pct persen."
            else -> "Charger terhubung. Baterai $pct persen."
        }

        val currentInfoSpoken = if (ma > 0) {
            "Arus masuk $ma miliampere."
        } else {
            "Arus pengisian sedang dideteksi."
        }

        val estimateSpoken = "Estimasi penuh $fullThreshold persen dalam $duration, selesai $finishSpoken."

        val slowWarningSpoken = if (telemetry.isSlowCharger) {
            if (isAnime) {
                " Chargerrr lemottt, ganti aja dehh!"
            } else {
                " Peringatan, arus pengisian terdeteksi lambat."
            }
        } else {
            ""
        }

        val fullSpokenText = "$statusPrefixSpoken $currentInfoSpoken $estimateSpoken$slowWarningSpoken"

        val badgeText = when {
            telemetry.isSlowCharger -> "CHARGER LEMOT TERDETEKSI"
            isLowCondition -> "MENGISI DARI KONDISI LOWBAT"
            else -> "CHARGER TERHUBUNG"
        }

        val titleText = if (telemetry.isSlowCharger) {
            "Charger Lemot ($ma mA) • Baterai $pct%"
        } else {
            "Mengisi Daya ($pct%) • $ma mA"
        }

        val messageText = buildString {
            append("Estimasi penuh ($fullThreshold%) dalam $duration (selesai jam $finishFormatted).")
            if (telemetry.isSlowCharger) {
                append("\nArus di bawah batas normal (${prefs.slowChargerThresholdMa} mA). Chargerrr lemottt, ganti aja dehh!")
            }
        }

        val telemetrySummary = "Arus: $ma mA • Durasi: $duration • Selesai: $finishFormatted"

        triggerAlert(
            badge = badgeText,
            title = titleText,
            message = messageText,
            telemetryLine = telemetrySummary,
            spokenText = fullSpokenText,
            openPopup = prefs.showPopupAlert && (isLowCondition || telemetry.isSlowCharger)
        )
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        initTts()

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

    private fun initTts() {
        ttsReady = false
        tts?.shutdown()
        tts = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        prefs = PrefsManager(this)

        when (intent?.action) {
            ACTION_TEST_NORMAL -> {
                val telemetry = BatteryTelemetryHelper.readTelemetry(this, prefs)
                val maDisplay = if (telemetry.currentMa > 0) telemetry.currentMa else 1850
                val spoken = "Charger terhubung. Baterai ${telemetry.percentage} persen. " +
                    "Arus masuk $maDisplay miliampere. Estimasi penuh dalam ${telemetry.durationText}, " +
                    "selesai ${telemetry.finishTimeSpoken}."
                triggerAlert(
                    badge = "TES SUARA NORMAL",
                    title = "Tes Telemetri & TTS Normal",
                    message = "Baterai ${telemetry.percentage}% • Estimasi selesai jam ${telemetry.finishTimeFormatted}.",
                    telemetryLine = "Arus: $maDisplay mA • Selesai: ${telemetry.finishTimeFormatted}",
                    spokenText = spoken,
                    openPopup = prefs.showPopupAlert,
                    bypassQuietHours = true,
                    overrideStyle = PrefsManager.STYLE_NORMAL
                )
                return START_STICKY
            }

            ACTION_TEST_ANIME -> {
                val telemetry = BatteryTelemetryHelper.readTelemetry(this, prefs)
                val slowSampleMa = 450
                val spoken = "Heh! Charger terhubung sih, baterai ${telemetry.percentage} persen, " +
                    "tapi arus cuma $slowSampleMa miliampere! Estimasi penuh 3 jam 20 menit, " +
                    "selesai ${telemetry.finishTimeSpoken}. Chargerrr lemottt, ganti aja dehh!"
                triggerAlert(
                    badge = "TES ANIME MARAH",
                    title = "Tes Gaya Anime & Charger Lemot",
                    message = "Simulasi arus rendah ($slowSampleMa mA) dengan gaya suara Anime Marah.",
                    telemetryLine = "Arus: $slowSampleMa mA (Lemot) • Estimasi: 3 jam 20 menit",
                    spokenText = spoken,
                    openPopup = prefs.showPopupAlert,
                    bypassQuietHours = true,
                    overrideStyle = PrefsManager.STYLE_ANIME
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
            val res = tts?.setLanguage(idLocale)
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.US
            }
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            ttsReady = true
            pendingSpokenText?.let { text ->
                pendingSpokenText = null
                speakNow(text, prefs.ttsStyle)
            }
        }
    }

    private fun applyTtsVoiceStyle(style: String) {
        if (style == PrefsManager.STYLE_ANIME) {
            // Pitch tinggi + tempo cepat memberi efek karakter anime yang sedang sewot/marah
            tts?.setPitch(1.38f)
            tts?.setSpeechRate(1.20f)
        } else {
            tts?.setPitch(1.0f)
            tts?.setSpeechRate(1.0f)
        }
    }

    private fun speakNow(text: String, style: String) {
        applyTtsVoiceStyle(style)
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "tts_${System.currentTimeMillis()}")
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
        badge: String,
        title: String,
        message: String,
        telemetryLine: String?,
        spokenText: String,
        openPopup: Boolean,
        bypassQuietHours: Boolean = false,
        overrideStyle: String? = null
    ) {
        val quiet = !bypassQuietHours && prefs.isQuietHoursNow()
        val activeStyle = overrideStyle ?: prefs.ttsStyle

        if (!quiet) {
            vibrateOnce()
            playOptionalBeep()

            if (prefs.useTts) {
                val delayMs = if (prefs.useBeep) 380L else 0L
                mainHandler.postDelayed({
                    if (ttsReady) {
                        speakNow(spokenText, activeStyle)
                    } else {
                        pendingSpokenText = spokenText
                        initTts()
                    }
                }, delayMs)
            }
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
            .setContentText("Lowbat: $low% • Penuh: $full% • Min Arus: ${prefs.slowChargerThresholdMa} mA")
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
                "Notifikasi Charger & Telemetri v3",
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
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_TEST_NORMAL = "com.diy.chargernotif.ACTION_TEST_NORMAL"
        const val ACTION_TEST_ANIME = "com.diy.chargernotif.ACTION_TEST_ANIME"
        private const val SERVICE_NOTIF_ID = 101
        private const val SERVICE_CHANNEL_ID = "charger_notif_service"
        private const val ALERT_CHANNEL_ID = "charger_notif_alert_v3"
    }
}
