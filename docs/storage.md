# Storing what the library needs

The library stores nothing itself. An application keeps three things: the library's scan store, its orders, and its
refunds.

## Example

This is [`StorageExample.kt`](../testing/src/test/kotlin/io/github/antik21/arrivals/testing/StorageExample.kt) from the
tests; `StorageExampleTest` runs it and fails when a block of this page and its file differ.

```kotlin
package io.github.antik21.arrivals.testing

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.scan.ScanStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.util.Properties

/**
 * A [ScanStore] in one file, for one instance per file. Each write replaces the whole file by renaming a complete
 * copy over it, so that it is applied in full or not at all. A database transaction does the same.
 */
internal class FileScanStore(
    private val file: File,
) : ScanStore {
    private val mutex = Mutex()

    override suspend fun read(): Map<String, String> = withContext(Dispatchers.IO) { mutex.withLock { load() } }

    override suspend fun write(changes: Map<String, String?>): Unit =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val entries = Properties()
                entries.putAll(load())
                changes.forEach { (key, value) ->
                    if (value == null) entries.remove(key) else entries.setProperty(key, value)
                }
                val next = File(file.path + ".next")
                FileOutputStream(next).use {
                    entries.store(it, null)
                    // Without it the renamed file can be empty after a power cut.
                    it.fd.sync()
                }
                Files.move(next.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            }
        }

    private fun load(): Map<String, String> {
        if (!file.exists()) return emptyMap()
        val entries = Properties().apply { file.inputStream().use(::load) }
        return entries.stringPropertyNames().associateWith(entries::getProperty)
    }
}

/** What to keep of an order, from before its request is shown until nothing about it can happen any more. */
internal fun save(order: PaymentOrder): Map<String, String?> =
    mapOf(
        "id" to order.id,
        "recipient" to order.recipient.base58,
        "mint" to order.token.mint.base58,
        "decimals" to order.token.decimals.toString(),
        "symbol" to order.token.symbol,
        "units" to order.amount.baseUnits.toString(),
        "reference" to order.reference.base58,
        "createdAt" to order.createdAt.toString(),
        "expiresAt" to order.expiresAt.toString(),
        "label" to order.label,
        "message" to order.message,
        "memo" to order.memo,
    )

internal fun restoreOrder(saved: Map<String, String?>): PaymentOrder {
    fun text(name: String) = requireNotNull(saved[name]) { "No $name" }
    val token = Token(Address(text("mint")), text("decimals").toInt(), text("symbol"))
    return PaymentOrder(
        id = text("id"),
        recipient = Address(text("recipient")),
        token = token,
        amount = TokenAmount(text("units").toULong(), token.decimals),
        reference = Address(text("reference")),
        createdAt = Instant.parse(text("createdAt")),
        expiresAt = Instant.parse(text("expiresAt")),
        label = saved["label"],
        message = saved["message"],
        memo = saved["memo"],
    )
}

/** What to keep of a transfer before its order is closed, if it may have to be refunded later. */
internal fun save(transfer: ObservedTransfer): Map<String, String?> {
    val token = transfer.asset as? Asset.SplToken
    return mapOf(
        "signature" to transfer.signature.base58,
        "recipient" to transfer.recipient.base58,
        "mint" to token?.mint?.base58,
        "associated" to token?.associated?.toString(),
        "units" to transfer.amount.baseUnits.toString(),
        "decimals" to transfer.amount.decimals.toString(),
        "accountKeys" to transfer.accountKeys.joinToString(" ") { it.base58 },
        "payer" to transfer.payer?.base58,
        "slot" to transfer.slot.toString(),
        "position" to transfer.position.toString(),
        "blockTime" to transfer.blockTime?.toString(),
        "confirmation" to transfer.confirmation.name,
        "foundVia" to transfer.foundVia.joinToString(" ") { it.base58 },
    )
}

internal fun restoreTransfer(saved: Map<String, String?>): ObservedTransfer {
    fun text(name: String) = requireNotNull(saved[name]) { "No $name" }

    fun addresses(name: String) =
        text(name)
            .split(" ")
            .filter { it.isNotEmpty() }
            .map(::Address)
            .toSet()
    val mint = saved["mint"]
    return ObservedTransfer(
        signature = Signature(text("signature")),
        recipient = Address(text("recipient")),
        asset = if (mint == null) Asset.Sol else Asset.SplToken(Address(mint), text("associated").toBoolean()),
        amount = TokenAmount(text("units").toULong(), text("decimals").toInt()),
        accountKeys = addresses("accountKeys"),
        payer = saved["payer"]?.let(::Address),
        slot = text("slot").toLong(),
        position = text("position").toInt(),
        blockTime = saved["blockTime"]?.let(Instant::parse),
        confirmation = Confirmation.valueOf(text("confirmation")),
        foundVia = addresses("foundVia"),
    )
}

/**
 * One refund: written before the wallet opens, completed once it has signed and before anything is sent. One open row
 * per [refundedTransfer]; [outcome] is set when it is known what became of it.
 */
internal class RefundRecord(
    val orderId: String,
    val refundedTransfer: String,
    val units: String,
    val destination: String,
    val signature: String? = null,
    val signedTransactionBase64: String? = null,
    val lastValidBlockHeight: Long? = null,
    val outcome: String? = null,
)
```

## Checking your store

**For a test of the application only**, with `:testing` as a test dependency; not code for the application itself.

```kotlin
package io.github.antik21.arrivals.testing

import java.io.File

/** In a test of the application: the factory has to open the same storage anew, not return one instance again. */
internal suspend fun checkTheStore(directory: File) {
    val file = File(directory, "scan-store")
    checkScanStore { FileScanStore(file) }
}
```

## The scan store

- `write` applies all its changes or none. Half of one can lose a payment for good.
- `read` returns everything written and not deleted, as a snapshot that later writes do not change.
- Keys and values are kept exactly. Do not read, edit or filter them.
- One store for one cluster and one `Scanner`.
- `checkScanStore` cannot check that `write` is atomic.

## What to save

| What | When | Why |
|---|---|---|
| The order, as in `save(order)` | before its request is shown | without the reference the payment is not found |
| That an order is closed | after `close` returned it in `closed` | until then keep passing it; closing again is harmless |
| The transfer, as in `save(transfer)` | before closing, if a refund may follow | `close` deletes it |
| Of a refund, a `RefundRecord`: order id, refunded signature, amount, destination | before the wallet opens | one open refund per transfer |
| `transactionSignature` of the signed bytes, the bytes, `lastValidBlockHeight` | before sending | to send again, or to ask what became of it |
| Signatures of earlier refunds of a transfer | when each is known | `SentRefundQuery` needs them |

The total of `AlreadyRefunded` is the sum of the saved refunds of that transfer that landed.

## `StoreClusterException`

The store was written with a client of another cluster: nothing was changed and no node was asked. It is a mistake of
configuration, so do not retry and do not delete the store. Open the store that belongs to the client's cluster, or
give the client the cluster of the store.

## Vanished payments

`ScanReport.disappeared` repeats until `Scanner.acknowledge`, also after `close`. Record what follows from it first.
