package io.github.antik21.arrivals.detect

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.rpc.arrayAt
import io.github.antik21.arrivals.rpc.asObject
import io.github.antik21.arrivals.rpc.asString
import io.github.antik21.arrivals.rpc.objectAt
import io.github.antik21.arrivals.rpc.optional
import io.github.antik21.arrivals.rpc.stringAt
import kotlinx.serialization.json.JsonObject

/**
 * True only for a successful transaction in which one Token program transfer of exactly [amount], with [sender] as
 * authority, moved [mint] from the sender's associated token account to that of [destination], and the balances of
 * both accounts changed by that amount and no more.
 */
internal suspend fun movedExactly(
    transaction: JsonObject,
    signature: String,
    sender: Address,
    destination: Address,
    mint: Address,
    amount: TokenAmount,
): Boolean {
    val parsed = successful(transaction, signature) ?: return false
    val changes = tokenChanges(parsed.meta, parsed.keys).filter { it.mint == mint }
    val source = associatedTokenAddress(sender, mint)
    val target = associatedTokenAddress(destination, mint)
    val from = changes.singleOrNull { it.account == source } ?: return false
    val to = changes.singleOrNull { it.account == target } ?: return false
    val balances =
        from.ownerBefore == sender && from.owner == sender && from.sent == amount.baseUnits &&
            to.owner == destination && to.received == amount.baseUnits
    // Balances alone cannot tell this from our money going to one party while another pays the destination.
    return balances &&
        instructions(transaction, parsed.meta).any { it.isTransfer(source, target, sender, amount.baseUnits) }
}

// Top-level ones and those programs made in turn, as a smart wallet does.
private fun instructions(
    transaction: JsonObject,
    meta: JsonObject,
): List<JsonObject> {
    val message = transaction.objectAt("transaction").objectAt("message")
    val inner =
        if (meta.optional("innerInstructions") == null) {
            emptyList()
        } else {
            meta.arrayAt("innerInstructions").flatMap { it.asObject("inner instructions").arrayAt("instructions") }
        }
    return (message.arrayAt("instructions") + inner).map { it.asObject("instruction") }
}

private fun JsonObject.isTransfer(
    source: Address,
    target: Address,
    authority: Address,
    units: ULong,
): Boolean {
    if (optional("programId")?.asString("programId") != Programs.TOKEN.base58) return false
    val parsed = objectAt("parsed")
    val type = parsed.stringAt("type")
    if (type != "transfer" && type != "transferChecked") return false
    val info = parsed.objectAt("info")
    val moved = if (type == "transfer") info.stringAt("amount") else info.objectAt("tokenAmount").stringAt("amount")
    return info.stringAt("source") == source.base58 &&
        info.stringAt("destination") == target.base58 &&
        info.optional("authority")?.asString("authority") == authority.base58 &&
        moved.toULongOrNull() == units
}
