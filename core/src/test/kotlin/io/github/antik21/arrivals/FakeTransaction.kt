package io.github.antik21.arrivals

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** One token account row; a null amount means the row is absent on that side. */
internal class Row(
    val account: Address,
    val owner: Address?,
    val before: String?,
    val after: String?,
    val mint: Address = USDC.mint,
    val decimals: Int = 6,
)

/** Builds `getTransaction` results in the shape devnet returns. */
internal class FakeTransaction(
    val signature: String,
    private val rows: List<Row> = emptyList(),
    private val extraKeys: List<Address> = emptyList(),
    private val lamports: Map<Address, Pair<Long, Long>> = emptyMap(),
    private val slot: Long = 100,
    private val blockTime: Long? = START.epochSecond + 60,
    private val failed: Boolean = false,
    private val lookupKeys: List<Address> = emptyList(),
    private val signers: Set<Address> = setOf(PAYER),
    val transactionIndex: Int? = null,
    val listedBlockTime: Long? = null,
    private val memos: List<String> = emptyList(),
    private val instructions: List<JsonObject> = emptyList(),
    private val inner: List<JsonObject> = emptyList(),
) {
    fun json(): JsonObject {
        val keys =
            (listOf(PAYER) + signers + rows.map { it.account } + extraKeys + lamports.keys).distinct() + lookupKeys
        return buildJsonObject {
            put("slot", slot)
            put("blockTime", blockTime?.let(::JsonPrimitive) ?: JsonNull)
            putJsonObject("meta") {
                put("err", error())
                putJsonArray("innerInstructions") {
                    addJsonObject {
                        put("index", 0)
                        put("instructions", JsonArray(inner))
                    }
                }
                putJsonArray("preBalances") { keys.forEach { add(lamports[it]?.first ?: 0L) } }
                putJsonArray("postBalances") { keys.forEach { add(lamports[it]?.second ?: 0L) } }
                put("preTokenBalances", balances(keys) { it.before })
                put("postTokenBalances", balances(keys) { it.after })
            }
            putJsonObject("transaction") {
                putJsonArray("signatures") { add(sig(signature).base58) }
                putJsonObject("message") {
                    put("instructions", JsonArray(instructions))
                    putJsonArray("accountKeys") {
                        keys.forEach {
                            addJsonObject {
                                put("pubkey", it.base58)
                                put("signer", it in signers)
                                put("source", if (it in lookupKeys) "lookupTable" else "transaction")
                            }
                        }
                    }
                }
            }
        }
    }

    fun listedMemo(): JsonElement =
        if (memos.isEmpty()) {
            JsonNull
        } else {
            JsonPrimitive(memos.joinToString("; ") { "[${it.encodeToByteArray().size}] $it" })
        }

    fun error(): JsonElement = if (failed) buildJsonObject { put("InstructionError", "Custom") } else JsonNull

    val addresses: List<Address>
        get() = rows.map { it.account } + extraKeys + lamports.keys + lookupKeys

    val listedSlot: Long get() = slot

    private fun balances(
        keys: List<Address>,
        amount: (Row) -> String?,
    ) = buildJsonArray {
        rows.forEach { row ->
            val value = amount(row) ?: return@forEach
            addJsonObject {
                put("accountIndex", keys.indexOf(row.account))
                put("mint", row.mint.base58)
                row.owner?.let { put("owner", it.base58) }
                putJsonObject("uiTokenAmount") {
                    put("amount", value)
                    put("decimals", row.decimals)
                }
            }
        }
    }
}

/** A USDC payment of [units] base units from the payer to the merchant under [references]. */
internal fun payment(
    signature: String,
    units: Long,
    references: List<Address> = listOf(reference(1)),
    slot: Long = 100,
    blockTime: Long? = START.epochSecond + 60,
    failed: Boolean = false,
): FakeTransaction =
    FakeTransaction(
        signature = signature,
        rows =
            listOf(
                Row(PAYER_ATA, PAYER, "1000000000", (1_000_000_000 - units).toString()),
                Row(MERCHANT_ATA, MERCHANT, "5", (units + 5).toString()),
            ),
        extraKeys = references,
        slot = slot,
        blockTime = blockTime,
        failed = failed,
    )
