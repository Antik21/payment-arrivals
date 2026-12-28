package io.github.antik21.arrivals.scan

import kotlin.test.Test
import kotlin.test.assertEquals

class UnansweredTest {
    @Test
    fun `gives the longest waiting first and forgets it beyond the limit`() {
        val unanswered = Unanswered(limit = 2)
        unanswered.add("a", 1)
        unanswered.add("b", 2)
        unanswered.add("a", 1)
        assertEquals("b" to 2L, unanswered.next)

        unanswered.add("c", 3)

        assertEquals(false, "b" in unanswered)
        assertEquals("a" to 1L, unanswered.next)
    }
}
