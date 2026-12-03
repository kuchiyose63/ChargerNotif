package com.diy.chargernotif

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class AlertPopupActivity : AppCompatActivity() {

    private val autoCloseHandler = Handler(Looper.getMainLooper())
    private var isCloseReceiverRegistered = false

    private val closePopupRunnable = Runnable {
        if (!isFinishing) {
            finish()
        }
    }

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_CLOSE_POPUP && !isFinishing) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setFinishOnTouchOutside(false)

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

        ContextCompat.registerReceiver(
            this,
            closeReceiver,
            IntentFilter(ACTION_CLOSE_POPUP),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isCloseReceiverRegistered = true

        val eventType = intent.getStringExtra(EXTRA_EVENT_TYPE) ?: EVENT_LOW_BATTERY
        val shortTitle = intent.getStringExtra(EXTRA_TITLE) ?: "Lowbat 15%!!"
        val autoCloseMs = intent.getLongExtra(EXTRA_AUTO_CLOSE_MS, 0L)

        val mascotState = when (eventType) {
            EVENT_UNPLUGGED -> MascotState.UNPLUGGED
            EVENT_SLOW_CHARGER -> MascotState.SLOW_CHARGER
            EVENT_FULL_BATTERY -> MascotState.FULL_BATTERY
            EVENT_CHARGING -> MascotState.CHARGING
            else -> MascotState.LOW_BATTERY
        }

        val accentColor = when (mascotState) {
            MascotState.LOW_BATTERY -> Color.parseColor("#EF4444")
            MascotState.UNPLUGGED -> Color.parseColor("#F97316")
            MascotState.SLOW_CHARGER -> Color.parseColor("#F59E0B")
            MascotState.FULL_BATTERY -> Color.parseColor("#22C55E")
            MascotState.CHARGING -> Color.parseColor("#38BDF8")
        }

        val rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }

        val floatingColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 0f
            scaleX = 0.85f
            scaleY = 0.85f
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }

        val density = resources.displayMetrics.density
        val mascotSizePx = (165 * density).toInt()
        val mascotView = AndroidMascotView(this).apply {
            layoutParams = LinearLayout.LayoutParams(mascotSizePx, mascotSizePx)
            setMascotState(mascotState)
        }

        val pillContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                (20 * density).toInt(),
                (10 * density).toInt(),
                (10 * density).toInt(),
                (10 * density).toInt()
            )
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6111827"))
                cornerRadius = 999f
                setStroke((1.5f * density).toInt(), Color.parseColor("#33FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (-8 * density).toInt()
            }
        }

        val titleTv = TextView(this).apply {
            text = shortTitle
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, (16 * density).toInt(), 0)
        }

        val closeBtn = Button(this).apply {
            text = "Tutup"
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            minimumHeight = 0
            minimumWidth = 0
            setPadding(
                (18 * density).toInt(),
                (8 * density).toInt(),
                (18 * density).toInt(),
                (8 * density).toInt()
            )
            background = GradientDrawable().apply {
                setColor(accentColor)
                cornerRadius = 999f
            }
            setOnClickListener {
                stopVoiceAndClose()
            }
        }

        pillContainer.addView(titleTv)
        pillContainer.addView(closeBtn)

        floatingColumn.addView(mascotView)
        floatingColumn.addView(pillContainer)
        rootFrame.addView(floatingColumn)
        setContentView(rootFrame)

        floatingColumn.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(320L)
            .setInterpolator(OvershootInterpolator(1.12f))
            .start()

        if (autoCloseMs > 0L) {
            autoCloseHandler.postDelayed(closePopupRunnable, autoCloseMs)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        autoCloseHandler.removeCallbacks(closePopupRunnable)
        val autoCloseMs = intent.getLongExtra(EXTRA_AUTO_CLOSE_MS, 0L)
        if (autoCloseMs > 0L) {
            autoCloseHandler.postDelayed(closePopupRunnable, autoCloseMs)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            stopVoiceAndClose()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Wajib menekan tombol Tutup atau tombol Volume
    }

    override fun onDestroy() {
        autoCloseHandler.removeCallbacks(closePopupRunnable)
        if (isCloseReceiverRegistered) {
            unregisterReceiver(closeReceiver)
            isCloseReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun stopVoiceAndClose() {
        val stopBroadcast = Intent(BatteryMonitorService.ACTION_STOP_VOICE).apply {
            setPackage(packageName)
        }
        sendBroadcast(stopBroadcast)
        finish()
    }

    companion object {
        const val ACTION_CLOSE_POPUP = "com.diy.chargernotif.ACTION_CLOSE_POPUP"
        const val EXTRA_EVENT_TYPE = "extra_event_type"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_AUTO_CLOSE_MS = "extra_auto_close_ms"

        const val EVENT_LOW_BATTERY = "low_battery"
        const val EVENT_UNPLUGGED = "unplugged"
        const val EVENT_SLOW_CHARGER = "slow_charger"
        const val EVENT_FULL_BATTERY = "full_battery"
        const val EVENT_CHARGING = "charging"
    }
}
