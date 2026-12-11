package info.rex.libre.vpn.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Applies `auto_connect` after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val result = goAsync()
        TunnelController.get(context).handle(Trigger.Boot) { result.finish() }
    }
}
