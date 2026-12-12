package info.rex.libre.vpn.core.ledger

import info.rex.libre.vpn.core.IpPrefix
import info.rex.libre.vpn.core.ManagedConfig
import info.rex.libre.vpn.core.SlotOwner
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Everything needed for one tunnel except the private key, which never leaves the device. */
data class TunnelAssignment(
    val name: String,
    val endpoint: String,
    val serverPublicKey: String,
    val addresses: List<String>,
    val dns: List<String>,
    val routes: List<String>,
    val apps: List<String>,
    val keepaliveSeconds: Int?,
    val mtu: Int?,
)

enum class TunnelStatus { PENDING, ACTIVE, REVOKED, NONE }

/** The `tunnel` policy item a ledger server hands to a device. */
sealed interface TunnelItem {
    /**
     * @param assignment present only when [status] is [TunnelStatus.ACTIVE]
     * @param publicKey the device key the server has on record
     * @param behaviour settings named like the managed configuration keys, such as `auto_connect`
     */
    data class Readable(
        val status: TunnelStatus,
        val assignment: TunnelAssignment?,
        val publicKey: String?,
        val behaviour: Map<String, Any?>,
    ) : TunnelItem

    /** Nothing is connected from an item this version cannot read. [code] is safe to report. */
    data class Unusable(val code: String) : TunnelItem

    companion object {
        private val KEY = Regex("[A-Za-z0-9+/]{43}=")
        private val ENDPOINT = Regex("""([A-Za-z0-9.-]+|\[[0-9a-fA-F:.]+]):(\d{1,5})""")
        private val PACKAGE = Regex("[A-Za-z0-9_.]+")

        private val BEHAVIOUR = listOf(
            ManagedConfig.AUTO_CONNECT, ManagedConfig.ALLOW_SWITCH, ManagedConfig.ALLOW_USER_DISCONNECT,
            ManagedConfig.ALLOW_USER_PROFILES, ManagedConfig.SLOT_OWNER,
        )

        private class Invalid(val field: String) : Exception()

        fun parse(text: String): TunnelItem = try {
            read(JSONObject(text))
        } catch (e: Invalid) {
            Unusable("invalid_item:${e.field}")
        } catch (_: JSONException) {
            Unusable("invalid_item")
        }

        private fun read(json: JSONObject): TunnelItem {
            if (json.opt("type") != "tunnel") return Unusable("unknown_type")
            if (json.opt("version") != 1) return Unusable("unknown_version")
            val status = TunnelStatus.entries.firstOrNull { it.name.lowercase() == json.opt("status") }
                ?: return Unusable("unknown_status")
            val behaviour = BEHAVIOUR.filter { json.has(it) }.associateWith { json.get(it) }
            val publicKey = json.optJSONObject("key")?.opt("public_key") as? String
            if (status != TunnelStatus.ACTIVE) return Readable(status, null, publicKey, behaviour)
            if (json.opt("method") != "wireguard") return Unusable("unknown_method")

            fun check(ok: Boolean, field: String) {
                if (!ok) throw Invalid(field)
            }

            val gateway = json.getJSONObject("gateway")
            val self = json.getJSONObject("self")
            val endpoint = gateway.getString("endpoint")
            val port = ENDPOINT.matchEntire(endpoint)?.groupValues?.get(2)?.toInt()
            check(port != null && port in 1..65535, "gateway.endpoint")
            val serverKey = gateway.getString("public_key")
            check(KEY.matches(serverKey), "gateway.public_key")

            val addresses = self.getJSONArray("address").strings()
            check(addresses.isNotEmpty() && addresses.all { IpPrefix.parse(it) != null }, "self.address")
            val dns = self.optJSONArray("dns")?.strings().orEmpty()
            check(dns.all { IpPrefix.parse("$it/${if (':' in it) 128 else 32}") != null }, "self.dns")
            // The default route belongs to no ledger tunnel; the server refuses to store it too.
            val routes = json.getJSONArray("routes").strings()
            check(routes.isNotEmpty() && routes.all { (IpPrefix.parse(it)?.length ?: 0) > 0 }, "routes")
            val apps = json.optJSONArray("apps")?.strings().orEmpty()
            check(apps.all(PACKAGE::matches), "apps")

            fun number(key: String, range: IntRange): Int? {
                if (!json.has(key)) return null
                val value = json.get(key) as? Int
                check(value != null && value in range, key)
                return value
            }

            val assignment = TunnelAssignment(
                name = json.optString("name").trim().ifEmpty { "network" },
                endpoint = endpoint,
                serverPublicKey = serverKey,
                addresses = addresses,
                dns = dns,
                routes = routes,
                apps = apps,
                keepaliveSeconds = number("keepalive_s", 0..65535),
                mtu = number("mtu", 576..65535),
            )
            return Readable(status, assignment, publicKey, behaviour)
        }

        private fun JSONArray.strings() = (0 until length()).map { get(it) as? String ?: throw Invalid("list") }
    }
}

/**
 * The behaviour in effect on a device registered with a ledger: the ledger's settings alone,
 * except that a managed configuration telling the app to keep away from the VPN always counts.
 */
fun ledgerConfig(behaviour: Map<String, Any?>, delivered: ManagedConfig): ManagedConfig {
    val values = behaviour.mapValues { (_, v) -> if (v is Boolean || v is String) v else v.toString() }
    val config = ManagedConfig.parse(values + (ManagedConfig.TUNNELS to emptyList<Any>())) { null }
    val stop = delivered.slotOwner == SlotOwner.EXTERNAL || delivered.slotOwner == SlotOwner.NONE
    return if (stop) config.copy(slotOwner = delivered.slotOwner) else config
}
