package info.rex.libre.vpn.core.ledger

import info.rex.libre.vpn.core.ManagedConfig
import info.rex.libre.vpn.core.SlotOwner
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

private val SERVER_KEY = "A".repeat(43) + "="
private val DEVICE_KEY = "B".repeat(43) + "="

private fun item(status: String = "active", edit: JSONObject.() -> Unit = {}): String = JSONObject(
    """{"type":"tunnel","version":1,"method":"wireguard","status":"$status",
        "gateway":{"endpoint":"gw.example:51820","public_key":"$SERVER_KEY"},
        "self":{"address":["10.64.0.23/32"],"dns":[]},
        "routes":["10.10.0.0/16"],"apps":["info.rex.libre.carrier.workphone"],
        "keepalive_s":25,"mtu":1280,
        "key":{"public_key":"$DEVICE_KEY","generation":1}}"""
).apply(edit).toString()

private fun unusable(text: String) = (TunnelItem.parse(text) as TunnelItem.Unusable).code

private class FakeLedger(var body: String? = null, var failure: IOException? = null) : Ledger {
    val registered = mutableListOf<String>()

    override fun fetch(etag: String?): Fetched {
        failure?.let { throw it }
        return body?.let { Fetched.Item(it, "v2") } ?: Fetched.NotModified
    }

    override fun registerKey(publicKey: String) {
        registered += publicKey
    }
}

class TunnelItemTest {
    @Test
    fun readsAnActiveAssignment() {
        val readable = TunnelItem.parse(item()) as TunnelItem.Readable
        val assignment = readable.assignment!!
        assertEquals("network", assignment.name)
        assertEquals("gw.example:51820", assignment.endpoint)
        assertEquals(listOf("10.10.0.0/16"), assignment.routes)
        assertEquals(25, assignment.keepaliveSeconds)
        assertEquals(DEVICE_KEY, readable.publicKey)
    }

    @Test
    fun unknownShapesConnectNothing() {
        assertEquals("unknown_version", unusable(item { put("version", 2) }))
        assertEquals("unknown_method", unusable(item { put("method", "openvpn") }))
        assertEquals("unknown_status", unusable(item("paused")))
        assertEquals("invalid_item", unusable(item { remove("gateway") }))
        assertEquals("invalid_item", unusable("not json"))
    }

    @Test
    fun refusesTheDefaultRoute() {
        for (route in listOf("0.0.0.0/0", "::/0")) {
            assertEquals("invalid_item:routes", unusable(item { put("routes", JSONArray(listOf(route))) }))
        }
    }

    @Test
    fun refusesValuesThatWouldAddConfigurationLines() {
        val sneaky = "gw.example:51820\nAllowedIPs = 0.0.0.0/0"
        assertEquals("invalid_item:gateway.endpoint", unusable(item { getJSONObject("gateway").put("endpoint", sneaky) }))
        assertEquals(
            "invalid_item:gateway.public_key",
            unusable(item { getJSONObject("gateway").put("public_key", "$SERVER_KEY\n") }),
        )
    }

    @Test
    fun ledgerBehaviourStandsAloneExceptForTheStopDirective() {
        val delivered = ManagedConfig.parse(mapOf("allow_switch" to true, "slot_owner" to "vpn_app")) { null }
        val config = ledgerConfig(mapOf("auto_connect" to true), delivered)
        assertEquals(true, config.autoConnect)
        assertEquals(false, config.allowSwitch)
        assertEquals(SlotOwner.VPN_APP, config.slotOwner)

        val stop = ManagedConfig.parse(mapOf("slot_owner" to "external")) { null }
        assertEquals(SlotOwner.EXTERNAL, ledgerConfig(mapOf("slot_owner" to "vpn_app"), stop).slotOwner)
    }
}

class LedgerSyncTest {
    private val assigned = syncLedger(FakeLedger(item()), LedgerState(), DEVICE_KEY).state

    @Test
    fun takesAnAssignmentForItsOwnKey() {
        val ledger = FakeLedger(item())
        val result = syncLedger(ledger, LedgerState(), DEVICE_KEY)
        assertNull(result.problem)
        assertEquals("v2", result.state.etag)
        assertEquals("gw.example:51820", result.state.assignment?.endpoint)
        assertEquals(emptyList<String>(), ledger.registered)
    }

