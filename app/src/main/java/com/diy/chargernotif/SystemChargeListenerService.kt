package com.diy.chargernotif

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.Locale

class SystemChargeListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            activeNotifications?.forEach { inspectNotification(it) }
        } catch (_: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) {
            inspectNotification(sbn)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == "android" || pkg == "com.android.systemui" || pkg == "com.samsung.android.lool") {
            val title = sbn.notification?.extras?.getCharSequence("android.title")?.toString()?.lowercase(Locale.US) ?: ""
            if (title.contains("daya") || title.contains("charg") || title.contains("pengisian")) {
                cachedSystemChargeLabel = null
                cachedSystemIsFast = null
                lastUpdatedMs = 0L
            }
        }
    }

    private fun inspectNotification(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg != "android" && pkg != "com.android.systemui" && pkg != "com.samsung.android.lool") return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence("android.text")?.toString()?.trim().orEmpty()
        val combined = "$title $text".lowercase(Locale.US)

        val isChargingNotif = combined.contains("isi daya") ||
            combined.contains("pengisian") ||
            combined.contains("charging") ||
            combined.contains("fast charg") ||
            combined.contains("super fast")

        if (!isChargingNotif) return

        lastUpdatedMs = System.currentTimeMillis()
        when {
            combined.contains("super cepat") || combined.contains("super fast") -> {
                cachedSystemChargeLabel = "Pengisian Daya Super Cepat"
                cachedSystemIsFast = true
            }
            combined.contains("isi daya cepat") || combined.contains("fast charg") -> {
                cachedSystemChargeLabel = "Isi Daya Cepat"
                cachedSystemIsFast = true
            }
            combined.contains("kabel") || combined.contains("cable") || combined.contains("lambat") || combined.contains("slow") -> {
                cachedSystemChargeLabel = "Isi Daya Kabel / Lambat"
                cachedSystemIsFast = false
            }
            else -> {
                cachedSystemChargeLabel = title.ifBlank { "Mengisi Daya" }
                cachedSystemIsFast = false
            }
        }
    }

    companion object {
        @Volatile
        var cachedSystemChargeLabel: String? = null

        @Volatile
        var cachedSystemIsFast: Boolean? = null

        @Volatile
        var lastUpdatedMs: Long = 0L

        fun getFreshSystemChargeState(): Pair<Boolean?, String?> {
            if (System.currentTimeMillis() - lastUpdatedMs > 60_000L && lastUpdatedMs > 0L) {
                return Pair(cachedSystemIsFast, cachedSystemChargeLabel)
            }
            return Pair(cachedSystemIsFast, cachedSystemChargeLabel)
        }

        fun clearCache() {
            cachedSystemChargeLabel = null
            cachedSystemIsFast = null
            lastUpdatedMs = 0L
        }
    }
}
