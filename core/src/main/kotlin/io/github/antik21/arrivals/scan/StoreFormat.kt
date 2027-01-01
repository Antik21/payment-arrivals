package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.arrayAt
import io.github.antik21.arrivals.rpc.asObject
import io.github.antik21.arrivals.rpc.asString
import io.github.antik21.arrivals.rpc.booleanAt
import io.github.antik21.arrivals.rpc.longAt
import io.github.antik21.arrivals.rpc.objectAt
import io.github.antik21.arrivals.rpc.optional
import io.github.antik21.arrivals.rpc.parseJson
import io.github.antik21.arrivals.rpc.stringAt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant

private const val MAX_HASH = 64

// Raise it when an entry changes its meaning: an older library then reads the history again.
private const val VERSION = 2L
private const val TRANSFER = "transfer:"
private const val HISTORY = "history:"
private const val CLOSED = "closed:"
private const val GONE = "gone:"
private const val GENESIS = "genesis"

/**
 * The store was written for another cluster: what it holds says nothing about this one. Use one store per cluster.
 * Nothing was changed and no node was asked.
 */
public class StoreClusterException(
    public val storedGenesisHash: String,
    public val clusterGenesisHash: String,
) : Exception("The store belongs to the cluster with genesis hash $storedGenesisHash, not $clusterGenesisHash")

/** What a store holds. [unreadable] are keys this version cannot read: corrupt, or written by another one. */
internal class Stored(
    val transfers: List<ObservedTransfer>,
    val histories: Map<Address, HistoryState>,
    val unreadable: Set<String>,
    val closed: Map<Address, Set<Signature>> = emptyMap(),
    val gone: List<ObservedTransfer> = emptyList(),
) {
    fun closedOrders(): Set<ClosedOrder> = closed.map { ClosedOrder(it.key, it.value) }.toSet()
}

internal fun decode(
    entries: Map<String, String>,
    genesisHash: String,
): Stored {
    val parsed = entries.mapValues { (_, value) -> runCatching { parseJson(value).asObject("entry") }.getOrNull() }
    // Whatever the version of an entry: deleting another cluster's data as unreadable would lose it.
    parsed.values.forEach { json ->
        val stored = (json?.get(GENESIS) as? JsonPrimitive)?.content
        if (stored != null && stored != genesisHash) throw StoreClusterException(stored.take(MAX_HASH), genesisHash)
    }
    val transfers = mutableListOf<ObservedTransfer>()
    val histories = mutableMapOf<Address, HistoryState>()
    val closed = mutableMapOf<Address, MutableSet<Signature>>()
    val gone = mutableListOf<ObservedTransfer>()
    val unreadable = mutableSetOf<String>()
    for ((key, json) in parsed) {
        runCatching {
            // A closed order and what it counted are keys alone, read whatever the format of the rest (ADR 0031).
            if (key.startsWith(CLOSED)) {
                val parts = key.removePrefix(CLOSED).split(':')
                require(parts.size <= 2)
                val counted = closed.getOrPut(Address(parts[0])) { mutableSetOf() }
                parts.getOrNull(1)?.let { counted += Signature(it) }
            } else {
                requireNotNull(json)
                require(json.longAt("v") == VERSION && json.stringAt(GENESIS) == genesisHash)
                if (key.startsWith(HISTORY)) {
                    histories[Address(key.removePrefix(HISTORY))] = historyOf(json)
                } else {
                    val transfer = transferOf(json)
                    val notice = key.startsWith(GONE)
                    require(transfer.storeKey() == key.removePrefix(GONE))
                    if (notice) gone += transfer else transfers += transfer
                }
            }
        }.onFailure { unreadable += key }
    }
    return Stored(transfers, histories, unreadable, closed, gone)
}

internal fun historyKey(address: Address): String = HISTORY + address.base58

internal fun ObservedTransfer.storeKey(): String {
    val what =
        when (val asset = asset) {
            Asset.Sol -> "sol"
            is Asset.SplToken -> asset.mint.base58 + if (asset.associated) "/a" else "/o"
        }
    return "$TRANSFER$signature:${recipient.base58}:$what"
}

internal fun ObservedTransfer.goneKey(): String = GONE + storeKey()

internal fun closedKey(reference: Address): String = CLOSED + reference.base58

internal fun countedKey(
    reference: Address,
    signature: Signature,
): String = "${closedKey(reference)}:$signature"

internal fun encodeClosed(genesisHash: String): String = entry(genesisHash) {}

private fun entry(
    genesisHash: String,
    content: JsonObjectBuilder.() -> Unit,
): String =
    buildJsonObject {
        put("v", VERSION)
        put(GENESIS, genesisHash)
        content()
    }.toString()

