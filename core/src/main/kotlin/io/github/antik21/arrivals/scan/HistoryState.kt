package io.github.antik21.arrivals.scan

import java.time.Instant

/**
 * How far one address history was read. Everything listed at [done] or below was examined, or is in [unread].
 * [gaps], newest first, are stretches above it that were read from their top, with unlisted history below each.
 * [topTurn] and [belowTurn] are larger the more recently that read had its turn.
 */
internal data class HistoryState(
    val done: Mark = Mark(),
    val gaps: List<Gap> = emptyList(),
    val unread: List<Unread> = emptyList(),
    val topTurn: Long = 0,
    val belowTurn: Long = 0,
)

/**
 * Where a later read stops. A node has to reach back to the finalized [slot] for its end of history to count, and
 * the read stops at [newest]: by name, since a node may index an entry of an already finalized slot late.
 */
internal data class Mark(
    val slot: Long = 0,
    val newest: Place? = null,
) {
    fun over(older: Mark) = Mark(maxOf(slot, older.slot), newest ?: older.newest)

    /** This mark kept below [unsettled], stopping at [found] if that leaves it nowhere to stop. */
    fun under(
        unsettled: Long,
        found: Place?,
    ): Mark {
        val limit = minOf(slot, unsettled - 1)
        return Mark(limit, listOfNotNull(newest, found).firstOrNull { it.slot <= limit })
    }
}

/** Every entry from [top] down to [bottom] was examined, or is unread. */
internal data class Gap(
    val top: Mark,
    val bottom: Place,
)

/** A signature in a history; [rank] counts the signatures of its [slot] listed before it. */
internal data class Place(
    val signature: String,
    val slot: Long,
    val rank: Int,
)

/** A finalized entry whose transaction could not be read: asked again until it is. */
internal data class Unread(
    val signature: String,
    val slot: Long,
    val position: Int,
    val blockTime: Instant?,
)
