package io.github.antik21.arrivals

import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.refund.AlreadyRefunded
import io.github.antik21.arrivals.request.toRemainderRequest
import io.github.antik21.arrivals.request.toTransferRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RemainderRequestTest {
    private val order = order()

    private fun part(
        received: String,
        missing: String,
    ) = OrderStatus.PartiallyPaid(usdc(received), usdc(missing))

    @Test
    fun `asks for what is missing, under the same reference`() {
        val rest = order.toRemainderRequest(part("7.5", "2.5"))

        assertEquals("2.5", rest.amount)
        assertEquals(order.toTransferRequest().references, rest.references)
        assertEquals("10", order.toTransferRequest().amount)
    }

    @Test
    fun `refuses the status of another order`() {
        assertFailsWith<IllegalArgumentException> { order.toRemainderRequest(part("1", "2.5")) }
        assertFailsWith<IllegalArgumentException> {
            order.toRemainderRequest(OrderStatus.PartiallyPaid(TokenAmount(1u, 9), TokenAmount(1u, 9)))
        }
    }

    @Test
    fun `the refunded total is a class of its own with a value, and visible to Java as one`() {
        assertEquals(AlreadyRefunded(usdc("1")), AlreadyRefunded(usdc("1")))
        assertEquals(emptyList(), AlreadyRefunded::class.java.declaredMethods.filter { it.name == "box-impl" })
    }
}
