package com.diy.chargernotif

import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class AlertPopupActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        setContentView(R.layout.activity_alert_popup)

        val badge = intent.getStringExtra(EXTRA_BADGE) ?: "PERINGATAN BATERAI"
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Status Baterai"
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: ""
        val telemetry = intent.getStringExtra(EXTRA_TELEMETRY)

        findViewById<TextView>(R.id.tvAlertBadge).text = badge
        findViewById<TextView>(R.id.tvAlertTitle).text = title
        findViewById<TextView>(R.id.tvAlertMessage).text = message

        val tvTelemetry = findViewById<TextView>(R.id.tvAlertTelemetry)
        if (!telemetry.isNullOrBlank()) {
            tvTelemetry.visibility = View.VISIBLE
            tvTelemetry.text = telemetry
        } else {
            tvTelemetry.visibility = View.GONE
        }

        findViewById<Button>(R.id.btnDismissAlert).setOnClickListener {
            finish()
        }
    }

    companion object {
        const val EXTRA_BADGE = "extra_badge"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_MESSAGE = "extra_message"
        const val EXTRA_TELEMETRY = "extra_telemetry"
    }
}
