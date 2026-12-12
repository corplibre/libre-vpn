package info.rex.libre.vpn.wireguard

import info.rex.libre.vpn.core.Profile
import info.rex.libre.vpn.core.ledger.TunnelAssignment

/**
 * The profile for a ledger assignment. [assignment] has been checked by
 * [info.rex.libre.vpn.core.ledger.TunnelItem.parse], so no value can add lines of its own.
 */
fun ledgerProfile(assignment: TunnelAssignment, privateKey: String): Profile {
    val config = buildString {
        appendLine("[Interface]")
        appendLine("PrivateKey = $privateKey")
        appendLine("Address = ${assignment.addresses.joinToString()}")
        if (assignment.dns.isNotEmpty()) appendLine("DNS = ${assignment.dns.joinToString()}")
        assignment.mtu?.let { appendLine("MTU = $it") }
        appendLine("[Peer]")
        appendLine("PublicKey = ${assignment.serverPublicKey}")
        appendLine("Endpoint = ${assignment.endpoint}")
        appendLine("AllowedIPs = ${assignment.routes.joinToString()}")
        assignment.keepaliveSeconds?.let { appendLine("PersistentKeepalive = $it") }
    }
    return Profile(assignment.name, "wireguard", config, apps = assignment.apps)
}
