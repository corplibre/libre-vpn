package info.rex.libre.vpn.core

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** One element of `tunnels`: either usable, or broken but possibly identifiable by name. */
sealed interface TunnelEntry {
    data class Valid(val profile: Profile) : TunnelEntry
    data class Broken(val name: String) : TunnelEntry
}

/** The parsed managed configuration (AppConfig). See docs/managed-configuration.md. */
data class ManagedConfig(
    /** True when an administrator delivered at least one key this app knows. */
    val managed: Boolean,
    /** `null` means `tunnels` was present but unreadable, so the previous list must be kept. */
    val tunnels: List<TunnelEntry>?,
    val activeTunnel: String?,
    val autoConnect: Boolean,
    val allowSwitch: Boolean,
    val allowUserDisconnect: Boolean,
    val allowUserProfiles: Boolean,
    val slotOwner: SlotOwner,
    val disableConfigExport: Boolean,
    val problems: List<Problem>,
) {
    companion object {
        const val TUNNELS = "tunnels"
        const val ACTIVE_TUNNEL = "active_tunnel"
        const val AUTO_CONNECT = "auto_connect"
        const val ALLOW_SWITCH = "allow_switch"
        const val ALLOW_USER_DISCONNECT = "allow_user_disconnect"
        const val ALLOW_USER_PROFILES = "allow_user_profiles"
        const val SLOT_OWNER = "slot_owner"
        const val DISABLE_CONFIG_EXPORT = "disable_config_export"

        private val KEYS = setOf(
            TUNNELS, ACTIVE_TUNNEL, AUTO_CONNECT, ALLOW_SWITCH, ALLOW_USER_DISCONNECT,
            ALLOW_USER_PROFILES, SLOT_OWNER, DISABLE_CONFIG_EXPORT,
        )

        /**
         * @param values the application restrictions, with bundles converted to maps and arrays to lists
         * @param validate returns an error code for a profile the engine cannot use, or null
         */
        fun parse(values: Map<String, Any?>, validate: (Profile) -> String?): ManagedConfig {
            val managed = values.keys.any { it in KEYS }
            val problems = mutableListOf<Problem>()

            fun bool(key: String, default: Boolean): Boolean = when (val v = values[key]) {
                null -> default
                is Boolean -> v
                // Some EMM consoles send booleans as text.
                "true" -> true
                "false" -> false
                else -> default.also { problems += Problem(null, "invalid_value:$key") }
            }

            val slotOwner = when (val v = values[SLOT_OWNER]) {
                null, "" -> SlotOwner.VPN_APP
                // An unreadable owner must not make this app grab the slot.
                else -> SlotOwner.from(v.toString().trim())
                    ?: SlotOwner.NONE.also { problems += Problem(null, "invalid_value:$SLOT_OWNER") }
            }

            return ManagedConfig(
                managed = managed,
                tunnels = parseTunnels(values[TUNNELS], validate, problems),
                activeTunnel = (values[ACTIVE_TUNNEL] as? String)?.trim()?.ifEmpty { null },
                autoConnect = bool(AUTO_CONNECT, false),
                // Without management the person using the device decides.
                allowSwitch = bool(ALLOW_SWITCH, !managed),
                allowUserDisconnect = bool(ALLOW_USER_DISCONNECT, !managed),
                allowUserProfiles = bool(ALLOW_USER_PROFILES, !managed),
                slotOwner = slotOwner,
                disableConfigExport = bool(DISABLE_CONFIG_EXPORT, false),
                problems = problems,
            )
        }

        private fun parseTunnels(
            value: Any?,
            validate: (Profile) -> String?,
            problems: MutableList<Problem>,
        ): List<TunnelEntry>? {
            if (value == null) return emptyList()
            if (value !is List<*>) {
                problems += Problem(null, "invalid_value:$TUNNELS")
                return null
            }
            val seen = mutableSetOf<String>()
            val entries = mutableListOf<TunnelEntry>()
            for (element in value) {
                val map = element as? Map<*, *>
                val name = (map?.get("name") as? String)?.trim().orEmpty()
                // EMM consoles often leave an empty row behind.
                if (map != null && map.values.all { it == null || it == "" }) continue
                if (map == null || name.isEmpty()) {
                    problems += Problem(null, "missing_name")
                    continue
                }
                if (!seen.add(name)) {
                    problems += Problem(name, "duplicate_name")
                    continue
                }
                fun broken(code: String) {
                    problems += Problem(name, code)
                    entries += TunnelEntry.Broken(name)
                }

                val protocol = (map["protocol"] as? String)?.trim()?.lowercase()?.ifEmpty { null } ?: "wireguard"
                val plain = (map["config"] as? String)?.takeIf { it.isNotBlank() }
                val encoded = (map["config_base64"] as? String)?.takeIf { it.isNotBlank() }
                val config = plain ?: encoded?.let(::decodeBase64)
                if (config == null) {
                    broken(if (encoded != null) "invalid_base64" else "missing_config")
                    continue
                }
                val routes = splitList(map["routes"])
                if (!routes.all { IpPrefix.parse(it) != null }) {
                    broken("invalid_routes")
                    continue
                }
                val profile = Profile(name, protocol, config, splitList(map["apps"]), routes)
                val error = validate(profile)
                if (error != null) broken(error) else entries += TunnelEntry.Valid(profile)
            }
            return entries
        }

        private fun splitList(value: Any?): List<String> =
            (value as? String)?.split(',', '\n')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

        @OptIn(ExperimentalEncodingApi::class)
        private fun decodeBase64(text: String): String? = try {
            Base64.Default.decode(text.filterNot { it.isWhitespace() }).decodeToString()
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

/**
 * The profiles in effect after applying [config] on top of [previous].
 * A broken entry keeps the previous profile of the same name; an entry that disappeared is removed.
 */
fun mergeProfiles(previous: List<Profile>, config: ManagedConfig): List<Profile> {
    val entries = config.tunnels ?: return previous
    return entries.mapNotNull { entry ->
        when (entry) {
            is TunnelEntry.Valid -> entry.profile
            is TunnelEntry.Broken -> previous.firstOrNull { it.name == entry.name }
        }
    }
}
