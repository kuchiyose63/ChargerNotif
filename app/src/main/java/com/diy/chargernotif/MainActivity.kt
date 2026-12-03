package com.diy.chargernotif

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var voiceRecorder: VoiceRecorderHelper
    private val uiHandler = Handler(Looper.getMainLooper())

    // Komponen Dashboard Monitor
    private lateinit var chargingGaugeView: ChargingGaugeView
    private lateinit var liveMascotView: AndroidMascotView
    private lateinit var tvLiveMascotStatus: TextView
    private lateinit var liveChartView: LiveCurrentChartView
    private lateinit var tvTopPlugBadge: TextView
    private lateinit var tvMinMa: TextView
    private lateinit var tvMaxMa: TextView
    private lateinit var tvWattLive: TextView
    private lateinit var tvEstimateHeader: TextView
    private lateinit var tvEstimateDuration: TextView
    private lateinit var tvEstimateFinishClock: TextView
    private lateinit var tvDetailChargerType: TextView
    private lateinit var tvDetailHealth: TextView
    private lateinit var tvDetailTempVolt: TextView
    private lateinit var tvDetailSourceTech: TextView

    // Komponen Aplikasi Konsumsi Baterai
    private lateinit var btnGrantUsagePerm: Button
    private lateinit var containerBatteryApps: LinearLayout

    // Komponen MP3, Rekam & Hapus
    private lateinit var btnPickMp3Plug: Button
    private lateinit var btnPickMp3Unplug: Button
    private lateinit var btnPickMp3Slow: Button
    private lateinit var btnPickMp3Low: Button
    private lateinit var btnPickMp3Full: Button

    private lateinit var btnRecPlug: Button
    private lateinit var btnRecUnplug: Button
    private lateinit var btnRecSlow: Button
    private lateinit var btnRecLow: Button
    private lateinit var btnRecFull: Button

    private var sessionMinMa: Int = Int.MAX_VALUE
    private var sessionMaxMa: Int = 0
    private var lastChargingState: Boolean? = null

    private enum class AudioSlot { PLUG, UNPLUG, SLOW, LOW, FULL }
    private var pendingPickSlot: AudioSlot = AudioSlot.PLUG
    private var activeRecordingSlot: AudioSlot? = null
    private var pendingRecordSlotAfterPerm: AudioSlot? = null

    private val audioPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            val uriStr = uri.toString()
            when (pendingPickSlot) {
                AudioSlot.PLUG -> prefs.mp3UriPlug = uriStr
                AudioSlot.UNPLUG -> prefs.mp3UriUnplug = uriStr
                AudioSlot.SLOW -> prefs.mp3UriSlow = uriStr
                AudioSlot.LOW -> prefs.mp3UriLow = uriStr
                AudioSlot.FULL -> prefs.mp3UriFull = uriStr
            }
            updateMp3ButtonLabels()
            Toast.makeText(this, "File audio dipilih", Toast.LENGTH_SHORT).show()
        }
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val slot = pendingRecordSlotAfterPerm
        pendingRecordSlotAfterPerm = null
        if (granted && slot != null) {
            toggleRecordingForSlot(slot)
        } else if (!granted) {
            Toast.makeText(this, "Izin mikrofon diperlukan untuk merekam suara", Toast.LENGTH_SHORT).show()
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* izin diperbarui */ }

    private val telemetryRunnable = object : Runnable {
        override fun run() {
            refreshLiveMonitor()
            uiHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PrefsManager(this)
        voiceRecorder = VoiceRecorderHelper(this)
        requestNotificationPermissionIfNeeded()

        val tvVersion = findViewById<TextView>(R.id.tvVersion)
        tvTopPlugBadge = findViewById(R.id.tvTopPlugBadge)

        val btnTabMonitor = findViewById<Button>(R.id.btnTabMonitor)
        val btnTabSettings = findViewById<Button>(R.id.btnTabSettings)
        val scrollMonitorTab = findViewById<ScrollView>(R.id.scrollMonitorTab)
        val scrollSettingsTab = findViewById<ScrollView>(R.id.scrollSettingsTab)

        // Monitor Views
        chargingGaugeView = findViewById(R.id.chargingGaugeView)
        liveMascotView = findViewById(R.id.liveMascotView)
        tvLiveMascotStatus = findViewById(R.id.tvLiveMascotStatus)
        liveChartView = findViewById(R.id.liveChartView)
        tvMinMa = findViewById(R.id.tvMinMa)
        tvMaxMa = findViewById(R.id.tvMaxMa)
        tvWattLive = findViewById(R.id.tvWattLive)
        tvEstimateHeader = findViewById(R.id.tvEstimateHeader)
        tvEstimateDuration = findViewById(R.id.tvEstimateDuration)
        tvEstimateFinishClock = findViewById(R.id.tvEstimateFinishClock)
        tvDetailChargerType = findViewById(R.id.tvDetailChargerType)
        tvDetailHealth = findViewById(R.id.tvDetailHealth)
        tvDetailTempVolt = findViewById(R.id.tvDetailTempVolt)
        tvDetailSourceTech = findViewById(R.id.tvDetailSourceTech)
        val tvResetChart = findViewById<TextView>(R.id.tvResetChart)

        btnGrantUsagePerm = findViewById(R.id.btnGrantUsagePerm)
        containerBatteryApps = findViewById(R.id.containerBatteryApps)
        val tvRefreshApps = findViewById<TextView>(R.id.tvRefreshApps)

        // Settings Views
        val switchService = findViewById<MaterialSwitch>(R.id.switchService)
        val switchPlugUnplug = findViewById<MaterialSwitch>(R.id.switchPlugUnplug)
        val switchOverrideSilentDnd = findViewById<MaterialSwitch>(R.id.switchOverrideSilentDnd)
        val layoutOverrideVolume = findViewById<LinearLayout>(R.id.layoutOverrideVolume)
        val tvOverrideVolumeLabel = findViewById<TextView>(R.id.tvOverrideVolumeLabel)
        val sliderOverrideVolume = findViewById<Slider>(R.id.sliderOverrideVolume)
        val switchPopupAlert = findViewById<MaterialSwitch>(R.id.switchPopupAlert)
        val switchBeep = findViewById<MaterialSwitch>(R.id.switchBeep)

        val etLowThreshold = findViewById<EditText>(R.id.etLowThreshold)
        val etFullThreshold = findViewById<EditText>(R.id.etFullThreshold)
        val etCapacityMah = findViewById<EditText>(R.id.etCapacityMah)

        val rgVoiceMode = findViewById<RadioGroup>(R.id.rgVoiceMode)
        val rbModeOnlineAi = findViewById<RadioButton>(R.id.rbModeOnlineAi)
        val rbModeLocalTts = findViewById<RadioButton>(R.id.rbModeLocalTts)
        val rbModeCustomMp3 = findViewById<RadioButton>(R.id.rbModeCustomMp3)
        val rbModeOff = findViewById<RadioButton>(R.id.rbModeOff)

        val rgTtsLanguage = findViewById<RadioGroup>(R.id.rgTtsLanguage)
        val rbLangId = findViewById<RadioButton>(R.id.rbLangId)
        val rbLangJa = findViewById<RadioButton>(R.id.rbLangJa)
        val rbLangEn = findViewById<RadioButton>(R.id.rbLangEn)
        val rbLangKo = findViewById<RadioButton>(R.id.rbLangKo)
        val rbLangJv = findViewById<RadioButton>(R.id.rbLangJv)
        val rbLangSu = findViewById<RadioButton>(R.id.rbLangSu)
        val switchAutoTranslate = findViewById<MaterialSwitch>(R.id.switchAutoTranslate)

        val etVoiceSpeed = findViewById<EditText>(R.id.etVoiceSpeed)
        val etVoicePitch = findViewById<EditText>(R.id.etVoicePitch)

        val layoutOnlineAiOptions = findViewById<LinearLayout>(R.id.layoutOnlineAiOptions)
        val layoutLocalTtsOptions = findViewById<LinearLayout>(R.id.layoutLocalTtsOptions)
        val layoutCustomMp3Options = findViewById<LinearLayout>(R.id.layoutCustomMp3Options)

        val rgAiProvider = findViewById<RadioGroup>(R.id.rgAiProvider)
        val rbAiGoogleId = findViewById<RadioButton>(R.id.rbAiGoogleId)
        val rbAiElevenLabs = findViewById<RadioButton>(R.id.rbAiElevenLabs)
        val etElevenApiKey = findViewById<EditText>(R.id.etElevenApiKey)
        val etElevenVoiceId = findViewById<EditText>(R.id.etElevenVoiceId)
        val btnClearTtsCache = findViewById<Button>(R.id.btnClearTtsCache)

        val btnInstallTtsData = findViewById<Button>(R.id.btnInstallTtsData)

        btnPickMp3Plug = findViewById(R.id.btnPickMp3Plug)
        btnPickMp3Unplug = findViewById(R.id.btnPickMp3Unplug)
        btnPickMp3Slow = findViewById(R.id.btnPickMp3Slow)
        btnPickMp3Low = findViewById(R.id.btnPickMp3Low)
        btnPickMp3Full = findViewById(R.id.btnPickMp3Full)

        btnRecPlug = findViewById(R.id.btnRecPlug)
        btnRecUnplug = findViewById(R.id.btnRecUnplug)
        btnRecSlow = findViewById(R.id.btnRecSlow)
        btnRecLow = findViewById(R.id.btnRecLow)
        btnRecFull = findViewById(R.id.btnRecFull)

        val btnDelPlug = findViewById<Button>(R.id.btnDelPlug)
        val btnDelUnplug = findViewById<Button>(R.id.btnDelUnplug)
        val btnDelSlow = findViewById<Button>(R.id.btnDelSlow)
        val btnDelLow = findViewById<Button>(R.id.btnDelLow)
        val btnDelFull = findViewById<Button>(R.id.btnDelFull)

        val switchSpeakAfterMp3 = findViewById<MaterialSwitch>(R.id.switchSpeakAfterMp3)

        val etRepeatPlug = findViewById<EditText>(R.id.etRepeatPlug)
        val etRepeatUnplug = findViewById<EditText>(R.id.etRepeatUnplug)
        val etRepeatSlow = findViewById<EditText>(R.id.etRepeatSlow)
        val etRepeatLow = findViewById<EditText>(R.id.etRepeatLow)
        val etRepeatFull = findViewById<EditText>(R.id.etRepeatFull)

        val etTextPlug = findViewById<EditText>(R.id.etTextPlug)
        val etTextUnplug = findViewById<EditText>(R.id.etTextUnplug)
        val etTextSlow = findViewById<EditText>(R.id.etTextSlow)
        val etTextLow = findViewById<EditText>(R.id.etTextLow)
        val etTextFull = findViewById<EditText>(R.id.etTextFull)

        val tvQuietLabel = findViewById<TextView>(R.id.tvQuietLabel)
        val etQuietStart = findViewById<EditText>(R.id.etQuietStart)
        val etQuietEnd = findViewById<EditText>(R.id.etQuietEnd)

        val btnSave = findViewById<Button>(R.id.btnSave)
        val btnTestPlug = findViewById<Button>(R.id.btnTestPlug)
        val btnTestUnplug = findViewById<Button>(R.id.btnTestUnplug)
        val btnTestSlow = findViewById<Button>(R.id.btnTestSlow)
        val btnTestLow = findViewById<Button>(R.id.btnTestLow)
        val btnTestFull = findViewById<Button>(R.id.btnTestFull)
        val btnOverlayPerm = findViewById<Button>(R.id.btnOverlayPerm)
        val btnBatteryOpt = findViewById<Button>(R.id.btnBatteryOpt)
        val btnResetAll = findViewById<Button>(R.id.btnResetAll)

        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        tvVersion.text = "Charger Notif v${pkgInfo.versionName}"

        // Tab Switching
        btnTabMonitor.setOnClickListener {
            scrollMonitorTab.visibility = View.VISIBLE
            scrollSettingsTab.visibility = View.GONE
            refreshConsumingAppsList()
        }
        btnTabSettings.setOnClickListener {
            scrollMonitorTab.visibility = View.GONE
            scrollSettingsTab.visibility = View.VISIBLE
        }

        tvResetChart.setOnClickListener {
            sessionMinMa = Int.MAX_VALUE
            sessionMaxMa = 0
            liveChartView.clearHistory()
            refreshLiveMonitor()
            Toast.makeText(this, "Grafik & Min/Max direset", Toast.LENGTH_SHORT).show()
        }

        btnGrantUsagePerm.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "Buka Setelan > Akses Penggunaan", Toast.LENGTH_SHORT).show()
            }
        }

        tvRefreshApps.setOnClickListener {
            refreshConsumingAppsList()
            Toast.makeText(this, "Daftar aplikasi diperbarui", Toast.LENGTH_SHORT).show()
        }

        sliderOverrideVolume.addOnChangeListener { _, value, _ ->
            tvOverrideVolumeLabel.text = "Volume Paksa Override: ${value.toInt()}%"
        }

        switchOverrideSilentDnd.setOnCheckedChangeListener { _, isChecked ->
            layoutOverrideVolume.visibility = if (isChecked) View.VISIBLE else View.GONE
            if (isChecked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val nm = getSystemService(NotificationManager::class.java)
                if (!nm.isNotificationPolicyAccessGranted) {
                    Toast.makeText(
                        this,
                        "Aktifkan izin Akses Jangan Ganggu (DND) agar bisa menembus Silent/DND",
                        Toast.LENGTH_LONG
                    ).show()
                    try {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    } catch (_: Exception) {
                    }
                }
            }
        }

        fun updateVoicePanelsVisibility() {
            layoutOnlineAiOptions.visibility = if (rbModeOnlineAi.isChecked) View.VISIBLE else View.GONE
            layoutLocalTtsOptions.visibility = if (rbModeLocalTts.isChecked) View.VISIBLE else View.GONE
            layoutCustomMp3Options.visibility = if (rbModeCustomMp3.isChecked) View.VISIBLE else View.GONE
        }

        fun populateFormFromPrefs() {
            switchService.isChecked = prefs.isServiceEnabled
            switchPlugUnplug.isChecked = prefs.notifyPlugUnplug
            switchOverrideSilentDnd.isChecked = prefs.overrideSilentDnd
            sliderOverrideVolume.value = prefs.overrideVolumePercent.toFloat()
            tvOverrideVolumeLabel.text = "Volume Paksa Override: ${prefs.overrideVolumePercent}%"
            layoutOverrideVolume.visibility = if (prefs.overrideSilentDnd) View.VISIBLE else View.GONE
            switchPopupAlert.isChecked = prefs.showPopupAlert
            switchBeep.isChecked = prefs.useBeep

            etLowThreshold.setText(prefs.lowBatteryThreshold.toString())
            etFullThreshold.setText(prefs.fullBatteryThreshold.toString())
            etCapacityMah.setText(prefs.batteryCapacityMah.toString())

            etVoiceSpeed.setText(String.format(Locale.US, "%.2f", prefs.voiceSpeed))
            etVoicePitch.setText(String.format(Locale.US, "%.2f", prefs.voicePitch))

            when (prefs.voiceMode) {
                PrefsManager.VOICE_MODE_ONLINE_AI -> rbModeOnlineAi.isChecked = true
                PrefsManager.VOICE_MODE_LOCAL_TTS -> rbModeLocalTts.isChecked = true
                PrefsManager.VOICE_MODE_CUSTOM_MP3 -> rbModeCustomMp3.isChecked = true
                else -> rbModeOff.isChecked = true
            }

            when (prefs.ttsLanguageCode) {
                "ja" -> rbLangJa.isChecked = true
                "en" -> rbLangEn.isChecked = true
                "ko" -> rbLangKo.isChecked = true
                "jv" -> rbLangJv.isChecked = true
                "su" -> rbLangSu.isChecked = true
                else -> rbLangId.isChecked = true
            }
            switchAutoTranslate.isChecked = prefs.autoTranslateTts

            if (prefs.onlineAiProvider == PrefsManager.AI_PROVIDER_ELEVENLABS) {
                rbAiElevenLabs.isChecked = true
            } else {
                rbAiGoogleId.isChecked = true
            }
            etElevenApiKey.setText(prefs.elevenLabsApiKey)
            etElevenVoiceId.setText(prefs.elevenLabsVoiceId)

            switchSpeakAfterMp3.isChecked = prefs.speakTelemetryAfterMp3
            updateMp3ButtonLabels()

            etRepeatPlug.setText(prefs.repeatPlug.toString())
            etRepeatUnplug.setText(prefs.repeatUnplug.toString())
            etRepeatSlow.setText(prefs.repeatSlow.toString())
            etRepeatLow.setText(prefs.repeatLow.toString())
            etRepeatFull.setText(prefs.repeatFull.toString())

            etTextPlug.setText(prefs.customTextPlug)
            etTextUnplug.setText(prefs.customTextUnplug)
            etTextSlow.setText(prefs.customTextSlow)
            etTextLow.setText(prefs.customTextLow)
            etTextFull.setText(prefs.customTextFull)

            tvQuietLabel.text = "Jam Tenang: ${formatHour(prefs.quietStartHour)} - ${formatHour(prefs.quietEndHour)}"
            etQuietStart.setText(prefs.quietStartHour.toString())
            etQuietEnd.setText(prefs.quietEndHour.toString())

            updateVoicePanelsVisibility()
        }

        populateFormFromPrefs()

        rgVoiceMode.setOnCheckedChangeListener { _, _ ->
            updateVoicePanelsVisibility()
        }

        btnClearTtsCache.setOnClickListener {
            OnlineAiTtsPlayer(this).clearTtsCache()
            Toast.makeText(this, "Cache audio online dibersihkan", Toast.LENGTH_SHORT).show()
        }

        // MP3 Pickers
        btnPickMp3Plug.setOnClickListener {
            pendingPickSlot = AudioSlot.PLUG
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }
        btnPickMp3Unplug.setOnClickListener {
            pendingPickSlot = AudioSlot.UNPLUG
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }
        btnPickMp3Slow.setOnClickListener {
            pendingPickSlot = AudioSlot.SLOW
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }
        btnPickMp3Low.setOnClickListener {
            pendingPickSlot = AudioSlot.LOW
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }
        btnPickMp3Full.setOnClickListener {
            pendingPickSlot = AudioSlot.FULL
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }

        // Direct Mic Recorders (Auto-Clear)
        btnRecPlug.setOnClickListener { requestMicAndToggleRecord(AudioSlot.PLUG) }
        btnRecUnplug.setOnClickListener { requestMicAndToggleRecord(AudioSlot.UNPLUG) }
        btnRecSlow.setOnClickListener { requestMicAndToggleRecord(AudioSlot.SLOW) }
        btnRecLow.setOnClickListener { requestMicAndToggleRecord(AudioSlot.LOW) }
        btnRecFull.setOnClickListener { requestMicAndToggleRecord(AudioSlot.FULL) }

        // Delete Audio / Recording per Slot
        btnDelPlug.setOnClickListener { clearAudioSlot(AudioSlot.PLUG) }
        btnDelUnplug.setOnClickListener { clearAudioSlot(AudioSlot.UNPLUG) }
        btnDelSlow.setOnClickListener { clearAudioSlot(AudioSlot.SLOW) }
        btnDelLow.setOnClickListener { clearAudioSlot(AudioSlot.LOW) }
        btnDelFull.setOnClickListener { clearAudioSlot(AudioSlot.FULL) }

        btnInstallTtsData.setOnClickListener {
            try {
                startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
            } catch (_: Exception) {
                try {
                    startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                } catch (_: Exception) {
                    Toast.makeText(this, "Buka Setelan > Text-to-Speech di HP", Toast.LENGTH_SHORT).show()
                }
            }
        }

        fun applyFormToPrefs() {
            val lowVal = etLowThreshold.text.toString().toIntOrNull()?.coerceIn(1, 99) ?: prefs.lowBatteryThreshold
            val fullVal = etFullThreshold.text.toString().toIntOrNull()?.coerceIn(10, 100) ?: prefs.fullBatteryThreshold
            val capVal = etCapacityMah.text.toString().toIntOrNull()?.coerceIn(500, 20000) ?: prefs.batteryCapacityMah
            val speedVal = etVoiceSpeed.text.toString().replace(",", ".").toFloatOrNull()?.coerceIn(0.7f, 2.0f)
                ?: prefs.voiceSpeed
            val pitchVal = etVoicePitch.text.toString().replace(",", ".").toFloatOrNull()?.coerceIn(0.7f, 1.6f)
                ?: prefs.voicePitch
            val startHour = etQuietStart.text.toString().toIntOrNull()?.coerceIn(0, 23) ?: prefs.quietStartHour
            val endHour = etQuietEnd.text.toString().toIntOrNull()?.coerceIn(0, 23) ?: prefs.quietEndHour

            prefs.isServiceEnabled = switchService.isChecked
            prefs.notifyPlugUnplug = switchPlugUnplug.isChecked
            prefs.overrideSilentDnd = switchOverrideSilentDnd.isChecked
            prefs.overrideVolumePercent = sliderOverrideVolume.value.toInt()
            prefs.showPopupAlert = switchPopupAlert.isChecked
            prefs.useBeep = switchBeep.isChecked

            prefs.lowBatteryThreshold = lowVal
            prefs.fullBatteryThreshold = fullVal
            prefs.batteryCapacityMah = capVal

            prefs.voiceMode = when {
                rbModeOnlineAi.isChecked -> PrefsManager.VOICE_MODE_ONLINE_AI
                rbModeLocalTts.isChecked -> PrefsManager.VOICE_MODE_LOCAL_TTS
                rbModeCustomMp3.isChecked -> PrefsManager.VOICE_MODE_CUSTOM_MP3
                else -> PrefsManager.VOICE_MODE_OFF
            }

            prefs.ttsLanguageCode = when {
                rbLangJa.isChecked -> "ja"
                rbLangEn.isChecked -> "en"
                rbLangKo.isChecked -> "ko"
                rbLangJv.isChecked -> "jv"
                rbLangSu.isChecked -> "su"
                else -> "id"
            }
            prefs.autoTranslateTts = switchAutoTranslate.isChecked

            prefs.voiceSpeed = speedVal
            prefs.voicePitch = pitchVal

            prefs.onlineAiProvider = if (rbAiElevenLabs.isChecked) {
                PrefsManager.AI_PROVIDER_ELEVENLABS
            } else {
                PrefsManager.AI_PROVIDER_GOOGLE_ID
            }
            prefs.elevenLabsApiKey = etElevenApiKey.text.toString()
            prefs.elevenLabsVoiceId = etElevenVoiceId.text.toString()
            prefs.speakTelemetryAfterMp3 = switchSpeakAfterMp3.isChecked

            prefs.repeatPlug = etRepeatPlug.text.toString().toIntOrNull()?.coerceIn(1, 30) ?: prefs.repeatPlug
            prefs.repeatUnplug = etRepeatUnplug.text.toString().toIntOrNull()?.coerceIn(1, 30) ?: prefs.repeatUnplug
            prefs.repeatSlow = etRepeatSlow.text.toString().toIntOrNull()?.coerceIn(1, 30) ?: prefs.repeatSlow
            prefs.repeatLow = etRepeatLow.text.toString().toIntOrNull()?.coerceIn(1, 30) ?: prefs.repeatLow
            prefs.repeatFull = etRepeatFull.text.toString().toIntOrNull()?.coerceIn(1, 30) ?: prefs.repeatFull

            prefs.customTextPlug = etTextPlug.text.toString()
            prefs.customTextUnplug = etTextUnplug.text.toString()
            prefs.customTextSlow = etTextSlow.text.toString()
            prefs.customTextLow = etTextLow.text.toString()
            prefs.customTextFull = etTextFull.text.toString()

            prefs.quietStartHour = startHour
            prefs.quietEndHour = endHour
            tvQuietLabel.text = "Jam Tenang: ${formatHour(startHour)} - ${formatHour(endHour)}"
        }

        btnSave.setOnClickListener {
            applyFormToPrefs()
            val svcIntent = Intent(this, BatteryMonitorService::class.java)
            if (prefs.isServiceEnabled) {
                ContextCompat.startForegroundService(this, svcIntent)
            } else {
                stopService(svcIntent)
            }
            Toast.makeText(this, "Pengaturan disimpan & diterapkan", Toast.LENGTH_SHORT).show()
        }

        btnTestPlug.setOnClickListener {
            applyFormToPrefs()
            triggerTestSlot("plug")
        }
        btnTestUnplug.setOnClickListener {
            applyFormToPrefs()
            triggerTestSlot("unplug")
        }
        btnTestSlow.setOnClickListener {
            applyFormToPrefs()
            triggerTestSlot("slow")
        }
        btnTestLow.setOnClickListener {
            applyFormToPrefs()
            triggerTestSlot("low")
        }
        btnTestFull.setOnClickListener {
            applyFormToPrefs()
            triggerTestSlot("full")
        }

        btnOverlayPerm.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "Izin tampil di atas aplikasi sudah aktif", Toast.LENGTH_SHORT).show()
            }
        }

        btnBatteryOpt.setOnClickListener {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }

        btnResetAll.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Reset Pengaturan?")
                .setMessage("Semua teks voice, jumlah pengulangan, bahasa, batas persentase, file rekaman suara, dan cache audio akan dikembalikan ke pengaturan awal.")
                .setPositiveButton("Ya, Reset") { _, _ ->
                    prefs.resetAllToDefault()
                    populateFormFromPrefs()
                    ContextCompat.startForegroundService(
                        this,
                        Intent(this, BatteryMonitorService::class.java)
                    )
                    Toast.makeText(this, "Pengaturan & rekaman telah direset ke default", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Batal", null)
                .show()
        }

        if (prefs.isServiceEnabled) {
            ContextCompat.startForegroundService(this, Intent(this, BatteryMonitorService::class.java))
        }
    }

    private fun clearAudioSlot(slot: AudioSlot) {
        val currentUri = when (slot) {
            AudioSlot.PLUG -> prefs.mp3UriPlug
            AudioSlot.UNPLUG -> prefs.mp3UriUnplug
            AudioSlot.SLOW -> prefs.mp3UriSlow
            AudioSlot.LOW -> prefs.mp3UriLow
            AudioSlot.FULL -> prefs.mp3UriFull
        }

        if (currentUri.isNotBlank()) {
            try {
                val parsed = Uri.parse(currentUri)
                if (parsed.scheme == "file" && parsed.path != null) {
                    File(parsed.path!!).delete()
                }
            } catch (_: Exception) {
            }
        }

        when (slot) {
            AudioSlot.PLUG -> prefs.mp3UriPlug = ""
            AudioSlot.UNPLUG -> prefs.mp3UriUnplug = ""
            AudioSlot.SLOW -> prefs.mp3UriSlow = ""
            AudioSlot.LOW -> prefs.mp3UriLow = ""
            AudioSlot.FULL -> prefs.mp3UriFull = ""
        }

        updateMp3ButtonLabels()
        Toast.makeText(this, "Audio/rekaman pada slot dihapus", Toast.LENGTH_SHORT).show()
    }

    private fun triggerTestSlot(slot: String) {
        val testIntent = Intent(this, BatteryMonitorService::class.java).apply {
            action = BatteryMonitorService.ACTION_TEST_VOICE
            putExtra(BatteryMonitorService.EXTRA_TEST_SLOT, slot)
        }
        ContextCompat.startForegroundService(this, testIntent)
    }

    private fun requestMicAndToggleRecord(slot: AudioSlot) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            toggleRecordingForSlot(slot)
        } else {
            pendingRecordSlotAfterPerm = slot
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun toggleRecordingForSlot(slot: AudioSlot) {
        if (voiceRecorder.isCurrentlyRecording()) {
            val finishedSlot = activeRecordingSlot ?: slot
            val savedUri = voiceRecorder.stopAndSave(finishedSlot.name.lowercase(Locale.US))
            activeRecordingSlot = null
            resetRecordButtonTexts()

            if (savedUri != null) {
                val uriStr = savedUri.toString()
                when (finishedSlot) {
                    AudioSlot.PLUG -> prefs.mp3UriPlug = uriStr
                    AudioSlot.UNPLUG -> prefs.mp3UriUnplug = uriStr
                    AudioSlot.SLOW -> prefs.mp3UriSlow = uriStr
                    AudioSlot.LOW -> prefs.mp3UriLow = uriStr
                    AudioSlot.FULL -> prefs.mp3UriFull = uriStr
                }
                updateMp3ButtonLabels()
                Toast.makeText(this, "Rekaman jernih (Auto-Clear) tersimpan!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Rekaman terlalu pendek atau gagal disimpan", Toast.LENGTH_SHORT).show()
            }
            return
        }

        val started = voiceRecorder.startRecording { err ->
            Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
        }
        if (started) {
            activeRecordingSlot = slot
            resetRecordButtonTexts()
            val targetBtn = when (slot) {
                AudioSlot.PLUG -> btnRecPlug
                AudioSlot.UNPLUG -> btnRecUnplug
                AudioSlot.SLOW -> btnRecSlow
                AudioSlot.LOW -> btnRecLow
                AudioSlot.FULL -> btnRecFull
            }
            targetBtn.text = "Stop"
            Toast.makeText(this, "Merekam... Tekan Stop jika selesai", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resetRecordButtonTexts() {
        btnRecPlug.text = "Rekam"
        btnRecUnplug.text = "Rekam"
        btnRecSlow.text = "Rekam"
        btnRecLow.text = "Rekam"
        btnRecFull.text = "Rekam"
    }

    override fun onResume() {
        super.onResume()
        uiHandler.post(telemetryRunnable)
        refreshConsumingAppsList()
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(telemetryRunnable)
    }

    private fun refreshLiveMonitor() {
        val t = BatteryTelemetryHelper.readTelemetry(this, prefs)

        if (lastChargingState != null && lastChargingState != t.isCharging) {
            sessionMinMa = Int.MAX_VALUE
            sessionMaxMa = 0
            liveChartView.clearHistory()
        }
        lastChargingState = t.isCharging

        if (t.absCurrentMa > 0) {
            if (t.absCurrentMa < sessionMinMa) sessionMinMa = t.absCurrentMa
            if (t.absCurrentMa > sessionMaxMa) sessionMaxMa = t.absCurrentMa
        }

        chargingGaugeView.updateTelemetry(t.percentage, t.signedCurrentMa, t.speedTier)
        liveChartView.addSample(t.absCurrentMa, t.speedTier)

        val (mascotState, mascotStatusText, badgeColorHex) = when {
            t.isCharging && t.percentage >= prefs.fullBatteryThreshold ->
                Triple(MascotState.FULL_BATTERY, "Target Penuh!", "#22C55E")
            t.isCharging && t.speedTier == ChargeSpeedTier.SLOW_CHARGING ->
                Triple(MascotState.SLOW_CHARGER, "Cas Lambat", "#F97316")
            t.isCharging && t.speedTier == ChargeSpeedTier.FAST_CHARGING ->
                Triple(MascotState.CHARGING, "Isi Daya Cepat", "#22C55E")
            t.isCharging ->
                Triple(MascotState.CHARGING, "Sedang Mengisi", "#38BDF8")
            t.percentage <= prefs.lowBatteryThreshold ->
                Triple(MascotState.LOW_BATTERY, "Baterai Lemah!", "#EF4444")
            else ->
                Triple(MascotState.UNPLUGGED, "Mode Baterai", "#94A3B8")
        }
        liveMascotView.setMascotState(mascotState)
        tvLiveMascotStatus.text = mascotStatusText
        tvLiveMascotStatus.setTextColor(Color.parseColor(badgeColorHex))

        tvTopPlugBadge.text = t.speedLabel
        val badgeColor = when (t.speedTier) {
            ChargeSpeedTier.FAST_CHARGING -> "#22C55E"
            ChargeSpeedTier.NORMAL_CHARGING -> "#38BDF8"
            ChargeSpeedTier.SLOW_CHARGING -> "#F97316"
            ChargeSpeedTier.DISCHARGING -> "#94A3B8"
        }
        tvTopPlugBadge.setTextColor(Color.parseColor(badgeColor))

        val minDisplay = if (sessionMinMa == Int.MAX_VALUE) 0 else sessionMinMa
        tvMinMa.text = "Min: $minDisplay mA"
        tvMaxMa.text = "Max: $sessionMaxMa mA"
        tvWattLive.text = String.format(Locale.US, "%.1f W", t.powerWatt)

        if (t.isCharging) {
            tvEstimateHeader.text = "ESTIMASI PENUH (${prefs.fullBatteryThreshold}%)"
            tvEstimateDuration.text = t.durationText
            tvEstimateFinishClock.text = "Perkiraan selesai pukul ${t.finishTimeFormatted}"
        } else {
            tvEstimateHeader.text = "ESTIMASI SISA PEMAKAIAN"
            tvEstimateDuration.text = t.durationText
            tvEstimateFinishClock.text = "Perkiraan habis pukul ${t.finishTimeFormatted}"
        }

        tvDetailChargerType.text = t.chargerTypeDetail
        tvDetailHealth.text = t.healthText
        tvDetailTempVolt.text = String.format(Locale.US, "%.1f °C • %.3f V", t.temperatureCelsius, t.voltageVolt)
        tvDetailSourceTech.text = "${t.plugSourceText} • ${t.technology}"
    }

    private fun refreshConsumingAppsList() {
        val hasPerm = AppPowerMonitorHelper.hasUsageStatsPermission(this)
        btnGrantUsagePerm.visibility = if (hasPerm) View.GONE else View.VISIBLE
        containerBatteryApps.removeAllViews()

        if (!hasPerm) return

        val apps = AppPowerMonitorHelper.getTopBatteryConsumingApps(this, limit = 8)
        if (apps.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "Belum ada data pemakaian aplikasi tercatat."
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
                setPadding(0, 8, 0, 8)
            }
            containerBatteryApps.addView(emptyTv)
            return
        }

        for (item in apps) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(8, 14, 8, 14)
                setOnClickListener { showAppActionDialog(item) }
            }

            val iconView = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(84, 84)
                if (item.icon != null) {
                    setImageDrawable(item.icon)
                } else {
                    setImageResource(R.drawable.ic_battery_bolt)
                }
            }

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = 24
                }
            }

            val titleTv = TextView(this).apply {
                text = item.appName
                setTextColor(Color.parseColor("#F8FAFC"))
                textSize = 14f
                paint.isFakeBoldText = true
            }

            val subTv = TextView(this).apply {
                text = AppPowerMonitorHelper.formatUsageSubtitle(item)
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
            }

            textCol.addView(titleTv)
            textCol.addView(subTv)

            val actionHint = TextView(this).apply {
                text = "Atur >"
                setTextColor(Color.parseColor("#38BDF8"))
                textSize = 12f
                paint.isFakeBoldText = true
            }

            row.addView(iconView)
            row.addView(textCol)
            row.addView(actionHint)
            containerBatteryApps.addView(row)
        }
    }

    private fun showAppActionDialog(item: AppBatteryUsageItem) {
        val options = arrayOf(
            "Kill App (Hentikan Proses Latar Belakang)",
            "Force Stop / Deep Sleep (Buka Info Aplikasi)",
            "Nonaktifkan / Atur Penghemat Baterai Aplikasi",
            "Buka Aplikasi"
        )

        AlertDialog.Builder(this)
            .setTitle(item.appName)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        AppPowerMonitorHelper.trySoftKillBackground(this, item.packageName)
                        Toast.makeText(
                            this,
                            "Proses latar belakang ${item.appName} dibersihkan",
                            Toast.LENGTH_SHORT
                        ).show()
                        refreshConsumingAppsList()
                    }
                    1, 2 -> {
                        openAppSystemDetails(item.packageName)
                    }
                    3 -> {
                        val launchIntent = packageManager.getLaunchIntentForPackage(item.packageName)
                        if (launchIntent != null) {
                            startActivity(launchIntent)
                        } else {
                            Toast.makeText(this, "Aplikasi sistem tidak bisa dibuka langsung", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun openAppSystemDetails(packageName: String) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Gagal membuka pengaturan aplikasi", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateMp3ButtonLabels() {
        btnPickMp3Plug.text = "1. Colok: ${resolveFileName(prefs.mp3UriPlug)}"
        btnPickMp3Unplug.text = "2. Cabut: ${resolveFileName(prefs.mp3UriUnplug)}"
        btnPickMp3Slow.text = "3. Lambat: ${resolveFileName(prefs.mp3UriSlow)}"
        btnPickMp3Low.text = "4. Lowbat: ${resolveFileName(prefs.mp3UriLow)}"
        btnPickMp3Full.text = "5. Full: ${resolveFileName(prefs.mp3UriFull)}"
    }

    private fun resolveFileName(uriString: String): String {
        if (uriString.isBlank()) return "Kosong"
        return try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file" && uri.path != null) {
                return File(uri.path!!).name
            }
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) {
                    return cursor.getString(nameIdx)
                }
            }
            uri.lastPathSegment ?: "Terpilih"
        } catch (_: Exception) {
            "Terpilih"
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun formatHour(hour: Int): String = String.format(Locale.US, "%02d:00", hour)
}
