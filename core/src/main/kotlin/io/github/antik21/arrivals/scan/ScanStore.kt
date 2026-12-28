package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.detect.ObservedTransfer

/**
 * Persistence owned by the application. One store belongs to one cluster.
 *
 * The scanner never calls it concurrently. Implementations must be main-safe.
 */
public interface ScanStore {
    /** What [apply] last saved for [address], or null. */
    public suspend fun history(address: Address): HistoryState?

    /** Every stored transfer, [io.github.antik21.arrivals.detect.Confirmation.Dropped] ones included. */
    public suspend fun transfers(): List<ObservedTransfer>

    /**
     * Applies [update] atomically: progress saved without its transfers loses payments for good.
     * Delete [ScanUpdate.removed] first, then insert [ScanUpdate.saved], then replace the whole state of every address
     * in [ScanUpdate.histories], nulls included.
     *
     * A transfer is identified by signature, recipient and asset, where the asset includes
     * [io.github.antik21.arrivals.detect.Asset.SplToken.associated]. An existing row with that key must be replaced:
     * a store that keeps the old one never learns that a transfer was finalized. [checkScanStore] tests all of this.
     */
    public suspend fun apply(update: ScanUpdate)
}

/**
 * How far one address history was read. Store it as given.
 *
 * [cursor] is the signature up to which everything is finalized and examined; null means read from the start.
 * [resume] is set while a read is unfinished. [readOrder] is larger the more recently the address was read.
 * [cursorSlot] is the slot up to which the history was read to its end: that of the last cursor or later, also
 * where there is none. A node behind it is not asked, and one whose history begins after it does not finish a read.
 * It stays when a cursor no node knows is dropped.
 */
public data class HistoryState(
    val cursor: String?,
    val resume: Resume?,
    val readOrder: Long,
    val cursorSlot: Long,
)

/**
 * The point where an unfinished read continues towards older signatures.
 *
 * [before] is the last examined signature. [newestSlot] is the newest slot this read has listed; a node behind it
 * is not asked to continue. [nextCursor] becomes the cursor if everything older proves finalized and examined.
 * [slot] and [rankInSlot] place [before] among signatures of one slot.
 */
public data class Resume(
    val before: String,
    val newestSlot: Long,
    val nextCursor: String?,
    val nextCursorSlot: Long,
    val slot: Long,
    val rankInSlot: Int,
)

/** One atomic change. A scan applies several. */
public data class ScanUpdate(
    val saved: List<ObservedTransfer>,
    val removed: List<ObservedTransfer>,
    val histories: Map<Address, HistoryState>,
)
