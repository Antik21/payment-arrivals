package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.PAYER_ATA
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.Row
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.USDC
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal fun sent(
    signature: String,
    units: Long = 2_500_000,
    from: Address = MERCHANT_ATA,
    owner: Address = MERCHANT,
    to: Address = PAYER_ATA,
    toOwner: Address = PAYER,
    mint: Address = USDC.mint,
    signers: Set<Address> = setOf(owner),
    memos: List<String> = listOf(MEMO),
    failed: Boolean = false,
    blockTime: Long? = START.epochSecond + 60,
    received: Long = units,
    authority: Address = owner,
    instructions: List<JsonObject> = listOf(transfer(from, to, authority, units)),
    inner: List<JsonObject> = emptyList(),
    ownerAfter: Address = owner,
) = FakeTransaction(
    signature = signature,
    rows =
        listOf(
            // Two half rows give an account another owner after than before.
            Row(from, owner, "90000000", null, mint),
            Row(from, ownerAfter, null, (90_000_000 - units).toString(), mint),
            Row(to, toOwner, null, received.toString(), mint),
        ),
    signers = signers,
    memos = memos,
    failed = failed,
    blockTime = blockTime,
    listedBlockTime = blockTime,
    instructions = instructions,
    inner = inner,
)

internal fun transfer(
    source: Address,
    destination: Address,
    authority: Address = MERCHANT,
    units: Long = 2_500_000,
    type: String = "transferChecked",
    program: Address = Programs.TOKEN,
): JsonObject =
    buildJsonObject {
        put("programId", program.base58)
        putJsonObject("parsed") {
            put("type", type)
            putJsonObject("info") {
                put("source", source.base58)
                put("destination", destination.base58)
                put("authority", authority.base58)
                if (type == "transfer") {
                    put("amount", units.toString())
                } else {
                    putJsonObject("tokenAmount") { put("amount", units.toString()) }
                }
            }
        }
    }
