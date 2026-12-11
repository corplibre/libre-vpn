package info.rex.libre.vpn.wireguard

import com.wireguard.config.BadConfigException
import com.wireguard.config.Config
import com.wireguard.config.InetNetwork
import info.rex.libre.vpn.core.Engine
import info.rex.libre.vpn.core.EngineException
import info.rex.libre.vpn.core.EngineHost
import info.rex.libre.vpn.core.IpPrefix
import info.rex.libre.vpn.core.NetworkParams
import info.rex.libre.vpn.core.Profile
import info.rex.libre.vpn.core.Stats

class WireGuardEngine : Engine {
    override val protocol = "wireguard"

    override fun validate(profile: Profile): String? = try {
        val config = parse(profile)
        when {
            config.getInterface().addresses.isEmpty() -> "bad_config:missing_address"
            config.peers.isEmpty() -> "bad_config:missing_peer"
            else -> null
        }
    } catch (e: BadConfigException) {
        // Enum names only: the offending text may be a key.
        "bad_config:${e.section.name}:${e.location.name}:${e.reason.name}".lowercase()
    } catch (_: Exception) {
        "bad_config"
    }

    override fun start(profile: Profile, host: EngineHost): Engine.Session {
        val config = parse(profile)
        resolveEndpoints(config)
        val settings = config.toWgUserspaceString()
        val tunFd = host.establish(networkParams(config))
        val handle = WgGo.wgTurnOn(INTERFACE_NAME, tunFd, settings)
        if (handle < 0) throw EngineException("wireguard_start_failed")
        host.protect(WgGo.wgGetSocketV4(handle))
        host.protect(WgGo.wgGetSocketV6(handle))
        return Session(handle)
    }

    private fun parse(profile: Profile): Config = Config.parse(profile.config.byteInputStream())

    private fun resolveEndpoints(config: Config) {
        for (peer in config.peers) {
            val endpoint = peer.endpoint.orElse(null) ?: continue
            var attempts = 0
            while (!endpoint.resolved.isPresent) {
                if (++attempts >= DNS_ATTEMPTS) throw EngineException("endpoint_not_resolved")
                Thread.sleep(1000)
            }
        }
    }

    private class Session(private val handle: Int) : Engine.Session {
        override fun stop() = WgGo.wgTurnOff(handle)

        override fun stats(): Stats = WgGo.wgGetConfig(handle)?.let(::parseStats) ?: Stats()
    }

    private companion object {
        const val INTERFACE_NAME = "libre0"
        const val DNS_ATTEMPTS = 5
    }
}

internal fun networkParams(config: Config): NetworkParams {
    fun InetNetwork.toPrefix() = IpPrefix(address.hostAddress!!, mask)
    val wgInterface = config.getInterface()
    val routes = config.peers.flatMap { it.allowedIps }.map { it.toPrefix() }
    return NetworkParams(
        addresses = wgInterface.addresses.map { it.toPrefix() },
        routes = routes,
        dnsServers = wgInterface.dnsServers.map { it.hostAddress!! },
        searchDomains = wgInterface.dnsSearchDomains.toList(),
        mtu = wgInterface.mtu.orElse(1280),
        includedApps = wgInterface.includedApplications.toList(),
        excludedApps = wgInterface.excludedApplications.toList(),
        // Same rule as the official app: a single peer taking the default route blocks the rest.
        fullTunnel = config.peers.size == 1 && routes.any { it.length == 0 },
    )
}

/** Sums the traffic of all peers and keeps the most recent handshake. */
internal fun parseStats(uapi: String): Stats {
    var rx = 0L
    var tx = 0L
    var handshake = 0L
    for (line in uapi.lineSequence()) {
        val value = line.substringAfter('=').toLongOrNull() ?: continue
        when (line.substringBefore('=')) {
            "rx_bytes" -> rx += value
            "tx_bytes" -> tx += value
            "last_handshake_time_sec" -> handshake = maxOf(handshake, value * 1000)
        }
    }
    return Stats(rx, tx, handshake)
}
