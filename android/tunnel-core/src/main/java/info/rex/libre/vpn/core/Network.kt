package info.rex.libre.vpn.core

import java.net.InetAddress

/** An address with a prefix length, such as `10.0.0.0/8` or `fd00::/64`. */
data class IpPrefix(val address: String, val length: Int) {
    override fun toString() = "$address/$length"

    companion object {
        private val IPV4 = Regex("""((25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(25[0-5]|2[0-4]\d|1?\d?\d)""")
        private val IPV6_CHARS = Regex("""[0-9a-fA-F:.]+""")

        /** Parses a prefix without ever doing a DNS lookup. Returns null if it is not one. */
        fun parse(text: String): IpPrefix? {
            val parts = text.trim().split('/')
            if (parts.size != 2) return null
            val (address, lengthText) = parts
            val length = lengthText.toIntOrNull() ?: return null
            val max = when {
                IPV4.matches(address) -> 32
                address.contains(':') && IPV6_CHARS.matches(address) -> try {
                    InetAddress.getByName(address)
                    128
                } catch (_: Exception) {
                    return null
                }
                else -> return null
            }
            return if (length in 0..max) IpPrefix(address, length) else null
        }
    }
}

/** What an engine wants the VPN interface to look like. */
data class NetworkParams(
    val addresses: List<IpPrefix>,
    val routes: List<IpPrefix>,
    val dnsServers: List<String> = emptyList(),
    val searchDomains: List<String> = emptyList(),
    val mtu: Int = 1280,
    val includedApps: List<String> = emptyList(),
    val excludedApps: List<String> = emptyList(),
    /** When true, an address family without a route is blocked instead of bypassing the VPN. */
    val fullTunnel: Boolean = false,
)

/** The administrator's restrictions win over whatever the configuration or the server says. */
fun NetworkParams.restrictedBy(profile: Profile): NetworkParams {
    var result = this
    if (profile.routes.isNotEmpty()) {
        val routes = profile.routes.mapNotNull(IpPrefix::parse)
        result = result.copy(routes = routes, fullTunnel = routes.any { it.length == 0 })
    }
    if (profile.apps.isNotEmpty()) {
        result = result.copy(includedApps = profile.apps, excludedApps = emptyList())
    }
    return result
}
