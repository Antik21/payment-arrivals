package io.github.antik21.arrivals.scan

private const val MAX_REMEMBERED = 1000

/** Transactions nobody answered for, with their slots, the longest waiting first. */
internal class Unanswered(
    private val limit: Int = MAX_REMEMBERED,
) {
    private val slots = LinkedHashMap<String, Long>()

    val next: Pair<String, Long>? get() = slots.entries.firstOrNull()?.toPair()

    operator fun contains(signature: String): Boolean = signature in slots

    /** Puts [signature] last; a forgotten oldest one only costs a request when it is met again. */
    fun add(
        signature: String,
        slot: Long,
    ) {
        slots.remove(signature)
        slots[signature] = slot
        if (slots.size > limit) slots.remove(slots.keys.first())
    }

    fun forget(signature: String) {
        slots.remove(signature)
    }
}
