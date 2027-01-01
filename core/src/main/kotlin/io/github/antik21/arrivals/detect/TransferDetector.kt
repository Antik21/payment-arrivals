package io.github.antik21.arrivals.detect

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.rpc.blockTime
import io.github.antik21.arrivals.rpc.longAt
import kotlinx.serialization.json.JsonObject

private const val SOL_DECIMALS = 9

/** What one signature history says about a transaction, on top of its own content. */
internal class Listing(
    val signature: String,
    val position: Int,
    val confirmation: Confirmation,
    val via: Address,
)

/**
 * Turns a `jsonParsed` transaction into what each of [recipients] received.
 * A failed transaction yields nothing; anything unreadable throws rather than yielding nothing.
 */
internal suspend fun detectTransfers(
    transaction: JsonObject,
    listing: Listing,
    recipients: Set<Address>,
): List<ObservedTransfer> {
    val parsed = successful(transaction, listing.signature) ?: return emptyList()
    val meta = parsed.meta
    val keys = parsed.keys
    val signers = parsed.signers
    val changes = tokenChanges(meta, keys)
    val accountKeys = keys.toSet()
    val solBefore = lamports(meta, "preBalances", keys.size)
    val solAfter = lamports(meta, "postBalances", keys.size)

    fun observed(
        recipient: Address,
        gain: Gain,
    ) = ObservedTransfer(
        signature = Signature(listing.signature),
        recipient = recipient,
        asset = gain.asset,
        amount = gain.amount,
        accountKeys = accountKeys,
        payer = gain.payer,
        slot = transaction.longAt("slot"),
        position = listing.position,
        blockTime = transaction.blockTime(),
        confirmation = listing.confirmation,
        foundVia = setOf(listing.via),
    )

    return recipients.flatMap { recipient ->
        val index = keys.indexOf(recipient)
        val sol =
            if (index < 0 || solAfter[index] <= solBefore[index]) {
                null
            } else {
                Gain(Asset.Sol, TokenAmount(solAfter[index] - solBefore[index], SOL_DECIMALS), null)
            }
        (tokenGains(recipient, changes, signers) + listOfNotNull(sol)).map { observed(recipient, it) }
    }
}

internal fun <T> Iterable<T>.sumSaturating(value: (T) -> ULong): ULong =
    fold(0uL) { total, item ->
        val sum = total + value(item)
        if (sum < total) ULong.MAX_VALUE else sum
    }
