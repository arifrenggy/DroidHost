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
    /** Structured device facts for the dashboard UI. */
    data class Snapshot(
        val model: String,
        val androidVersion: String,
        val abi: String,
        val ramTotal: String,
        val ramAvailable: String,
        val storageAvailable: String,
        val batteryPercent: Int?,
        val batteryState: String,
        val batteryTemperatureC: Float?,
        val batteryOptimizationIgnored: Boolean,
        val nativeLibraryDir: String,
    ) {
        val batteryLabel: String
            get() = if (batteryPercent != null) "$batteryPercent%, $batteryState" else "unavailable"

        val temperatureLabel: String
            get() = batteryTemperatureC?.let { String.format(Locale.US, "%.1f °C", it) }
                ?: "unavailable"

        /** True when the phone should charge/cool before long tests. */
        val batteryNeedsCare: Boolean
            get() = (batteryPercent != null && batteryPercent < 20 && batteryState == "discharging") ||
                (batteryTemperatureC != null && batteryTemperatureC >= 40f)
    }

    fun snapshot(context: Context): Snapshot {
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

        return Snapshot(
            model = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            abi = Build.SUPPORTED_ABIS.joinToString(),
            ramTotal = formatBytes(memory.totalMem),
            ramAvailable = formatBytes(memory.availMem),
            storageAvailable = formatBytes(stat.availableBytes),
            batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else null,
            batteryState = when (status) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
                BatteryManager.BATTERY_STATUS_FULL -> "full"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not charging"
                else -> "unknown"
            },
            batteryTemperatureC = if (temperatureTenths != Int.MIN_VALUE) {
                temperatureTenths / 10f
            } else {
                null
            },
            batteryOptimizationIgnored = ignoringBatteryOptimization,
            nativeLibraryDir = context.applicationInfo.nativeLibraryDir,
        )
    }

    fun collect(context: Context): String {
        val s = snapshot(context)
        return buildString {
            appendLine("Model: ${s.model}")
            appendLine("Android: ${s.androidVersion}")
            appendLine("ABI: ${s.abi}")
            appendLine("RAM total: ${s.ramTotal}")
            appendLine("RAM available: ${s.ramAvailable}")
            appendLine("Storage available: ${s.storageAvailable}")
            appendLine("Battery: ${s.batteryLabel}")
            appendLine("Battery temperature: ${s.temperatureLabel}")
            appendLine("Battery optimization ignored: ${s.batteryOptimizationIgnored}")
            appendLine("Native library dir: ${s.nativeLibraryDir}")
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
