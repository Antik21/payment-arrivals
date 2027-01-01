package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.sig
import io.github.antik21.arrivals.usdc
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class EarlierRefundsTest {
    private val node = FakeNode()

    private fun query(earlier: Set<String>) =
        SentRefundQuery.of(
            order = order(),
            transferSignature = sig("paid"),
            transferBlockTime = START,
            destination = PAYER,
            amount = usdc("2.5"),
            earlierRefunds = earlier.map { sig(it) }.toSet(),
        )

    @Test
    fun `a second equal partial refund is not taken for the first`() =
        runTest {
            node.add(sent("first", memos = listOf(query(emptySet()).memo)))
            val finder = RefundFinder(node.client())

            assertIs<RefundSearch.NothingSeen>(finder.find(query(setOf("first"))))

            node.add(sent("second", memos = listOf(query(emptySet()).memo)))
            val found = assertIs<RefundSearch.Found>(finder.find(query(setOf("first"))))
            assertEquals(listOf(sig("second")), found.refunds.map { it.signature })
        }

    // A default would let a caller forget the earlier refunds.
    @Test
    fun `earlier refunds cannot be left out`() {
        val methods = SentRefundQuery.Companion::class.java.declaredMethods.map { it.name }

        assertEquals(emptyList(), methods.filter { it.endsWith("\$default") })
    }
}
