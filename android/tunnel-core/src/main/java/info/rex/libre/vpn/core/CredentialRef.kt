package info.rex.libre.vpn.core

/**
 * How a profile refers to a certificate and its private key. A profile never carries the key.
 * Unused by WireGuard; certificate based engines come later.
 */
sealed interface CredentialRef {
    /** A key in this app's Keystore (enrolled through a CA). */
    data class AppKey(val id: String) : CredentialRef

    /** An alias in the system KeyChain, for example installed by an MDM. */
    data class KeyChain(val alias: String) : CredentialRef

    /** Imported by hand. */
    data class Imported(val id: String) : CredentialRef
}