internal fun encode(
    transfer: ObservedTransfer,
    genesisHash: String,
): String =
    entry(genesisHash) {
        put("signature", transfer.signature.base58)
        put("recipient", transfer.recipient.base58)
        (transfer.asset as? Asset.SplToken)?.let {
            put("mint", it.mint.base58)
            put("associated", it.associated)
        }
        put("amount", transfer.amount.baseUnits.toString())
        put("decimals", transfer.amount.decimals)
        put("accounts", addresses(transfer.accountKeys))
        transfer.payer?.let { put("payer", it.base58) }
        put("slot", transfer.slot)
        put("position", transfer.position)
        transfer.blockTime?.let { put("blockTime", it.toString()) }
        put("confirmation", transfer.confirmation.name)
        put("foundVia", addresses(transfer.foundVia))
    }

internal fun encode(
    state: HistoryState,
    genesisHash: String,
): String =
    entry(genesisHash) {
        putJsonObject("done") { put(state.done) }
        put("topTurn", state.topTurn)
        put("belowTurn", state.belowTurn)
        putJsonArray("gaps") {
            state.gaps.forEach { gap ->
                addJsonObject {
                    putJsonObject("top") { put(gap.top) }
                    putJsonObject("bottom") { put(gap.bottom) }
                }
            }
        }
        putJsonArray("unread") {
            state.unread.forEach { unread ->
                addJsonObject {
                    put("signature", unread.signature)
                    put("slot", unread.slot)
                    put("position", unread.position)
                    unread.blockTime?.let { put("blockTime", it.toString()) }
                }
            }
        }
    }

private fun transferOf(json: JsonObject): ObservedTransfer {
    val mint = json.optional("mint")
    return ObservedTransfer(
        signature = Signature(json.stringAt("signature")),
        recipient = Address(json.stringAt("recipient")),
        asset =
            if (mint == null) {
                Asset.Sol
            } else {
                Asset.SplToken(Address(mint.asString("mint")), json.booleanAt("associated"))
            },
        amount = TokenAmount(json.stringAt("amount").toULong(), json.longAt("decimals").toExactInt()),
        accountKeys = addressSet(json.arrayAt("accounts")),
        payer = json.optional("payer")?.let { Address(it.asString("payer")) },
        slot = json.longAt("slot"),
        position = json.longAt("position").toExactInt(),
        blockTime = json.optional("blockTime")?.let { Instant.parse(it.asString("blockTime")) },
        confirmation = Confirmation.valueOf(json.stringAt("confirmation")),
        foundVia = addressSet(json.arrayAt("foundVia")),
    )
}

private fun historyOf(json: JsonObject): HistoryState =
    HistoryState(
        done = markOf(json.objectAt("done")),
        gaps = json.arrayAt("gaps").map { gapOf(it.asObject("gap")) },
        unread = json.arrayAt("unread").map { unreadOf(it.asObject("unread")) },
        topTurn = json.longAt("topTurn"),
        belowTurn = json.longAt("belowTurn"),
    )

private fun gapOf(json: JsonObject): Gap =
    Gap(top = markOf(json.objectAt("top")), bottom = placeOf(json.objectAt("bottom")))

private fun JsonObjectBuilder.put(mark: Mark) {
    put("slot", mark.slot)
    mark.newest?.let { putJsonObject("newest") { put(it) } }
}

private fun JsonObjectBuilder.put(place: Place) {
    put("signature", place.signature)
    put("slot", place.slot)
    put("rank", place.rank)
}

private fun markOf(json: JsonObject): Mark =
    Mark(json.longAt("slot"), json.optional("newest")?.let { placeOf(it.asObject("newest")) })

private fun placeOf(json: JsonObject): Place =
    Place(json.stringAt("signature"), json.longAt("slot"), json.longAt("rank").toExactInt())

private fun unreadOf(json: JsonObject): Unread =
    Unread(
        signature = json.stringAt("signature"),
        slot = json.longAt("slot"),
        position = json.longAt("position").toExactInt(),
        blockTime = json.optional("blockTime")?.let { Instant.parse(it.asString("blockTime")) },
    )

private fun addresses(these: Set<Address>): JsonArray = JsonArray(these.map { JsonPrimitive(it.base58) })

private fun addressSet(json: JsonArray): Set<Address> = json.mapTo(mutableSetOf()) { Address(it.asString("address")) }

private fun Long.toExactInt(): Int = Math.toIntExact(this)

/** For the `:testing` module, which fills a store without a node; not for applications. */
@RequiresOptIn(message = "Writes the closed store format: use the :testing module.")
@Retention(AnnotationRetention.BINARY)
public annotation class InternalStoreApi

/** What a store of [cluster] holds after it saw [transfers] arrive and [disappeared] vanish. */
@InternalStoreApi
public fun storeEntries(
    cluster: Cluster,
    transfers: List<ObservedTransfer>,
    disappeared: List<ObservedTransfer>,
): Map<String, String> {
    val genesis = cluster.genesisHash
    return transfers.associate { it.storeKey() to encode(it, genesis) } +
        disappeared.associate { it.goneKey() to encode(it, genesis) }
}
