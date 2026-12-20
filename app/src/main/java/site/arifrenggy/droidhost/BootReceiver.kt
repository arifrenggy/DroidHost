package site.arifrenggy.droidhost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restart recovery (step 0.8). BOOT_COMPLETED arrives after the user
 * unlocks the phone, so the rootfs in credential-encrypted storage is
 * readable by then.
 *
 * Only a web server that was running before the restart (user intent
 * still "desired") is restored. A server the user deliberately
 * stopped stays stopped. The outcome is recorded for the dashboard.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val supported = intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (!supported) return
        if (!ServerState.isAutostartEnabled(context)) {
            ServerState.setRecoveryResult(
                context,
                "Not restored after restart: auto-start is turned off.",
            )
            SupervisorLog.append(
                context,
                "Boot: auto-start off, nothing restored.",
            )
            return
        }
        if (!ServerState.isWebDesired(context)) {
            ServerState.setRecoveryResult(
                context,
                "Not restored after restart: web server was stopped " +
                    "by you before the restart.",
            )
            SupervisorLog.append(
                context,
                "Boot: web server was deliberately stopped, not restoring.",
            )
            return
        }
        if (!RootfsManager.isInstalled(context)) {
            ServerState.setRecoveryResult(
                context,
                "Recovery failed after restart: Ubuntu is not installed.",
            )
            SupervisorLog.append(
                context,
                "Boot: web desired but Ubuntu not installed.",
            )
            return
        }
        ServerForegroundService.startWebRecovery(context)
    }
}
