package info.rex.libre.vpn.wireguard

import com.wireguard.config.Config
import info.rex.libre.vpn.core.Engine
import info.rex.libre.vpn.core.IpPrefix
import info.rex.libre.vpn.core.ManagedConfig
import info.rex.libre.vpn.core.Profile
import info.rex.libre.vpn.core.Stats
import info.rex.libre.vpn.core.mergeProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ServiceLoader

class WireGuardEngineTest {
    private val engine = WireGuardEngine()

    // Throwaway keys made of repeated bytes.
    private val privateKey = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
    private val publicKey = "AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI="
    private val text = """
        [Interface]
        PrivateKey = $privateKey
        Address = 10.99.0.2/32
        DNS = 10.99.0.1

        [Peer]
        PublicKey = $publicKey
        Endpoint = 10.0.2.2:51820
        AllowedIPs = 10.99.0.0/24
    """.trimIndent()

    private fun profile(config: String) = Profile("office", "wireguard", config)

    @Test
    fun isFoundByServiceLoader() {
        assertTrue(ServiceLoader.load(Engine::class.java).any { it is WireGuardEngine })
    }

    @Test
    fun acceptsAValidConfig() {
        assertEquals(null, engine.validate(profile(text)))
    }

    @Test
    fun errorsDoNotContainTheConfig() {
        val broken = text.replace(privateKey, "not-a-key-but-secret")
        val error = engine.validate(profile(broken))!!
        assertTrue(error, error.startsWith("bad_config:interface:private_key"))
        assertFalse("secret" in error)
    }

    @Test
    fun rejectsConfigsThatCannotMakeATunnel() {
        assertEquals("bad_config:missing_address", engine.validate(profile(text.replace("Address = 10.99.0.2/32", ""))))
        assertEquals("bad_config:missing_peer", engine.validate(profile(text.substringBefore("[Peer]"))))
        assertTrue(engine.validate(profile("hello"))!!.startsWith("bad_config"))
    }

    @Test
    fun forkStyleRestrictionsLoad() {
        val config = ManagedConfig.parse(
            mapOf("tunnels" to listOf(mapOf("name" to "office", "config" to text), mapOf("name" to "broken", "config" to "x"))),
            engine::validate,
        )
        assertEquals(listOf("office"), mergeProfiles(emptyList(), config).map { it.name })
        assertEquals("broken", config.problems.single().tunnel)
    }

    @Test
    fun buildsNetworkParams() {
        val params = networkParams(Config.parse(text.byteInputStream()))
        assertEquals(listOf(IpPrefix("10.99.0.2", 32)), params.addresses)
        assertEquals(listOf(IpPrefix("10.99.0.0", 24)), params.routes)
        assertEquals(listOf("10.99.0.1"), params.dnsServers)
        assertEquals(1280, params.mtu)
        assertFalse(params.fullTunnel)
        assertTrue(networkParams(Config.parse(text.replace("10.99.0.0/24", "0.0.0.0/0").byteInputStream())).fullTunnel)
    }

    @Test
    fun sumsStatisticsAcrossPeers() {
        val uapi = "public_key=aa\nrx_bytes=1\ntx_bytes=2\nlast_handshake_time_sec=5\npublic_key=bb\nrx_bytes=10\ntx_bytes=20\nlast_handshake_time_sec=3\n"
        assertEquals(Stats(11, 22, 5000), parseStats(uapi))
    }
}
