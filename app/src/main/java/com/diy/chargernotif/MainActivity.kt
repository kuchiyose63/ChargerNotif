package com.diy.chargernotif

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.materialswitch.MaterialSwitch

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* status izin otomatis diperbarui sistem */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PrefsManager(this)
        requestNotificationPermissionIfNeeded()

        val tvVersion = findViewById<TextView>(R.id.tvVersion)
        val switchService = findViewById<MaterialSwitch>(R.id.switchService)
        val tvLowLabel = findViewById<TextView>(R.id.tvLowLabel)
        val seekLow = findViewById<SeekBar>(R.id.seekLowBattery)
        val tvFullLabel = findViewById<TextView>(R.id.tvFullLabel)
        val seekFull = findViewById<SeekBar>(R.id.seekFullBattery)
        val switchPlugUnplug = findViewById<MaterialSwitch>(R.id.switchPlugUnplug)
        val switchTts = findViewById<MaterialSwitch>(R.id.switchTts)
        val tvQuietLabel = findViewById<TextView>(R.id.tvQuietLabel)
        val etQuietStart = findViewById<EditText>(R.id.etQuietStart)
        val etQuietEnd = findViewById<EditText>(R.id.etQuietEnd)
        val btnSave = findViewById<Button>(R.id.btnSave)
        val btnBatteryOpt = findViewById<Button>(R.id.btnBatteryOpt)

        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        tvVersion.text = "Charger Notif v${pkgInfo.versionName}"

        switchService.isChecked = prefs.isServiceEnabled
        seekLow.progress = prefs.lowBatteryThreshold
        tvLowLabel.text = "Batas Lowbat: ${prefs.lowBatteryThreshold}%"

        seekFull.progress = prefs.fullBatteryThreshold
        tvFullLabel.text = "Batas Penuh: ${prefs.fullBatteryThreshold}%"

        switchPlugUnplug.isChecked = prefs.notifyPlugUnplug
        switchTts.isChecked = prefs.useTts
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

            prefs.isServiceEnabled = switchService.isChecked
            prefs.lowBatteryThreshold = seekLow.progress.coerceIn(5, 50)
            prefs.fullBatteryThreshold = seekFull.progress.coerceIn(50, 100)
            prefs.notifyPlugUnplug = switchPlugUnplug.isChecked
            prefs.useTts = switchTts.isChecked
            prefs.quietStartHour = startHour
            prefs.quietEndHour = endHour

            tvQuietLabel.text = "Jam Tenang: ${formatHour(startHour)} - ${formatHour(endHour)}"

            val svcIntent = Intent(this, BatteryMonitorService::class.java)
            if (prefs.isServiceEnabled) {
                ContextCompat.startForegroundService(this, svcIntent)
            } else {
                stopService(svcIntent)
            }

            Toast.makeText(this, "Pengaturan disimpan", Toast.LENGTH_SHORT).show()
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
