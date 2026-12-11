package info.rex.libre.vpn.core

/** A connection delivered to the app. [config] contains secrets: never log it or hand it to JS. */
data class Profile(
    val name: String,
    val protocol: String,
    val config: String,
    /** Packages allowed into the tunnel. Empty means "as the configuration says". */
    val apps: List<String> = emptyList(),
    /** Destinations routed into the tunnel. Empty means "as the configuration says". */
    val routes: List<String> = emptyList(),
) {
    override fun toString() = "Profile(name=$name, protocol=$protocol)"
}

/** Who holds the single VPN slot of the device. Only [VPN_APP] lets this app start a VPN. */
enum class SlotOwner(val value: String) {
    EMBEDDED("embedded"),
    VPN_APP("vpn_app"),
    EXTERNAL("external"),
    NONE("none");

    companion object {
        fun from(value: String) = entries.firstOrNull { it.value == value }
    }
}

/** Something wrong with the delivered configuration. Carries no configuration content. */
data class Problem(val tunnel: String?, val code: String)
