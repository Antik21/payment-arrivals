package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.refund.AlreadyRefunded
import io.github.antik21.arrivals.refund.RefundBuilder
import kotlinx.coroutines.runBlocking
import org.junit.ClassRule
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class AmountScenarioTest {
    @Test
    fun `amounts up to the u64 limit survive the request, the chain, the scan and a refund`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = network.wallet()
            // The whole possible supply of this mint: the last order takes what the others left.
            network.fund(payer.address, network.usdc, ULong.MAX_VALUE.toLong())
            val random = Random(SEED)
            val small = listOf(1uL, 1_000_000uL) + List(3) { random.nextLong(1, 1_000_000_000_000_000).toULong() }
            val units = small + (ULong.MAX_VALUE - small.sum())
            val orders = units.mapIndexed { i, it -> shop.order("amount-$i", TokenAmount(it, 6).toDecimalString()) }

            val signatures = orders.map { shop.pay(it, payer) }
            val scan = shop.scanFinalized(*signatures.toTypedArray())

            orders.forEach { assertEquals(OrderStatus.Paid(Confirmation.Finalized), scan[it].status, it.id) }
            assertEquals(units, signatures.map { scan.transfer(it).amount.baseUnits })
            assertEquals(emptyList(), orders.flatMap { scan[it].issues })

            val largest = scan.transfer(signatures.last())
            val none = AlreadyRefunded(TokenAmount(0u, 6))
            val refund =
                RefundBuilder(network.node.client()).build(orders.last(), largest, largest.amount, none)
            network.land(sign(refund.transaction, listOf(shop.merchant)), commitment = "finalized")
            assertEquals(largest.amount.baseUnits.toLong(), network.balance(payer.address, network.usdc))
        }

    private companion object {
        const val SEED = 20261227

        @ClassRule
        @JvmField
        val network = LocalNetwork()
    }
}
