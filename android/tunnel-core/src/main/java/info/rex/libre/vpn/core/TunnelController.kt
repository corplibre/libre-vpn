package info.rex.libre.vpn.core

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.util.Log
import java.util.ServiceLoader
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class TunnelState { DISCONNECTED, CONNECTING, CONNECTED, FAILED }

/** Everything a UI may know. Contains no configuration content. */
data class Snapshot(
    val managed: Boolean,
    val slotOwner: SlotOwner,
    val state: TunnelState,
    val activeTunnel: String?,
    val selectedTunnel: String?,
    val error: String?,
    val needsPermission: Boolean,
    val alwaysOn: Boolean,
    val allowSwitch: Boolean,
    val allowUserDisconnect: Boolean,
    val tunnels: List<Pair<String, String>>,
    val problems: List<Problem>,
    val stats: Stats,
)

/**
 * Owns the single tunnel of the app. All changes run on one thread.
 * Re-reads the managed configuration on every change and at every entry point.
 */
class TunnelController private constructor(private val context: Context) {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "libre-vpn-controller") }
    private val engines: Map<String, Engine> by lazy {
        ServiceLoader.load(Engine::class.java, Engine::class.java.classLoader).associateBy { it.protocol }
    }
    private val store = ProfileStore(context)
    private val listeners = CopyOnWriteArraySet<(Snapshot) -> Unit>()

    private var stored = store.load()
    private var config = ManagedConfig.parse(emptyMap(), ::validate)
    private var running: Profile? = null
    private var session: Engine.Session? = null
    private var state = TunnelState.DISCONNECTED
    private var error: String? = null
    private var needsPermission = false

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                handle(Trigger.ConfigChanged)
            }
        }
        // Delivered only to receivers registered at run time, not to the manifest.
        val filter = IntentFilter(Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
    }

    fun addListener(listener: (Snapshot) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (Snapshot) -> Unit) {
        listeners.remove(listener)
    }

    /** Re-reads the configuration and does what [trigger] and policy call for. */
    fun handle(trigger: Trigger, done: (Snapshot) -> Unit = {}) {
        worker.execute {
            try {
                apply(trigger)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to handle ${trigger.javaClass.simpleName}", e)
                fail("internal_error")
            }
            done(publish())
        }
    }

    fun snapshot(done: (Snapshot) -> Unit) {
        worker.execute { done(buildSnapshot()) }
    }

    /** The system or another app took the VPN away. Do not fight for it. */
    internal fun onRevoked() {
        worker.execute {
            stopSession()
            fail("revoked")
            LibreVpnService.stop()
            publish()
        }
    }

    internal fun onServiceDestroyed() {
        worker.execute {
            if (session != null) {
                stopSession()
                state = TunnelState.DISCONNECTED
                publish()
            }
        }
    }

    private fun apply(trigger: Trigger) {
        config = ManagedConfig.parse(readRestrictions(context), ::validate)
        config.problems.forEach { Log.w(TAG, "Managed configuration: ${it.code} (${it.tunnel ?: "-"})") }
        var next = stored.copy(profiles = mergeProfiles(stored.profiles, config))
        when (trigger) {
            is Trigger.UserConnect -> next = next.copy(userDisconnected = false)
            Trigger.Boot, Trigger.AlwaysOn -> next = next.copy(userDisconnected = false)
            else -> {}
        }
        save(next)

        val situation = Situation(
            config, stored.profiles, running, stored.userChoice, stored.userDisconnected, alwaysOn(),
        )
        val action = decide(situation, trigger)
        Log.i(
            TAG,
            "${trigger.javaClass.simpleName}: ${action.javaClass.simpleName} " +
                "(tunnels=${stored.profiles.size}, managed=${config.managed}, alwaysOn=${situation.alwaysOn})",
        )
        when (action) {
            is Action.Start -> {
                if (trigger is Trigger.UserConnect) save(stored.copy(userChoice = trigger.name))
                start(action.profile)
            }
            is Action.Stop -> {
                if (action.reason == "user") save(stored.copy(userDisconnected = true))
                stop(keepService = action.reason != "user" && alwaysOn())
            }
            is Action.Reject -> {
                Log.w(TAG, "Rejected: ${action.reason}")
                error = action.reason
            }
            Action.Keep -> {
                // Drop errors about a configuration that is no longer there.
                if (session == null && stored.profiles.isEmpty()) {
                    state = TunnelState.DISCONNECTED
                    error = null
                }
                needsPermission = needsPermission && permissionMissing()
            }
        }
    }

    private fun alwaysOn() = LibreVpnService.alwaysOn(tunnelUp = session != null)

    private fun permissionMissing(): Boolean =
        config.slotOwner == SlotOwner.VPN_APP && VpnService.prepare(context) != null

    private fun start(profile: Profile) {
        // Only reached when this app owns the slot: prepare() alone can take it from another app.
        needsPermission = VpnService.prepare(context) != null
        if (needsPermission) {
            Log.w(TAG, "Waiting for the user to allow the VPN")
            state = TunnelState.DISCONNECTED
            error = null
            return
        }
        val engine = engines[profile.protocol] ?: return fail("unsupported_protocol")
        state = TunnelState.CONNECTING
        error = null
        publish()
        var host: Host? = null
        try {
            val service = LibreVpnService.obtain(context)
            // The new interface replaces the old one, so the old engine is stopped afterwards
            // and traffic does not leave the VPN in between.
            val next = engine.start(profile, Host(service, profile).also { host = it })
            session?.stop()
            session = next
            running = profile
            state = TunnelState.CONNECTED
            Log.i(TAG, "Connected: ${profile.name}")
        } catch (e: Exception) {
            val code = (e as? EngineException)?.code ?: "start_failed"
            Log.e(TAG, "Could not connect ${profile.name}: $code", e)
            // Keep the previous tunnel, unless the new interface has already replaced it.
            if (host?.established == true) stopSession()
            if (session != null) {
                state = TunnelState.CONNECTED
                error = code
            } else {
                fail(code)
            }
        }
    }

    private fun stop(keepService: Boolean) {
        stopSession()
        state = TunnelState.DISCONNECTED
        error = null
        if (!keepService) LibreVpnService.stop()
    }

    private fun stopSession() {
        session?.stop()
        session = null
        running = null
    }

    private fun fail(code: String) {
        state = TunnelState.FAILED
        error = code
    }

    private fun save(next: StoredState) {
        if (next != stored) {
            stored = next
            store.save(next)
        }
    }

    private fun validate(profile: Profile): String? {
        val engine = engines[profile.protocol] ?: return "unsupported_protocol"
        return engine.validate(profile)
    }

    private fun buildSnapshot() = Snapshot(
        managed = config.managed,
        slotOwner = config.slotOwner,
        state = state,
        activeTunnel = running?.name,
        selectedTunnel = selectProfile(config, stored.profiles, stored.userChoice)?.name,
        error = error,
        needsPermission = needsPermission,
        alwaysOn = alwaysOn(),
        allowSwitch = config.allowSwitch,
        allowUserDisconnect = config.allowUserDisconnect,
        tunnels = stored.profiles.map { it.name to it.protocol },
        problems = config.problems,
        stats = session?.stats() ?: Stats(),
    )

    private fun publish(): Snapshot {
        val snapshot = buildSnapshot()
        listeners.forEach { it(snapshot) }
        return snapshot
    }

    private class Host(private val service: LibreVpnService, private val profile: Profile) : EngineHost {
        var established = false
            private set

        override fun establish(params: NetworkParams): Int {
            val effective = params.restrictedBy(profile)
            val builder = service.newBuilder()
            builder.setSession(profile.name)
            effective.addresses.forEach { builder.addAddress(it.address, it.length) }
            effective.routes.forEach { builder.addRoute(it.address, it.length) }
            effective.dnsServers.forEach { builder.addDnsServer(it) }
            effective.searchDomains.forEach { builder.addSearchDomain(it) }
            if (effective.includedApps.isNotEmpty()) {
                val added = effective.includedApps.count { addIfInstalled { builder.addAllowedApplication(it) } }
                // With no allowed app left, Android would send every app into the tunnel.
                if (added == 0) throw EngineException("allowed_apps_not_installed")
            } else {
                effective.excludedApps.forEach { addIfInstalled { builder.addDisallowedApplication(it) } }
            }
            if (!effective.fullTunnel) {
                builder.allowFamily(android.system.OsConstants.AF_INET)
                builder.allowFamily(android.system.OsConstants.AF_INET6)
            }
            builder.setMtu(effective.mtu)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
            service.setUnderlyingNetworks(null)
            builder.setBlocking(true)
            val descriptor = builder.establish() ?: throw EngineException("tun_creation_failed")
            established = true
            return descriptor.detachFd()
        }

        override fun protect(socketFd: Int): Boolean = service.protect(socketFd)

        private fun addIfInstalled(add: () -> Unit): Boolean = try {
            add()
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    companion object {
        private const val TAG = "LibreVpn/Controller"

        // Holds the application context only.
        @SuppressLint("StaticFieldLeak")
        private var instance: TunnelController? = null

        @Synchronized
        fun get(context: Context): TunnelController =
            instance ?: TunnelController(context.applicationContext).also { instance = it }

        /** How long to wait for the system to create the service. */
        internal val SERVICE_TIMEOUT = TimeUnit.SECONDS.toMillis(5)
    }
}
