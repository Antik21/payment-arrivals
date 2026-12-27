package io.github.antik21.arrivals.detect

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.rpc.arrayAt
import io.github.antik21.arrivals.rpc.asAddress
import io.github.antik21.arrivals.rpc.asObject
import io.github.antik21.arrivals.rpc.asString
import io.github.antik21.arrivals.rpc.blockTime
import io.github.antik21.arrivals.rpc.booleanAt
import io.github.antik21.arrivals.rpc.longAt
import io.github.antik21.arrivals.rpc.malformed
import io.github.antik21.arrivals.rpc.objectAt
import kotlinx.serialization.json.JsonNull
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
    val body = transaction.objectAt("transaction")
    val signature = body.arrayAt("signatures").firstOrNull().asString("signature")
    if (signature != listing.signature) malformed("transaction does not match ${listing.signature}")
    val meta = transaction.objectAt("meta")
    if ((meta["err"] ?: malformed("err")) !is JsonNull) return emptyList()
    val accounts = body.objectAt("message").arrayAt("accountKeys").map { it.asObject("account key") }
    val keys = accounts.map { it["pubkey"].asAddress("pubkey") }
    val signers = keys.filterIndexed { index, _ -> accounts[index].booleanAt("signer") }.toSet()
    val changes = tokenChanges(meta, keys)
    val solBefore = lamports(meta, "preBalances", keys.size)
    val solAfter = lamports(meta, "postBalances", keys.size)

    fun observed(
        recipient: Address,
        gain: Gain,
    ) = ObservedTransfer(
        signature = signature,
        recipient = recipient,
        asset = gain.asset,
        amount = gain.amount,
        accountKeys = keys.toSet(),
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
