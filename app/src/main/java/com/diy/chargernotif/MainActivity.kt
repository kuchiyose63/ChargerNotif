package com.diy.chargernotif

import android.Manifest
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
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private val uiHandler = Handler(Looper.getMainLooper())

    // Komponen Dashboard Monitor
    private lateinit var chargingGaugeView: ChargingGaugeView
    private lateinit var liveChartView: LiveCurrentChartView
    private lateinit var tvTopPlugBadge: TextView
    private lateinit var tvMinMa: TextView
    private lateinit var tvMaxMa: TextView
    private lateinit var tvWattLive: TextView
    private lateinit var tvEstimateHeader: TextView
    private lateinit var tvEstimateDuration: TextView
    private lateinit var tvEstimateFinishClock: TextView
    private lateinit var tvDetailHealth: TextView
    private lateinit var tvDetailTemp: TextView
    private lateinit var tvDetailVoltage: TextView
    private lateinit var tvDetailSourceTech: TextView

    // Komponen Tombol MP3
    private lateinit var btnPickMp3Plug: Button
    private lateinit var btnPickMp3Slow: Button
    private lateinit var btnPickMp3Low: Button
    private lateinit var btnPickMp3Full: Button

    private var sessionMinMa: Int = Int.MAX_VALUE
    private var sessionMaxMa: Int = 0
    private var lastChargingState: Boolean? = null

    private enum class Mp3Slot { PLUG, SLOW, LOW, FULL }
    private var pendingMp3Slot: Mp3Slot = Mp3Slot.PLUG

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
            when (pendingMp3Slot) {
                Mp3Slot.PLUG -> prefs.mp3UriPlug = uriStr
                Mp3Slot.SLOW -> prefs.mp3UriSlow = uriStr
                Mp3Slot.LOW -> prefs.mp3UriLow = uriStr
                Mp3Slot.FULL -> prefs.mp3UriFull = uriStr
            }
            updateMp3ButtonLabels()
            Toast.makeText(this, "File audio dipilih", Toast.LENGTH_SHORT).show()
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
        requestNotificationPermissionIfNeeded()

        val tvVersion = findViewById<TextView>(R.id.tvVersion)
        tvTopPlugBadge = findViewById(R.id.tvTopPlugBadge)

        val btnTabMonitor = findViewById<Button>(R.id.btnTabMonitor)
        val btnTabSettings = findViewById<Button>(R.id.btnTabSettings)
        val scrollMonitorTab = findViewById<ScrollView>(R.id.scrollMonitorTab)
        val scrollSettingsTab = findViewById<ScrollView>(R.id.scrollSettingsTab)

        // Monitor Views
        chargingGaugeView = findViewById(R.id.chargingGaugeView)
        liveChartView = findViewById(R.id.liveChartView)
        tvMinMa = findViewById(R.id.tvMinMa)
        tvMaxMa = findViewById(R.id.tvMaxMa)
        tvWattLive = findViewById(R.id.tvWattLive)
        tvEstimateHeader = findViewById(R.id.tvEstimateHeader)
        tvEstimateDuration = findViewById(R.id.tvEstimateDuration)
        tvEstimateFinishClock = findViewById(R.id.tvEstimateFinishClock)
        tvDetailHealth = findViewById(R.id.tvDetailHealth)
        tvDetailTemp = findViewById(R.id.tvDetailTemp)
        tvDetailVoltage = findViewById(R.id.tvDetailVoltage)
        tvDetailSourceTech = findViewById(R.id.tvDetailSourceTech)
        val tvResetChart = findViewById<TextView>(R.id.tvResetChart)

        // Settings Views
        val switchService = findViewById<MaterialSwitch>(R.id.switchService)
        val switchPlugUnplug = findViewById<MaterialSwitch>(R.id.switchPlugUnplug)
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

        val layoutOnlineAiOptions = findViewById<LinearLayout>(R.id.layoutOnlineAiOptions)
        val layoutLocalTtsOptions = findViewById<LinearLayout>(R.id.layoutLocalTtsOptions)
        val layoutCustomMp3Options = findViewById<LinearLayout>(R.id.layoutCustomMp3Options)

        val rgAiProvider = findViewById<RadioGroup>(R.id.rgAiProvider)
        val rbAiGoogleId = findViewById<RadioButton>(R.id.rbAiGoogleId)
        val rbAiElevenLabs = findViewById<RadioButton>(R.id.rbAiElevenLabs)
        val etElevenApiKey = findViewById<EditText>(R.id.etElevenApiKey)
        val etElevenVoiceId = findViewById<EditText>(R.id.etElevenVoiceId)

        val rgLocalStyle = findViewById<RadioGroup>(R.id.rgLocalStyle)
        val rbLocalAnime = findViewById<RadioButton>(R.id.rbLocalAnime)
        val rbLocalNormal = findViewById<RadioButton>(R.id.rbLocalNormal)
        val btnInstallTtsData = findViewById<Button>(R.id.btnInstallTtsData)

        btnPickMp3Plug = findViewById(R.id.btnPickMp3Plug)
        btnPickMp3Slow = findViewById(R.id.btnPickMp3Slow)
        btnPickMp3Low = findViewById(R.id.btnPickMp3Low)
        btnPickMp3Full = findViewById(R.id.btnPickMp3Full)
        val switchSpeakAfterMp3 = findViewById<MaterialSwitch>(R.id.switchSpeakAfterMp3)

        val tvQuietLabel = findViewById<TextView>(R.id.tvQuietLabel)
        val etQuietStart = findViewById<EditText>(R.id.etQuietStart)
        val etQuietEnd = findViewById<EditText>(R.id.etQuietEnd)

        val btnSave = findViewById<Button>(R.id.btnSave)
        val btnTestVoice = findViewById<Button>(R.id.btnTestVoice)
        val btnOverlayPerm = findViewById<Button>(R.id.btnOverlayPerm)
        val btnBatteryOpt = findViewById<Button>(R.id.btnBatteryOpt)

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
        }

        // Load Saved Settings
        switchService.isChecked = prefs.isServiceEnabled
        switchPlugUnplug.isChecked = prefs.notifyPlugUnplug
        switchPopupAlert.isChecked = prefs.showPopupAlert
        switchBeep.isChecked = prefs.useBeep

        etLowThreshold.setText(prefs.lowBatteryThreshold.toString())
        etFullThreshold.setText(prefs.fullBatteryThreshold.toString())
        etCapacityMah.setText(prefs.batteryCapacityMah.toString())

        when (prefs.voiceMode) {
            PrefsManager.VOICE_MODE_ONLINE_AI -> rbModeOnlineAi.isChecked = true
            PrefsManager.VOICE_MODE_LOCAL_TTS -> rbModeLocalTts.isChecked = true
            PrefsManager.VOICE_MODE_CUSTOM_MP3 -> rbModeCustomMp3.isChecked = true
            else -> rbModeOff.isChecked = true
        }

        if (prefs.onlineAiProvider == PrefsManager.AI_PROVIDER_ELEVENLABS) {
            rbAiElevenLabs.isChecked = true
        } else {
            rbAiGoogleId.isChecked = true
        }
        etElevenApiKey.setText(prefs.elevenLabsApiKey)
        etElevenVoiceId.setText(prefs.elevenLabsVoiceId)

        if (prefs.localTtsStyle == PrefsManager.STYLE_ANIME) {
            rbLocalAnime.isChecked = true
        } else {
            rbLocalNormal.isChecked = true
        }

        switchSpeakAfterMp3.isChecked = prefs.speakTelemetryAfterMp3
        updateMp3ButtonLabels()

        fun updateVoicePanelsVisibility() {
            layoutOnlineAiOptions.visibility = if (rbModeOnlineAi.isChecked) View.VISIBLE else View.GONE
            layoutLocalTtsOptions.visibility = if (rbModeLocalTts.isChecked) View.VISIBLE else View.GONE
            layoutCustomMp3Options.visibility = if (rbModeCustomMp3.isChecked) View.VISIBLE else View.GONE
        }
        updateVoicePanelsVisibility()

        rgVoiceMode.setOnCheckedChangeListener { _, _ ->
            updateVoicePanelsVisibility()
        }

        // MP3 File Pickers
        btnPickMp3Plug.setOnClickListener {
            pendingMp3Slot = Mp3Slot.PLUG
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }
        btnPickMp3Slow.setOnClickListener {
            pendingMp3Slot = Mp3Slot.SLOW
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }
        btnPickMp3Low.setOnClickListener {
            pendingMp3Slot = Mp3Slot.LOW
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }
        btnPickMp3Full.setOnClickListener {
            pendingMp3Slot = Mp3Slot.FULL
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }

        btnInstallTtsData.setOnClickListener {
            try {
                val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                startActivity(installIntent)
            } catch (_: Exception) {
                try {
                    startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                } catch (_: Exception) {
                    Toast.makeText(this, "Buka Setelan > Text-to-Speech di HP", Toast.LENGTH_SHORT).show()
                }
            }
        }

        tvQuietLabel.text = "Jam Tenang: ${formatHour(prefs.quietStartHour)} - ${formatHour(prefs.quietEndHour)}"
        etQuietStart.setText(prefs.quietStartHour.toString())
        etQuietEnd.setText(prefs.quietEndHour.toString())

        btnSave.setOnClickListener {
            val lowVal = etLowThreshold.text.toString().toIntOrNull()?.coerceIn(1, 99) ?: prefs.lowBatteryThreshold
            val fullVal = etFullThreshold.text.toString().toIntOrNull()?.coerceIn(10, 100) ?: prefs.fullBatteryThreshold
            val capVal = etCapacityMah.text.toString().toIntOrNull()?.coerceIn(500, 20000) ?: prefs.batteryCapacityMah
            val startHour = etQuietStart.text.toString().toIntOrNull()?.coerceIn(0, 23) ?: prefs.quietStartHour
            val endHour = etQuietEnd.text.toString().toIntOrNull()?.coerceIn(0, 23) ?: prefs.quietEndHour

            prefs.isServiceEnabled = switchService.isChecked
            prefs.notifyPlugUnplug = switchPlugUnplug.isChecked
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

            prefs.onlineAiProvider = if (rbAiElevenLabs.isChecked) {
                PrefsManager.AI_PROVIDER_ELEVENLABS
            } else {
                PrefsManager.AI_PROVIDER_GOOGLE_ID
            }
            prefs.elevenLabsApiKey = etElevenApiKey.text.toString()
            prefs.elevenLabsVoiceId = etElevenVoiceId.text.toString()

            prefs.localTtsStyle = if (rbLocalAnime.isChecked) {
                PrefsManager.STYLE_ANIME
            } else {
                PrefsManager.STYLE_NORMAL
            }

            prefs.speakTelemetryAfterMp3 = switchSpeakAfterMp3.isChecked
            prefs.quietStartHour = startHour
            prefs.quietEndHour = endHour

            tvQuietLabel.text = "Jam Tenang: ${formatHour(startHour)} - ${formatHour(endHour)}"

            val svcIntent = Intent(this, BatteryMonitorService::class.java)
            if (prefs.isServiceEnabled) {
                ContextCompat.startForegroundService(this, svcIntent)
            } else {
                stopService(svcIntent)
            }

            Toast.makeText(this, "Pengaturan disimpan & diterapkan", Toast.LENGTH_SHORT).show()
        }

        btnTestVoice.setOnClickListener {
            // Simpan pilihan mode suara sementara agar langsung dites saat tombol diklik
            prefs.voiceMode = when {
                rbModeOnlineAi.isChecked -> PrefsManager.VOICE_MODE_ONLINE_AI
                rbModeLocalTts.isChecked -> PrefsManager.VOICE_MODE_LOCAL_TTS
                rbModeCustomMp3.isChecked -> PrefsManager.VOICE_MODE_CUSTOM_MP3
                else -> PrefsManager.VOICE_MODE_OFF
            }
            prefs.onlineAiProvider = if (rbAiElevenLabs.isChecked) {
                PrefsManager.AI_PROVIDER_ELEVENLABS
            } else {
                PrefsManager.AI_PROVIDER_GOOGLE_ID
            }
            prefs.elevenLabsApiKey = etElevenApiKey.text.toString()
            prefs.elevenLabsVoiceId = etElevenVoiceId.text.toString()
            prefs.localTtsStyle = if (rbLocalAnime.isChecked) {
                PrefsManager.STYLE_ANIME
            } else {
                PrefsManager.STYLE_NORMAL
            }
            prefs.speakTelemetryAfterMp3 = switchSpeakAfterMp3.isChecked
            prefs.useBeep = switchBeep.isChecked

            val testIntent = Intent(this, BatteryMonitorService::class.java).apply {
                action = BatteryMonitorService.ACTION_TEST_VOICE
            }
            ContextCompat.startForegroundService(this, testIntent)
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

        if (prefs.isServiceEnabled) {
            ContextCompat.startForegroundService(this, Intent(this, BatteryMonitorService::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        uiHandler.post(telemetryRunnable)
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

        tvDetailHealth.text = t.healthText
        tvDetailTemp.text = String.format(Locale.US, "%.1f °C", t.temperatureCelsius)
        tvDetailVoltage.text = String.format(Locale.US, "%.3f V", t.voltageVolt)
        tvDetailSourceTech.text = "${t.plugSourceText} • ${t.technology}"
    }

    private fun updateMp3ButtonLabels() {
        btnPickMp3Plug.text = "1. MP3 Colok Charger: ${resolveFileName(prefs.mp3UriPlug)}"
        btnPickMp3Slow.text = "2. MP3 Cas Lambat: ${resolveFileName(prefs.mp3UriSlow)}"
        btnPickMp3Low.text = "3. MP3 Baterai Lowbat: ${resolveFileName(prefs.mp3UriLow)}"
        btnPickMp3Full.text = "4. MP3 Baterai Full: ${resolveFileName(prefs.mp3UriFull)}"
    }

    private fun resolveFileName(uriString: String): String {
        if (uriString.isBlank()) return "Belum dipilih"
        return try {
            val uri = Uri.parse(uriString)
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) {
                    return cursor.getString(nameIdx)
                }
            }
            uri.lastPathSegment ?: "File terpilih"
        } catch (_: Exception) {
            "File terpilih"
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
