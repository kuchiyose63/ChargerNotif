package com.diy.chargernotif

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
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

    private var lowBatAlerted = false
    private var fullBatAlerted = false
    private var isReceiverRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    lowBatAlerted = false
                    if (prefs.notifyPlugUnplug) {
                        triggerAlert(
                            title = "Charger Terhubung",
                            message = "Pengisian daya dimulai.",
                            spokenText = "Charger terhubung."
                        )
                    }
                }

                Intent.ACTION_POWER_DISCONNECTED -> {
                    fullBatAlerted = false
                    if (prefs.notifyPlugUnplug) {
                        triggerAlert(
                            title = "Charger Terputus",
                            message = "Kabel charger dilepas.",
                            spokenText = "Charger dilepas."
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
                            title = "Baterai Lemah ($batteryPct%)",
                            message = "Batas lowbat $lowThreshold% tercapai. Segera hubungkan charger.",
                            spokenText = "Baterai tinggal $batteryPct persen, segera colok charger."
                        )
                    }

                    if (isCharging && batteryPct >= fullThreshold && !fullBatAlerted) {
                        fullBatAlerted = true
                        triggerAlert(
                            title = "Baterai Mencapai $batteryPct%",
                            message = "Batas pengisian $fullThreshold% tercapai. Pertimbangkan mencabut charger.",
                            spokenText = "Baterai sudah $batteryPct persen, cabut charger."
                        )
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        tts = TextToSpeech(this, this)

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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        prefs = PrefsManager(this)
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
                tts?.language = Locale.getDefault()
            }
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            ttsReady = true
            pendingSpokenText?.let { text ->
                pendingSpokenText = null
                speakNow(text)
            }
        }
    }

    private fun speakNow(text: String) {
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "alert_${System.currentTimeMillis()}")
    }

    private fun triggerAlert(title: String, message: String, spokenText: String) {
        val quiet = prefs.isQuietHoursNow()

        if (!quiet) {
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val ringtone = RingtoneManager.getRingtone(applicationContext, uri)
                if (ringtone != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ringtone.audioAttributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    }
                    ringtone.play()
                }
            } catch (_: Exception) {
            }

            if (prefs.useTts) {
                if (ttsReady) {
                    speakNow(spokenText)
                } else {
                    pendingSpokenText = spokenText
                }
            }

            vibrateOnce()
        }

        val notif = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_battery_bolt)
            .setContentTitle(title)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        val manager = getSystemService(NotificationManager::class.java)
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notif)
    }

    private fun vibrateOnce() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.vibrate(
                VibrationEffect.createOneShot(450, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        } else {
            @Suppress("DEPRECATION")
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(
                    VibrationEffect.createOneShot(450, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(450)
            }
        }
    }

    private fun buildPersistentNotification(): Notification {
        val low = prefs.lowBatteryThreshold
        val full = prefs.fullBatteryThreshold
        return NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_battery_bolt)
            .setContentTitle("Charger Notif Aktif")
            .setContentText("Lowbat: $low% • Penuh: $full%")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val serviceChannel = NotificationChannel(
                SERVICE_CHANNEL_ID,
                "Status Pemantauan Baterai",
                NotificationManager.IMPORTANCE_LOW
            )
            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "Notifikasi Charger & Baterai",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(soundUri, audioAttrs)
                enableVibration(true)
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
        private const val SERVICE_NOTIF_ID = 101
        private const val SERVICE_CHANNEL_ID = "charger_notif_service"
        private const val ALERT_CHANNEL_ID = "charger_notif_alert"
    }
}
