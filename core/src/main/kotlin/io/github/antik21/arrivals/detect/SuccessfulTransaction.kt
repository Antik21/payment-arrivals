package io.github.antik21.arrivals.detect

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.arrayAt
import io.github.antik21.arrivals.rpc.asAddress
import io.github.antik21.arrivals.rpc.asObject
import io.github.antik21.arrivals.rpc.asString
import io.github.antik21.arrivals.rpc.booleanAt
import io.github.antik21.arrivals.rpc.malformed
import io.github.antik21.arrivals.rpc.objectAt
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/** The parts of a `jsonParsed` transaction that say who signed and what moved. */
internal class SuccessfulTransaction(
    val meta: JsonObject,
    val keys: List<Address>,
    val signers: Set<Address>,
)

private const val MAX_ACCOUNTS = 256

/** Null for a transaction that failed. Throws for one that is not [signature] or cannot be read. */
internal fun successful(
    transaction: JsonObject,
    signature: String,
): SuccessfulTransaction? {
    val body = transaction.objectAt("transaction")
    if (body.arrayAt("signatures").firstOrNull().asString("signature") != signature) {
        malformed("transaction does not match $signature")
    }
    val meta = transaction.objectAt("meta")
    if ((meta["err"] ?: malformed("err")) !is JsonNull) return null
    val accounts = body.objectAt("message").arrayAt("accountKeys").map { it.asObject("account key") }
    // Instructions name accounts by one byte; more would make every step below grow with a node's whim.
    if (accounts.size > MAX_ACCOUNTS) malformed("account keys")
    val keys = accounts.map { it["pubkey"].asAddress("pubkey") }
    val signers = keys.filterIndexed { index, _ -> accounts[index].booleanAt("signer") }.toSet()
    return SuccessfulTransaction(meta, keys, signers)
}
