package io.github.antik21.arrivals.testing

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.scan.ScanReport
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class TransfersTest {
    @Test
    fun `a default transfer pays its order`() {
        val wallet = Address("FLUKaShMGJz2E3yy2kqqvQL3Sk1dWEVGRCa8fVRy93QX")
        val order = OrderFactory().create("a", wallet, Token.DEVNET_USDC, "4.50", Duration.ofMinutes(5))

        val report = ScanReport(listOf(observedTransfer(order)), setOf(order.id))
        val result = Reconciler.reconcile(listOf(order), report, order.createdAt)

        assertEquals(OrderStatus.Paid(Confirmation.Finalized), result.orders.getValue(order.id).status)
    }

    @Test
    fun `every test signature is valid and new`() {
        val many = List(2_000) { testSignature() }

        assertEquals(many.size, many.toSet().size)
        assertNotEquals(testSignature(), testSignature())
    }
}
