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
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.materialswitch.MaterialSwitch

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private val uiHandler = Handler(Looper.getMainLooper())

    private lateinit var tvLiveBatteryPct: TextView
    private lateinit var tvLiveStatusBadge: TextView
    private lateinit var tvLiveCurrentMa: TextView
    private lateinit var tvLiveEstimate: TextView

    private val telemetryRunnable = object : Runnable {
        override fun run() {
            refreshLiveTelemetry()
            uiHandler.postDelayed(this, 2000L)
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* izin diperbarui */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PrefsManager(this)
        requestNotificationPermissionIfNeeded()

        val tvVersion = findViewById<TextView>(R.id.tvVersion)
        tvLiveBatteryPct = findViewById(R.id.tvLiveBatteryPct)
        tvLiveStatusBadge = findViewById(R.id.tvLiveStatusBadge)
        tvLiveCurrentMa = findViewById(R.id.tvLiveCurrentMa)
        tvLiveEstimate = findViewById(R.id.tvLiveEstimate)

        val switchService = findViewById<MaterialSwitch>(R.id.switchService)
        val switchPlugUnplug = findViewById<MaterialSwitch>(R.id.switchPlugUnplug)
        val switchPopupAlert = findViewById<MaterialSwitch>(R.id.switchPopupAlert)
        val switchTts = findViewById<MaterialSwitch>(R.id.switchTts)
        val switchBeep = findViewById<MaterialSwitch>(R.id.switchBeep)

        val rgTtsStyle = findViewById<RadioGroup>(R.id.rgTtsStyle)
        val rbStyleAnime = findViewById<RadioButton>(R.id.rbStyleAnime)
        val rbStyleNormal = findViewById<RadioButton>(R.id.rbStyleNormal)

        val tvLowLabel = findViewById<TextView>(R.id.tvLowLabel)
        val seekLow = findViewById<SeekBar>(R.id.seekLowBattery)
        val tvFullLabel = findViewById<TextView>(R.id.tvFullLabel)
        val seekFull = findViewById<SeekBar>(R.id.seekFullBattery)

        val etSlowMa = findViewById<EditText>(R.id.etSlowMa)
        val etCapacityMah = findViewById<EditText>(R.id.etCapacityMah)

        val tvQuietLabel = findViewById<TextView>(R.id.tvQuietLabel)
        val etQuietStart = findViewById<EditText>(R.id.etQuietStart)
        val etQuietEnd = findViewById<EditText>(R.id.etQuietEnd)

        val btnSave = findViewById<Button>(R.id.btnSave)
        val btnTestAnime = findViewById<Button>(R.id.btnTestAnime)
        val btnTestNormal = findViewById<Button>(R.id.btnTestNormal)
        val btnOverlayPerm = findViewById<Button>(R.id.btnOverlayPerm)
        val btnBatteryOpt = findViewById<Button>(R.id.btnBatteryOpt)

        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        tvVersion.text = "Charger Notif v${pkgInfo.versionName}"

        // Muat pengaturan tersimpan
        switchService.isChecked = prefs.isServiceEnabled
        switchPlugUnplug.isChecked = prefs.notifyPlugUnplug
        switchPopupAlert.isChecked = prefs.showPopupAlert
        switchTts.isChecked = prefs.useTts
        switchBeep.isChecked = prefs.useBeep

        if (prefs.ttsStyle == PrefsManager.STYLE_ANIME) {
            rbStyleAnime.isChecked = true
        } else {
            rbStyleNormal.isChecked = true
        }

        seekLow.progress = prefs.lowBatteryThreshold
        tvLowLabel.text = "Batas Lowbat: ${prefs.lowBatteryThreshold}%"

        seekFull.progress = prefs.fullBatteryThreshold
        tvFullLabel.text = "Batas Penuh: ${prefs.fullBatteryThreshold}%"

        etSlowMa.setText(prefs.slowChargerThresholdMa.toString())
        etCapacityMah.setText(prefs.batteryCapacityMah.toString())

        tvQuietLabel.text = "Jam Tenang: ${formatHour(prefs.quietStartHour)} - ${formatHour(prefs.quietEndHour)}"
        etQuietStart.setText(prefs.quietStartHour.toString())
        etQuietEnd.setText(prefs.quietEndHour.toString())

        seekLow.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val clamped = progress.coerceIn(5, 50)
                tvLowLabel.text = "Batas Lowbat: $clamped%"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        seekFull.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val clamped = progress.coerceIn(50, 100)
                tvFullLabel.text = "Batas Penuh: $clamped%"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        btnSave.setOnClickListener {
            val startHour = etQuietStart.text.toString().toIntOrNull()?.coerceIn(0, 23) ?: prefs.quietStartHour
            val endHour = etQuietEnd.text.toString().toIntOrNull()?.coerceIn(0, 23) ?: prefs.quietEndHour
            val slowMa = etSlowMa.text.toString().toIntOrNull()?.coerceIn(200, 5000) ?: prefs.slowChargerThresholdMa
            val capMah = etCapacityMah.text.toString().toIntOrNull()?.coerceIn(1000, 15000) ?: prefs.batteryCapacityMah

            prefs.isServiceEnabled = switchService.isChecked
            prefs.notifyPlugUnplug = switchPlugUnplug.isChecked
            prefs.showPopupAlert = switchPopupAlert.isChecked
            prefs.useTts = switchTts.isChecked
            prefs.useBeep = switchBeep.isChecked
            prefs.ttsStyle = if (rgTtsStyle.checkedRadioButtonId == R.id.rbStyleAnime) {
                PrefsManager.STYLE_ANIME
            } else {
                PrefsManager.STYLE_NORMAL
            }
            prefs.lowBatteryThreshold = seekLow.progress.coerceIn(5, 50)
            prefs.fullBatteryThreshold = seekFull.progress.coerceIn(50, 100)
            prefs.slowChargerThresholdMa = slowMa
            prefs.batteryCapacityMah = capMah
            prefs.quietStartHour = startHour
            prefs.quietEndHour = endHour

            tvQuietLabel.text = "Jam Tenang: ${formatHour(startHour)} - ${formatHour(endHour)}"

            val svcIntent = Intent(this, BatteryMonitorService::class.java)
            if (prefs.isServiceEnabled) {
                ContextCompat.startForegroundService(this, svcIntent)
            } else {
                stopService(svcIntent)
            }

            refreshLiveTelemetry()
            Toast.makeText(this, "Pengaturan disimpan & diterapkan", Toast.LENGTH_SHORT).show()
        }

        btnTestAnime.setOnClickListener {
            val testIntent = Intent(this, BatteryMonitorService::class.java).apply {
                action = BatteryMonitorService.ACTION_TEST_ANIME
            }
            ContextCompat.startForegroundService(this, testIntent)
        }

        btnTestNormal.setOnClickListener {
            val testIntent = Intent(this, BatteryMonitorService::class.java).apply {
                action = BatteryMonitorService.ACTION_TEST_NORMAL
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

    private fun refreshLiveTelemetry() {
        val telemetry = BatteryTelemetryHelper.readTelemetry(this, prefs)
        tvLiveBatteryPct.text = "${telemetry.percentage}%"

        if (telemetry.isCharging) {
            if (telemetry.isSlowCharger) {
                tvLiveStatusBadge.text = "CHARGER LEMOT"
                tvLiveStatusBadge.setTextColor(Color.parseColor("#F87171"))
            } else {
                tvLiveStatusBadge.text = "MENGISI DAYA"
                tvLiveStatusBadge.setTextColor(Color.parseColor("#4ADE80"))
            }
            tvLiveCurrentMa.text = "Arus Masuk: ${telemetry.currentMa} mA (Batas Normal: ${prefs.slowChargerThresholdMa} mA)"
            tvLiveEstimate.text = "Target ${prefs.fullBatteryThreshold}%: ${telemetry.durationText} • Selesai jam ${telemetry.finishTimeFormatted}"
        } else {
            tvLiveStatusBadge.text = "TIDAK DICAS"
            tvLiveStatusBadge.setTextColor(Color.parseColor("#38BDF8"))
            tvLiveCurrentMa.text = "Arus Keluar/Standby: ${telemetry.currentMa} mA"
            tvLiveEstimate.text = "Hubungkan charger untuk melihat estimasi selesai"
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

    private fun formatHour(hour: Int): String = String.format("%02d:00", hour)
}
