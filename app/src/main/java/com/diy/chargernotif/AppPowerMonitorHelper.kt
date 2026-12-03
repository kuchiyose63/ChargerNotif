package com.diy.chargernotif

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import java.util.Locale
import kotlin.math.roundToInt

data class AppBatteryUsageItem(
    val packageName: String,
    val appName: String,
    val icon: Drawable?,
    val activeMinutes: Int,
    val estimatedSharePct: Double,
    val statusTag: String
)

object AppPowerMonitorHelper {

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun getTopBatteryConsumingApps(context: Context, limit: Int = 8): List<AppBatteryUsageItem> {
        if (!hasUsageStatsPermission(context)) return emptyList()

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val pm = context.packageManager
        val now = System.currentTimeMillis()
        // Ambil aktivitas 6 jam terakhir untuk membaca pemakaian daya terkini
        val startTime = now - (6L * 60L * 60L * 1000L)

        val statsList = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, now)
            ?: return emptyList()

        val aggregatedMs = HashMap<String, Long>()
        val lastUsedMap = HashMap<String, Long>()

        for (stat in statsList) {
            val pkg = stat.packageName ?: continue
            if (pkg == context.packageName) continue
            val fgTime = stat.totalTimeInForeground
            if (fgTime <= 0L) continue

            aggregatedMs[pkg] = (aggregatedMs[pkg] ?: 0L) + fgTime
            val prevLast = lastUsedMap[pkg] ?: 0L
            if (stat.lastTimeUsed > prevLast) {
                lastUsedMap[pkg] = stat.lastTimeUsed
            }
        }

        if (aggregatedMs.isEmpty()) return emptyList()

        val totalAllMs = aggregatedMs.values.sum().coerceAtLeast(1L)
        val sortedEntries = aggregatedMs.entries
            .sortedByDescending { it.value }
            .take(limit * 2)

        val results = ArrayList<AppBatteryUsageItem>(limit)
        for ((pkg, fgMs) in sortedEntries) {
            if (results.size >= limit) break

            val appInfo = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
            } catch (_: Exception) {
                null
            } ?: continue

            // Lewati paket sistem inti tanpa launcher kecuali aplikasi pengguna/sosmed/game
            val isSystemCore = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                pm.getLaunchIntentForPackage(pkg) == null
            if (isSystemCore) continue

            val label = pm.getApplicationLabel(appInfo).toString()
            val icon = try {
                pm.getApplicationIcon(appInfo)
            } catch (_: Exception) {
                null
            }

            val mins = (fgMs / 60_000.0).roundToInt().coerceAtLeast(1)
            val sharePct = (fgMs.toDouble() / totalAllMs.toDouble()) * 100.0
            val lastUsed = lastUsedMap[pkg] ?: 0L
            val isRecent = (now - lastUsed) <= (10L * 60L * 1000L)
            val statusTag = if (isRecent) "Aktif / Latar Belakang" else "Tidur / Idle"

            results.add(
                AppBatteryUsageItem(
                    packageName = pkg,
                    appName = label,
                    icon = icon,
                    activeMinutes = mins,
                    estimatedSharePct = sharePct,
                    statusTag = statusTag
                )
            )
        }

        return results
    }

    fun trySoftKillBackground(context: Context, packageName: String) {
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.killBackgroundProcesses(packageName)
        } catch (_: Exception) {
        }
    }

    fun formatUsageSubtitle(item: AppBatteryUsageItem): String {
        val pctStr = String.format(Locale.US, "%.1f%%", item.estimatedSharePct)
        return "Beban Daya: ~$pctStr • Aktif ${item.activeMinutes} mnt (${item.statusTag})"
    }
}
