package site.arifrenggy.droidhost

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import java.util.Locale

object DeviceInfo {
    fun collect(context: Context): String {
        val activityManager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { activityManager?.getMemoryInfo(it) }
        val stat = StatFs(Environment.getDataDirectory().path)
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val temperatureTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?: Int.MIN_VALUE
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val powerManager = context.getSystemService(PowerManager::class.java)
        val ignoringBatteryOptimization =
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false

        val batteryPercent = if (level >= 0 && scale > 0) {
            String.format(Locale.US, "%.0f%%", level * 100f / scale)
        } else {
            "unavailable"
        }
        val temperature = if (temperatureTenths != Int.MIN_VALUE) {
            String.format(Locale.US, "%.1f °C", temperatureTenths / 10f)
        } else {
            "unavailable"
        }
        val charging = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not charging"
            else -> "unknown"
        }

        return buildString {
            appendLine("Model: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("RAM total: ${formatBytes(memory.totalMem)}")
            appendLine("RAM available: ${formatBytes(memory.availMem)}")
            appendLine("Storage available: ${formatBytes(stat.availableBytes)}")
            appendLine("Battery: $batteryPercent, $charging")
            appendLine("Battery temperature: $temperature")
            appendLine("Battery optimization ignored: $ignoringBatteryOptimization")
            appendLine("Native library dir: ${context.applicationInfo.nativeLibraryDir}")
        }.trimEnd()
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KiB", "MiB", "GiB", "TiB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return String.format(Locale.US, "%.2f %s", value, units[unit])
    }
}
