package info.rex.libre.vpn.core

/**
 * A protocol implementation. Found with [java.util.ServiceLoader], so that the service can start
 * it without any UI code running (always-on VPN, boot).
 */
interface Engine {
    val protocol: String

    /** Returns an error code without any configuration content, or null if the profile is usable. */
    fun validate(profile: Profile): String?

    /**
     * Brings the tunnel up. Blocking; never called on the main thread.
     * The engine asks for the VPN interface through [host] once it knows the network parameters,
     * which for some protocols is only after authentication.
     */
    @Throws(Exception::class)
    fun start(profile: Profile, host: EngineHost): Session

    interface Session {
        fun stop()
        fun stats(): Stats
    }
}

interface EngineHost {
    /** Creates the VPN interface and returns its file descriptor, which the engine then owns. */
    @Throws(Exception::class)
    fun establish(params: NetworkParams): Int

    /** Keeps the engine's own socket outside the VPN. */
    fun protect(socketFd: Int): Boolean
}

data class Stats(val rxBytes: Long = 0, val txBytes: Long = 0, val lastHandshakeEpochMillis: Long = 0)

/** A failure with a code that is safe to show and log. */
class EngineException(val code: String, cause: Throwable? = null) : Exception(code, cause)
