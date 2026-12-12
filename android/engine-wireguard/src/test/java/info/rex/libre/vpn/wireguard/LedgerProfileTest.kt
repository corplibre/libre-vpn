package info.rex.libre.vpn.wireguard

import com.wireguard.crypto.KeyPair
import info.rex.libre.vpn.core.ledger.TunnelAssignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LedgerProfileTest {
    @Test
    fun assignmentAndDeviceKeyMakeAUsableProfile() {
        val assignment = TunnelAssignment(
            name = "network",
            endpoint = "192.0.2.1:51820",
            serverPublicKey = KeyPair().publicKey.toBase64(),
            addresses = listOf("10.64.0.23/32"),
            dns = listOf("10.10.0.53"),
            routes = listOf("10.10.0.0/16"),
            apps = listOf("com.example.phone"),
            keepaliveSeconds = 25,
            mtu = 1280,
        )
        val profile = ledgerProfile(assignment, KeyPair().privateKey.toBase64())
        assertNull(WireGuardEngine().validate(profile))
        assertEquals(listOf("com.example.phone"), profile.apps)
    }
}
