package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.rpc.Node
import kotlin.test.Test
import kotlin.test.assertEquals

class UnansweredTest {
    private val silent = Node(FakeNode(), "genesis")
    private val other = Node(FakeNode(), "genesis")

    @Test
    fun `gives the longest waiting first and forgets it beyond the limit`() {
        val unanswered = Unanswered(limit = 2)
        unanswered.add("a", 1, setOf(silent))
        unanswered.add("b", 2, setOf(silent))
        unanswered.add("a", 1, setOf(other))
        assertEquals("b", unanswered.next?.first)

        unanswered.add("c", 3, setOf(silent))

        assertEquals(false, "b" in unanswered)
        assertEquals("a", unanswered.next?.first)
        assertEquals(setOf(silent, other), unanswered.silentAbout("a"))
    }
}
