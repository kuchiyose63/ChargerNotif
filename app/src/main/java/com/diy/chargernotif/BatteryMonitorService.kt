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
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.roundToInt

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
    private var savedAlarmVolume: Int? = null
    private var lastNotifUpdateMs: Long = 0L

    private var isVoiceLoopActive = false
    private var maxRepeatsForActiveLoop = DEFAULT_MAX_REPEAT_COUNT
    private var autoDismissWhenDone = false
    private var repeatCount = 0
    private var activeLoopEvent: AlertEvent? = null
    private var activeLoopFullText: String = ""
    private var activeLoopTelemetryText: String = ""

    private val stabilizationRunnable = Runnable {
        handleChargerStabilized()
        updatePersistentNotification(force = true)
    }

    private val unplugDebounceRunnable = Runnable {
        handleConfirmedUnplug()
    }

    private val repeatVoiceRunnable = Runnable {
        if (isVoiceLoopActive && repeatCount < maxRepeatsForActiveLoop) {
            repeatCount++
            val event = activeLoopEvent ?: return@Runnable
            vibrateOnce()
            playSingleVoiceCycle(event, activeLoopFullText, activeLoopTelemetryText)
        } else {
            finishVoiceLoopAccordingToPolicy()
        }
    }

    private val autoDismissRunnable = Runnable {
        stopVoiceLoop()
        cancelAlertNotification()
        sendClosePopupBroadcast()
    }

    private enum class AlertEvent {
        PLUG_NORMAL,
        UNPLUGGED,
        SLOW_CHARGER,
        LOW_BATTERY,
        FULL_BATTERY
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_STOP_VOICE -> {
                    stopVoiceLoop()
                    cancelAlertNotification()
                }

                Intent.ACTION_POWER_CONNECTED -> {
                    mainHandler.removeCallbacks(unplugDebounceRunnable)
                    lowBatAlerted = false
                    updatePersistentNotification(force = true)

                    mainHandler.removeCallbacks(stabilizationRunnable)
                    mainHandler.postDelayed(stabilizationRunnable, STABILIZATION_DELAY_MS)
                }

                Intent.ACTION_POWER_DISCONNECTED -> {
                    mainHandler.removeCallbacks(stabilizationRunnable)
                    mainHandler.removeCallbacks(unplugDebounceRunnable)
                    mainHandler.postDelayed(unplugDebounceRunnable, UNPLUG_DEBOUNCE_MS)
                }

                Intent.ACTION_BATTERY_CHANGED -> {
                    updatePersistentNotification(force = false)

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
                        val telemetry = BatteryTelemetryHelper.readTelemetry(this@BatteryMonitorService, prefs)
                        val spoken = prefs.formatSpokenTemplate(
                            template = prefs.customTextLow,
                            pct = batteryPct,
                            ma = telemetry.absCurrentMa,
                            duration = telemetry.durationText,
                            finishClockSpoken = telemetry.finishTimeSpoken
                        )
                        val repeats = prefs.repeatLow
                        triggerAlert(
                            event = AlertEvent.LOW_BATTERY,
                            popupShortTitle = "Lowbat $batteryPct%!!",
                            notifTitle = "Baterai Lemah ($batteryPct%)",
                            notifMessage = "Batas lowbat $lowThreshold% tercapai. Segera hubungkan charger.",
                            spokenText = spoken,
                            telemetryOnlySpoken = "Baterai tinggal $batteryPct persen.",
                            openPopup = prefs.showPopupAlert,
                            maxRepeats = repeats,
                            autoDismissAfterDone = repeats <= 3
                        )
                    }

                    if (isCharging && batteryPct >= fullThreshold && !fullBatAlerted) {
                        fullBatAlerted = true
                        val telemetry = BatteryTelemetryHelper.readTelemetry(this@BatteryMonitorService, prefs)
                        val spoken = prefs.formatSpokenTemplate(
                            template = prefs.customTextFull,
                            pct = batteryPct,
                            ma = telemetry.absCurrentMa,
                            duration = telemetry.durationText,
                            finishClockSpoken = telemetry.finishTimeSpoken
                        )
                        val repeats = prefs.repeatFull
                        triggerAlert(
                            event = AlertEvent.FULL_BATTERY,
                            popupShortTitle = "Penuh $batteryPct%!",
                            notifTitle = "Baterai Penuh ($batteryPct%)",
                            notifMessage = "Target pengisian $fullThreshold% sudah tercapai. Silakan cabut charger.",
                            spokenText = spoken,
                            telemetryOnlySpoken = "Baterai sudah mencapai $batteryPct persen.",
                            openPopup = prefs.showPopupAlert,
                            maxRepeats = repeats,
                            autoDismissAfterDone = repeats <= 3
                        )
                    }
                }
            }
        }
    }

    private fun handleConfirmedUnplug() {
        val telemetry = BatteryTelemetryHelper.readTelemetry(this, prefs)
        if (telemetry.isCharging) return

        SystemChargeListenerService.clearCache()
        fullBatAlerted = false
        updatePersistentNotification(force = true)

        val pct = telemetry.percentage
        if (pct >= prefs.fullBatteryThreshold) {
            stopVoiceLoop()
            cancelAlertNotification()
            sendClosePopupBroadcast()
            return
        }

        if (prefs.notifyPlugUnplug) {
            val spoken = prefs.formatSpokenTemplate(
                template = prefs.customTextUnplug,
                pct = pct,
                ma = telemetry.absCurrentMa,
                duration = telemetry.durationText,
                finishClockSpoken = telemetry.finishTimeSpoken
            )
            val repeats = prefs.repeatUnplug
            triggerAlert(
                event = AlertEvent.UNPLUGGED,
                popupShortTitle = "Charger Dicabut!",
                notifTitle = "Charger Dilepas ($pct%)",
                notifMessage = spoken,
                spokenText = spoken,
                telemetryOnlySpoken = "Sisa baterai $pct persen.",
                openPopup = prefs.showPopupAlert,
                maxRepeats = repeats,
                autoDismissAfterDone = repeats <= 3
            )
        }
    }

    private fun handleChargerStabilized() {
        val telemetry = BatteryTelemetryHelper.readTelemetry(this, prefs)
        if (!telemetry.isCharging) return

        val pct = telemetry.percentage
        val ma = telemetry.absCurrentMa
        val wattFormatted = String.format(Locale.US, "%.1f", telemetry.powerWatt)
        val duration = telemetry.durationText
        val finishFormatted = telemetry.finishTimeFormatted
        val finishSpoken = telemetry.finishTimeSpoken
        val lowThreshold = prefs.lowBatteryThreshold
        val fullThreshold = prefs.fullBatteryThreshold

        if (pct >= fullThreshold) {
            fullBatAlerted = true
            val spoken = prefs.formatSpokenTemplate(
                template = prefs.customTextFull,
                pct = pct,
                ma = ma,
                duration = duration,
                finishClockSpoken = finishSpoken
            )
            val repeats = prefs.repeatFull
            triggerAlert(
                event = AlertEvent.FULL_BATTERY,
                popupShortTitle = "Penuh $pct%!",
                notifTitle = "Baterai Sudah $pct%",
                notifMessage = "Baterai sudah berada di atas batas penuh ($fullThreshold%).",
                spokenText = spoken,
                telemetryOnlySpoken = "Baterai sudah $pct persen.",
                openPopup = prefs.showPopupAlert,
                maxRepeats = repeats,
                autoDismissAfterDone = repeats <= 3
            )
            return
        }

        val isLowCondition = pct <= lowThreshold
        if (!prefs.notifyPlugUnplug && !isLowCondition) return

        val maText = if (ma > 0) "Arus masuk $ma miliampere." else ""
        val estimateText = "Estimasi penuh $fullThreshold persen dalam $duration, selesai $finishSpoken."
        val telemetryOnly = "$maText $estimateText".trim()

        val selectedTemplate = if (telemetry.isSlowCharger) {
            prefs.customTextSlow
        } else {
            prefs.customTextPlug
        }

        val spokenText = prefs.formatSpokenTemplate(
            template = selectedTemplate,
            pct = pct,
            ma = ma,
            duration = duration,
            finishClockSpoken = finishSpoken
        )

        val eventType = if (telemetry.isSlowCharger) AlertEvent.SLOW_CHARGER else AlertEvent.PLUG_NORMAL
        val popupTitle = if (telemetry.isSlowCharger) "Cas Lemot!" else "Mengisi $pct%"

        val repeats = if (telemetry.isSlowCharger) prefs.repeatSlow else prefs.repeatPlug
        val autoDismiss = repeats <= 3

        val titleText = if (telemetry.isSlowCharger) {
            "Cas Lambat ($ma mA • $wattFormatted W) • $pct%"
        } else {
            "${telemetry.speedLabel} ($pct%) • $ma mA"
        }

        val messageText = buildString {
            append("${telemetry.chargerTypeDetail}\n")
            append("Estimasi penuh ($fullThreshold%) dalam $duration (selesai jam $finishFormatted).")
        }

        triggerAlert(
            event = eventType,
            popupShortTitle = popupTitle,
            notifTitle = titleText,
            notifMessage = messageText,
            spokenText = spokenText,
            telemetryOnlySpoken = telemetryOnly,
            openPopup = prefs.showPopupAlert,
            maxRepeats = repeats,
            autoDismissAfterDone = autoDismiss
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
            addAction(ACTION_STOP_VOICE)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            this,
            batteryReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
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
            ACTION_STOP_VOICE -> {
                stopVoiceLoop()
                cancelAlertNotification()
                return START_STICKY
            }

            ACTION_TEST_VOICE -> {
                val telemetry = BatteryTelemetryHelper.readTelemetry(this, prefs)
                val maSample = if (telemetry.absCurrentMa > 0) telemetry.absCurrentMa else 650
                val testSlot = intent.getStringExtra(EXTRA_TEST_SLOT) ?: "low"

                val (eventEnum, rawTemplate, shortPopupTitle) = when (testSlot) {
                    "plug" -> Triple(AlertEvent.PLUG_NORMAL, prefs.customTextPlug, "Mengisi ${telemetry.percentage}%")
                    "unplug" -> Triple(AlertEvent.UNPLUGGED, prefs.customTextUnplug, "Charger Dicabut!")
                    "full" -> Triple(AlertEvent.FULL_BATTERY, prefs.customTextFull, "Penuh ${telemetry.percentage}%!")
                    "slow" -> Triple(AlertEvent.SLOW_CHARGER, prefs.customTextSlow, "Cas Lemot!")
                    else -> Triple(AlertEvent.LOW_BATTERY, prefs.customTextLow, "Lowbat ${telemetry.percentage}%!!")
                }

                val spoken = prefs.formatSpokenTemplate(
                    template = rawTemplate,
                    pct = telemetry.percentage,
                    ma = maSample,
                    duration = telemetry.durationText,
                    finishClockSpoken = telemetry.finishTimeSpoken
                )
                val telemetryOnly = if (eventEnum == AlertEvent.UNPLUGGED) {
                    "Sisa baterai ${telemetry.percentage} persen."
                } else {
                    "Arus masuk $maSample miliampere. Estimasi selesai ${telemetry.finishTimeSpoken}."
                }

                val repeats = when (eventEnum) {
                    AlertEvent.PLUG_NORMAL -> prefs.repeatPlug
                    AlertEvent.UNPLUGGED -> prefs.repeatUnplug
                    AlertEvent.SLOW_CHARGER -> prefs.repeatSlow
                    AlertEvent.FULL_BATTERY -> prefs.repeatFull
                    AlertEvent.LOW_BATTERY -> prefs.repeatLow
                }

                triggerAlert(
                    event = eventEnum,
                    popupShortTitle = shortPopupTitle,
                    notifTitle = shortPopupTitle,
                    notifMessage = spoken,
                    spokenText = spoken,
                    telemetryOnlySpoken = telemetryOnly,
                    openPopup = prefs.showPopupAlert,
                    maxRepeats = repeats,
                    autoDismissAfterDone = repeats <= 3,
                    bypassQuietHours = true
                )
                return START_STICKY
            }
        }

        lowBatAlerted = false
        fullBatAlerted = false
        updatePersistentNotification(force = true)
        return START_STICKY
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            applyLocalTtsLocale()
            localTts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            localTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    onSingleCycleFinished()
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    onSingleCycleFinished()
                }
            })
            localTtsReady = true
            pendingLocalText?.let { text ->
                pendingLocalText = null
                speakWithLocalTts(text)
            }
        }
    }

    private fun applyLocalTtsLocale() {
        val code = prefs.ttsLanguageCode.ifBlank { "id" }
        val locale = when (code) {
            "ja" -> Locale.JAPAN
            "en" -> Locale.US
            "ko" -> Locale.KOREA
            "jv" -> Locale("jv", "ID")
            "su" -> Locale("su", "ID")
            else -> Locale("id", "ID")
        }
        val langResult = localTts?.setLanguage(locale)
        if (langResult != TextToSpeech.LANG_MISSING_DATA &&
            langResult != TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            val bestVoice = localTts?.voices
                ?.filter { it.locale.language.equals(locale.language, ignoreCase = true) && !it.isNetworkConnectionRequired }
                ?.maxByOrNull { it.quality }
            if (bestVoice != null) {
                localTts?.voice = bestVoice
            }
        }
    }

    private fun speakWithLocalTts(text: String) {
        applyLocalTtsLocale()
        localTts?.setPitch(prefs.voicePitch)
        localTts?.setSpeechRate(prefs.voiceSpeed)

        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        localTts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "local_${System.currentTimeMillis()}")
    }

    private fun isDeviceSilentOrDnd(): Boolean {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val isSilentOrVibrate = audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL

        val notifManager = getSystemService(NotificationManager::class.java)
        val isDndActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            notifManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        } else {
            false
        }
        return isSilentOrVibrate || isDndActive
    }

    private fun applyOverrideAlarmVolume() {
        if (!prefs.overrideSilentDnd) return
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val current = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val ratio = prefs.overrideVolumePercent.coerceIn(10, 100) / 100f
            val target = (max * ratio).roundToInt().coerceIn(1, max)
            if (savedAlarmVolume == null) {
                savedAlarmVolume = current
            }
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
        } catch (_: Exception) {
        }
    }

    private fun restoreAlarmVolumeIfNeeded() {
        val prev = savedAlarmVolume ?: return
        savedAlarmVolume = null
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, prev, 0)
        } catch (_: Exception) {
        }
    }

    private fun startVoiceLoop(
        event: AlertEvent,
        fullSpokenText: String,
        telemetryOnlySpoken: String,
        maxRepeats: Int,
        autoDismissAfterDone: Boolean
    ) {
        if (prefs.voiceMode == PrefsManager.VOICE_MODE_OFF) {
            if (autoDismissAfterDone) {
                mainHandler.removeCallbacks(autoDismissRunnable)
                mainHandler.postDelayed(autoDismissRunnable, 4500L)
            }
            return
        }
        if (!prefs.overrideSilentDnd && isDeviceSilentOrDnd()) {
            if (autoDismissAfterDone) {
                mainHandler.removeCallbacks(autoDismissRunnable)
                mainHandler.postDelayed(autoDismissRunnable, 4500L)
            }
            return
        }

        mainHandler.removeCallbacks(repeatVoiceRunnable)
        mainHandler.removeCallbacks(autoDismissRunnable)
        isVoiceLoopActive = true
        maxRepeatsForActiveLoop = maxRepeats.coerceAtLeast(1)
        this.autoDismissWhenDone = autoDismissAfterDone
        repeatCount = 1
        activeLoopEvent = event
        activeLoopFullText = fullSpokenText
        activeLoopTelemetryText = telemetryOnlySpoken

        applyOverrideAlarmVolume()
        playSingleVoiceCycle(event, fullSpokenText, telemetryOnlySpoken)
    }

    fun stopVoiceLoop() {
        isVoiceLoopActive = false
        autoDismissWhenDone = false
        repeatCount = 0
        activeLoopEvent = null
        mainHandler.removeCallbacks(repeatVoiceRunnable)
        mainHandler.removeCallbacks(autoDismissRunnable)
        onlineAudioPlayer.releasePlayer()
        try {
            localTts?.stop()
        } catch (_: Exception) {
        }
        restoreAlarmVolumeIfNeeded()
    }

    private fun finishVoiceLoopAccordingToPolicy() {
        val shouldDismiss = autoDismissWhenDone
        stopVoiceLoop()
        if (shouldDismiss) {
            mainHandler.removeCallbacks(autoDismissRunnable)
            mainHandler.postDelayed(autoDismissRunnable, 1200L)
        }
    }

    private fun cancelAlertNotification() {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.cancel(ALERT_NOTIF_ID)
        } catch (_: Exception) {
        }
    }

    private fun sendClosePopupBroadcast() {
        try {
            val closeIntent = Intent(AlertPopupActivity.ACTION_CLOSE_POPUP).apply {
                setPackage(packageName)
            }
            sendBroadcast(closeIntent)
        } catch (_: Exception) {
        }
    }

    private fun onSingleCycleFinished() {
        if (isVoiceLoopActive && repeatCount < maxRepeatsForActiveLoop) {
            mainHandler.removeCallbacks(repeatVoiceRunnable)
            mainHandler.postDelayed(repeatVoiceRunnable, REPEAT_GAP_MS)
        } else {
            finishVoiceLoopAccordingToPolicy()
        }
    }

    private fun playSingleVoiceCycle(
        event: AlertEvent,
        fullSpokenText: String,
        telemetryOnlySpoken: String
    ) {
        if (!isVoiceLoopActive) return

        when (prefs.voiceMode) {
            PrefsManager.VOICE_MODE_OFF -> stopVoiceLoop()

            PrefsManager.VOICE_MODE_CUSTOM_MP3 -> {
                val selectedUri = when (event) {
                    AlertEvent.SLOW_CHARGER -> prefs.mp3UriSlow.ifBlank { prefs.mp3UriPlug }
                    AlertEvent.PLUG_NORMAL -> prefs.mp3UriPlug
                    AlertEvent.UNPLUGGED -> prefs.mp3UriUnplug
                    AlertEvent.LOW_BATTERY -> prefs.mp3UriLow
                    AlertEvent.FULL_BATTERY -> prefs.mp3UriFull
                }

                onlineAudioPlayer.playCustomUri(
                    uriString = selectedUri,
                    speed = prefs.voiceSpeed,
                    pitch = prefs.voicePitch,
                    onComplete = {
                        if (!isVoiceLoopActive) return@playCustomUri
                        if (prefs.speakTelemetryAfterMp3 && telemetryOnlySpoken.isNotBlank()) {
                            speakOnlineWithLocalFallback(telemetryOnlySpoken)
                        } else {
                            onSingleCycleFinished()
                        }
                    },
                    onError = {
                        if (!isVoiceLoopActive) return@playCustomUri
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
        if (!isVoiceLoopActive) return
        onlineAudioPlayer.speakOnlineAi(
            text = text,
            prefs = prefs,
            onComplete = {
                onSingleCycleFinished()
            },
            onFallbackLocal = { translatedOrOriginalText ->
                if (!isVoiceLoopActive) return@speakOnlineAi
                if (localTtsReady) {
                    speakWithLocalTts(translatedOrOriginalText)
                } else {
                    pendingLocalText = translatedOrOriginalText
                    initLocalTts()
                }
            }
        )
    }

    private fun playOptionalBeep() {
        if (!prefs.useBeep) return
        if (!prefs.overrideSilentDnd && isDeviceSilentOrDnd()) return
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, 95)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 250)
            mainHandler.postDelayed({ toneGen.release() }, 350)
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeScreenBriefly() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) {
                val wl = pm.newWakeLock(
                    PowerManager.FULL_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "ChargerNotif:AlertWakeLock"
                )
                wl.acquire(3500L)
            }
        } catch (_: Exception) {
        }
    }

    private fun triggerAlert(
        event: AlertEvent,
        popupShortTitle: String,
        notifTitle: String,
        notifMessage: String,
        spokenText: String,
        telemetryOnlySpoken: String,
        openPopup: Boolean,
        maxRepeats: Int = DEFAULT_MAX_REPEAT_COUNT,
        autoDismissAfterDone: Boolean = false,
        bypassQuietHours: Boolean = false
    ) {
        val quiet = !bypassQuietHours && prefs.isQuietHoursNow()

        if (!quiet) {
            wakeScreenBriefly()
            vibrateOnce()
            playOptionalBeep()
            val delayMs = if (prefs.useBeep) 360L else 0L
            mainHandler.postDelayed({
                startVoiceLoop(event, spokenText, telemetryOnlySpoken, maxRepeats, autoDismissAfterDone)
            }, delayMs)
        } else if (autoDismissAfterDone) {
            mainHandler.removeCallbacks(autoDismissRunnable)
            mainHandler.postDelayed(autoDismissRunnable, 4500L)
        }

        val popupEventCode = when (event) {
            AlertEvent.UNPLUGGED -> AlertPopupActivity.EVENT_UNPLUGGED
            AlertEvent.SLOW_CHARGER -> AlertPopupActivity.EVENT_SLOW_CHARGER
            AlertEvent.FULL_BATTERY -> AlertPopupActivity.EVENT_FULL_BATTERY
            AlertEvent.PLUG_NORMAL -> AlertPopupActivity.EVENT_CHARGING
            AlertEvent.LOW_BATTERY -> AlertPopupActivity.EVENT_LOW_BATTERY
        }

        val fallbackAutoCloseMs = if (autoDismissAfterDone) {
            (maxRepeats.coerceAtLeast(1) * 18000L)
        } else {
            0L
        }

        val popupIntent = Intent(this, AlertPopupActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(AlertPopupActivity.EXTRA_EVENT_TYPE, popupEventCode)
            putExtra(AlertPopupActivity.EXTRA_TITLE, popupShortTitle)
            putExtra(AlertPopupActivity.EXTRA_AUTO_CLOSE_MS, fallbackAutoCloseMs)
        }

        val fullScreenPending = PendingIntent.getActivity(
            this,
            9901,
            popupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopBroadcast = Intent(ACTION_STOP_VOICE).apply {
            setPackage(packageName)
        }
        val stopPending = PendingIntent.getBroadcast(
            this,
            9911,
            stopBroadcast,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notifBuilder = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_battery_bolt)
            .setContentTitle(notifTitle)
            .setContentText(notifMessage)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notifMessage))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(fullScreenPending)
            .setAutoCancel(true)
            .setDeleteIntent(stopPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Tutup", stopPending)

        if (openPopup) {
            notifBuilder.setFullScreenIntent(fullScreenPending, true)
            try {
                startActivity(popupIntent)
            } catch (_: Exception) {
            }
        }

        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(ALERT_NOTIF_ID, notifBuilder.build())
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

    private fun updatePersistentNotification(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotifUpdateMs < 5000L) return
        lastNotifUpdateMs = now
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(SERVICE_NOTIF_ID, buildPersistentNotification())
        } catch (_: Exception) {
        }
    }

    private fun buildPersistentNotification(): Notification {
        val telemetry = BatteryTelemetryHelper.readTelemetry(this, prefs)
        val pct = telemetry.percentage

        val titleText = if (telemetry.isCharging) {
            "${telemetry.speedLabel} • $pct%"
        } else {
            "Baterai • $pct%"
        }

        val bodyText = if (telemetry.isCharging) {
            "Penuh dlm ${telemetry.durationText} (${telemetry.finishTimeFormatted})"
        } else {
            "Est. sisa ${telemetry.durationText}"
        }

        val openAppIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            9900,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_battery_bolt)
            .setContentTitle(titleText)
            .setContentText(bodyText)
            .setContentIntent(openPending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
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
                "Notifikasi Charger & Telemetri v8",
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
        mainHandler.removeCallbacks(stabilizationRunnable)
        mainHandler.removeCallbacks(unplugDebounceRunnable)
        stopVoiceLoop()
        cancelAlertNotification()
        sendClosePopupBroadcast()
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
        const val ACTION_STOP_VOICE = "com.diy.chargernotif.ACTION_STOP_VOICE"
        const val EXTRA_TEST_SLOT = "extra_test_slot"

        private const val STABILIZATION_DELAY_MS = 2800L
        private const val UNPLUG_DEBOUNCE_MS = 1500L
        private const val REPEAT_GAP_MS = 2000L
        private const val DEFAULT_MAX_REPEAT_COUNT = 15

        private const val SERVICE_NOTIF_ID = 101
        private const val ALERT_NOTIF_ID = 202
        private const val SERVICE_CHANNEL_ID = "charger_notif_service"
        private const val ALERT_CHANNEL_ID = "charger_notif_alert_v8"
    }
}