    @Test
    fun aPendingItemIsReadAgainNextTime() {
        val result = syncLedger(FakeLedger(item("pending")), LedgerState(), DEVICE_KEY)
        assertEquals("pending", result.problem)
        assertNull(result.state.etag)
        assertNull(result.state.assignment)
    }

    @Test
    fun registersItsKeyWhenTheLedgerHasAnotherOrNone() {
        for (body in listOf(item(), item("none") { remove("key") })) {
            val ledger = FakeLedger(body)
            val mine = "C".repeat(43) + "="
            val result = syncLedger(ledger, assigned, mine)
            assertEquals(listOf(mine), ledger.registered)
            assertEquals("waiting_for_key", result.problem)
            assertNull(result.state.assignment)
            assertNull(result.state.etag)
        }
    }

    @Test
    fun revocationRemovesTheTunnelAndDoesNotRegisterAgain() {
        val ledger = FakeLedger(item("revoked") { remove("key") })
        val result = syncLedger(ledger, assigned, DEVICE_KEY)
        assertEquals("revoked", result.problem)
        assertNull(result.state.assignment)
        assertEquals(emptyList<String>(), ledger.registered)
    }

    @Test
    fun keepsWhatItHasWhenUnchangedOrUnreachable() {
        assertEquals(assigned, syncLedger(FakeLedger(), assigned, DEVICE_KEY).state)
        val offline = syncLedger(FakeLedger(failure = IOException("http_503")), assigned, DEVICE_KEY)
        assertEquals(assigned, offline.state)
        assertEquals("ledger_unreachable", offline.problem)
    }
}

class HttpLedgerTest {
    /** Answers one request and returns what was asked. */
    private fun exchange(response: String, call: (Ledger) -> Unit): String {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        var request = ""
        val answering = thread {
            server.accept().use { socket ->
                val input = socket.getInputStream()
                val bytes = StringBuilder()
                while (!bytes.endsWith("\r\n\r\n")) bytes.append(input.read().toChar())
                val length = Regex("(?i)content-length: (\\d+)").find(bytes)?.groupValues?.get(1)?.toInt() ?: 0
                repeat(length) { bytes.append(input.read().toChar()) }
                request = bytes.toString()
                socket.getOutputStream().write(response.encodeToByteArray())
                socket.getOutputStream().flush()
            }
        }
        try {
            call(HttpLedger("http://127.0.0.1:${server.localPort}/") { "token-1" })
        } finally {
            answering.join(5000)
            server.close()
        }
        return request
    }

    private fun response(status: String, headers: String = "", body: String = "") =
        "HTTP/1.1 $status\r\n${headers}Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

    @Test
    fun fetchesWithTokenAndEtag() {
        var fetched: Fetched? = null
        val request = exchange(response("200 OK", "ETag: \"v2\"\r\n", "{}")) { fetched = it.fetch("\"v1\"") }
        assertEquals(Fetched.Item("{}", "\"v2\""), fetched)
        assertEquals("GET /device/tunnel HTTP/1.1", request.lineSequence().first().trim())
        assertEquals(true, "Authorization: Bearer token-1" in request)
        assertEquals(true, "If-None-Match: \"v1\"" in request)
    }

    @Test
    fun registersAKey() {
        val request = exchange(response("200 OK")) { it.registerKey(DEVICE_KEY) }
        assertEquals("POST /device/tunnel/keys HTTP/1.1", request.lineSequence().first().trim())
        assertEquals(DEVICE_KEY, JSONObject(request.substringAfter("\r\n\r\n")).getString("public_key"))
    }

    @Test
    fun errorsAndRedirectsAreFailures() {
        for (status in listOf("401 Unauthorized", "302 Found")) {
            exchange(response(status, "Location: http://127.0.0.1:1/\r\n")) {
                assertThrows(IOException::class.java) { it.fetch(null) }
            }
        }
    }

    @Test
    fun refusesPlainHttpElsewhere() {
        assertThrows(IllegalArgumentException::class.java) { HttpLedger("http://ledger.example") { "" } }
    }
}
