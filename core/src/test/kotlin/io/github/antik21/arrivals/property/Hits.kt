package io.github.antik21.arrivals.property

import kotlin.test.assertTrue

private const val MIN_HITS = 15

/** How often each hard case happened, so that a change of the generator cannot quietly stop producing it. */
internal class Hits {
    private val counts = mutableMapOf<String, Int>()

    fun hit(case: String) {
        counts.merge(case, 1, Int::plus)
    }

    fun assertAll(vararg cases: String) {
        cases.forEach { assertTrue((counts[it] ?: 0) >= MIN_HITS, "$it happened too rarely: $counts") }
    }
}
