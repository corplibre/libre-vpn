package info.rex.libre.vpn.expo

import android.net.VpnService
import expo.modules.kotlin.Promise
import expo.modules.kotlin.exception.CodedException
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import info.rex.libre.vpn.core.Snapshot
import info.rex.libre.vpn.core.Trigger
import info.rex.libre.vpn.core.TunnelController

/** State and actions only. Configuration content and keys never cross into JavaScript. */
class LibreTunnelModule : Module() {
  private val context get() = appContext.reactContext ?: throw CodedException("no_context")
  private val controller get() = TunnelController.get(context)
  private val listener: (Snapshot) -> Unit = { sendEvent(CHANGE, it.toMap()) }

  override fun definition() = ModuleDefinition {
    Name("LibreTunnel")
    Events(CHANGE)

    OnStartObserving { controller.addListener(listener) }
    OnStopObserving { controller.removeListener(listener) }

    /** Re-reads the managed configuration and applies it. */
    AsyncFunction("refresh") { promise: Promise ->
      controller.handle(Trigger.ConfigChanged) { promise.resolve(it.toMap()) }
    }

    /** Current state without applying anything, for polling statistics. */
    AsyncFunction("getStatus") { promise: Promise ->
      controller.snapshot { promise.resolve(it.toMap()) }
    }

    AsyncFunction("connect") { name: String, promise: Promise ->
      controller.handle(Trigger.UserConnect(name)) { promise.resolve(it.toMap()) }
    }

    AsyncFunction("disconnect") { promise: Promise ->
      controller.handle(Trigger.UserDisconnect) { promise.resolve(it.toMap()) }
    }

    /** Shows the system VPN consent dialog. Only offered when this app owns the VPN slot. */
    AsyncFunction("requestPermission") {
      val activity = appContext.currentActivity ?: throw CodedException("no_activity")
      VpnService.prepare(activity)?.let { activity.startActivityForResult(it, REQUEST_VPN) }
    }
  }

  private fun Snapshot.toMap(): Map<String, Any?> = mapOf(
    "managed" to managed,
    "slotOwner" to slotOwner.value,
    "state" to state.name.lowercase(),
    "activeTunnel" to activeTunnel,
    "selectedTunnel" to selectedTunnel,
    "error" to error,
    "needsPermission" to needsPermission,
    "alwaysOn" to alwaysOn,
    "allowSwitch" to allowSwitch,
    "allowUserDisconnect" to allowUserDisconnect,
    "tunnels" to tunnels.map { (name, protocol) -> mapOf("name" to name, "protocol" to protocol) },
    "problems" to problems.map { mapOf("tunnel" to it.tunnel, "code" to it.code) },
    // JavaScript numbers are doubles.
    "rxBytes" to stats.rxBytes.toDouble(),
    "txBytes" to stats.txBytes.toDouble(),
  )

  private companion object {
    const val CHANGE = "onChange"
    const val REQUEST_VPN = 4711
  }
}
