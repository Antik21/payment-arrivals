package io.github.antik21.arrivals.rpc

import java.util.concurrent.atomic.AtomicInteger

// These say the request itself is wrong: every node would answer the same.
private val ABOUT_THE_REQUEST = setOf(-32700L, -32600L, -32602L, -32002L, -32003L)

/**
 * Which node answers. The one that answered last goes first; the next is asked only when one fails.
 *
 * An [operation] also remembers the nodes it must not ask again: silent, rate limited or of another cluster.
 */
internal class Route private constructor(
    val nodes: List<Node>,
    private val preferred: AtomicInteger,
    private val held: MutableMap<Node, RpcException>?,
) {
    constructor(nodes: List<Node>) : this(nodes, AtomicInteger(), null)

    fun operation(): Route = Route(nodes, preferred, mutableMapOf())

    /** Nodes that gave the last question no answer at all, whatever the others then said. */
    var unanswered: Set<Node> = emptySet()
        private set

    /** No node is left to ask in this operation. */
    val exhausted: Boolean get() = held?.size == nodes.size

    val foreign: List<RpcException.WrongCluster>
        get() = held?.values?.filterIsInstance<RpcException.WrongCluster>().orEmpty()

    val several: Boolean get() = nodes.size > 1

    /** Nodes that could not say where a history ends, or do not know where a read of it stands. */
    var unable: MutableSet<Node> = mutableSetOf()
        private set

    /** A node gave a page to the last question but could not confirm that the history ends there. */
    var unconfirmed = false

    /** Every node the last question might go to answered that it does not know the signature. */
    var unknownToAll = false
        private set

    fun allBut(these: Set<Node>): Set<Node> = nodes.filterTo(mutableSetOf()) { it !in these }

    /**
     * Runs [block] on one node from start to end, and again from the start on the next one if it fails there.
     * [sends]: the block delivers a transaction, so a failure that may have delivered it outweighs a later refusal.
     */
    suspend fun <T> ask(
        sends: Boolean = false,
        avoid: Set<Node> = emptySet(),
        block: suspend (Node) -> T,
    ): T {
        val excluded = held ?: mutableMapOf()
        val failures = mutableListOf<RpcException>()
        val silent = mutableSetOf<Node>()
        unanswered = silent
        unable = mutableSetOf()
        unknownToAll = false
        unconfirmed = false
        var unknown = 0
        val first = preferred.get()
        for (step in nodes.indices) {
            val index = (first + step) % nodes.size
            val node = nodes[index]
            if (node in excluded || node in avoid) continue
            var verified = false
            try {
                node.verify()
                verified = true
                return block(node).also { preferred.set(index) }
            } catch (e: RpcException) {
                if (verified && e is RpcException.Unreachable && e.status == null) silent += node
                if (e.isUnknownSignature()) {
                    unable += node
                    unknownToAll = ++unknown == nodes.count { it !in avoid }
                }
                failures += e
                if (e.rulesOutTheNode()) excluded[node] = e
                if (!e.movesOn()) throw failures.firstOrNull { sends && it.mayHaveSent() } ?: e
            }
        }
        throw verdict(failures + excluded.values, sends)
    }

    // What the caller learns when no node answered: the failure that allows the least.
    private fun verdict(
        failures: List<RpcException>,
        sends: Boolean,
    ): RpcException =
        failures.firstOrNull { sends && it.mayHaveSent() }
            // Only every node's word deletes a stored position.
            ?: failures.firstOrNull { unknownToAll && it.isUnknownSignature() }
            // Asking the same node for less may work where waiting for another would not.
            ?: failures.firstOrNull { it.isTooLarge }
            ?: failures.firstOrNull { it is RpcException.RateLimited }
            ?: failures.firstOrNull { it !is RpcException.WrongCluster && !it.isUnknownSignature() }
            ?: failures.firstOrNull { it !is RpcException.WrongCluster }
            ?: failures.first()

    private fun RpcException.rulesOutTheNode(): Boolean =
        this is RpcException.RateLimited ||
            this is RpcException.WrongCluster ||
            (this is RpcException.Unreachable && status == null)

    private fun RpcException.movesOn(): Boolean =
        this !is RpcException.UnsupportedTransactionVersion &&
            !(this is RpcException.NodeError && code in ABOUT_THE_REQUEST)

    private fun RpcException.mayHaveSent(): Boolean =
        movesOn() && this !is RpcException.RateLimited && this !is RpcException.WrongCluster

    private fun RpcException.isUnknownSignature(): Boolean = this is RpcException.NodeError && code == UNKNOWN_SIGNATURE
}
