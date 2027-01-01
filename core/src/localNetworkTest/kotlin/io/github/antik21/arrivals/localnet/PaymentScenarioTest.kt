package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.runBlocking
import org.junit.ClassRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** The main scenario: request, wallet payment, status, and a restart in the middle of it. */
class PaymentScenarioTest {
    @Test
    fun `an order paid from its request is confirmed, then finalized`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = payerWith(100 * UNIT)
            val order = shop.order("exact", "4.5")
            assertEquals(OrderStatus.AwaitingPayment, shop.scan()[order].status)

            val signature = shop.pay(order, payer)
            network.awaitStatus(signature, "finalized")
            val early = shop.scan(network.node.client(::NotFinalYet))

            assertEquals(OrderStatus.Paid(Confirmation.Confirmed), early[order].status)
            assertEquals(null, shop.store.cursor(order.reference))

            val paid = shop.scan()

            assertEquals(OrderStatus.Paid(Confirmation.Finalized), paid[order].status)
            assertEquals(emptyList(), paid[order].issues)
            assertEquals(signature, shop.store.cursor(order.reference))
            val transfer = paid.transfer(signature)
            assertEquals(payer.address, transfer.payer)
            assertEquals(4_500_000uL, transfer.amount.baseUnits)
            assertNotNull(transfer.blockTime)
            assertEquals(4_500_000, network.balance(shop.merchant.address, network.usdc))
        }

    @Test
    fun `a new scanner over the same store goes on without loss or repetition`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = payerWith(100 * UNIT)
            val order = shop.order("restart", "7")
            // More than a page of two in both histories.
            val first = List(5) { shop.pay(order, payer, "1") }
            val before = shop.scanFinalized(*first.toTypedArray())
            assertEquals(
                first.toSet(),
                before.report.transfers
                    .map { it.signature.base58 }
                    .toSet(),
            )
            assertEquals(first.last(), shop.store.cursor(order.reference))

            val second = List(2) { shop.pay(order, payer, "1") }
            second.forEach { network.awaitStatus(it, "finalized") }
            val asked = mutableListOf<String>()
            val after = shop.scan(network.node.client { Counting(it, asked) })

            assertEquals(
                (first + second).sorted(),
                after.report.transfers
                    .map { it.signature.base58 }
                    .sorted(),
            )
            assertEquals(OrderStatus.Paid(Confirmation.Finalized), after[order].status)
            assertEquals(second.last(), shop.store.cursor(order.reference))
            val fetched = asked.filter { "\"getTransaction\"" in it }
            assertEquals(second.size, fetched.size)

            assertEquals(after.report.transfers, shop.scan().report.transfers)
        }

    @Test
    fun `the first payment to a wallet without a token account creates it and is found`(): Unit =
        runBlocking {
            val shop = Shop(network)
            val payer = payerWith(10 * UNIT)
            val order = shop.order("first", "2")
            assertEquals(null, network.balance(shop.merchant.address, network.usdc))
            assertEquals(OrderStatus.AwaitingPayment, shop.scan()[order].status)

            val signature = shop.pay(order, payer)

            assertEquals(OrderStatus.Paid(Confirmation.Finalized), shop.scanFinalized(signature)[order].status)
        }

    @Test
    fun `a node of another cluster is not scanned`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val order = shop.order("elsewhere", "1")
            val devnet = RpcClient(Cluster(Cluster.DEVNET.name, network.node.url, Cluster.DEVNET.genesisHash))

            val report = Scanner(devnet, shop.store).scan(shop.orders)

            assertIs<RpcException.WrongCluster>(report.failures.single())
            assertEquals(emptySet(), report.completeOrderIds)
        }

    private fun payerWith(units: Long): Keypair =
        network.wallet().also { runBlocking { network.fund(it.address, network.usdc, units) } }

    private companion object {
        @ClassRule
        @JvmField
        val network = LocalNetwork()
    }
}
