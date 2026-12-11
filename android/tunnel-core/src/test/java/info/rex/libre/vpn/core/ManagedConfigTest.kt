package info.rex.libre.vpn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

class ManagedConfigTest {
    /** Stands in for an engine: only "wireguard" exists, and a config containing "bad" is unusable. */
    private val validate: (Profile) -> String? = {
        when {
            it.protocol != "wireguard" -> "unsupported_protocol"
            "bad" in it.config -> "bad_config"
            else -> null
        }
    }

    private fun parse(vararg values: Pair<String, Any?>) = ManagedConfig.parse(mapOf(*values), validate)
    private fun tunnel(name: String, config: String = "ok", vararg more: Pair<String, Any?>) =
        mapOf("name" to name, "config" to config, *more)

    @Test
    fun defaultsWithoutManagement() {
        val config = parse()
        assertFalse(config.managed)
        assertEquals(emptyList<TunnelEntry>(), config.tunnels)
        assertTrue(config.allowSwitch)
        assertTrue(config.allowUserDisconnect)
        assertTrue(config.allowUserProfiles)
        assertFalse(config.autoConnect)
        assertEquals(SlotOwner.VPN_APP, config.slotOwner)
    }

    @Test
    fun defaultsWhenManagedAreRestrictive() {
        val config = parse("tunnels" to listOf(tunnel("office")))
        assertTrue(config.managed)
        assertFalse(config.allowSwitch)
        assertFalse(config.allowUserDisconnect)
        assertFalse(config.allowUserProfiles)
        assertFalse(config.autoConnect)
        assertFalse(config.disableConfigExport)
        assertNull(config.activeTunnel)
        assertEquals(SlotOwner.VPN_APP, config.slotOwner)
        assertTrue(config.problems.isEmpty())
    }

    @Test
    fun unknownKeysAloneDoNotMakeTheAppManaged() {
        assertFalse(parse("something_else" to "x").managed)
    }

    @Test
    fun forkFormatIsReadAsWireGuard() {
        // The format of the earlier wireguard-android fork: only name and config.
        val config = parse("tunnels" to listOf(mapOf("name" to "office", "config" to "ok")), "disable_config_export" to true)
        assertEquals(listOf(Profile("office", "wireguard", "ok")), mergeProfiles(emptyList(), config))
        assertTrue(config.disableConfigExport)
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun base64ConfigIsDecodedAndPlainConfigWins() {
        val encoded = Base64.Default.encode("line1\nline2".encodeToByteArray())
        val config = parse(
            "tunnels" to listOf(
                mapOf("name" to "a", "config_base64" to encoded),
                mapOf("name" to "b", "config" to "plain", "config_base64" to encoded),
            )
        )
        assertEquals(listOf("line1\nline2", "plain"), mergeProfiles(emptyList(), config).map { it.config })
    }

    @Test
    fun appsAndRoutesAreCommaSeparated() {
        val config = parse("tunnels" to listOf(tunnel("a", "ok", "apps" to "com.a, com.b,", "routes" to "10.0.0.0/8,fd00::/64")))
        val profile = mergeProfiles(emptyList(), config).single()
        assertEquals(listOf("com.a", "com.b"), profile.apps)
        assertEquals(listOf("10.0.0.0/8", "fd00::/64"), profile.routes)
    }

    @Test
    fun brokenEntriesAreReportedByCode() {
        val config = parse(
            "tunnels" to listOf(
                mapOf("name" to "no-config"),
                mapOf("name" to "garbled", "config_base64" to "!!!"),
                tunnel("routes", "ok", "routes" to "example.com/8"),
                tunnel("content", "bad"),
                tunnel("other", "ok", "protocol" to "openvpn"),
                mapOf("config" to "ok"),
                tunnel("twice"),
                tunnel("twice"),
                mapOf("name" to "", "config" to ""),
            )
        )
        assertEquals(
            listOf(
                Problem("no-config", "missing_config"),
                Problem("garbled", "invalid_base64"),
                Problem("routes", "invalid_routes"),
                Problem("content", "bad_config"),
                Problem("other", "unsupported_protocol"),
                Problem(null, "missing_name"),
                Problem("twice", "duplicate_name"),
            ),
            config.problems,
        )
        assertEquals(listOf("twice"), mergeProfiles(emptyList(), config).map { it.name })
    }

    @Test
    fun brokenUpdateKeepsThePreviousProfile() {
        val previous = listOf(Profile("office", "wireguard", "ok"))
        val config = parse("tunnels" to listOf(tunnel("office", "bad")))
        assertEquals(previous, mergeProfiles(previous, config))
    }

    @Test
    fun unreadableTunnelListKeepsEverything() {
        val previous = listOf(Profile("office", "wireguard", "ok"))
        val config = parse("tunnels" to "not a list")
        assertEquals(previous, mergeProfiles(previous, config))
        assertEquals("invalid_value:tunnels", config.problems.single().code)
    }

    @Test
    fun removalRevokes() {
        val previous = listOf(Profile("office", "wireguard", "ok"))
        assertTrue(mergeProfiles(previous, parse("tunnels" to emptyList<Any>())).isEmpty())
        // All restrictions removed.
        assertTrue(mergeProfiles(previous, parse()).isEmpty())
    }

    @Test
    fun booleansMayArriveAsText() {
        val config = parse("auto_connect" to "true", "allow_switch" to "false", "allow_user_disconnect" to 7)
        assertTrue(config.autoConnect)
        assertFalse(config.allowSwitch)
        assertFalse(config.allowUserDisconnect)
        assertEquals("invalid_value:allow_user_disconnect", config.problems.single().code)
    }

    @Test
    fun unreadableSlotOwnerNeverTakesTheSlot() {
        val config = parse("slot_owner" to "vpnapp")
        assertEquals(SlotOwner.NONE, config.slotOwner)
        assertEquals("invalid_value:slot_owner", config.problems.single().code)
        assertEquals(SlotOwner.EXTERNAL, parse("slot_owner" to "external").slotOwner)
    }

    @Test
    fun profileDoesNotPrintItsConfig() {
        assertFalse("secret" in Profile("a", "wireguard", "secret").toString())
    }
}
