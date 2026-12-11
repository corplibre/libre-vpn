package info.rex.libre.vpn.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.util.Log
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * The one VPN service of the app, shared by all engines.
 * As the always-on VPN it stays running even without a tunnel, so that a configuration
 * delivered later is picked up without anyone opening the app.
 */
class LibreVpnService : VpnService() {
    override fun onCreate() {
        super.onCreate()
        synchronized(lock) { instance.complete(this) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        val bySystem = intent == null || intent.action != ACTION_INTERNAL
        if (bySystem) {
            Log.i(TAG, "Started by the system (always-on VPN)")
            systemWantsVpn = true
            TunnelController.get(this).handle(Trigger.AlwaysOn)
        }
        return START_STICKY
    }

    override fun onRevoke() {
        TunnelController.get(this).onRevoked()
        super.onRevoke()
    }

    override fun onDestroy() {
        synchronized(lock) {
            instance = CompletableFuture()
            systemWantsVpn = false
        }
        TunnelController.get(this).onServiceDestroyed()
        super.onDestroy()
    }

    internal fun newBuilder(): Builder = Builder()

    private fun goForeground() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not run in the foreground", e)
        }
    }

    private fun notification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.libre_vpn_channel), NotificationManager.IMPORTANCE_LOW)
            )
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setContentIntent(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        return builder
            .setContentTitle(getString(R.string.libre_vpn_notification))
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "LibreVpn/Service"
        private const val ACTION_INTERNAL = "info.rex.libre.vpn.START"
        private const val CHANNEL = "libre_vpn"
        private const val NOTIFICATION_ID = 1

        private val lock = Any()
        private var instance = CompletableFuture<LibreVpnService>()

        @Volatile
        private var systemWantsVpn = false

        /**
         * Whether the system runs this app as the always-on VPN.
         *
         * [VpnService.isAlwaysOn] is only meaningful while a tunnel is established and answers
         * false otherwise. So without a tunnel the last known answer stands, starting with the
         * fact that the system started the service.
         */
        internal fun alwaysOn(tunnelUp: Boolean): Boolean {
            val service = synchronized(lock) { instance }.getNow(null) ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (service.isAlwaysOn) systemWantsVpn = true else if (tunnelUp) systemWantsVpn = false
            }
            return systemWantsVpn
        }

        /** Returns the running service, starting it if needed. Must not be called on the main thread. */
        internal fun obtain(context: Context): LibreVpnService {
            val pending = synchronized(lock) { instance }
            val intent = Intent(context, LibreVpnService::class.java).setAction(ACTION_INTERNAL)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            return pending.get(TunnelController.SERVICE_TIMEOUT, TimeUnit.MILLISECONDS)
        }

        internal fun stop() {
            synchronized(lock) { instance }.getNow(null)?.stopSelf()
        }
    }
}
