package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import java.time.Instant

/**
 * Checks a [ScanStore] implementation against its contract. Call it from a test of the application, with an empty
 * store: it leaves rows behind. It cannot check that [ScanStore.apply] is atomic or that data survives a restart.
 *
 * @throws IllegalStateException naming the broken rule.
 */
public suspend fun checkScanStore(store: ScanStore) {
    check(store.transfers().isEmpty()) { "Needs an empty store" }
    checkTransfers(store)
    checkHistories(store)
}

private val wallet = Address("So11111111111111111111111111111111111111112")
private val mint = Address("4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU")
private val other = Address("Sysvar1nstructions1111111111111111111111111")

private suspend fun checkTransfers(store: ScanStore) {
    val first =
        ObservedTransfer(
            signature = "a",
            recipient = wallet,
            asset = Asset.SplToken(mint, associated = true),
            amount = TokenAmount(ULong.MAX_VALUE, 6),
            accountKeys = setOf(wallet, mint),
            payer = null,
            slot = Long.MAX_VALUE,
            position = -1,
            blockTime = null,
            confirmation = Confirmation.Confirmed,
            foundVia = setOf(wallet),
        )
    // Each differs from the first in one part of the key only.
    val rows =
        listOf(
            first,
            first.copy(asset = Asset.SplToken(mint, associated = false)),
            first.copy(asset = Asset.SplToken(other, associated = true)),
            first.copy(asset = Asset.Sol, amount = TokenAmount(1u, 9)),
            first.copy(recipient = other),
            first.copy(signature = "b", payer = other, blockTime = Instant.ofEpochSecond(1_700_000_000)),
        )
    store.save(rows)
    store.expect(rows, "every field is kept, and the key is signature, recipient and asset with 'associated'")

    val replaced =
        first.copy(
            amount = TokenAmount(2u, 6),
            confirmation = Confirmation.Finalized,
            foundVia = setOf(wallet, mint),
        )
    val dropped = rows[1].copy(confirmation = Confirmation.Dropped)
    store.save(listOf(replaced, dropped))
    val updated = listOf(replaced, dropped) + rows.drop(2)
    store.expect(updated, "a saved transfer replaces the row with its key")

    store.apply(ScanUpdate(emptyList(), listOf(rows[2]), emptyMap()))
    store.expect(updated - rows[2], "a removed transfer is deleted, and only it")

    store.apply(ScanUpdate(listOf(rows[3]), listOf(rows[3]), emptyMap()))
    store.expect(updated - rows[2], "removed is applied before saved")

    // SOL has no mint: a delete that compares a null column matches nothing.
    store.apply(ScanUpdate(emptyList(), listOf(rows[3]), emptyMap()))
    store.expect(updated - rows[2] - rows[3], "a removed SOL transfer is deleted")
}

private suspend fun checkHistories(store: ScanStore) {
    check(store.history(wallet) == null) { "History of an address never saved is null" }
    val unfinished = Resume("b", Long.MAX_VALUE, "c", 5, 4, 3)
    val full = HistoryState("a", unfinished, 7, 2)
    store.save(wallet, full)
    store.save(other, full.copy(readOrder = 8))
    check(store.history(wallet) == full) { "A history state is kept as given" }

    val empty = HistoryState(null, Resume("b", 1, null, 0, 1, 0), 9, 0)
    store.save(wallet, empty)
    check(store.history(wallet) == empty) { "Nulls replace earlier values" }
    store.save(wallet, empty.copy(resume = null))
    check(store.history(wallet) == empty.copy(resume = null)) { "A null resume replaces an earlier one" }
    check(store.history(other) == full.copy(readOrder = 8)) { "Other addresses keep their state" }
}

private suspend fun ScanStore.save(transfers: List<ObservedTransfer>) =
    apply(ScanUpdate(transfers, emptyList(), emptyMap()))

private suspend fun ScanStore.save(
    address: Address,
    state: HistoryState,
) = apply(ScanUpdate(emptyList(), emptyList(), mapOf(address to state)))

private suspend fun ScanStore.expect(
    rows: List<ObservedTransfer>,
    rule: String,
) {
    val stored = transfers()
    check(stored.size == rows.size && stored.toSet() == rows.toSet()) { "Broken rule: $rule" }
}
