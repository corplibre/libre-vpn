package info.rex.libre.vpn.core.ledger

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed interface Fetched {
    data object NotModified : Fetched
    data class Item(val body: String, val etag: String?) : Fetched
}

/** The device side of the ledger's tunnel API. Failures are thrown as [IOException]. */
interface Ledger {
    @Throws(IOException::class)
    fun fetch(etag: String?): Fetched

    /** Sending the same key again is harmless. */
    @Throws(IOException::class)
    fun registerKey(publicKey: String)
}

/**
 * @param baseUrl where the ledger is; plain HTTP is accepted only for the device itself (tests)
 * @param token a short-lived access token for this device. How it is obtained is not decided yet.
 */
class HttpLedger(baseUrl: String, private val token: () -> String) : Ledger {
    private val base = baseUrl.trimEnd('/')

    init {
        val url = URL(base)
        require(url.protocol == "https" || url.protocol == "http" && url.host == "127.0.0.1") { "not_https" }
    }

    override fun fetch(etag: String?): Fetched = request("GET", "/device/tunnel") { connection ->
        if (etag != null) connection.setRequestProperty("If-None-Match", etag)
    }.let { connection ->
        when (connection.responseCode) {
            HttpURLConnection.HTTP_NOT_MODIFIED -> Fetched.NotModified
            HttpURLConnection.HTTP_OK -> Fetched.Item(body(connection), connection.getHeaderField("ETag"))
            else -> throw IOException("http_${connection.responseCode}")
        }
    }

    override fun registerKey(publicKey: String) {
        val connection = request("POST", "/device/tunnel/keys") {
            it.doOutput = true
            it.setRequestProperty("Content-Type", "application/json")
            it.outputStream.use { out ->
                out.write(JSONObject().put("public_key", publicKey).toString().encodeToByteArray())
            }
        }
        if (connection.responseCode !in 200..299) throw IOException("http_${connection.responseCode}")
    }

    private fun request(method: String, path: String, prepare: (HttpURLConnection) -> Unit): HttpURLConnection {
        val connection = URL(base + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        // A redirect must not carry the token somewhere else.
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Authorization", "Bearer ${token()}")
        prepare(connection)
        return connection
    }

    private fun body(connection: HttpURLConnection): String = connection.inputStream.use { input ->
        val buffer = ByteArray(MAX_BODY_BYTES + 1)
        var length = 0
        while (length < buffer.size) {
            val read = input.read(buffer, length, buffer.size - length)
            if (read < 0) break
            length += read
        }
        if (length > MAX_BODY_BYTES) throw IOException("item_too_large")
        buffer.decodeToString(0, length)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 15_000
        const val MAX_BODY_BYTES = 64 * 1024
    }
}
