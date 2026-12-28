package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.rpc.Node

private const val MAX_REMEMBERED = 1000

/** A transaction and the nodes that gave no answer about it. */
internal class Waiting(
    val slot: Long,
    val nodes: Set<Node>,
)

/** Transactions some node never answered for, the longest waiting first. */
internal class Unanswered(
    private val limit: Int = MAX_REMEMBERED,
) {
    private val waiting = LinkedHashMap<String, Waiting>()

    val next: Pair<String, Waiting>? get() = waiting.entries.firstOrNull()?.toPair()

    operator fun contains(signature: String): Boolean = signature in waiting

    /** The nodes not to ask about [signature] outside its turn. */
    fun silentAbout(signature: String): Set<Node> = waiting[signature]?.nodes.orEmpty()

    /** Puts [signature] last; a forgotten oldest one only costs a request when it is met again. */
    fun add(
        signature: String,
        slot: Long,
        nodes: Set<Node>,
    ) {
        val before = waiting.remove(signature)?.nodes.orEmpty()
        waiting[signature] = Waiting(slot, before + nodes)
        if (waiting.size > limit) waiting.remove(waiting.keys.first())
    }

    fun forget(signature: String) {
        waiting.remove(signature)
    }
}
