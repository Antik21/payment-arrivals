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
