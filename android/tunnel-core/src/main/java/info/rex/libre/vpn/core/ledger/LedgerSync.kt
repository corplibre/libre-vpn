package info.rex.libre.vpn.core.ledger

import java.io.IOException

/** What the last successful exchange with the ledger left on the device. */
data class LedgerState(
    val etag: String? = null,
    val assignment: TunnelAssignment? = null,
    val behaviour: Map<String, Any?> = emptyMap(),
)

/** @param problem a code to report, or null when the device is in step with the ledger */
data class SyncResult(val state: LedgerState, val problem: String? = null)

/**
 * One exchange with the ledger.
 * Not reaching it keeps what was there: revocation is enforced by the gateway, without the device.
 */
fun syncLedger(ledger: Ledger, previous: LedgerState, publicKey: String): SyncResult {
    return try {
        val fetched = ledger.fetch(previous.etag) as? Fetched.Item ?: return SyncResult(previous)
        when (val item = TunnelItem.parse(fetched.body)) {
            is TunnelItem.Unusable -> SyncResult(LedgerState(), item.code)
            is TunnelItem.Readable -> {
                val behaviour = item.behaviour
                // A revoked device does not ask to be let back in.
                if (item.status != TunnelStatus.REVOKED && item.publicKey != publicKey) {
                    ledger.registerKey(publicKey)
                    // Without an ETag the next exchange reads the item again.
                    return SyncResult(LedgerState(behaviour = behaviour), "waiting_for_key")
                }
                val problem = when (item.status) {
                    TunnelStatus.ACTIVE -> null
                    TunnelStatus.PENDING -> "pending"
                    TunnelStatus.REVOKED -> "revoked"
                    TunnelStatus.NONE -> "not_assigned"
                }
                // Only a settled tunnel is remembered by ETag, so that "pending" and the like are
                // read, and reported, again next time.
                val etag = fetched.etag.takeIf { item.status == TunnelStatus.ACTIVE }
                SyncResult(LedgerState(etag, item.assignment, behaviour), problem)
            }
        }
    } catch (e: IOException) {
        SyncResult(previous, "ledger_unreachable")
    }
}
