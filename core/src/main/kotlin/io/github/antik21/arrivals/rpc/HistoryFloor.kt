package io.github.antik21.arrivals.rpc

import java.time.Instant

/** JSON-RPC "block cleaned up": the node does not keep history that far back. */
internal const val HISTORY_TOO_SHORT = -32001L

/**
 * How far back "there is nothing older" has to reach to be believed: to the slot read up to before, or else to the
 * time before which nothing that matters can have happened.
 */
internal class HistoryFloor(
    val slot: Long,
    val time: Instant,
)

/** What the nodes said about their oldest block, asked once per operation. */
internal class NodeReach {
    private val firstBlocks = mutableMapOf<Node, Long>()

    suspend fun require(
        node: Node,
        floor: HistoryFloor,
    ) {
        val first = firstBlocks[node] ?: node.firstAvailableBlock().also { firstBlocks[node] = it }
        if (first == 0L || first <= floor.slot || node.blockTime(first) <= floor.time.epochSecond) return
        throw RpcException.NodeError(HISTORY_TOO_SHORT, "The node's history starts at slot $first, too late")
    }
}

// Some nodes answer "nothing" for a signature they do not have, which would read as the end of the history.
internal suspend fun Node.requireKnown(signature: String) {
    if (signatureStatuses(listOf(signature)).statuses.single() != null) return
    throw RpcException.NodeError(UNKNOWN_SIGNATURE, "The node cannot confirm where the history ends")
}

/** Whether a node that refused the end of a history so would refuse it again, not merely did not get to answer. */
internal fun RpcException.willNotChange(): Boolean =
    this is RpcException.NodeError && (code == UNKNOWN_SIGNATURE || code == HISTORY_TOO_SHORT)
