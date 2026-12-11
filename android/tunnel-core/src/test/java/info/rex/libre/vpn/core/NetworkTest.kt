package info.rex.libre.vpn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkTest {
    private val fromConfig = NetworkParams(
        addresses = listOf(IpPrefix("10.0.0.2", 32)),
        routes = listOf(IpPrefix("0.0.0.0", 0)),
        excludedApps = listOf("com.excluded"),
        fullTunnel = true,
    )

    @Test
    fun parsesPrefixesWithoutNameLookup() {
        assertNotNull(IpPrefix.parse("10.0.0.0/8"))
        assertNotNull(IpPrefix.parse("::/0"))
        assertNotNull(IpPrefix.parse("fd00:1::2/128"))
        for (bad in listOf("10.0.0.0", "10.0.0.256/8", "10.0.0.0/33", "host.example/24", "::/129", "a:b/8", "")) {
            assertNull(bad, IpPrefix.parse(bad))
        }
    }

    @Test
    fun noRestrictionChangesNothing() {
        assertEquals(fromConfig, fromConfig.restrictedBy(Profile("a", "wireguard", "")))
    }

    @Test
    fun administratorRoutesAndAppsWin() {
        val result = fromConfig.restrictedBy(
            Profile("a", "wireguard", "", apps = listOf("com.work"), routes = listOf("10.10.0.0/16"))
        )
        assertEquals(listOf(IpPrefix("10.10.0.0", 16)), result.routes)
        assertEquals(listOf("com.work"), result.includedApps)
        assertTrue(result.excludedApps.isEmpty())
        assertEquals(false, result.fullTunnel)
    }
}
